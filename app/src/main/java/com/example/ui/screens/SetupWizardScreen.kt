package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.engine.PcDiscoveryClient
import com.example.model.DiagnosticCheckState
import com.example.model.OperatingMode
import com.example.ui.components.StatusLedBadge
import com.example.ui.components.StudioPanelCard
import com.example.ui.components.TermuxVerificationPanel
import com.example.ui.theme.BroadcastCrimson
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.StudioEmerald
import com.example.ui.viewmodel.StudioViewModel

@Composable
fun SetupWizardScreen(
    viewModel: StudioViewModel,
    modifier: Modifier = Modifier
) {
    val termuxStatus by viewModel.termuxStatus.collectAsStateWithLifecycle()
    val pcStatus by viewModel.pcStatus.collectAsStateWithLifecycle()
    val discoveredPcs by viewModel.discoveredPcs.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanningPcs.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var step by remember { mutableIntStateOf(0) }
    var selectedMode by remember { mutableStateOf(OperatingMode.MOBILE_ONLY) }

    var pcIp by remember { mutableStateOf("192.168.1.") }
    var pcPort by remember { mutableStateOf("8765") }
    var pairingCode by remember { mutableStateOf("") }
    var qrInput by remember { mutableStateOf("") }
    var useTls by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A101D), MaterialTheme.colorScheme.background)
                )
            ),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Step indicator
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SETUP WIZARD • STEP ${step + 1} / 4",
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan
                )
                StatusLedBadge(
                    label = selectedMode.shortLabel,
                    color = if (selectedMode == OperatingMode.MOBILE_PLUS_PC) ElectricCyan else SignalAmber
                )
            }

            when (step) {
                0 -> {
                    // Screen 1: Welcome
                    Spacer(Modifier.height(12.dp))
                    StudioPanelCard(accentBorder = ElectricCyan.copy(alpha = 0.5f)) {
                        StatusLedBadge(label = "DUAL-MODE BROADCAST ENGINE", color = BroadcastCrimson)
                        Text(
                            text = "LoopCast Studio",
                            style = MaterialTheme.typography.displaySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Professional Streaming & Media Processing Platform.",
                            style = MaterialTheme.typography.titleMedium,
                            color = ElectricCyan
                        )
                        Text(
                            text = "Run continuous RTMP/RTMPS video loops, playlist automation, independent video + microphone mixing, stream recording, batch conversion, and yt-dlp downloads either directly on Android (via Termux) or offloaded to your local PC Server.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { step = 1 },
                            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("wizard_welcome_continue")
                        ) {
                            Text("Begin Configuration")
                        }
                    }
                }

                1 -> {
                    // Screen 2: Select Operating Mode
                    Text(
                        text = "Select Operating Mode",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = "You can start with only your smartphone and connect a computer later in Settings without losing playlists or profiles.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    ModeChoiceCard(
                        title = "Option A: Mobile Only Mode",
                        description = "Use your Android device as the complete streaming and downloading workstation.",
                        detail = "Powered by Termux + FFmpeg + yt-dlp + Python directly on Android.",
                        icon = Icons.Default.PhoneAndroid,
                        accent = SignalAmber,
                        selected = selectedMode == OperatingMode.MOBILE_ONLY,
                        testTag = "wizard_mode_mobile",
                        onClick = { selectedMode = OperatingMode.MOBILE_ONLY }
                    )

                    ModeChoiceCard(
                        title = "Option B: Mobile + PC Mode",
                        description = "Connect your computer and use its CPU/GPU for media processing while controlling everything from your smartphone.",
                        detail = "Supports NVIDIA NVENC, Intel QSV, AMD AMF, independent PC tasks, and LAN video transfer.",
                        icon = Icons.Default.Computer,
                        accent = ElectricCyan,
                        selected = selectedMode == OperatingMode.MOBILE_PLUS_PC,
                        testTag = "wizard_mode_pc",
                        onClick = { selectedMode = OperatingMode.MOBILE_PLUS_PC }
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { step = 0 },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) { Text("Back") }
                        Button(
                            onClick = {
                                step = 2
                                if (selectedMode == OperatingMode.MOBILE_ONLY) {
                                    viewModel.refreshTermuxStatusOnResume(autoVerifyIfNewlyGranted = false)
                                } else {
                                    viewModel.scanForPcServers()
                                }
                            },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("wizard_mode_next")
                        ) { Text("Configure Engine") }
                    }
                }

                2 -> {
                    // Screen 3: Engine Setup (Real Checks)
                    if (selectedMode == OperatingMode.MOBILE_ONLY) {
                        Text("Mobile Processing Engine Setup", style = MaterialTheme.typography.headlineMedium)
                        TermuxVerificationPanel(
                            viewModel = viewModel,
                            showFullScriptPreview = false
                        )
                    } else {
                        Text("PC Processing Server Setup", style = MaterialTheme.typography.headlineMedium)
                        StudioPanelCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Local Wi-Fi Discovery", style = MaterialTheme.typography.titleMedium)
                                OutlinedButton(
                                    onClick = { viewModel.scanForPcServers() },
                                    enabled = !isScanning,
                                    modifier = Modifier.testTag("wizard_scan_pc")
                                ) {
                                    Icon(Icons.Default.Router, contentDescription = "Scan LAN", modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isScanning) "Scanning..." else "Scan LAN")
                                }
                            }
                            if (discoveredPcs.isEmpty()) {
                                Text(
                                    "No LoopCast PC Server auto-discovered yet. Start `run_server.py` on your PC or enter the IP/QR payload below.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                discoveredPcs.forEach { srv ->
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                pcIp = srv.ipAddress
                                                pcPort = srv.port.toString()
                                                useTls = srv.useTls
                                            },
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(srv.hostname, style = MaterialTheme.typography.titleSmall)
                                            Text("${srv.ipAddress}:${srv.port}", style = MaterialTheme.typography.labelMedium, color = ElectricCyan)
                                        }
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = qrInput,
                                onValueChange = {
                                    qrInput = it
                                    PcDiscoveryClient.parsePairingQrPayload(it)?.let { parsed ->
                                        pcIp = parsed.ipAddress
                                        pcPort = parsed.port.toString()
                                        pairingCode = parsed.pairingCode
                                        useTls = parsed.useTls
                                    }
                                },
                                label = { Text("Paste QR Pairing URI (optional)") },
                                placeholder = { Text("loopcast://pair?ip=192.168.1.50&port=8765&code=123456") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = pcIp,
                                    onValueChange = { pcIp = it },
                                    label = { Text("PC LAN IP") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.6f)
                                )
                                OutlinedTextField(
                                    value = pcPort,
                                    onValueChange = { pcPort = it.filter(Char::isDigit) },
                                    label = { Text("Port") },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.9f)
                                )
                            }

                            OutlinedTextField(
                                value = pairingCode,
                                onValueChange = { pairingCode = it },
                                label = { Text("6-Digit Pairing Code (from PC Dashboard)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Use HTTPS / WSS (TLS)", style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = useTls, onCheckedChange = { useTls = it })
                            }

                            Button(
                                onClick = {
                                    viewModel.pairAndConnectPc(
                                        host = pcIp.trim(),
                                        port = pcPort.toIntOrNull() ?: 8765,
                                        useTls = useTls,
                                        pairingCode = pairingCode.trim()
                                    )
                                },
                                enabled = !isBusy && pcIp.isNotBlank() && pairingCode.isNotBlank(),
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("wizard_pair_pc_button")
                            ) {
                                Text(if (isBusy) "Authenticating..." else "Pair & Verify PC Server")
                            }

                            CheckRow("PC Server Reachable", pcStatus.connected, pcStatus.serverState)
                            CheckRow("Authenticated Session", pcStatus.authenticated, if (pcStatus.authenticated) pcStatus.hostname else "Not paired")
                            CheckRow("PC FFmpeg & Encoders", pcStatus.availableEncoders.isNotEmpty(), pcStatus.availableEncoders.joinToString(", ").ifEmpty { "Pending check" })
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { step = 1 }, modifier = Modifier.weight(1f).height(48.dp)) { Text("Back") }
                        Button(
                            onClick = { step = 3 },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("wizard_view_results")
                        ) { Text("Review Results") }
                    }
                }

                else -> {
                    // Screen 4: Actual Configuration Results (Never falsely claims success!)
                    val checksPassed = if (selectedMode == OperatingMode.MOBILE_ONLY) {
                        termuxStatus.isFullyReady
                    } else {
                        pcStatus.connected && pcStatus.authenticated
                    }
                    val hasHardFailure = selectedMode == OperatingMode.MOBILE_ONLY &&
                        termuxStatus.checks.any { it.state == DiagnosticCheckState.FAILED }
                    val accentColor = when {
                        checksPassed -> StudioEmerald
                        hasHardFailure -> BroadcastCrimson
                        else -> SignalAmber
                    }

                    Text("Configuration Summary", style = MaterialTheme.typography.headlineMedium)
                    StudioPanelCard(
                        accentBorder = accentColor
                    ) {
                        StatusLedBadge(
                            label = when {
                                checksPassed -> "VERIFIED READY (${termuxStatus.passedCheckCount}/${termuxStatus.totalCheckCount})"
                                selectedMode == OperatingMode.MOBILE_ONLY && termuxStatus.isReadyForStreaming ->
                                    "PARTIAL SETUP (${termuxStatus.passedCheckCount}/${termuxStatus.totalCheckCount})"
                                hasHardFailure -> "VERIFICATION FAILED (${termuxStatus.passedCheckCount}/${termuxStatus.totalCheckCount})"
                                else -> "SETUP INCOMPLETE"
                            },
                            color = accentColor
                        )
                        Text(
                            text = if (checksPassed) {
                                "${selectedMode.label} passed all real verification checks and is ready for live streaming and media processing."
                            } else if (selectedMode == OperatingMode.MOBILE_ONLY) {
                                "Mobile Processing Engine verification has NOT completed all 10 required checks (${termuxStatus.passedCheckCount}/${termuxStatus.totalCheckCount} verified). Resolve the issues below before running Termux processing tasks."
                            } else {
                                "Required PC Server checks have not all passed yet. You can enter LoopCast Studio now and pair your computer inside Remote PC."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (selectedMode == OperatingMode.MOBILE_ONLY) {
                            val unresolved = termuxStatus.checks.filter { it.state != DiagnosticCheckState.VERIFIED }
                            if (unresolved.isEmpty() && termuxStatus.isFullyReady) {
                                Text(
                                    text = "Termux ${termuxStatus.termuxVersionName ?: ""} • FFmpeg: ${termuxStatus.ffmpegVersion ?: "OK"} • Python: ${termuxStatus.pythonVersion ?: "OK"} • yt-dlp: ${termuxStatus.ytdlpVersion ?: "OK"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = StudioEmerald
                                )
                            } else if (unresolved.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    unresolved.forEach { issue ->
                                        Text(
                                            text = "• ${issue.title}: ${issue.detail}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (issue.state == DiagnosticCheckState.FAILED) BroadcastCrimson else SignalAmber
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = "No verification run has been completed yet. Tap Re-Check and press Verify Now.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SignalAmber
                                )
                            }
                        } else {
                            Text(
                                text = "PC Server: ${if (pcStatus.connected) "${pcStatus.hostname} (${pcStatus.ipAddress}:${pcStatus.port})" else "Not Connected"} • GPU: ${pcStatus.gpuInfo}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { step = 2 }, modifier = Modifier.weight(1f).height(48.dp)) {
                                Text("Re-Check")
                            }
                            Button(
                                onClick = { viewModel.completeSetupWizard(selectedMode) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (checksPassed) StudioEmerald else ElectricCyan
                                ),
                                modifier = Modifier.weight(1.2f).height(48.dp).testTag("wizard_finish_button")
                            ) {
                                Text(if (checksPassed) "Launch Studio" else "Enter Studio (Incomplete)")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeChoiceCard(
    title: String,
    description: String,
    detail: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) accent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) accent else MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(30.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(detail, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = accent)
            }
        }
    }
}

@Composable
private fun CheckRow(label: String, passed: Boolean, detail: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                imageVector = if (passed) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                contentDescription = if (passed) "Passed" else "Pending",
                tint = if (passed) StudioEmerald else BroadcastCrimson,
                modifier = Modifier.size(18.dp)
            )
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            text = detail,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = if (passed) StudioEmerald else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
