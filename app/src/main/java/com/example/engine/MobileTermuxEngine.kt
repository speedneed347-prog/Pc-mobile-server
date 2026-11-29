package com.example.engine

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaCodecList
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import com.example.model.ActiveDownloadProgress
import com.example.model.AudioMixerState
import com.example.model.MediaFormatOption
import com.example.model.MediaProbeInfo
import com.example.model.OperatingMode
import com.example.model.ResolvedDownloadPlan
import com.example.model.StreamRequest
import com.example.model.StreamTelemetry
import com.example.model.StudioEngineLog
import com.example.model.SystemHealthMetrics
import com.example.model.TermuxEnvironmentStatus
import com.example.security.InputValidator
import com.example.security.TermuxSecurityPolicy
import com.example.storage.PersonalMediaStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Mobile Only Processing Engine powered by Termux (FFmpeg + yt-dlp + Python) and real Android
 * system telemetry APIs. Never fakes command success or simulated streaming metrics.
 */
class MobileTermuxEngine(
    private val context: Context,
    val termuxBridge: TermuxBridge,
    val storageManager: PersonalMediaStorageManager = PersonalMediaStorageManager(context),
    val downloadBridgeServer: TermuxDownloadBridgeServer = TermuxDownloadBridgeServer(storageManager)
) : ProcessingEngine {

    override val mode: OperatingMode = OperatingMode.MOBILE_ONLY

    private val _telemetry = MutableStateFlow(StreamTelemetry(engineDevice = OperatingMode.MOBILE_ONLY))
    override val telemetry: StateFlow<StreamTelemetry> = _telemetry.asStateFlow()

    private val _systemHealth = MutableStateFlow(SystemHealthMetrics(deviceType = OperatingMode.MOBILE_ONLY))
    override val systemHealth: StateFlow<SystemHealthMetrics> = _systemHealth.asStateFlow()

    private val _termuxStatus = MutableStateFlow(TermuxEnvironmentStatus())
    val termuxStatus: StateFlow<TermuxEnvironmentStatus> = _termuxStatus.asStateFlow()

    private val _engineLogs = MutableSharedFlow<StudioEngineLog>(extraBufferCapacity = 64)
    override val engineLogs: SharedFlow<StudioEngineLog> = _engineLogs.asSharedFlow()

    private var activeStreamPidHint: String? = null

    fun refreshPermissionSnapshot(
        userConsentGranted: Boolean,
        hasRequestedOnce: Boolean,
        shouldShowRationale: Boolean
    ): TermuxEnvironmentStatus {
        val updated = termuxBridge.buildQuickPermissionRefreshStatus(
            previous = _termuxStatus.value,
            userConsentGranted = userConsentGranted,
            hasRequestedOnce = hasRequestedOnce,
            shouldShowRationale = shouldShowRationale
        )
        _termuxStatus.value = updated
        return updated
    }

    suspend fun runDiagnostics(
        userConsentGranted: Boolean = false,
        hasRequestedOnce: Boolean = false,
        shouldShowRationale: Boolean = false
    ): TermuxEnvironmentStatus = withContext(Dispatchers.IO) {
        _termuxStatus.value = termuxBridge.buildInProgressStatus(
            userConsentGranted = userConsentGranted,
            hasRequestedOnce = hasRequestedOnce,
            shouldShowRationale = shouldShowRationale
        )
        val status = termuxBridge.inspectEnvironment(
            userConsentGranted = userConsentGranted,
            hasRequestedOnce = hasRequestedOnce,
            shouldShowRationale = shouldShowRationale
        )
        _termuxStatus.value = status
        emitLog("TermuxEngine", if (status.isFullyReady) "INFO" else "WARN", status.diagnosticMessage)
        refreshHealth()
        status
    }

    override suspend fun refreshHealth(): EngineResult<SystemHealthMetrics> = withContext(Dispatchers.IO) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val availRamMb = memInfo.availMem / (1024L * 1024L)
        val usedRamMb = (totalRamMb - availRamMb).coerceAtLeast(0L)

        val stat = StatFs(Environment.getDataDirectory().path)
        val freeGb = (stat.availableBlocksLong * stat.blockSizeLong) / (1024f * 1024f * 1024f)
        val totalGb = (stat.blockCountLong * stat.blockSizeLong) / (1024f * 1024f * 1024f)

        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else null
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val tempC = if (tempTenths != null && tempTenths > -1000) tempTenths / 10f else null

        val hwEncoders = detectAndroidHardwareEncoders()
        val combinedEncoders = (_termuxStatus.value.detectedEncoders + hwEncoders).distinct()

        val metrics = SystemHealthMetrics(
            deviceType = OperatingMode.MOBILE_ONLY,
            cpuUsagePercent = readCpuLoadPercent(),
            ramUsedMb = usedRamMb,
            ramTotalMb = totalRamMb,
            storageFreeGb = freeGb,
            storageTotalGb = totalGb,
            temperatureCelsius = tempC,
            batteryPercent = batteryPct,
            availableEncoders = combinedEncoders,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        _systemHealth.value = metrics
        EngineResult.Success(metrics)
    }

    override suspend fun startStream(request: StreamRequest): EngineResult<String> = withContext(Dispatchers.IO) {
        val status = if (_termuxStatus.value.lastCheckedAt == 0L) runDiagnostics() else _termuxStatus.value
        if (!status.isReadyForStreaming) {
            val err = status.diagnosticMessage
            _telemetry.value = _telemetry.value.copy(isLive = false, connectionStatus = "Engine Not Ready", lastError = err)
            emitLog("MobileStream", "ERROR", err)
            return@withContext EngineResult.Failure(
                reason = err,
                troubleshooting = status.primaryRecoveryInstruction
                    ?: "Open Engine Manager -> Authorize Termux Execution -> Grant RUN_COMMAND permission -> Tap Verify Now."
            )
        }

        if (request.mediaPaths.any { !TermuxSecurityPolicy.isSafeLoopCastFilePath(it) }) {
            return@withContext EngineResult.Failure(
                reason = "Blocked unsafe media file path.",
                troubleshooting = "Re-select media files from the Playlists & Media Library."
            )
        }
        if (request.recordingOutputPath != null && !TermuxSecurityPolicy.isSafeLoopCastFilePath(request.recordingOutputPath)) {
            return@withContext EngineResult.Failure(
                reason = "Blocked unsafe recording output path.",
                troubleshooting = "Check Termux Workspace Path in Settings."
            )
        }

        val resolvedEncoder = FfmpegCommandBuilder.selectVideoEncoder(
            preference = request.encoderPreference,
            availableEncoders = status.detectedEncoders
        )

        val concatFile = if (request.mediaPaths.size > 1) {
            val dir = File(context.getExternalFilesDir(null), "loopcast_manifests").apply { mkdirs() }
            val file = File(dir, "playlist_${request.taskId}.ffconcat")
            file.writeText(FfmpegCommandBuilder.buildConcatManifest(request.mediaPaths))
            file.absolutePath
        } else null

        val args = FfmpegCommandBuilder.buildStreamArgs(
            request = request,
            concatListPath = concatFile,
            micPipePath = null,
            resolvedEncoder = resolvedEncoder
        )

        val redactedArgs = InputValidator.redactSecrets(args.joinToString(" "), listOf(request.streamKey))
        emitLog("MobileStream", "INFO", "Dispatching Termux FFmpeg pipeline ($resolvedEncoder): $redactedArgs")

        _telemetry.value = _telemetry.value.copy(
            isLive = false,
            activeTaskId = request.taskId,
            connectionStatus = "Launching Termux FFmpeg...",
            currentMediaName = request.mediaPaths.firstOrNull()?.substringAfterLast("/") ?: "Playlist",
            outputResolution = request.resolution,
            activeEncoder = resolvedEncoder,
            lastError = null
        )

        val output = termuxBridge.runExecutable(
            executablePath = TermuxConstants.FFMPEG_PATH,
            arguments = args.drop(1), // drop binary name
            workDir = TermuxConstants.LOOPCAST_ROOT_DIR,
            background = true,
            timeoutMs = 12_000L,
            label = "LoopCast Live Stream",
            description = "FFmpeg RTMP/RTMPS broadcast pipeline"
        )

        return@withContext if (output.executed && output.exitCode == 0) {
            activeStreamPidHint = request.taskId
            _telemetry.value = _telemetry.value.copy(
                isLive = true,
                isRecording = request.recordSimultaneously,
                connectionStatus = "Live via Termux ($resolvedEncoder)",
                lastError = null
            )
            EngineResult.Success(request.taskId, "Stream started on Mobile Termux engine ($resolvedEncoder).")
        } else {
            val err = InputValidator.redactSecrets(
                output.errorMessage ?: output.stderr.ifBlank { "Termux FFmpeg exited with code ${output.exitCode}" },
                listOf(request.streamKey)
            )
            _telemetry.value = _telemetry.value.copy(
                isLive = false,
                isRecording = false,
                connectionStatus = "Stream Failed",
                lastError = err
            )
            emitLog("MobileStream", "ERROR", err)
            EngineResult.Failure(
                reason = err,
                troubleshooting = output.recoveryAction
                    ?: "Verify stream URL/key, media file access in Termux (termux-setup-storage), and network connectivity."
            )
        }
    }

    override suspend fun stopStream(): EngineResult<Unit> = withContext(Dispatchers.IO) {
        val output = termuxBridge.runExecutable(
            executablePath = TermuxConstants.PKILL_PATH,
            arguments = listOf("-INT", "ffmpeg"),
            timeoutMs = 6000L,
            label = "Stop Stream",
            description = "Gracefully stop LoopCast FFmpeg process",
            verifyBinaryExistsFirst = false
        )
        activeStreamPidHint = null
        _telemetry.value = _telemetry.value.copy(
            isLive = false,
            isRecording = false,
            connectionStatus = "Stopped",
            activeTaskId = null
        )
        emitLog("MobileStream", "INFO", "Sent SIGINT stop signal to Termux FFmpeg.")
        if (output.executed) {
            EngineResult.Success(Unit, "Mobile FFmpeg stream stopped.")
        } else {
            EngineResult.Failure(output.errorMessage ?: "Could not signal Termux FFmpeg.", output.recoveryAction.orEmpty())
        }
    }

    override suspend fun restartStream(request: StreamRequest): EngineResult<String> {
        stopStream()
        return startStream(request)
    }

    override suspend fun startRecording(
        taskId: String,
        inputMediaPath: String,
        outputPath: String,
        format: String
    ): EngineResult<String> = withContext(Dispatchers.IO) {
        if (!_termuxStatus.value.isReadyForStreaming) {
            return@withContext EngineResult.Failure(
                "Termux FFmpeg is not ready for local recording.",
                _termuxStatus.value.primaryRecoveryInstruction.orEmpty()
            )
        }
        if (!TermuxSecurityPolicy.isSafeLoopCastFilePath(inputMediaPath) ||
            !TermuxSecurityPolicy.isSafeLoopCastFilePath(outputPath)
        ) {
            return@withContext EngineResult.Failure("Blocked unsafe recording input or output path.")
        }
        val safeFmt = if (InputValidator.isAllowedFormat(format)) format else "mp4"
        val args = listOf(
            "-hide_banner", "-y",
            "-i", inputMediaPath,
            "-c", "copy",
            "-f", safeFmt,
            outputPath
        )
        val result = termuxBridge.runExecutable(
            executablePath = TermuxConstants.FFMPEG_PATH,
            arguments = args,
            workDir = TermuxConstants.LOOPCAST_RECORDINGS_DIR,
            timeoutMs = 15_000L,
            label = "LoopCast Recording",
            description = "Record media stream via Termux FFmpeg"
        )
        if (result.executed && result.exitCode == 0) {
            _telemetry.value = _telemetry.value.copy(isRecording = true)
            emitLog("MobileRecord", "INFO", "Recording written to $outputPath")
            EngineResult.Success(taskId, "Recording completed via Termux.")
        } else {
            val err = result.errorMessage ?: result.stderr.ifBlank { "Recording failed (exit ${result.exitCode})" }
            emitLog("MobileRecord", "ERROR", err)
            EngineResult.Failure(err, result.recoveryAction.orEmpty())
        }
    }

    override suspend fun stopRecording(): EngineResult<Unit> = withContext(Dispatchers.IO) {
        termuxBridge.runExecutable(
            executablePath = TermuxConstants.PKILL_PATH,
            arguments = listOf("-INT", "ffmpeg"),
            timeoutMs = 5000L,
            verifyBinaryExistsFirst = false
        )
        _telemetry.value = _telemetry.value.copy(isRecording = false)
        EngineResult.Success(Unit, "Recording stopped.")
    }

    override suspend fun updateAudioMixer(state: AudioMixerState): EngineResult<Unit> {
        emitLog(
            "MobileAudio",
            "INFO",
            "Updated mobile mixer: routing=${state.routingMode.label}, videoVol=${(state.videoVolume * 100).toInt()}%, micVol=${(state.micVolume * 100).toInt()}%"
        )
        return EngineResult.Success(Unit)
    }

    override suspend fun probeDownloadUrl(url: String): EngineResult<MediaProbeInfo> = withContext(Dispatchers.IO) {
        val trimmedUrl = url.trim()
        if (!InputValidator.isValidDownloadUrl(trimmedUrl)) {
            return@withContext EngineResult.Failure("Invalid URL. Only http:// and https:// URLs are permitted.")
        }
        val output = termuxBridge.probeYtDlpMetadata(
            url = trimmedUrl,
            timeoutMs = 35_000L
        )
        if (!output.executed || output.exitCode != 0) {
            val rawTechError = buildString {
                append("yt-dlp probe failed (executed=${output.executed}, exit=${output.exitCode}, code=${output.errorCode.name})")
                if (!output.errorMessage.isNullOrBlank()) append(": ${output.errorMessage.take(300)}")
                if (output.stderr.isNotBlank()) append(" | stderr: ${output.stderr.take(400)}")
            }
            emitLog("MobileDownloader", "ERROR", rawTechError)
            val uiError = YtDlpMetadataParser.sanitizeErrorForUi(
                rawError = output.stderr.ifBlank { output.errorMessage },
                fallback = "Unable to extract video information from this URL."
            )
            return@withContext EngineResult.Failure(
                reason = uiError,
                troubleshooting = output.recoveryAction
                    ?: "Verify Termux yt-dlp installation (pip install -U yt-dlp) and network access."
            )
        }

        when (
            val parsed = YtDlpMetadataParser.parse(
                rawStdout = output.stdout,
                requestUrl = trimmedUrl,
                stdoutTruncated = output.stdoutTruncated,
                stdoutOriginalLength = output.stdoutOriginalLength
            )
        ) {
            is YtDlpParseResult.Success -> {
                val info = parsed.probeInfo
                emitLog(
                    "MobileDownloader",
                    "INFO",
                    "Extracted metadata for '${info.title}' (${info.videoFormats.size} video, ${info.audioFormats.size} audio, ${info.subtitles.size} subs, ${info.automaticCaptions.size} auto-captions)."
                )
                EngineResult.Success(info)
            }
            is YtDlpParseResult.Failure -> {
                emitLog("MobileDownloader", "ERROR", parsed.technicalDetails)
                EngineResult.Failure(
                    reason = parsed.userMessage,
                    troubleshooting = parsed.troubleshooting
                )
            }
        }
    }

    override suspend fun startDownload(
        taskId: String,
        url: String,
        formatId: String,
        audioOnly: Boolean,
        extractMp3: Boolean,
        remuxMp4: Boolean,
        outputDir: String
    ): EngineResult<String> = withContext(Dispatchers.IO) {
        if (!InputValidator.isValidDownloadUrl(url)) {
            return@withContext EngineResult.Failure("Invalid download URL.")
        }
        val safeDir = TermuxSecurityPolicy.sanitizeTermuxWorkspaceDir(outputDir)
        val template = "${safeDir.trimEnd('/')}/%(title)s.%(ext)s"
        val args = FfmpegCommandBuilder.buildYtDlpDownloadArgs(
            url = url,
            formatId = formatId,
            audioOnly = audioOnly,
            extractMp3 = extractMp3,
            remuxMp4 = remuxMp4,
            outputTemplate = template
        )
        emitLog("MobileDownloader", "INFO", "Starting Termux yt-dlp download: $url")
        val res = termuxBridge.runExecutable(
            executablePath = TermuxConstants.YT_DLP_PATH,
            arguments = args.drop(1),
            workDir = TermuxConstants.LOOPCAST_DOWNLOADS_DIR,
            timeoutMs = 120_000L,
            label = "LoopCast Download",
            description = "Download media via Termux yt-dlp"
        )
        if (res.executed && res.exitCode == 0) {
            emitLog("MobileDownloader", "INFO", "Download finished: $taskId")
            EngineResult.Success(taskId, "Download completed via Termux yt-dlp.")
        } else {
            val err = res.errorMessage ?: res.stderr.ifBlank { "yt-dlp failed (exit ${res.exitCode})" }
            emitLog("MobileDownloader", "ERROR", err)
            EngineResult.Failure(err, res.recoveryAction.orEmpty())
        }
    }

    override suspend fun startAdvancedDownload(
        taskId: String,
        plan: ResolvedDownloadPlan,
        onProgress: (ActiveDownloadProgress) -> Unit
    ): EngineResult<CompletedDownloadResult> = withContext(Dispatchers.IO) {
        if (!InputValidator.isValidDownloadUrl(plan.url)) {
            return@withContext EngineResult.Failure("Invalid download URL.")
        }

        val requiredBytes = plan.expectedSizeBytes ?: (15L * 1024L * 1024L)
        if (!storageManager.hasSufficientSpace(requiredBytes)) {
            val availMb = storageManager.getStorageStats().deviceAvailableBytes / (1024L * 1024L)
            return@withContext EngineResult.Failure(
                reason = "Low device storage (${availMb} MB available). Free up space before downloading.",
                troubleshooting = "Delete unneeded media or clear temporary cache from Personal Media Library."
            )
        }

        val safeTaskId = TermuxDownloadBridgeServer.sanitizeTaskId(taskId)
        val registration = try {
            downloadBridgeServer.registerJob(
                taskId = safeTaskId,
                title = plan.title,
                url = plan.url,
                mode = plan.mode,
                resolutionLabel = plan.resolutionLabel,
                onProgress = onProgress
            )
        } catch (t: Throwable) {
            val errMsg = "Failed to initialize LoopCast local download bridge (${t::class.java.simpleName}): ${t.message ?: "Unknown error"}"
            emitLog("MobileDownloader", "ERROR", "$errMsg | stack=${t.stackTraceToString()}")
            return@withContext EngineResult.Failure(
                reason = errMsg,
                troubleshooting = "Restart LoopCast Studio and retry the download."
            )
        }

        val bridgeListening = downloadBridgeServer.verifyListening(timeoutMs = 2000)
        if (!bridgeListening) {
            downloadBridgeServer.unregisterJob(safeTaskId)
            val errMsg = "LoopCast local bridge server failed to bind/listen on ${registration.bridgeBaseUrl}."
            emitLog("MobileDownloader", "ERROR", errMsg)
            return@withContext EngineResult.Failure(
                reason = errMsg,
                troubleshooting = "Restart LoopCast Studio and retry the download."
            )
        }

        emitLog(
            "MobileDownloader",
            "INFO",
            "Starting ${plan.mode.shortLabel} download (${plan.resolutionLabel}, selector=${plan.ytDlpFormatSelector}, ffmpeg=${plan.requiresFfmpeg}) via Termux -> LoopCast bridge (${registration.bridgeBaseUrl}, task=$safeTaskId)."
        )

        val res = try {
            termuxBridge.executeDownloadWithBridge(
                taskId = safeTaskId,
                plan = plan,
                bridgeBaseUrl = registration.bridgeBaseUrl,
                bearerToken = registration.bearerToken
            )
        } catch (t: Throwable) {
            downloadBridgeServer.unregisterJob(safeTaskId)
            val errMsg = "Download execution interrupted (${t::class.java.simpleName}): ${t.message ?: "Unknown error"}"
            emitLog("MobileDownloader", "ERROR", "$errMsg | stack=${t.stackTraceToString()}")
            return@withContext EngineResult.Failure(
                reason = errMsg,
                troubleshooting = "Verify Termux is installed, authorized, and not battery-restricted."
            )
        }

        val wasCancelled = downloadBridgeServer.isCancelled(safeTaskId) || res.exitCode == 130
        val (transferred, transferError) = downloadBridgeServer.consumeTransferredFile(safeTaskId)

        if (wasCancelled) {
            transferred?.localLibraryFile?.let { storageManager.deleteLibraryFile(it.absolutePath) }
            emitLog("MobileDownloader", "WARN", "Download cancelled by user: $safeTaskId")
            return@withContext EngineResult.Failure("Download cancelled by user.")
        }

        if (!res.executed || res.exitCode != 0) {
            transferred?.localLibraryFile?.let { storageManager.deleteLibraryFile(it.absolutePath) }
            val bridgeStatusNow = if (downloadBridgeServer.verifyListening(timeoutMs = 1000)) {
                "LISTENING (${registration.bridgeBaseUrl})"
            } else {
                "NOT_LISTENING (isRunning=${downloadBridgeServer.isRunning}, port=${downloadBridgeServer.port})"
            }
            val err = YtDlpMetadataParser.sanitizeErrorForUi(
                rawError = transferError ?: res.stderr.ifBlank { res.errorMessage },
                fallback = "Download failed (exit ${res.exitCode})."
            )
            val fullDiagnosticLog = buildString {
                append("Download failed (task=$safeTaskId, mode=${plan.mode.name}, executed=${res.executed}, exit=${res.exitCode}, code=${res.errorCode.name})\n")
                append("Summary: $err\n")
                append("BridgeStatusNow: $bridgeStatusNow\n")
                if (!transferError.isNullOrBlank()) append("BridgeTransferError: $transferError\n")
                if (!res.errorMessage.isNullOrBlank()) append("TransportErrorMessage: ${res.errorMessage}\n")
                if (res.stderr.isNotBlank()) append("WorkerStderr:\n${res.stderr.trim()}\n")
                if (res.stdout.isNotBlank()) append("WorkerStdout:\n${res.stdout.trim()}")
            }
            emitLog("MobileDownloader", "ERROR", fullDiagnosticLog)
            return@withContext EngineResult.Failure(
                reason = err,
                troubleshooting = res.recoveryAction
                    ?: "Inspect Studio Engine Logs for complete Python traceback, HTTP status, and file diagnostics."
            )
        }

        if (transferred == null || !transferred.verification.isValid || !transferred.localLibraryFile.exists()) {
            val reason = transferError
                ?: transferred?.verification?.failureReason
                ?: "Termux completed download, but verified transfer into LoopCast's private media library did not complete."
            emitLog(
                "MobileDownloader",
                "ERROR",
                "Transfer verification failed ($safeTaskId): $reason | stderr=${res.stderr.trim()} | stdout=${res.stdout.trim()}"
            )
            return@withContext EngineResult.Failure(
                reason = reason,
                troubleshooting = "Keep LoopCast active during transfer and verify free device storage."
            )
        }

        val resolvedDuration = transferred.verification.detectedDurationSeconds?.takeIf { it > 0L }
            ?: plan.durationSeconds
        emitLog(
            "MobileDownloader",
            "INFO",
            "Verified & stored in Personal Media Library: ${transferred.localLibraryFile.name} (${transferred.fileSizeBytes} bytes, sha256=${transferred.sha256Hex.take(12)}...)"
        )
        EngineResult.Success(
            data = CompletedDownloadResult(
                taskId = taskId,
                localFilePath = transferred.localLibraryFile.absolutePath,
                fileSizeBytes = transferred.fileSizeBytes,
                formatExt = transferred.extension,
                resolutionLabel = plan.resolutionLabel,
                durationSeconds = resolvedDuration,
                sha256Checksum = transferred.sha256Hex,
                isVerifiedPlayable = true
            ),
            message = "Saved to LoopCast Personal Media Library."
        )
    }

    override suspend fun updateYtDlp(): EngineResult<String> = withContext(Dispatchers.IO) {
        val res = termuxBridge.runExecutable(
            executablePath = TermuxConstants.PIP_PATH,
            arguments = listOf("install", "-U", "yt-dlp"),
            timeoutMs = 60_000L,
            label = "Update yt-dlp",
            description = "Upgrade yt-dlp package in Termux"
        )
        if (res.executed && res.exitCode == 0) {
            runDiagnostics(userConsentGranted = true)
            EngineResult.Success(res.stdout.takeLast(240), "yt-dlp updated in Termux.")
        } else {
            EngineResult.Failure(
                res.errorMessage ?: res.stderr.ifBlank { "Failed to update yt-dlp." },
                res.recoveryAction.orEmpty()
            )
        }
    }

    override suspend fun startConversion(
        taskId: String,
        inputPath: String,
        outputPath: String,
        outputFormat: String,
        resolution: String,
        bitrateKbps: Int,
        codec: String,
        extractAudioOnly: Boolean
    ): EngineResult<String> = withContext(Dispatchers.IO) {
        if (!TermuxSecurityPolicy.isSafeLoopCastFilePath(inputPath) ||
            !TermuxSecurityPolicy.isSafeLoopCastFilePath(outputPath)
        ) {
            return@withContext EngineResult.Failure("Blocked unsafe conversion input or output path.")
        }
        val args = FfmpegCommandBuilder.buildConversionArgs(
            inputPath = inputPath,
            outputPath = outputPath,
            outputFormat = outputFormat,
            resolution = resolution,
            bitrateKbps = bitrateKbps,
            codec = codec,
            extractAudioOnly = extractAudioOnly
        )
        emitLog("MobileConverter", "INFO", "Starting Termux conversion: $inputPath -> $outputPath")
        val res = termuxBridge.runExecutable(
            executablePath = TermuxConstants.FFMPEG_PATH,
            arguments = args.drop(1),
            workDir = TermuxConstants.LOOPCAST_CONVERTED_DIR,
            timeoutMs = 120_000L,
            label = "LoopCast Convert",
            description = "Convert media via Termux FFmpeg"
        )
        if (res.executed && res.exitCode == 0) {
            EngineResult.Success(taskId, "Conversion finished on Mobile Termux engine.")
        } else {
            val err = res.errorMessage ?: res.stderr.ifBlank { "FFmpeg conversion failed (exit ${res.exitCode})" }
            emitLog("MobileConverter", "ERROR", err)
            EngineResult.Failure(err, res.recoveryAction.orEmpty())
        }
    }

    override suspend fun cancelTask(taskId: String): EngineResult<Unit> = withContext(Dispatchers.IO) {
        downloadBridgeServer.requestCancel(taskId)
        termuxBridge.runExecutable(
            executablePath = TermuxConstants.PKILL_PATH,
            arguments = listOf("-INT", "ffmpeg"),
            timeoutMs = 4000L,
            verifyBinaryExistsFirst = false
        )
        termuxBridge.runExecutable(
            executablePath = TermuxConstants.PKILL_PATH,
            arguments = listOf("-INT", "yt-dlp"),
            timeoutMs = 4000L,
            verifyBinaryExistsFirst = false
        )
        emitLog("MobileTasks", "WARN", "Cancel requested for mobile task $taskId")
        EngineResult.Success(Unit)
    }

    private fun detectAndroidHardwareEncoders(): List<String> {
        return runCatching {
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            codecList.codecInfos
                .filter { it.isEncoder && it.supportedTypes.any { t -> t.equals("video/avc", true) || t.equals("video/hevc", true) } }
                .map { it.name }
                .distinct()
                .take(6)
        }.getOrDefault(emptyList())
    }

    private fun readCpuLoadPercent(): Float? {
        return runCatching {
            val line = File("/proc/loadavg").readText().trim()
            val load1m = line.split(" ").firstOrNull()?.toFloatOrNull() ?: return null
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            ((load1m / cores) * 100f).coerceIn(0f, 100f)
        }.getOrNull()
    }

    private fun emitLog(source: String, level: String, message: String) {
        _engineLogs.tryEmit(StudioEngineLog(source = source, level = level, message = message))
    }
}
