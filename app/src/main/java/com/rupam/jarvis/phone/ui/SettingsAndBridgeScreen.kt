package com.rupam.jarvis.phone.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Message
import androidx.compose.material.icons.automirrored.rounded.PhoneCallback
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Emergency
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material.icons.rounded.WifiCalling3
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.ui.theme.SculptedClayBorder
import com.example.ui.theme.SculptedClayHighlight
import com.example.ui.theme.SculptedClaySurface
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
import com.rupam.jarvis.phone.data.CallerIdAnnouncementMode
import com.rupam.jarvis.phone.data.ContactNameFormat
import com.rupam.jarvis.phone.data.ContactSortOrder
import com.rupam.jarvis.phone.data.JarvisPhoneSettings
import com.rupam.jarvis.phone.data.TtyAccessibilityMode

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
    val isExternalJarvisConnected by JarvisBridgeService.isExternalJarvisConnected.collectAsStateWithLifecycle()
    val isLoopbackActive by JarvisBridgeService.isLoopbackTestActive.collectAsStateWithLifecycle()
    val connectedClientPkg by JarvisBridgeService.connectedClientPackage.collectAsStateWithLifecycle()
    val loopbackReady by JarvisBridgeService.loopbackResponderReady.collectAsStateWithLifecycle()
    val auditLogs by JarvisBridgeService.auditLogs.collectAsStateWithLifecycle()

    var tokenDraft by remember(settings.pairingToken) { mutableStateOf(settings.pairingToken) }
    var packageDraft by remember(settings.trustedPackageId) { mutableStateOf(settings.trustedPackageId) }
    var newBlockNumber by remember { mutableStateOf("") }
    var showDiagnosticsLab by remember { mutableStateOf(false) }

    var editingQuickResponseIndex by remember { mutableIntStateOf(-1) }
    var quickResponseDraft by remember { mutableStateOf("") }

    BackHandler { onBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Flagship Header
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
                    text = "Google Phone Full Hierarchy • JARVIS AI Bridge",
                    fontFamily = PlusJakartaSansFamily,
                    fontSize = 12.sp,
                    color = WarmUmberSecondary
                )
            }
        }

        // Category 1: Default Phone Role, Call Screening & Motorola Background Reliability
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(
                    icon = Icons.Rounded.Security,
                    title = "Default Phone & System Roles",
                    tint = JarvisTerracotta
                )

                RoleStatusRow(
                    title = "Default Phone App (ROLE_DIALER)",
                    subtitle = if (isDefaultDialer) "Active default dialer" else "Required to handle live cellular calls",
                    isGranted = isDefaultDialer,
                    actionLabel = if (isDefaultDialer) "Active" else "Set Default",
                    onClick = onRequestDefaultDialerRole
                )

                RoleStatusRow(
                    title = "Caller ID & Spam Role",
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

        // Category 2: JARVIS AI Bridge (Cross-Repo Rupam-Khan Integration)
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

                    val statusLabel = when {
                        isExternalJarvisConnected -> "External App Live"
                        isLoopbackActive -> "Loopback Test"
                        else -> "Standby"
                    }
                    ClayBadgePill(
                        text = statusLabel,
                        icon = Icons.Rounded.AutoAwesome,
                        backgroundColor = when {
                            isExternalJarvisConnected -> JarvisEmeraldSoft
                            isLoopbackActive -> JarvisAmberSoft
                            else -> WarmCottonRecessed
                        },
                        textColor = when {
                            isExternalJarvisConnected -> JarvisEmeraldDark
                            isLoopbackActive -> JarvisAmberDark
                            else -> WarmUmberSecondary
                        }
                    )
                }

                SettingsSwitchRow(
                    title = "Auto-Trust Any Package with Valid Token",
                    subtitle = "Allows your Rupam-Khan JARVIS repo to bind regardless of package ID when token matches",
                    checked = settings.autoTrustTokenClients,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(autoTrustTokenClients = enabled) }
                    }
                )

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
                        text = "Primary Trusted JARVIS Package ID",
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

                SettingsSwitchRow(
                    title = "Auto-Answer Failsafe Handshake",
                    subtitle = "Waits ${settings.autoAnswerDelaySec}s on incoming ring, verifies AI readiness within 800ms",
                    checked = settings.autoAnswerEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(autoAnswerEnabled = enabled) }
                    }
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(3, 5, 10).forEach { sec ->
                        val selected = settings.autoAnswerDelaySec == sec
                        ClayBadgePill(
                            text = "${sec}s Ring Delay",
                            backgroundColor = if (selected) JarvisTerracotta else WarmCottonRecessed,
                            textColor = if (selected) SculptedClayHighlight else WarmSlateCharcoal,
                            modifier = Modifier.clickable {
                                onUpdateSettings { it.copy(autoAnswerDelaySec = sec) }
                            }
                        )
                    }
                }

                TactileClayPillButton(
                    text = "Broadcast Discovery Beacon to JARVIS App",
                    icon = Icons.Rounded.Hub,
                    containerColor = JarvisTerracottaSoft,
                    contentColor = JarvisTerracottaDark,
                    onClick = {
                        JarvisBridgeService.broadcastDiscoveryPing(context)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Category 3: ASSISTIVE — Caller ID & Spam, Spoken Caller ID Announcement, Flip to Silence
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsSectionHeader(
                    icon = Icons.Rounded.RecordVoiceOver,
                    title = "Assistive • Caller ID, Spam & Gestures",
                    tint = JarvisEmerald
                )

                SettingsSwitchRow(
                    title = "See caller and spam ID",
                    subtitle = "Identify business & verified numbers before answering",
                    checked = settings.callerIdAndSpamEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(callerIdAndSpamEnabled = v) } }
                )

                SettingsSwitchRow(
                    title = "Filter spam calls",
                    subtitle = "Prevent suspected spam calls from disturbing you",
                    checked = settings.filterSpamCallsEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(filterSpamCallsEnabled = v) } }
                )

                SettingsSwitchRow(
                    title = "Verified Calls",
                    subtitle = "See caller verification badge and call reason",
                    checked = settings.verifiedCallsEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(verifiedCallsEnabled = v) } }
                )

                HorizontalDivider(color = SculptedClayBorder.copy(alpha = 0.6f))

                Text(
                    text = "Caller ID announcement (Text-to-Speech)",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                    color = WarmSlateCharcoal
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CallerIdAnnouncementMode.entries.forEach { mode ->
                        val selected = settings.callerIdAnnouncementMode == mode
                        ClayBadgePill(
                            text = mode.label,
                            backgroundColor = if (selected) JarvisEmerald else WarmCottonRecessed,
                            textColor = if (selected) SculptedClayHighlight else WarmSlateCharcoal,
                            modifier = Modifier.clickable {
                                onUpdateSettings { it.copy(callerIdAnnouncementMode = mode) }
                            }
                        )
                    }
                }

                HorizontalDivider(color = SculptedClayBorder.copy(alpha = 0.6f))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ScreenRotation,
                        contentDescription = "Flip to Silence",
                        tint = JarvisTerracotta,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Flip to Silence Gesture",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        color = WarmSlateCharcoal
                    )
                }

                SettingsSwitchRow(
                    title = "Silence incoming call by placing phone face-down",
                    subtitle = "Uses live device accelerometer (Z-axis < -8.0 m/s²) during ringing",
                    checked = settings.flipToSilenceEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(flipToSilenceEnabled = v) } }
                )
            }
        }

        // Category 4: GENERAL — Display Options (Sort Order & Name Format)
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(
                    icon = Icons.Rounded.SortByAlpha,
                    title = "Display Options",
                    tint = JarvisTerracotta
                )

                Text(
                    text = "Sort contacts by",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = WarmSlateCharcoal
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ContactSortOrder.entries.forEach { order ->
                        val selected = settings.sortOrder == order
                        ClayBadgePill(
                            text = order.label,
                            backgroundColor = if (selected) JarvisTerracotta else WarmCottonRecessed,
                            textColor = if (selected) SculptedClayHighlight else WarmSlateCharcoal,
                            modifier = Modifier.clickable {
                                onUpdateSettings { it.copy(sortOrder = order) }
                            }
                        )
                    }
                }

                Text(
                    text = "Name format",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = WarmSlateCharcoal
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ContactNameFormat.entries.forEach { fmt ->
                        val selected = settings.nameFormat == fmt
                        ClayBadgePill(
                            text = fmt.label,
                            backgroundColor = if (selected) JarvisTerracotta else WarmCottonRecessed,
                            textColor = if (selected) SculptedClayHighlight else WarmSlateCharcoal,
                            modifier = Modifier.clickable {
                                onUpdateSettings { it.copy(nameFormat = fmt) }
                            }
                        )
                    }
                }
            }
        }

        // Category 5: GENERAL — Sounds & Vibration
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    title = "Sounds & Vibration",
                    tint = JarvisAmberDark
                )

                SettingsSwitchRow(
                    title = "Dialpad tones",
                    subtitle = "Play acoustic DTMF tones when tapping T9 keypad",
                    checked = settings.playKeypadTones,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(playKeypadTones = v) } }
                )

                SettingsSwitchRow(
                    title = "Also vibrate for calls",
                    subtitle = "Vibrate on incoming cellular and AI calls",
                    checked = settings.vibrateForCalls,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(vibrateForCalls = v) } }
                )

                SettingsSwitchRow(
                    title = "Vibrate on call answer & end",
                    subtitle = "Subtle tactile pulse when remote party connects or disconnects",
                    checked = settings.vibrateOnAnswerAndEnd,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(vibrateOnAnswerAndEnd = v) } }
                )
            }
        }

        // Category 6: GENERAL — Quick Responses (4 Editable SMS Templates)
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(
                    icon = Icons.AutoMirrored.Rounded.Message,
                    title = "Quick Responses",
                    tint = JarvisEmerald
                )
                Text(
                    text = "Tap any response to edit the SMS template shown when declining an incoming call.",
                    fontFamily = PlusJakartaSansFamily,
                    fontSize = 12.sp,
                    color = WarmUmberSecondary
                )

                settings.quickResponses.forEachIndexed { idx, msg ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .recessedClayWell(16.dp)
                            .clickable {
                                editingQuickResponseIndex = idx
                                quickResponseDraft = msg
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = msg,
                            fontFamily = PlusJakartaSansFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.sp,
                            color = WarmSlateCharcoal,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit Quick Response",
                            tint = JarvisTerracotta,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // Category 7: Calling Accounts, Dual-SIM & Wi-Fi Calling
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(
                    icon = Icons.Rounded.SimCard,
                    title = "Calling Accounts & Dual-SIM",
                    tint = JarvisEmerald
                )

                Text(
                    text = "Default SIM for outgoing calls",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = WarmSlateCharcoal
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

                SettingsSwitchRow(
                    title = "Wi-Fi Calling (VoWiFi)",
                    subtitle = "${settings.sim1CarrierLabel} & ${settings.sim2CarrierLabel} seamless carrier handover",
                    checked = settings.wifiCallingEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(wifiCallingEnabled = v) } }
                )
            }
        }

        // Category 8: Call Recording Engine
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

        // Category 9: Blocked Numbers & Unknown Caller Filter
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(
                    icon = Icons.Rounded.Block,
                    title = "Blocked Numbers",
                    tint = JarvisTerracottaDark
                )

                SettingsSwitchRow(
                    title = "Unknown",
                    subtitle = "Block calls from unidentified or private callers",
                    checked = settings.blockUnknownPrivateNumbers,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(blockUnknownPrivateNumbers = v) } }
                )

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
                                        text = "Add a phone number to block...",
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

        // Category 10: Voicemail, Accessibility (Hearing Aids & TTY), Assisted Dialing & Nearby Places
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsSectionHeader(
                    icon = Icons.Rounded.Voicemail,
                    title = "Voicemail, Accessibility & Advanced",
                    tint = JarvisTerracotta
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Voicemail (SIM 1 / SIM 2)",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = WarmSlateCharcoal
                    )
                    Text(
                        text = "${settings.voicemailNumberSim1} • ${settings.voicemailNumberSim2}",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 12.sp,
                        color = WarmUmberSecondary
                    )
                }

                HorizontalDivider(color = SculptedClayBorder.copy(alpha = 0.6f))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AccessibilityNew,
                        contentDescription = "Accessibility",
                        tint = JarvisEmerald,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Accessibility & TTY Mode",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        color = WarmSlateCharcoal
                    )
                }

                SettingsSwitchRow(
                    title = "Hearing aids compatibility (HAC)",
                    subtitle = "Optimize in-call acoustic coupling for hearing devices",
                    checked = settings.hearingAidCompatibility,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(hearingAidCompatibility = v) } }
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TtyAccessibilityMode.entries.forEach { tty ->
                        val selected = settings.ttyMode == tty
                        ClayBadgePill(
                            text = tty.label,
                            backgroundColor = if (selected) JarvisEmerald else WarmCottonRecessed,
                            textColor = if (selected) SculptedClayHighlight else WarmSlateCharcoal,
                            modifier = Modifier.clickable {
                                onUpdateSettings { it.copy(ttyMode = tty) }
                            }
                        )
                    }
                }

                HorizontalDivider(color = SculptedClayBorder.copy(alpha = 0.6f))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = "Assisted Dialing & Nearby Places",
                        tint = JarvisAmberDark,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Assisted Dialing & Nearby Places",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        color = WarmSlateCharcoal
                    )
                }

                SettingsSwitchRow(
                    title = "Assisted dialing (${settings.assistedDialingHomeCountry})",
                    subtitle = "Automatically predict and add country prefix while roaming",
                    checked = settings.assistedDialingEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(assistedDialingEnabled = v) } }
                )

                SettingsSwitchRow(
                    title = "Nearby places search",
                    subtitle = "Include local business directory matches in top search bar",
                    checked = settings.nearbyPlacesEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(nearbyPlacesEnabled = v) } }
                )
            }
        }

        // Category 11: Collapsible Bridge Diagnostics & Call Simulator Lab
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
                                text = if (isLoopbackActive) "Stop Loopback" else "Bind Loopback Test",
                                icon = Icons.Rounded.Hub,
                                containerColor = if (isLoopbackActive) WarmCottonRecessed else JarvisEmerald,
                                contentColor = if (isLoopbackActive) WarmSlateCharcoal else SculptedClayHighlight,
                                onClick = {
                                    if (isLoopbackActive) {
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

    // Quick Response Template Editor Modal
    if (editingQuickResponseIndex in 0..3) {
        AlertDialog(
            onDismissRequest = { editingQuickResponseIndex = -1 },
            containerColor = SculptedClaySurface,
            title = {
                Text(
                    text = "Edit Quick Response",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Bold,
                    color = WarmSlateCharcoal
                )
            },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .recessedClayWell(16.dp)
                        .padding(12.dp)
                ) {
                    BasicTextField(
                        value = quickResponseDraft,
                        onValueChange = { quickResponseDraft = it },
                        textStyle = TextStyle(
                            fontFamily = PlusJakartaSansFamily,
                            fontSize = 15.sp,
                            color = WarmSlateCharcoal
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TactileClayPillButton(
                    text = "Save",
                    containerColor = JarvisEmerald,
                    contentColor = SculptedClayHighlight,
                    onClick = {
                        val idx = editingQuickResponseIndex
                        if (idx in 0..3 && quickResponseDraft.isNotBlank()) {
                            onUpdateSettings { current ->
                                val updated = current.quickResponses.toMutableList()
                                if (idx < updated.size) {
                                    updated[idx] = quickResponseDraft.trim()
                                }
                                current.copy(quickResponses = updated)
                            }
                        }
                        editingQuickResponseIndex = -1
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { editingQuickResponseIndex = -1 }) {
                    Text("Cancel", color = WarmUmberSecondary)
                }
            }
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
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
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = SculptedClayHighlight,
                checkedTrackColor = JarvisTerracotta
            )
        )
    }
}

@Composable
private fun SettingsSectionHeader(
    icon: ImageVector,
    title: String,
    tint: Color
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
