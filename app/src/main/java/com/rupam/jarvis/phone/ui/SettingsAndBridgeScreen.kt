package com.rupam.jarvis.phone.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.JarvisTheme
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PlusJakartaSansFamily
import com.rupam.jarvis.phone.BridgeConnectionStatus
import com.rupam.jarvis.phone.CallRecorderEngine
import com.rupam.jarvis.phone.CallSessionRegistry
import com.rupam.jarvis.phone.DeviceTelephonyProfile
import com.rupam.jarvis.phone.JarvisBridgeClient
import com.rupam.jarvis.phone.JarvisBridgeService
import com.rupam.jarvis.phone.JarvisCallingMode
import com.rupam.jarvis.phone.RecordingFormat
import com.rupam.jarvis.phone.RecordingMode
import com.rupam.jarvis.phone.TelecomCallCoordinator
import com.rupam.jarvis.phone.data.BlockedNumberEntity
import com.rupam.jarvis.phone.data.CallerIdAnnouncementMode
import com.rupam.jarvis.phone.data.ContactNameFormat
import com.rupam.jarvis.phone.data.ContactSortOrder
import com.rupam.jarvis.phone.data.JarvisPhoneSettings
import com.rupam.jarvis.phone.data.JarvisThemeMode
import com.rupam.jarvis.phone.data.JarvisVaultSyncManager
import com.rupam.jarvis.phone.data.TtyAccessibilityMode
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsAndBridgeScreen(
    settings: JarvisPhoneSettings,
    telephonyProfile: DeviceTelephonyProfile,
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
    val palette = JarvisTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isBridgeConnected by JarvisBridgeService.isBridgeConnected.collectAsStateWithLifecycle()
    val connectedClientPkg by JarvisBridgeService.connectedClientPackage.collectAsStateWithLifecycle()
    val bridgeTelemetry by JarvisBridgeClient.telemetry.collectAsStateWithLifecycle()
    val vaultDiagnostics by JarvisVaultSyncManager.diagnostics.collectAsStateWithLifecycle()
    val isVaultRepairing by JarvisVaultSyncManager.isRepairing.collectAsStateWithLifecycle()
    val auditLogs by JarvisBridgeService.auditLogs.collectAsStateWithLifecycle()

    var tokenDraft by remember(settings.pairingToken) { mutableStateOf(settings.pairingToken) }
    var packageDraft by remember(settings.trustedPackageId) { mutableStateOf(settings.trustedPackageId) }
    var voicemailDraft by remember(settings.customVoicemailNumber) { mutableStateOf(settings.customVoicemailNumber) }
    var newBlockNumber by remember { mutableStateOf("") }
    var showBridgeLog by remember { mutableStateOf(false) }
    var showSelfDiagnosticsSheet by remember { mutableStateOf(false) }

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
        // Header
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
                    color = palette.textPrimary
                )
                Text(
                    text = "Phone preferences & JARVIS Voice Bridge",
                    fontFamily = PlusJakartaSansFamily,
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
            }
        }

        // Category 1: Default Phone & System Roles
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 22.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(
                    icon = Icons.Rounded.Security,
                    title = "Default Phone & System Roles",
                    tint = palette.terracotta
                )

                RoleStatusRow(
                    title = "Default Phone App",
                    subtitle = if (isDefaultDialer) "Active default dialer" else "Required to place and receive live calls",
                    isGranted = isDefaultDialer,
                    actionLabel = if (isDefaultDialer) "Active" else "Set Default",
                    onClick = onRequestDefaultDialerRole
                )

                RoleStatusRow(
                    title = "Caller ID & Spam Role",
                    subtitle = if (isCallScreeningRoleHeld) "Active pre-ring call screening" else "Enable local blocklist & screening",
                    isGranted = isCallScreeningRoleHeld,
                    actionLabel = if (isCallScreeningRoleHeld) "Active" else "Enable",
                    onClick = onRequestCallScreeningRole
                )

                RoleStatusRow(
                    title = "Unrestricted Battery",
                    subtitle = if (isBatteryUnrestricted) {
                        "Unrestricted background telecom"
                    } else {
                        "Recommended on ${telephonyProfile.manufacturerLabel} devices"
                    },
                    isGranted = isBatteryUnrestricted,
                    actionLabel = if (isBatteryUnrestricted) "Allowed" else "Allow",
                    onClick = onRequestUnrestrictedBattery
                )

                TactileClayPillButton(
                    text = "Sync Contacts, Call Log & Mic Permissions",
                    icon = Icons.Rounded.CheckCircle,
                    containerColor = palette.recessed,
                    contentColor = palette.textPrimary,
                    onClick = onRequestAllPermissions,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Category 2: JARVIS Voice Bridge (Production AIDL + Broadcast IPC)
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 22.dp,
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
                        title = "JARVIS Voice Bridge",
                        tint = palette.teal
                    )

                    val effectiveStatus = when {
                        isBridgeConnected -> BridgeConnectionStatus.CONNECTED
                        else -> bridgeTelemetry.status
                    }
                    val statusBg = when (effectiveStatus) {
                        BridgeConnectionStatus.CONNECTED -> palette.tealSoft
                        BridgeConnectionStatus.RECONNECTING -> palette.amberSoft
                        BridgeConnectionStatus.DISCONNECTED -> palette.terracottaSoft
                    }
                    val statusFg = when (effectiveStatus) {
                        BridgeConnectionStatus.CONNECTED -> palette.tealDark
                        BridgeConnectionStatus.RECONNECTING -> palette.amberDark
                        BridgeConnectionStatus.DISCONNECTED -> palette.terracottaDark
                    }
                    ClayBadgePill(
                        text = effectiveStatus.label,
                        icon = Icons.Rounded.Hub,
                        backgroundColor = statusBg,
                        textColor = statusFg
                    )
                }

                val boundPkgDisplay = connectedClientPkg ?: bridgeTelemetry.discoveredAssistantPackage
                if (!boundPkgDisplay.isNullOrBlank()) {
                    val pingSuffix = bridgeTelemetry.lastPingLatencyMs?.let { " • Ping ${it}ms" }.orEmpty()
                    Text(
                        text = "Assistant: $boundPkgDisplay$pingSuffix",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.5.sp,
                        color = palette.tealDark
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "JARVIS Calling Mode",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        color = palette.textPrimary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        JarvisCallingMode.entries.forEach { mode ->
                            val selected = settings.jarvisCallingMode == mode
                            ClayBadgePill(
                                text = mode.label,
                                icon = Icons.Rounded.RecordVoiceOver,
                                backgroundColor = if (selected) palette.teal else palette.recessed,
                                textColor = if (selected) palette.onAccent else palette.textPrimary,
                                modifier = Modifier
                                    .testTag("calling_mode_${mode.name.lowercase()}")
                                    .clickable {
                                        TelecomCallCoordinator.updateCallingMode(context, mode)
                                    }
                            )
                        }
                    }
                    Text(
                        text = if (settings.jarvisCallingMode == JarvisCallingMode.FULL_AI_ASSISTANT) {
                            "Full AI Assistant handles AI calls exclusively on speakerphone & records dual-track WAV in JARVIS."
                        } else {
                            "Smart Dial & Announce never auto-answers incoming calls; lets you answer manually while announcing callers."
                        },
                        fontFamily = PlusJakartaSansFamily,
                        fontSize = 11.5.sp,
                        color = palette.textSecondary
                    )
                }

                SettingsSwitchRow(
                    title = "Auto-Trust Verified Token Clients",
                    subtitle = "Accept external JARVIS assistant connections when pairing token matches",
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
                        color = palette.textPrimary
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
                            cursorBrush = SolidColor(palette.terracotta),
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                color = palette.textPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("bridge_pairing_token_input")
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Trusted Package ID (Optional)",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        color = palette.textPrimary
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
                            cursorBrush = SolidColor(palette.terracotta),
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 13.sp,
                                color = palette.textPrimary
                            ),
                            decorationBox = { inner ->
                                if (packageDraft.isEmpty()) {
                                    Text(
                                        text = "Auto-detected on first connect",
                                        fontFamily = PlusJakartaSansFamily,
                                        fontSize = 13.sp,
                                        color = palette.textMuted
                                    )
                                }
                                inner()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("bridge_trusted_package_input")
                        )
                    }
                }

                SettingsSwitchRow(
                    title = "Auto-Answer Handshake",
                    subtitle = "Waits ${settings.autoAnswerDelaySec}s on incoming ring, verifies assistant readiness within 800ms",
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
                            backgroundColor = if (selected) palette.terracotta else palette.recessed,
                            textColor = if (selected) palette.onAccent else palette.textPrimary,
                            modifier = Modifier.clickable {
                                onUpdateSettings { it.copy(autoAnswerDelaySec = sec) }
                            }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TactileClayPillButton(
                        text = "Broadcast Ping",
                        icon = Icons.Rounded.Hub,
                        containerColor = palette.tealSoft,
                        contentColor = palette.tealDark,
                        onClick = {
                            JarvisBridgeClient.measurePingLatency(context)
                        },
                        modifier = Modifier.weight(1f),
                        testTag = "broadcast_discovery_beacon_button"
                    )
                    TactileClayPillButton(
                        text = "Self-Diagnostics",
                        icon = Icons.Rounded.HealthAndSafety,
                        containerColor = palette.surface,
                        contentColor = palette.textPrimary,
                        onClick = { showSelfDiagnosticsSheet = true },
                        modifier = Modifier.weight(1f),
                        testTag = "open_self_diagnostics_button"
                    )
                }
            }
        }

        // Category 3: Assistive — Caller ID & Spam, Spoken Caller ID, Flip to Silence
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 22.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsSectionHeader(
                    icon = Icons.Rounded.RecordVoiceOver,
                    title = "Caller ID, Spam & Gestures",
                    tint = palette.emerald
                )

                SettingsSwitchRow(
                    title = "See caller and spam ID",
                    subtitle = "Identify verified and saved callers before answering",
                    checked = settings.callerIdAndSpamEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(callerIdAndSpamEnabled = v) } }
                )

                SettingsSwitchRow(
                    title = "Filter spam calls",
                    subtitle = "Block calls matching your spam & block rules",
                    checked = settings.filterSpamCallsEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(filterSpamCallsEnabled = v) } }
                )

                SettingsSwitchRow(
                    title = "Verified Calls",
                    subtitle = "Display caller verification indicator when provided",
                    checked = settings.verifiedCallsEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(verifiedCallsEnabled = v) } }
                )

                HorizontalDivider(color = palette.border.copy(alpha = 0.7f))

                Text(
                    text = "Caller ID announcement (Text-to-Speech)",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                    color = palette.textPrimary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CallerIdAnnouncementMode.entries.forEach { mode ->
                        val selected = settings.callerIdAnnouncementMode == mode
                        ClayBadgePill(
                            text = mode.label,
                            backgroundColor = if (selected) palette.emerald else palette.recessed,
                            textColor = if (selected) palette.onAccent else palette.textPrimary,
                            modifier = Modifier.clickable {
                                onUpdateSettings { it.copy(callerIdAnnouncementMode = mode) }
                            }
                        )
                    }
                }

                HorizontalDivider(color = palette.border.copy(alpha = 0.7f))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ScreenRotation,
                        contentDescription = "Flip to Silence",
                        tint = palette.terracotta,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Flip to Silence",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        color = palette.textPrimary
                    )
                }

                SettingsSwitchRow(
                    title = "Silence incoming call by placing phone face-down",
                    subtitle = "Uses device accelerometer while ringing",
                    checked = settings.flipToSilenceEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(flipToSilenceEnabled = v) } }
                )
            }
        }

        // Category 4: Display Options (Theme + Sort Order + Name Format)
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 22.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(
                    icon = Icons.Rounded.SortByAlpha,
                    title = "Display Options",
                    tint = palette.terracotta
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Palette,
                        contentDescription = "Theme",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Theme",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = palette.textPrimary
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    JarvisThemeMode.entries.forEach { mode ->
                        val selected = settings.themeMode == mode
                        ClayBadgePill(
                            text = mode.label,
                            backgroundColor = if (selected) palette.terracotta else palette.recessed,
                            textColor = if (selected) palette.onAccent else palette.textPrimary,
                            modifier = Modifier
                                .testTag("theme_mode_${mode.name.lowercase()}")
                                .clickable {
                                    onUpdateSettings { it.copy(themeMode = mode) }
                                }
                        )
                    }
                }

                HorizontalDivider(color = palette.border.copy(alpha = 0.7f))

                Text(
                    text = "Sort contacts by",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = palette.textPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ContactSortOrder.entries.forEach { order ->
                        val selected = settings.sortOrder == order
                        ClayBadgePill(
                            text = order.label,
                            backgroundColor = if (selected) palette.terracotta else palette.recessed,
                            textColor = if (selected) palette.onAccent else palette.textPrimary,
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
                    color = palette.textPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ContactNameFormat.entries.forEach { fmt ->
                        val selected = settings.nameFormat == fmt
                        ClayBadgePill(
                            text = fmt.label,
                            backgroundColor = if (selected) palette.terracotta else palette.recessed,
                            textColor = if (selected) palette.onAccent else palette.textPrimary,
                            modifier = Modifier.clickable {
                                onUpdateSettings { it.copy(nameFormat = fmt) }
                            }
                        )
                    }
                }
            }
        }

        // Category 5: Sounds & Vibration
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 22.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    title = "Sounds & Vibration",
                    tint = palette.amberDark
                )

                SettingsSwitchRow(
                    title = "Dialpad tones",
                    subtitle = "Play DTMF keypad tones while dialing",
                    checked = settings.playKeypadTones,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(playKeypadTones = v) } }
                )

                SettingsSwitchRow(
                    title = "Also vibrate for calls",
                    subtitle = "Vibrate on incoming calls",
                    checked = settings.vibrateForCalls,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(vibrateForCalls = v) } }
                )

                SettingsSwitchRow(
                    title = "Vibrate on call answer & end",
                    subtitle = "Subtle haptic pulse when call connects or disconnects",
                    checked = settings.vibrateOnAnswerAndEnd,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(vibrateOnAnswerAndEnd = v) } }
                )
            }
        }

        // Category 6: Quick Responses (4 Editable SMS Templates)
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 22.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(
                    icon = Icons.AutoMirrored.Rounded.Message,
                    title = "Quick Responses",
                    tint = palette.emerald
                )
                Text(
                    text = "Tap any response to edit the SMS template shown when declining an incoming call.",
                    fontFamily = PlusJakartaSansFamily,
                    fontSize = 12.sp,
                    color = palette.textSecondary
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
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit Quick Response",
                            tint = palette.terracotta,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // Category 7: Calling Accounts & SIM Cards (Live Hardware Profile)
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 22.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(
                    icon = Icons.Rounded.SimCard,
                    title = "Calling Accounts",
                    tint = palette.emerald
                )

                if (telephonyProfile.simSlots.isEmpty()) {
                    Text(
                        text = if (!telephonyProfile.hasPhoneStatePermission) {
                            "Grant Phone permission above to detect active SIM cards."
                        } else {
                            "No active SIM card detected on this device."
                        },
                        fontFamily = PlusJakartaSansFamily,
                        fontSize = 12.5.sp,
                        color = palette.textSecondary
                    )
                } else {
                    telephonyProfile.simSlots.forEach { slot ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .recessedClayWell(14.dp)
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = slot.shortLabel,
                                    fontFamily = PlusJakartaSansFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.5.sp,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "Slot ${slot.slotNumber} • Active carrier",
                                    fontFamily = PlusJakartaSansFamily,
                                    fontSize = 11.5.sp,
                                    color = palette.textSecondary
                                )
                            }
                            ClayBadgePill(
                                text = "SIM ${slot.slotNumber}",
                                backgroundColor = palette.emeraldSoft,
                                textColor = palette.emeraldDark
                            )
                        }
                    }
                }

                if (telephonyProfile.isDualSim) {
                    Text(
                        text = "Default SIM for outgoing calls",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = palette.textPrimary
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val options = listOf(
                            0 to "Ask Every Time",
                            1 to telephonyProfile.carrierForSlot(1).ifBlank { "SIM 1" },
                            2 to telephonyProfile.carrierForSlot(2).ifBlank { "SIM 2" }
                        )
                        options.forEach { (slot, label) ->
                            val selected = settings.defaultSimPreference == slot
                            ClayBadgePill(
                                text = label,
                                backgroundColor = if (selected) palette.terracotta else palette.recessed,
                                textColor = if (selected) palette.onAccent else palette.textPrimary,
                                modifier = Modifier.clickable {
                                    onUpdateSettings { it.copy(defaultSimPreference = slot) }
                                }
                            )
                        }
                    }
                }

                val carrierSummary = telephonyProfile.simSlots
                    .map { it.carrierName }
                    .filter { it.isNotBlank() }
                    .joinToString(" & ")
                SettingsSwitchRow(
                    title = "Wi-Fi Calling (VoWiFi)",
                    subtitle = if (carrierSummary.isNotBlank()) {
                        "Carrier handover for $carrierSummary"
                    } else {
                        "Use Wi-Fi for voice calls when supported by your carrier"
                    },
                    checked = settings.wifiCallingEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(wifiCallingEnabled = v) } }
                )
            }
        }

        // Category 8: Call Recording Engine
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 22.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(
                    icon = Icons.Rounded.Mic,
                    title = "Call Recording",
                    tint = palette.amberDark
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RecordingMode.entries.forEach { mode ->
                        val selected = settings.recordingMode == mode
                        val shortLabel = when (mode) {
                            RecordingMode.AUTO_AI_CALLS -> "JARVIS Calls"
                            RecordingMode.AUTO_ALL_CALLS -> "All Calls"
                            RecordingMode.MANUAL_ONLY -> "Manual"
                        }
                        ClayBadgePill(
                            text = shortLabel,
                            backgroundColor = if (selected) palette.terracotta else palette.recessed,
                            textColor = if (selected) palette.onAccent else palette.textPrimary,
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
                        color = palette.textPrimary
                    )
                    RecordingFormat.entries.forEach { format ->
                        val selected = settings.recordingFormat == format
                        ClayBadgePill(
                            text = format.name,
                            backgroundColor = if (selected) palette.emerald else palette.recessed,
                            textColor = if (selected) palette.onAccent else palette.textPrimary,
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
                    color = palette.textMuted
                )
            }
        }

        // Category 9: Blocked Numbers & Unknown Caller Filter
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 22.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(
                    icon = Icons.Rounded.Block,
                    title = "Blocked Numbers",
                    tint = palette.terracottaDark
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
                            cursorBrush = SolidColor(palette.terracotta),
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 13.sp,
                                color = palette.textPrimary
                            ),
                            decorationBox = { inner ->
                                if (newBlockNumber.isEmpty()) {
                                    Text(
                                        text = "Add a phone number to block...",
                                        fontFamily = PlusJakartaSansFamily,
                                        fontSize = 13.sp,
                                        color = palette.textMuted
                                    )
                                }
                                inner()
                            }
                        )
                    }
                    TactileClayPillButton(
                        text = "Block",
                        icon = Icons.Rounded.Block,
                        containerColor = palette.terracotta,
                        contentColor = palette.onAccent,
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
                                color = palette.textPrimary
                            )
                            Text(
                                text = blocked.label,
                                fontFamily = PlusJakartaSansFamily,
                                fontSize = 11.sp,
                                color = palette.textSecondary
                            )
                        }
                        IconButton(onClick = { onUnblockNumber(blocked.rawNumber) }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Unblock Number",
                                tint = palette.terracottaDark
                            )
                        }
                    }
                }
            }
        }

        // Category 10: Voicemail, Accessibility & Advanced
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 22.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsSectionHeader(
                    icon = Icons.Rounded.Voicemail,
                    title = "Voicemail, Accessibility & Advanced",
                    tint = palette.terracotta
                )

                val carrierVoicemails = telephonyProfile.simSlots
                    .filter { it.voicemailNumber.isNotBlank() }
                    .joinToString(" • ") { "SIM ${it.slotNumber}: ${it.voicemailNumber}" }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Carrier Voicemail",
                            fontFamily = PlusJakartaSansFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = palette.textPrimary
                        )
                        Text(
                            text = carrierVoicemails.ifBlank { "Carrier default" },
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 12.sp,
                            color = palette.textSecondary
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .recessedClayWell(16.dp)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        BasicTextField(
                            value = voicemailDraft,
                            onValueChange = {
                                voicemailDraft = it
                                onUpdateSettings { s -> s.copy(customVoicemailNumber = it.trim()) }
                            },
                            singleLine = true,
                            cursorBrush = SolidColor(palette.terracotta),
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 13.sp,
                                color = palette.textPrimary
                            ),
                            decorationBox = { inner ->
                                if (voicemailDraft.isEmpty()) {
                                    Text(
                                        text = "Custom voicemail number override (optional)",
                                        fontFamily = PlusJakartaSansFamily,
                                        fontSize = 12.5.sp,
                                        color = palette.textMuted
                                    )
                                }
                                inner()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                HorizontalDivider(color = palette.border.copy(alpha = 0.7f))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AccessibilityNew,
                        contentDescription = "Accessibility",
                        tint = palette.emerald,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Accessibility & TTY Mode",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        color = palette.textPrimary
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
                            backgroundColor = if (selected) palette.emerald else palette.recessed,
                            textColor = if (selected) palette.onAccent else palette.textPrimary,
                            modifier = Modifier.clickable {
                                onUpdateSettings { it.copy(ttyMode = tty) }
                            }
                        )
                    }
                }

                HorizontalDivider(color = palette.border.copy(alpha = 0.7f))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = "Assisted Dialing & Nearby Places",
                        tint = palette.amberDark,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Assisted Dialing & Nearby Places",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        color = palette.textPrimary
                    )
                }

                SettingsSwitchRow(
                    title = "Assisted dialing (${telephonyProfile.countryDisplayLabel})",
                    subtitle = "Automatically add country prefix when dialing while roaming",
                    checked = settings.assistedDialingEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(assistedDialingEnabled = v) } }
                )

                SettingsSwitchRow(
                    title = "Nearby places search",
                    subtitle = "Include local business matches in search",
                    checked = settings.nearbyPlacesEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(nearbyPlacesEnabled = v) } }
                )
            }
        }

        // Category 11: Read-Only Live AIDL & Broadcast Event Log
        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 22.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showBridgeLog = !showBridgeLog },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsSectionHeader(
                        icon = Icons.Rounded.Terminal,
                        title = "Bridge Event Log",
                        tint = palette.textSecondary
                    )
                    Icon(
                        imageVector = if (showBridgeLog) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = "Toggle Event Log",
                        tint = palette.textSecondary
                    )
                }

                AnimatedVisibility(visible = showBridgeLog) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Action: com.rupam.jarvis.phone.ACTION_JARVIS_BRIDGE\nClient: ${connectedClientPkg ?: "None bound"}",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            color = palette.textSecondary
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .recessedClayWell(14.dp)
                                .padding(12.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (auditLogs.isEmpty()) {
                                    Text(
                                        text = "No IPC events recorded yet.",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 10.5.sp,
                                        color = palette.textMuted
                                    )
                                } else {
                                    auditLogs.take(8).forEach { log ->
                                        Text(
                                            text = "[${log.timestamp}] ${log.direction}: ${log.summary}",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 10.sp,
                                            color = palette.textPrimary
                                        )
                                    }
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
            containerColor = palette.surface,
            title = {
                Text(
                    text = "Edit Quick Response",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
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
                        cursorBrush = SolidColor(palette.terracotta),
                        textStyle = TextStyle(
                            fontFamily = PlusJakartaSansFamily,
                            fontSize = 15.sp,
                            color = palette.textPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TactileClayPillButton(
                    text = "Save",
                    containerColor = palette.emerald,
                    contentColor = palette.onAccent,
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
                    Text("Cancel", color = palette.textSecondary)
                }
            }
        )
    }

    if (showSelfDiagnosticsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val systemCallCount = TelecomCallCoordinator.activeInCallService?.snapshotLiveSystemCallIds()?.size ?: 0
        val registryCount = CallSessionRegistry.snapshotAll().size
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val hasPhoneState = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        val hasCallPhone = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val hasNotif = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val hasBt = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

        ModalBottomSheet(
            onDismissRequest = { showSelfDiagnosticsSheet = false },
            sheetState = sheetState,
            containerColor = palette.canvas
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Bridge & Audio Self-Diagnostics",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 19.sp,
                    color = palette.textPrimary
                )

                SculptedClayCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Telecom & System Roles",
                            fontFamily = PlusJakartaSansFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = palette.terracottaDark
                        )
                        DiagnosticKvLine("ROLE_DIALER", if (isDefaultDialer) "GRANTED" else "MISSING", isDefaultDialer)
                        DiagnosticKvLine("ROLE_CALL_SCREENING", if (isCallScreeningRoleHeld) "GRANTED" else "MISSING", isCallScreeningRoleHeld)
                        DiagnosticKvLine("Unrestricted Battery", if (isBatteryUnrestricted) "ALLOWED" else "OPTIMIZED", isBatteryUnrestricted)
                        DiagnosticKvLine("Live System Calls / Registry", "$systemCallCount / $registryCount", systemCallCount == registryCount)
                    }
                }

                SculptedClayCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Runtime Permissions Matrix",
                            fontFamily = PlusJakartaSansFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = palette.tealDark
                        )
                        DiagnosticKvLine("RECORD_AUDIO", if (hasMic) "OK" else "DENIED", hasMic)
                        DiagnosticKvLine("READ_PHONE_STATE", if (hasPhoneState) "OK" else "DENIED", hasPhoneState)
                        DiagnosticKvLine("CALL_PHONE", if (hasCallPhone) "OK" else "DENIED", hasCallPhone)
                        DiagnosticKvLine("POST_NOTIFICATIONS", if (hasNotif) "OK" else "DENIED", hasNotif)
                        DiagnosticKvLine("BLUETOOTH_CONNECT", if (hasBt) "OK" else "DENIED", hasBt)
                    }
                }

                SculptedClayCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "JARVIS AIDL Bridge & Ping",
                            fontFamily = PlusJakartaSansFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = palette.tealDark
                        )
                        val activeStatus = if (isBridgeConnected) BridgeConnectionStatus.CONNECTED else bridgeTelemetry.status
                        DiagnosticKvLine("Bridge Status", activeStatus.label, activeStatus == BridgeConnectionStatus.CONNECTED)
                        DiagnosticKvLine("Installed Assistant", bridgeTelemetry.discoveredAssistantPackage ?: "Not found", bridgeTelemetry.isAssistantInstalled)
                        DiagnosticKvLine("Ping Latency", bridgeTelemetry.lastPingLatencyMs?.let { "${it} ms" } ?: "-- ms", bridgeTelemetry.lastPingLatencyMs != null)
                        DiagnosticKvLine("Ring-Buffer Queue", "${bridgeTelemetry.queuedEventCount} event(s)", bridgeTelemetry.queuedEventCount == 0)

                        TactileClayPillButton(
                            text = "Ping Bridge Now",
                            icon = Icons.Rounded.Speed,
                            containerColor = palette.teal,
                            contentColor = palette.onAccent,
                            onClick = { JarvisBridgeClient.measurePingLatency(context) },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "diagnostics_ping_now_button"
                        )
                    }
                }

                SculptedClayCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Dual-Vault Integrity Audit",
                            fontFamily = PlusJakartaSansFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = palette.amberDark
                        )
                        DiagnosticKvLine("DB Recordings", "${vaultDiagnostics.dbTotalCount} (JARVIS ${vaultDiagnostics.jarvisCount} / Direct ${vaultDiagnostics.directCount})", true)
                        DiagnosticKvLine("Valid / Corrupt / Missing", "${vaultDiagnostics.validCount} / ${vaultDiagnostics.corruptCount} / ${vaultDiagnostics.missingFileCount}", vaultDiagnostics.corruptCount == 0 && vaultDiagnostics.missingFileCount == 0)
                        DiagnosticKvLine("Providers Discovered", if (vaultDiagnostics.discoveredProviders.isEmpty()) "None" else vaultDiagnostics.discoveredProviders.joinToString(), vaultDiagnostics.discoveredProviders.isNotEmpty())

                        TactileClayPillButton(
                            text = if (isVaultRepairing) "Repairing & Syncing..." else "Repair & Resync Vault",
                            icon = Icons.Rounded.Sync,
                            containerColor = palette.terracotta,
                            contentColor = palette.onAccent,
                            onClick = {
                                if (!isVaultRepairing) {
                                    scope.launch { JarvisVaultSyncManager.repairAndResyncVault(context) }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "diagnostics_repair_vault_button"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticKvLine(
    label: String,
    value: String,
    isHealthy: Boolean
) {
    val palette = JarvisTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontFamily = PlusJakartaSansFamily,
            fontSize = 12.sp,
            color = palette.textSecondary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.5.sp,
            color = if (isHealthy) palette.tealDark else palette.terracottaDark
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
    val palette = JarvisTheme.colors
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
                color = palette.textPrimary
            )
            Text(
                text = subtitle,
                fontFamily = PlusJakartaSansFamily,
                fontSize = 11.5.sp,
                color = palette.textSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.onAccent,
                checkedTrackColor = palette.terracotta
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
    val palette = JarvisTheme.colors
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
            color = palette.textPrimary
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
    val palette = JarvisTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .recessedClayWell(16.dp)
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
                color = palette.textPrimary
            )
            Text(
                text = subtitle,
                fontFamily = PlusJakartaSansFamily,
                fontSize = 11.5.sp,
                color = palette.textSecondary
            )
        }
        ClayBadgePill(
            text = actionLabel,
            backgroundColor = if (isGranted) palette.emeraldSoft else palette.terracotta,
            textColor = if (isGranted) palette.emeraldDark else palette.onAccent,
            modifier = Modifier.clickable { onClick() }
        )
    }
}
