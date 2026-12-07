package com.rupam.jarvis.phone.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PhoneCallback
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Emergency
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.JarvisAmberDark
import com.example.ui.theme.JarvisAmberSoft
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.JarvisEmeraldDark
import com.example.ui.theme.JarvisEmeraldSoft
import com.example.ui.theme.JarvisTerracotta
import com.example.ui.theme.JarvisTerracottaDark
import com.example.ui.theme.JarvisTerracottaSoft
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PlusJakartaSansFamily
import com.example.ui.theme.SculptedClayHighlight
import com.example.ui.theme.WarmCottonRecessed
import com.example.ui.theme.WarmSlateCharcoal
import com.example.ui.theme.WarmTaupeMuted
import com.example.ui.theme.WarmUmberSecondary
import com.rupam.jarvis.phone.CallRecorderEngine
import com.rupam.jarvis.phone.JarvisBridgeService
import com.rupam.jarvis.phone.RecordingFormat
import com.rupam.jarvis.phone.RecordingMode
import com.rupam.jarvis.phone.TelecomCallCoordinator
import com.rupam.jarvis.phone.data.BlockedNumberEntity
import com.rupam.jarvis.phone.data.JarvisPhoneSettings

@Composable
fun SettingsAndBridgeScreen(
    settings: JarvisPhoneSettings,
    isDefaultDialer: Boolean,
    isCallScreeningRoleHeld: Boolean,
    isBatteryUnrestricted: Boolean,
    blockedNumbers: List<BlockedNumberEntity>,
    onRequestDefaultDialerRole: () -> Unit,
    onRequestCallScreeningRole: () -> Unit,
    onRequestAllPermissions: () -> Unit,
    onRequestUnrestrictedBattery: () -> Unit,
    onUpdateSettings: ((JarvisPhoneSettings) -> JarvisPhoneSettings) -> Unit,
    onAddBlockedNumber: (String, String) -> Unit,
    onUnblockNumber: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val isBridgeConnected by JarvisBridgeService.isBridgeConnected.collectAsStateWithLifecycle()
    val connectedClientPkg by JarvisBridgeService.connectedClientPackage.collectAsStateWithLifecycle()
    val loopbackReady by JarvisBridgeService.loopbackResponderReady.collectAsStateWithLifecycle()
    val auditLogs by JarvisBridgeService.auditLogs.collectAsStateWithLifecycle()

    var tokenDraft by remember(settings.pairingToken) { mutableStateOf(settings.pairingToken) }
    var packageDraft by remember(settings.trustedPackageId) { mutableStateOf(settings.trustedPackageId) }
    var newBlockNumber by remember { mutableStateOf("") }
    var showDiagnosticsLab by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Clean Flagship Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CeramicCircleActionButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                size = 44.dp,
                onClick = onBack,
                testTag = "settings_back_button"
            )
            Column {
                Text(
                    text = "Settings",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                    color = WarmSlateCharcoal
                )
                Text(
                    text = "JARVIS Phone • Telecom & AI Bridge",
                    fontFamily = PlusJakartaSansFamily,
                    fontSize = 12.sp,
                    color = WarmUmberSecondary
                )
            }
        }

        // Section 1: Default Phone Role, Call Screening & Motorola Background Reliability
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(
                    icon = Icons.Rounded.Security,
                    title = "Default Phone & Permissions",
                    tint = JarvisTerracotta
                )

                RoleStatusRow(
                    title = "Default Phone App",
                    subtitle = if (isDefaultDialer) "Active default dialer" else "Required to handle live cellular calls",
                    isGranted = isDefaultDialer,
                    actionLabel = if (isDefaultDialer) "Active" else "Set Default",
                    onClick = onRequestDefaultDialerRole
                )

                RoleStatusRow(
                    title = "Caller ID & Spam Screening",
                    subtitle = if (isCallScreeningRoleHeld) "Active pre-ring screening" else "Enable local blocklist & screening",
                    isGranted = isCallScreeningRoleHeld,
                    actionLabel = if (isCallScreeningRoleHeld) "Active" else "Enable",
                    onClick = onRequestCallScreeningRole
                )

                RoleStatusRow(
                    title = "Unrestricted Battery",
                    subtitle = if (isBatteryUnrestricted) "Unrestricted background telecom" else "Recommended on Motorola devices",
                    isGranted = isBatteryUnrestricted,
                    actionLabel = if (isBatteryUnrestricted) "Allowed" else "Allow",
                    onClick = onRequestUnrestrictedBattery
                )

                TactileClayPillButton(
                    text = "Sync Contacts, Call Log & Mic Permissions",
                    icon = Icons.Rounded.CheckCircle,
                    containerColor = WarmCottonRecessed,
                    onClick = onRequestAllPermissions,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Section 2: JARVIS AI Bridge Configuration
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsSectionHeader(
                        icon = Icons.Rounded.Hub,
                        title = "JARVIS AI Bridge",
                        tint = JarvisTerracotta
                    )

                    ClayBadgePill(
                        text = if (isBridgeConnected) "Connected" else "Standby",
                        icon = Icons.Rounded.AutoAwesome,
                        backgroundColor = if (isBridgeConnected) JarvisEmeraldSoft else JarvisAmberSoft,
                        textColor = if (isBridgeConnected) JarvisEmeraldDark else JarvisAmberDark
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Shared Pairing Token",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        color = WarmSlateCharcoal
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .recessedClayWell(16.dp)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        BasicTextField(
                            value = tokenDraft,
                            onValueChange = {
                                tokenDraft = it
                                onUpdateSettings { s -> s.copy(pairingToken = it) }
                            },
                            singleLine = true,
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                color = WarmSlateCharcoal
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("bridge_pairing_token_input")
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Trusted JARVIS Package ID",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        color = WarmSlateCharcoal
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .recessedClayWell(16.dp)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        BasicTextField(
                            value = packageDraft,
                            onValueChange = {
                                packageDraft = it
                                onUpdateSettings { s -> s.copy(trustedPackageId = it) }
                            },
                            singleLine = true,
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 13.sp,
                                color = WarmSlateCharcoal
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("bridge_trusted_package_input")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-Answer Failsafe Handshake",
                            fontFamily = PlusJakartaSansFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp,
                            color = WarmSlateCharcoal
                        )
                        Text(
                            text = "Waits ${settings.autoAnswerDelaySec}s, verifies AI readiness within 800ms",
                            fontFamily = PlusJakartaSansFamily,
                            fontSize = 11.5.sp,
                            color = WarmUmberSecondary
                        )
                    }
                    Switch(
                        checked = settings.autoAnswerEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(autoAnswerEnabled = enabled) }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = SculptedClayHighlight,
                            checkedTrackColor = JarvisTerracotta
                        )
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(3, 5, 10).forEach { sec ->
                        val selected = settings.autoAnswerDelaySec == sec
                        ClayBadgePill(
                            text = "${sec}s Delay",
                            backgroundColor = if (selected) JarvisTerracotta else WarmCottonRecessed,
                            textColor = if (selected) SculptedClayHighlight else WarmSlateCharcoal,
                            modifier = Modifier.clickable {
                                onUpdateSettings { it.copy(autoAnswerDelaySec = sec) }
                            }
                        )
                    }
                }
            }
        }

        // Section 3: Call Recorder Engine
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(
                    icon = Icons.Rounded.Mic,
                    title = "Call Recording",
                    tint = JarvisAmberDark
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RecordingMode.entries.forEach { mode ->
                        val selected = settings.recordingMode == mode
                        val shortLabel = when (mode) {
                            RecordingMode.AUTO_AI_CALLS -> "AI Calls"
                            RecordingMode.AUTO_ALL_CALLS -> "All Calls"
                            RecordingMode.MANUAL_ONLY -> "Manual"
                        }
                        ClayBadgePill(
                            text = shortLabel,
                            backgroundColor = if (selected) JarvisTerracotta else WarmCottonRecessed,
                            textColor = if (selected) SculptedClayHighlight else WarmSlateCharcoal,
                            modifier = Modifier.clickable {
                                onUpdateSettings { it.copy(recordingMode = mode) }
                            }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Format:",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = WarmSlateCharcoal
                    )
                    RecordingFormat.entries.forEach { format ->
                        val selected = settings.recordingFormat == format
                        ClayBadgePill(
                            text = format.name,
                            backgroundColor = if (selected) JarvisEmerald else WarmCottonRecessed,
                            textColor = if (selected) SculptedClayHighlight else WarmSlateCharcoal,
                            modifier = Modifier.clickable {
                                onUpdateSettings { it.copy(recordingFormat = format) }
                            }
                        )
                    }
                }

                val storageDir = remember { CallRecorderEngine.getRecordingsDir(context).absolutePath }
                Text(
                    text = "Saved locally to $storageDir",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.5.sp,
                    color = WarmTaupeMuted
                )
            }
        }

        // Section 4: Dual-SIM Preference & Blocked Numbers
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(
                    icon = Icons.Rounded.SimCard,
                    title = "Dual-SIM & Blocked Numbers",
                    tint = JarvisEmerald
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Ask Every Time", 1 to "SIM 1", 2 to "SIM 2").forEach { (slot, label) ->
                        val selected = settings.defaultSimPreference == slot
                        ClayBadgePill(
                            text = label,
                            backgroundColor = if (selected) JarvisTerracotta else WarmCottonRecessed,
                            textColor = if (selected) SculptedClayHighlight else WarmSlateCharcoal,
                            modifier = Modifier.clickable {
                                onUpdateSettings { it.copy(defaultSimPreference = slot) }
                            }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .recessedClayWell(16.dp)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        BasicTextField(
                            value = newBlockNumber,
                            onValueChange = { newBlockNumber = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 13.sp,
                                color = WarmSlateCharcoal
                            ),
                            decorationBox = { inner ->
                                if (newBlockNumber.isEmpty()) {
                                    Text(
                                        text = "Add phone number to block...",
                                        fontFamily = PlusJakartaSansFamily,
                                        fontSize = 13.sp,
                                        color = WarmTaupeMuted
                                    )
                                }
                                inner()
                            }
                        )
                    }
                    TactileClayPillButton(
                        text = "Block",
                        icon = Icons.Rounded.Block,
                        containerColor = JarvisTerracotta,
                        contentColor = SculptedClayHighlight,
                        onClick = {
                            if (newBlockNumber.isNotBlank()) {
                                onAddBlockedNumber(newBlockNumber.trim(), "Blocked Caller")
                                newBlockNumber = ""
                            }
                        }
                    )
                }

                blockedNumbers.forEach { blocked ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .recessedClayWell(14.dp)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = blocked.rawNumber,
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                color = WarmSlateCharcoal
                            )
                            Text(
                                text = blocked.label,
                                fontFamily = PlusJakartaSansFamily,
                                fontSize = 11.sp,
                                color = WarmUmberSecondary
                            )
                        }
                        IconButton(onClick = { onUnblockNumber(blocked.rawNumber) }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Unblock Number",
                                tint = JarvisTerracottaDark
                            )
                        }
                    }
                }
            }
        }

        // Section 5: Collapsible Bridge Diagnostics & Call Simulator Lab (cleanly tucked away)
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showDiagnosticsLab = !showDiagnosticsLab },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsSectionHeader(
                        icon = Icons.Rounded.Science,
                        title = "Bridge Diagnostics & Call Testing",
                        tint = WarmUmberSecondary
                    )
                    Icon(
                        imageVector = if (showDiagnosticsLab) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = "Toggle Diagnostics",
                        tint = WarmUmberSecondary
                    )
                }

                AnimatedVisibility(visible = showDiagnosticsLab) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Service: com.rupam.jarvis.phone.ACTION_JARVIS_BRIDGE\nClient: ${connectedClientPkg ?: "None bound"}",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            color = WarmUmberSecondary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TactileClayPillButton(
                                text = if (isBridgeConnected) "Disconnect" else "Bind Test Client",
                                icon = Icons.Rounded.Hub,
                                containerColor = if (isBridgeConnected) WarmCottonRecessed else JarvisEmerald,
                                contentColor = if (isBridgeConnected) WarmSlateCharcoal else SculptedClayHighlight,
                                onClick = {
                                    if (isBridgeConnected) {
                                        JarvisBridgeService.disconnectLoopbackClient()
                                    } else {
                                        JarvisBridgeService.connectLoopbackBridgeTestClient(context)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                testTag = "test_bridge_connect_button"
                            )

                            ClayBadgePill(
                                text = if (loopbackReady) "AI Ready: ON" else "AI Ready: OFF",
                                backgroundColor = if (loopbackReady) JarvisEmeraldSoft else JarvisTerracottaSoft,
                                textColor = if (loopbackReady) JarvisEmeraldDark else JarvisTerracottaDark,
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .clickable {
                                        JarvisBridgeService.setLoopbackAiReadyState(!loopbackReady)
                                    }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TactileClayPillButton(
                                text = "Simulate AI Ring",
                                icon = Icons.AutoMirrored.Rounded.PhoneCallback,
                                containerColor = JarvisTerracotta,
                                contentColor = SculptedClayHighlight,
                                onClick = {
                                    if (!isBridgeConnected) {
                                        JarvisBridgeService.connectLoopbackBridgeTestClient(context)
                                    }
                                    TelecomCallCoordinator.onIncomingCallArrived(
                                        context = context,
                                        phoneNumber = "+91 80456 11223",
                                        simSlot = 1,
                                        forceAiAutoAnswer = true
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                testTag = "test_ai_incoming_call_button"
                            )

                            TactileClayPillButton(
                                text = "Test 112 Bypass",
                                icon = Icons.Rounded.Emergency,
                                containerColor = JarvisAmberSoft,
                                contentColor = JarvisAmberDark,
                                onClick = {
                                    TelecomCallCoordinator.placeOutgoingCall(context, "112", 1)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .recessedClayWell(16.dp)
                                .padding(12.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "AIDL TELEMETRY LOG",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.5.sp,
                                    color = JarvisTerracottaDark
                                )
                                auditLogs.take(6).forEach { log ->
                                    Text(
                                        text = "[${log.timestamp}] ${log.direction}: ${log.summary}",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 10.sp,
                                        color = WarmSlateCharcoal
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(36.dp))
    }
}

@Composable
private fun SettingsSectionHeader(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    tint: androidx.compose.ui.graphics.Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = tint
        )
        Text(
            text = title,
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            color = WarmSlateCharcoal
        )
    }
}

@Composable
private fun RoleStatusRow(
    title: String,
    subtitle: String,
    isGranted: Boolean,
    actionLabel: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .recessedClayWell(18.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontFamily = PlusJakartaSansFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.5.sp,
                color = WarmSlateCharcoal
            )
            Text(
                text = subtitle,
                fontFamily = PlusJakartaSansFamily,
                fontSize = 11.5.sp,
                color = WarmUmberSecondary
            )
        }
        ClayBadgePill(
            text = actionLabel,
            backgroundColor = if (isGranted) JarvisEmeraldSoft else JarvisTerracotta,
            textColor = if (isGranted) JarvisEmeraldDark else SculptedClayHighlight,
            modifier = Modifier.clickable { onClick() }
        )
    }
}
