package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.EncoderPreference
import com.example.model.MicSource
import com.example.model.OperatingMode
import com.example.model.RecoveryPolicy
import com.example.model.StreamPlatform
import com.example.model.TransferMethod
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.studioDataStore: DataStore<Preferences> by preferencesDataStore(name = "loopcast_prefs")

data class StudioSettings(
    val setupCompleted: Boolean = false,
    val operatingMode: OperatingMode = OperatingMode.MOBILE_ONLY,
    val darkTheme: Boolean = true,
    val language: String = "English",
    val notificationsEnabled: Boolean = true,
    val outputFolderUri: String = "",
    val termuxWorkDir: String = "/data/data/com.termux/files/home/loopcast",
    val defaultResolution: String = "1280x720",
    val defaultFps: Int = 30,
    val defaultVideoBitrateKbps: Int = 3500,
    val defaultAudioBitrateKbps: Int = 128,
    val defaultEncoder: EncoderPreference = EncoderPreference.AUTOMATIC,
    val defaultPlatform: StreamPlatform = StreamPlatform.FACEBOOK_LIVE,
    val defaultMicSource: MicSource = MicSource.ANDROID_PHONE,
    val defaultVideoVolume: Float = 1.0f,
    val defaultMicVolume: Float = 0.85f,
    val defaultTransferMethod: TransferMethod = TransferMethod.UPLOAD_TO_PC,
    val defaultDownloadFormat: String = "mp4",
    val defaultDownloadResolution: String = "1080p",
    val concurrentDownloads: Int = 2,
    val downloadLocationLabel: String = "LoopCast Downloads",
    val activePcId: String = "",
    val recoveryPolicy: RecoveryPolicy = RecoveryPolicy(),
    val termuxExternalExecutionConsent: Boolean = false,
    val termuxPermissionRequestedOnce: Boolean = false
)

class StudioPreferences(private val context: Context) {

    private object Keys {
        val SETUP_COMPLETED = booleanPreferencesKey("setup_completed")
        val OPERATING_MODE = stringPreferencesKey("operating_mode")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val LANGUAGE = stringPreferencesKey("language")
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val OUTPUT_FOLDER_URI = stringPreferencesKey("output_folder_uri")
        val TERMUX_WORK_DIR = stringPreferencesKey("termux_work_dir")
        val DEFAULT_RESOLUTION = stringPreferencesKey("default_resolution")
        val DEFAULT_FPS = intPreferencesKey("default_fps")
        val DEFAULT_VIDEO_BITRATE = intPreferencesKey("default_video_bitrate")
        val DEFAULT_AUDIO_BITRATE = intPreferencesKey("default_audio_bitrate")
        val DEFAULT_ENCODER = stringPreferencesKey("default_encoder")
        val DEFAULT_PLATFORM = stringPreferencesKey("default_platform")
        val DEFAULT_MIC_SOURCE = stringPreferencesKey("default_mic_source")
        val DEFAULT_VIDEO_VOL = floatPreferencesKey("default_video_vol")
        val DEFAULT_MIC_VOL = floatPreferencesKey("default_mic_vol")
        val TRANSFER_METHOD = stringPreferencesKey("transfer_method")
        val DOWNLOAD_FORMAT = stringPreferencesKey("download_format")
        val DOWNLOAD_RES = stringPreferencesKey("download_res")
        val CONCURRENT_DOWNLOADS = intPreferencesKey("concurrent_downloads")
        val DOWNLOAD_LOCATION = stringPreferencesKey("download_location")
        val ACTIVE_PC_ID = stringPreferencesKey("active_pc_id")
        val RECOVERY_ENABLED = booleanPreferencesKey("recovery_enabled")
        val RECOVERY_MAX_RETRIES = intPreferencesKey("recovery_max_retries")
        val RECOVERY_BACKOFF = intPreferencesKey("recovery_backoff")
        val TERMUX_EXTERNAL_CONSENT = booleanPreferencesKey("termux_external_consent")
        val TERMUX_PERM_REQUESTED_ONCE = booleanPreferencesKey("termux_perm_requested_once")
    }

    val settingsFlow: Flow<StudioSettings> = context.studioDataStore.data.map { prefs ->
        StudioSettings(
            setupCompleted = prefs[Keys.SETUP_COMPLETED] ?: false,
            operatingMode = runCatching {
                OperatingMode.valueOf(prefs[Keys.OPERATING_MODE] ?: OperatingMode.MOBILE_ONLY.name)
            }.getOrDefault(OperatingMode.MOBILE_ONLY),
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            language = prefs[Keys.LANGUAGE] ?: "English",
            notificationsEnabled = prefs[Keys.NOTIFICATIONS] ?: true,
            outputFolderUri = prefs[Keys.OUTPUT_FOLDER_URI] ?: "",
            termuxWorkDir = prefs[Keys.TERMUX_WORK_DIR] ?: "/data/data/com.termux/files/home/loopcast",
            defaultResolution = prefs[Keys.DEFAULT_RESOLUTION] ?: "1280x720",
            defaultFps = prefs[Keys.DEFAULT_FPS] ?: 30,
            defaultVideoBitrateKbps = prefs[Keys.DEFAULT_VIDEO_BITRATE] ?: 3500,
            defaultAudioBitrateKbps = prefs[Keys.DEFAULT_AUDIO_BITRATE] ?: 128,
            defaultEncoder = runCatching {
                EncoderPreference.valueOf(prefs[Keys.DEFAULT_ENCODER] ?: EncoderPreference.AUTOMATIC.name)
            }.getOrDefault(EncoderPreference.AUTOMATIC),
            defaultPlatform = runCatching {
                StreamPlatform.valueOf(prefs[Keys.DEFAULT_PLATFORM] ?: StreamPlatform.FACEBOOK_LIVE.name)
            }.getOrDefault(StreamPlatform.FACEBOOK_LIVE),
            defaultMicSource = runCatching {
                MicSource.valueOf(prefs[Keys.DEFAULT_MIC_SOURCE] ?: MicSource.ANDROID_PHONE.name)
            }.getOrDefault(MicSource.ANDROID_PHONE),
            defaultVideoVolume = prefs[Keys.DEFAULT_VIDEO_VOL] ?: 1.0f,
            defaultMicVolume = prefs[Keys.DEFAULT_MIC_VOL] ?: 0.85f,
            defaultTransferMethod = runCatching {
                TransferMethod.valueOf(prefs[Keys.TRANSFER_METHOD] ?: TransferMethod.UPLOAD_TO_PC.name)
            }.getOrDefault(TransferMethod.UPLOAD_TO_PC),
            defaultDownloadFormat = prefs[Keys.DOWNLOAD_FORMAT] ?: "mp4",
            defaultDownloadResolution = prefs[Keys.DOWNLOAD_RES] ?: "1080p",
            concurrentDownloads = prefs[Keys.CONCURRENT_DOWNLOADS] ?: 2,
            downloadLocationLabel = prefs[Keys.DOWNLOAD_LOCATION] ?: "LoopCast Downloads",
            activePcId = prefs[Keys.ACTIVE_PC_ID] ?: "",
            recoveryPolicy = RecoveryPolicy(
                enabled = prefs[Keys.RECOVERY_ENABLED] ?: true,
                maxRetries = prefs[Keys.RECOVERY_MAX_RETRIES] ?: 3,
                initialBackoffSec = prefs[Keys.RECOVERY_BACKOFF] ?: 5
            ),
            termuxExternalExecutionConsent = prefs[Keys.TERMUX_EXTERNAL_CONSENT] ?: false,
            termuxPermissionRequestedOnce = prefs[Keys.TERMUX_PERM_REQUESTED_ONCE] ?: false
        )
    }

    suspend fun updateSettings(transform: (StudioSettings) -> StudioSettings) {
        context.studioDataStore.edit { prefs ->
            val current = StudioSettings(
                setupCompleted = prefs[Keys.SETUP_COMPLETED] ?: false,
                operatingMode = runCatching { OperatingMode.valueOf(prefs[Keys.OPERATING_MODE] ?: OperatingMode.MOBILE_ONLY.name) }.getOrDefault(OperatingMode.MOBILE_ONLY),
                darkTheme = prefs[Keys.DARK_THEME] ?: true,
                language = prefs[Keys.LANGUAGE] ?: "English",
                notificationsEnabled = prefs[Keys.NOTIFICATIONS] ?: true,
                outputFolderUri = prefs[Keys.OUTPUT_FOLDER_URI] ?: "",
                termuxWorkDir = prefs[Keys.TERMUX_WORK_DIR] ?: "/data/data/com.termux/files/home/loopcast",
                defaultResolution = prefs[Keys.DEFAULT_RESOLUTION] ?: "1280x720",
                defaultFps = prefs[Keys.DEFAULT_FPS] ?: 30,
                defaultVideoBitrateKbps = prefs[Keys.DEFAULT_VIDEO_BITRATE] ?: 3500,
                defaultAudioBitrateKbps = prefs[Keys.DEFAULT_AUDIO_BITRATE] ?: 128,
                defaultEncoder = runCatching { EncoderPreference.valueOf(prefs[Keys.DEFAULT_ENCODER] ?: EncoderPreference.AUTOMATIC.name) }.getOrDefault(EncoderPreference.AUTOMATIC),
                defaultPlatform = runCatching { StreamPlatform.valueOf(prefs[Keys.DEFAULT_PLATFORM] ?: StreamPlatform.FACEBOOK_LIVE.name) }.getOrDefault(StreamPlatform.FACEBOOK_LIVE),
                defaultMicSource = runCatching { MicSource.valueOf(prefs[Keys.DEFAULT_MIC_SOURCE] ?: MicSource.ANDROID_PHONE.name) }.getOrDefault(MicSource.ANDROID_PHONE),
                defaultVideoVolume = prefs[Keys.DEFAULT_VIDEO_VOL] ?: 1.0f,
                defaultMicVolume = prefs[Keys.DEFAULT_MIC_VOL] ?: 0.85f,
                defaultTransferMethod = runCatching { TransferMethod.valueOf(prefs[Keys.TRANSFER_METHOD] ?: TransferMethod.UPLOAD_TO_PC.name) }.getOrDefault(TransferMethod.UPLOAD_TO_PC),
                defaultDownloadFormat = prefs[Keys.DOWNLOAD_FORMAT] ?: "mp4",
                defaultDownloadResolution = prefs[Keys.DOWNLOAD_RES] ?: "1080p",
                concurrentDownloads = prefs[Keys.CONCURRENT_DOWNLOADS] ?: 2,
                downloadLocationLabel = prefs[Keys.DOWNLOAD_LOCATION] ?: "LoopCast Downloads",
                activePcId = prefs[Keys.ACTIVE_PC_ID] ?: "",
                recoveryPolicy = RecoveryPolicy(
                    enabled = prefs[Keys.RECOVERY_ENABLED] ?: true,
                    maxRetries = prefs[Keys.RECOVERY_MAX_RETRIES] ?: 3,
                    initialBackoffSec = prefs[Keys.RECOVERY_BACKOFF] ?: 5
                ),
                termuxExternalExecutionConsent = prefs[Keys.TERMUX_EXTERNAL_CONSENT] ?: false,
                termuxPermissionRequestedOnce = prefs[Keys.TERMUX_PERM_REQUESTED_ONCE] ?: false
            )
            val next = transform(current)
            prefs[Keys.SETUP_COMPLETED] = next.setupCompleted
            prefs[Keys.OPERATING_MODE] = next.operatingMode.name
            prefs[Keys.DARK_THEME] = next.darkTheme
            prefs[Keys.LANGUAGE] = next.language
            prefs[Keys.NOTIFICATIONS] = next.notificationsEnabled
            prefs[Keys.OUTPUT_FOLDER_URI] = next.outputFolderUri
            prefs[Keys.TERMUX_WORK_DIR] = next.termuxWorkDir
            prefs[Keys.DEFAULT_RESOLUTION] = next.defaultResolution
            prefs[Keys.DEFAULT_FPS] = next.defaultFps
            prefs[Keys.DEFAULT_VIDEO_BITRATE] = next.defaultVideoBitrateKbps
            prefs[Keys.DEFAULT_AUDIO_BITRATE] = next.defaultAudioBitrateKbps
            prefs[Keys.DEFAULT_ENCODER] = next.defaultEncoder.name
            prefs[Keys.DEFAULT_PLATFORM] = next.defaultPlatform.name
            prefs[Keys.DEFAULT_MIC_SOURCE] = next.defaultMicSource.name
            prefs[Keys.DEFAULT_VIDEO_VOL] = next.defaultVideoVolume
            prefs[Keys.DEFAULT_MIC_VOL] = next.defaultMicVolume
            prefs[Keys.TRANSFER_METHOD] = next.defaultTransferMethod.name
            prefs[Keys.DOWNLOAD_FORMAT] = next.defaultDownloadFormat
            prefs[Keys.DOWNLOAD_RES] = next.defaultDownloadResolution
            prefs[Keys.CONCURRENT_DOWNLOADS] = next.concurrentDownloads
            prefs[Keys.DOWNLOAD_LOCATION] = next.downloadLocationLabel
            prefs[Keys.ACTIVE_PC_ID] = next.activePcId
            prefs[Keys.RECOVERY_ENABLED] = next.recoveryPolicy.enabled
            prefs[Keys.RECOVERY_MAX_RETRIES] = next.recoveryPolicy.maxRetries
            prefs[Keys.RECOVERY_BACKOFF] = next.recoveryPolicy.initialBackoffSec
            prefs[Keys.TERMUX_EXTERNAL_CONSENT] = next.termuxExternalExecutionConsent
            prefs[Keys.TERMUX_PERM_REQUESTED_ONCE] = next.termuxPermissionRequestedOnce
        }
    }
}
