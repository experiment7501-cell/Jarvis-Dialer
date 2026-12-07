package com.rupam.jarvis.phone

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.Message
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapCalls
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.JarvisTheme
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.PlusJakartaSansFamily
import com.rupam.jarvis.phone.data.PhoneDataRepository
import com.rupam.jarvis.phone.ui.AvatarClayMedallion
import com.rupam.jarvis.phone.ui.ClayBadgePill
import com.rupam.jarvis.phone.ui.SculptedClayCard
import com.rupam.jarvis.phone.ui.TactileClayDialKey
import com.rupam.jarvis.phone.ui.TactileClayPillButton
import com.rupam.jarvis.phone.ui.formatDurationSeconds
import com.rupam.jarvis.phone.ui.recessedClayWell

/**
 * 100% Native Production In-Call Activity supporting Warm Cotton Light & Warm Obsidian OLED Dark.
 * Launches over lock screens (`showWhenLocked`, `turnScreenOn`), manages Proximity Sensor
 * screen-off wake locks during earpiece calls, and adapts cleanly across compact phones,
 * tall aspect ratios, and unfolded foldables.
 */
class NativeInCallActivity : ComponentActivity() {

    private var proximityWakeLock: PowerManager.WakeLock? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenWindowFlags()
        initProximityWakeLock()
        enableEdgeToEdge()

        val repo = PhoneDataRepository.getInstance(applicationContext)

        setContent {
            val settings by repo.settings.collectAsStateWithLifecycle()
            MyApplicationTheme(themeMode = settings.themeMode) {
                val activeCall by TelecomCallCoordinator.currentCall.collectAsStateWithLifecycle()
                val activeRecording by CallRecorderEngine.activeSession.collectAsStateWithLifecycle()
                val recordingError by CallRecorderEngine.lastRecordingError.collectAsStateWithLifecycle()
                val bridgeConnected by JarvisBridgeService.isBridgeConnected.collectAsStateWithLifecycle()

                LaunchedEffect(activeCall?.state, activeCall?.audioRoute) {
                    val shouldAcquireProximity =
                        activeCall?.state == CallLifecycleState.ACTIVE &&
                            activeCall?.audioRoute == AudioRouteMode.EARPIECE
                    updateProximityWakeLock(shouldAcquireProximity)
                }

                LaunchedEffect(activeCall) {
                    if (activeCall == null) {
                        finish()
                    }
                }

                DisposableEffect(Unit) {
                    onDispose { updateProximityWakeLock(false) }
                }

                val session = activeCall
                if (session != null) {
                    NativeInCallScreen(
                        session = session,
                        activeRecording = activeRecording,
                        recordingError = recordingError,
                        isBridgeConnected = bridgeConnected,
                        onMinimizeToDialer = { finish() }
                    )
                }
            }
        }
    }

    private fun configureLockScreenWindowFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun initProximityWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
                proximityWakeLock = pm.newWakeLock(
                    PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                    "com.rupam.jarvis.phone:ProximityInCallLock"
                )
            }
        } catch (_: Exception) {}
    }

    private fun updateProximityWakeLock(acquire: Boolean) {
        try {
            val lock = proximityWakeLock ?: return
            if (acquire && !lock.isHeld) {
                lock.acquire(60 * 60 * 1000L)
            } else if (!acquire && lock.isHeld) {
                lock.release()
            }
        } catch (_: Exception) {}
    }
}

@Composable
fun NativeInCallScreen(
    session: ActiveCallSession,
    activeRecording: ActiveRecordingSession?,
    recordingError: String?,
    isBridgeConnected: Boolean,
    onMinimizeToDialer: () -> Unit
) {
    val context = LocalContext.current
    val palette = JarvisTheme.colors
    var showDtmfKeypad by remember { mutableStateOf(false) }
    var showQuickSmsSheet by remember { mutableStateOf(false) }
    var showAudioRouteSheet by remember { mutableStateOf(false) }
    var showAddCallDialog by remember { mutableStateOf(false) }
    var addCallNumberDraft by remember { mutableStateOf("") }

    BackHandler { onMinimizeToDialer() }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = palette.canvas,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 540.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top Section: Real Carrier Pill + Recording / Bridge Status + Caller Medallion
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ClayBadgePill(
                            text = session.carrierLabel.ifBlank { "Voice Call" },
                            icon = Icons.Rounded.SimCard,
                            backgroundColor = palette.surface,
                            textColor = palette.textPrimary
                        )

                        if (activeRecording != null) {
                            val pulseTransition = rememberInfiniteTransition(label = "rec_pulse")
                            val pulseAlpha by pulseTransition.animateFloat(
                                initialValue = 1f,
                                targetValue = 0.35f,
                                animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
                                label = "rec_pulse_alpha"
                            )
                            ClayBadgePill(
                                text = "REC ${formatDurationSeconds(activeRecording.elapsedSec)}",
                                backgroundColor = palette.amberSoft,
                                textColor = palette.amberDark,
                                icon = Icons.Rounded.FiberManualRecord,
                                modifier = Modifier.alpha(pulseAlpha)
                            )
                        } else if (isBridgeConnected) {
                            ClayBadgePill(
                                text = "JARVIS Connected",
                                backgroundColor = palette.emeraldSoft,
                                textColor = palette.emeraldDark,
                                icon = Icons.Rounded.Hub
                            )
                        }
                    }

                    if (!recordingError.isNullOrBlank()) {
                        SculptedClayCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 18.dp,
                            containerColor = palette.terracottaSoft,
                            borderColor = palette.terracotta.copy(alpha = 0.5f),
                            onClick = { CallRecorderEngine.clearRecordingError() },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = recordingError,
                                fontFamily = PlusJakartaSansFamily,
                                fontSize = 12.sp,
                                color = palette.terracottaDark
                            )
                        }
                    }

                    // Emergency Bypass Banner
                    if (session.isEmergencyBypass) {
                        SculptedClayCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 20.dp,
                            containerColor = palette.terracottaSoft,
                            borderColor = palette.terracotta,
                            contentPadding = PaddingValues(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = "Emergency Bypass",
                                    tint = palette.terracottaDark
                                )
                                Column {
                                    Text(
                                        text = "Emergency Call Bypass",
                                        fontFamily = PlusJakartaSansFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp,
                                        color = palette.terracottaDark
                                    )
                                    Text(
                                        text = "JARVIS automation disabled. Direct human connection active.",
                                        fontFamily = PlusJakartaSansFamily,
                                        fontSize = 11.5.sp,
                                        color = palette.textPrimary
                                    )
                                }
                            }
                        }
                    }

                    // Prominent "Tap to Take Over Call" Banner when JARVIS AI is active
                    if (session.state == CallLifecycleState.ACTIVE && session.isAiHandled && !session.isEmergencyBypass) {
                        SculptedClayCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("tap_to_take_over_banner"),
                            cornerRadius = 24.dp,
                            containerColor = palette.amberSoft,
                            borderColor = palette.amber,
                            onClick = { TelecomCallCoordinator.userManualTakeoverFromAi(context) },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(CircleShape)
                                            .background(palette.amber),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Person,
                                            contentDescription = "Take Over Call",
                                            tint = palette.onAccent
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = "Tap to Take Over Call",
                                            fontFamily = PlusJakartaSansFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp,
                                            color = palette.textPrimary
                                        )
                                        Text(
                                            text = "JARVIS AI is speaking • Switches audio to Earpiece",
                                            fontFamily = PlusJakartaSansFamily,
                                            fontSize = 11.5.sp,
                                            color = palette.amberDark
                                        )
                                    }
                                }
                                ClayBadgePill(
                                    text = "Take Over",
                                    backgroundColor = palette.terracotta,
                                    textColor = palette.onAccent
                                )
                            }
                        }
                    }

                    // Breathing Concentric Ceramic Halo + Caller Medallion
                    Spacer(modifier = Modifier.height(6.dp))
                    val shouldBreathe = session.state == CallLifecycleState.INCOMING_RINGING || session.isAiHandled
                    val haloAccent = if (session.isAiHandled) palette.terracotta else palette.emerald
                    val haloTransition = rememberInfiniteTransition(label = "caller_halo")
                    val haloScale by haloTransition.animateFloat(
                        initialValue = 1.0f,
                        targetValue = if (shouldBreathe) 1.18f else 1.0f,
                        animationSpec = infiniteRepeatable(tween(1300), RepeatMode.Reverse),
                        label = "caller_halo_scale"
                    )

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(122.dp)
                    ) {
                        if (shouldBreathe) {
                            Box(
                                modifier = Modifier
                                    .size(100.dp)
                                    .scale(haloScale)
                                    .clip(CircleShape)
                                    .background(haloAccent.copy(alpha = 0.16f))
                            )
                        }
                        AvatarClayMedallion(
                            name = session.callerName,
                            size = 92.dp,
                            accentColor = haloAccent
                        )
                    }

                    Text(
                        text = session.callerName,
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 26.sp,
                        color = palette.textPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = session.phoneNumber,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp,
                        color = palette.textSecondary
                    )

                    val stateLabel = when (session.state) {
                        CallLifecycleState.INCOMING_RINGING -> "Incoming Call"
                        CallLifecycleState.DIALING_OUTGOING -> "Calling..."
                        CallLifecycleState.HOLDING -> "On Hold • ${formatDurationSeconds(session.elapsedSec)}"
                        CallLifecycleState.ACTIVE -> formatDurationSeconds(session.elapsedSec)
                        else -> "Ending..."
                    }
                    Box(
                        modifier = Modifier
                            .recessedClayWell(cornerRadius = 18.dp)
                            .padding(horizontal = 18.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = stateLabel,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = if (session.isOnHold) palette.amberDark else palette.textPrimary
                        )
                    }

                    if (!session.aiStatusBanner.isNullOrBlank()) {
                        Text(
                            text = session.aiStatusBanner,
                            fontFamily = PlusJakartaSansFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.sp,
                            color = if (session.isAiHandled) palette.terracottaDark else palette.textSecondary,
                            textAlign = TextAlign.Center
                        )
                    }

                    // Real Secondary Holding Line Card (Swap / Carrier Conference Merge)
                    if (session.hasSecondaryHoldingCall) {
                        SculptedClayCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 20.dp,
                            containerColor = palette.recessed,
                            contentPadding = PaddingValues(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (session.isConferenceMerged) "Conference Active" else "On Hold: ${session.secondaryCallerName}",
                                        fontFamily = PlusJakartaSansFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = session.secondaryPhoneNumber.orEmpty(),
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        color = palette.textSecondary
                                    )
                                }
                                if (!session.isConferenceMerged) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TactileClayPillButton(
                                            text = "Swap",
                                            icon = Icons.Rounded.SwapCalls,
                                            onClick = { TelecomCallCoordinator.swapRealCalls() }
                                        )
                                        if (session.canConferenceMerge) {
                                            TactileClayPillButton(
                                                text = "Merge",
                                                icon = Icons.AutoMirrored.Rounded.CallMerge,
                                                containerColor = palette.emeraldSoft,
                                                contentColor = palette.emeraldDark,
                                                onClick = { TelecomCallCoordinator.mergeConferenceCall() }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                if (session.state == CallLifecycleState.INCOMING_RINGING) {
                    IncomingCallClayControls(
                        session = session,
                        isBridgeConnected = isBridgeConnected,
                        showQuickSmsSheet = showQuickSmsSheet,
                        onToggleQuickSms = { showQuickSmsSheet = !showQuickSmsSheet },
                        onAnswerHuman = {
                            TelecomCallCoordinator.answerCall(
                                context = context,
                                callId = session.callId,
                                enableSpeaker = false,
                                answeredByJarvisAi = false
                            )
                        },
                        onLetJarvisAnswer = {
                            TelecomCallCoordinator.answerCall(
                                context = context,
                                callId = session.callId,
                                enableSpeaker = true,
                                answeredByJarvisAi = true
                            )
                        },
                        onDeclineCall = { quickSms ->
                            TelecomCallCoordinator.rejectOrDisconnectCall(
                                context = context,
                                callId = session.callId,
                                quickSmsReply = quickSms
                            )
                        }
                    )
                } else {
                    ActiveCallClayControls(
                        session = session,
                        isBridgeConnected = isBridgeConnected,
                        activeRecording = activeRecording,
                        showDtmfKeypad = showDtmfKeypad,
                        showAudioRouteSheet = showAudioRouteSheet,
                        onToggleDtmf = { showDtmfKeypad = !showDtmfKeypad },
                        onToggleAudioRouteSheet = { showAudioRouteSheet = !showAudioRouteSheet },
                        onSelectAudioRoute = { route ->
                            TelecomCallCoordinator.setAudioRoute(context, route)
                            showAudioRouteSheet = false
                        },
                        onToggleMute = { TelecomCallCoordinator.setMuted(context, !session.isMuted) },
                        onToggleRecord = { TelecomCallCoordinator.toggleRecordingForCurrentCall(context) },
                        onToggleHold = { TelecomCallCoordinator.toggleHold() },
                        onAddOrSwapCall = {
                            if (session.hasSecondaryHoldingCall) {
                                TelecomCallCoordinator.swapRealCalls()
                            } else {
                                addCallNumberDraft = ""
                                showAddCallDialog = true
                            }
                        },
                        onHandoverToJarvis = { TelecomCallCoordinator.handoverToJarvisAi(context) },
                        onEndCall = { TelecomCallCoordinator.rejectOrDisconnectCall(context, session.callId) }
                    )
                }
            }
        }
    }

    // Real Add Call Dialog (places genuine second cellular call via TelecomManager)
    if (showAddCallDialog) {
        AlertDialog(
            onDismissRequest = { showAddCallDialog = false },
            containerColor = palette.surface,
            title = {
                Text(
                    text = "Add Call",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter a phone number to place a second call while holding ${session.callerName}.",
                        fontFamily = PlusJakartaSansFamily,
                        fontSize = 13.sp,
                        color = palette.textSecondary
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .recessedClayWell(16.dp)
                            .padding(12.dp)
                    ) {
                        BasicTextField(
                            value = addCallNumberDraft,
                            onValueChange = { addCallNumberDraft = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 15.sp,
                                color = palette.textPrimary
                            ),
                            decorationBox = { inner ->
                                if (addCallNumberDraft.isEmpty()) {
                                    Text("Phone number", color = palette.textMuted)
                                }
                                inner()
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TactileClayPillButton(
                    text = "Call",
                    icon = Icons.Rounded.Call,
                    containerColor = palette.emerald,
                    contentColor = palette.onAccent,
                    onClick = {
                        val num = addCallNumberDraft.trim()
                        if (num.isNotEmpty()) {
                            showAddCallDialog = false
                            TelecomCallCoordinator.placeOutgoingCall(context, num, session.simSlot)
                        }
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showAddCallDialog = false }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun IncomingCallClayControls(
    session: ActiveCallSession,
    isBridgeConnected: Boolean,
    showQuickSmsSheet: Boolean,
    onToggleQuickSms: () -> Unit,
    onAnswerHuman: () -> Unit,
    onLetJarvisAnswer: () -> Unit,
    onDeclineCall: (String?) -> Unit
) {
    val context = LocalContext.current
    val palette = JarvisTheme.colors
    val repo = remember { PhoneDataRepository.getInstance(context) }
    val settings by repo.settings.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AnimatedVisibility(visible = showQuickSmsSheet) {
            SculptedClayCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 24.dp,
                contentPadding = PaddingValues(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Decline with Quick Response",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = palette.textPrimary
                    )
                    settings.quickResponses.forEach { reply ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .recessedClayWell(14.dp)
                                .clickable { onDeclineCall(reply) }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = reply,
                                fontFamily = PlusJakartaSansFamily,
                                fontSize = 13.sp,
                                color = palette.textPrimary
                            )
                        }
                    }
                }
            }
        }

        if (!session.isEmergencyBypass && isBridgeConnected) {
            val countdownSuffix = session.aiAutoAnswerCountdownSec?.let { " • ${it}s" }.orEmpty()
            TactileClayPillButton(
                text = "Let JARVIS Answer$countdownSuffix",
                icon = Icons.Rounded.RecordVoiceOver,
                containerColor = palette.terracottaSoft,
                contentColor = palette.terracottaDark,
                borderColor = palette.terracotta.copy(alpha = 0.55f),
                onClick = onLetJarvisAnswer,
                modifier = Modifier.fillMaxWidth(),
                testTag = "let_jarvis_answer_button"
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TactileClayPillButton(
                text = if (showQuickSmsSheet) "Hide Replies" else "Reply",
                icon = Icons.AutoMirrored.Rounded.Message,
                onClick = onToggleQuickSms
            )
            if (!session.isRingerSilenced) {
                TactileClayPillButton(
                    text = "Silence",
                    icon = Icons.Rounded.MicOff,
                    containerColor = palette.recessed,
                    onClick = {
                        TelecomCallCoordinator.silenceIncomingRinger(context, "Ringer silenced")
                    }
                )
            } else {
                ClayBadgePill(
                    text = "Ringer Silenced",
                    backgroundColor = palette.amberSoft,
                    textColor = palette.amberDark
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            TactileClayPillButton(
                text = "Decline",
                icon = Icons.Rounded.CallEnd,
                containerColor = palette.terracotta,
                contentColor = palette.onAccent,
                borderColor = palette.terracottaDark,
                onClick = { onDeclineCall(null) },
                modifier = Modifier
                    .weight(1f)
                    .height(56.dp),
                testTag = "incoming_decline_button"
            )

            TactileClayPillButton(
                text = "Answer",
                icon = Icons.Rounded.Call,
                containerColor = palette.emerald,
                contentColor = palette.onAccent,
                borderColor = palette.emeraldDark,
                onClick = onAnswerHuman,
                modifier = Modifier
                    .weight(1f)
                    .height(56.dp),
                testTag = "incoming_answer_button"
            )
        }
    }
}

@Composable
private fun ActiveCallClayControls(
    session: ActiveCallSession,
    isBridgeConnected: Boolean,
    activeRecording: ActiveRecordingSession?,
    showDtmfKeypad: Boolean,
    showAudioRouteSheet: Boolean,
    onToggleDtmf: () -> Unit,
    onToggleAudioRouteSheet: () -> Unit,
    onSelectAudioRoute: (AudioRouteMode) -> Unit,
    onToggleMute: () -> Unit,
    onToggleRecord: () -> Unit,
    onToggleHold: () -> Unit,
    onAddOrSwapCall: () -> Unit,
    onHandoverToJarvis: () -> Unit,
    onEndCall: () -> Unit
) {
    val context = LocalContext.current
    val palette = JarvisTheme.colors

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!session.isAiHandled && !session.isEmergencyBypass && isBridgeConnected) {
            TactileClayPillButton(
                text = "Transfer to JARVIS",
                icon = Icons.Rounded.RecordVoiceOver,
                containerColor = palette.terracottaSoft,
                contentColor = palette.terracottaDark,
                borderColor = palette.terracotta.copy(alpha = 0.55f),
                onClick = onHandoverToJarvis,
                modifier = Modifier.fillMaxWidth(),
                testTag = "handover_to_jarvis_button"
            )
        }

        AnimatedVisibility(visible = showAudioRouteSheet) {
            SculptedClayCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(12.dp)
            ) {
                val routes = session.supportedAudioRoutes.toList()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    routes.forEach { route ->
                        val selected = session.audioRoute == route
                        TactileClayPillButton(
                            text = route.label,
                            containerColor = if (selected) palette.terracotta else palette.surface,
                            contentColor = if (selected) palette.onAccent else palette.textPrimary,
                            onClick = { onSelectAudioRoute(route) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = showDtmfKeypad) {
            SculptedClayCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 26.dp,
                contentPadding = PaddingValues(14.dp)
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val keySize = if (maxWidth < 310.dp) 58.dp else 66.dp
                    val hGap = if (maxWidth < 310.dp) 14.dp else 20.dp
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (session.dtmfHistory.isNotEmpty()) {
                            Text(
                                text = session.dtmfHistory,
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                color = palette.textPrimary
                            )
                        }
                        val rows = listOf(
                            listOf('1' to "", '2' to "ABC", '3' to "DEF"),
                            listOf('4' to "GHI", '5' to "JKL", '6' to "MNO"),
                            listOf('7' to "PQRS", '8' to "TUV", '9' to "WXYZ"),
                            listOf('*' to "", '0' to "+", '#' to "")
                        )
                        rows.forEach { row ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(hGap),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                row.forEach { (digit, sub) ->
                                    TactileClayDialKey(
                                        digit = digit.toString(),
                                        letters = sub,
                                        keySize = keySize,
                                        onClick = { TelecomCallCoordinator.sendDtmfTone(digit, context) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        SculptedClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 28.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    InCallGridTile(
                        label = if (session.isMuted) "Muted" else "Mute",
                        icon = if (session.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        isActive = session.isMuted,
                        activeColor = palette.terracotta,
                        onClick = onToggleMute,
                        testTag = "incall_mute_button"
                    )
                    InCallGridTile(
                        label = "Keypad",
                        icon = Icons.Rounded.Dialpad,
                        isActive = showDtmfKeypad,
                        activeColor = palette.terracotta,
                        onClick = onToggleDtmf,
                        testTag = "incall_keypad_button"
                    )
                    InCallGridTile(
                        label = session.audioRoute.label,
                        icon = when (session.audioRoute) {
                            AudioRouteMode.SPEAKER -> Icons.AutoMirrored.Rounded.VolumeUp
                            AudioRouteMode.BLUETOOTH -> Icons.AutoMirrored.Rounded.BluetoothSearching
                            AudioRouteMode.WIRED_HEADSET -> Icons.Rounded.Headset
                            AudioRouteMode.EARPIECE -> Icons.Rounded.Hearing
                        },
                        isActive = session.audioRoute == AudioRouteMode.SPEAKER || session.audioRoute == AudioRouteMode.BLUETOOTH,
                        activeColor = palette.emerald,
                        onClick = onToggleAudioRouteSheet,
                        testTag = "incall_audio_route_button"
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    InCallGridTile(
                        label = if (activeRecording != null) "Stop Rec" else "Record",
                        icon = if (activeRecording != null) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                        isActive = activeRecording != null,
                        activeColor = palette.amber,
                        onClick = onToggleRecord,
                        testTag = "incall_record_button"
                    )
                    InCallGridTile(
                        label = if (session.isOnHold) "Resume" else "Hold",
                        icon = Icons.Rounded.Pause,
                        isActive = session.isOnHold,
                        activeColor = palette.amber,
                        onClick = onToggleHold,
                        testTag = "incall_hold_button"
                    )
                    InCallGridTile(
                        label = if (session.hasSecondaryHoldingCall) "Swap" else "Add Call",
                        icon = if (session.hasSecondaryHoldingCall) Icons.Rounded.SwapCalls else Icons.Rounded.PersonAdd,
                        isActive = session.hasSecondaryHoldingCall,
                        activeColor = palette.emerald,
                        onClick = onAddOrSwapCall,
                        testTag = "incall_add_swap_button"
                    )
                }
            }
        }

        TactileClayPillButton(
            text = "End Call",
            icon = Icons.Rounded.CallEnd,
            containerColor = palette.terracotta,
            contentColor = palette.onAccent,
            borderColor = palette.terracottaDark,
            onClick = onEndCall,
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
            testTag = "incall_end_call_button"
        )
    }
}

@Composable
private fun InCallGridTile(
    label: String,
    icon: ImageVector,
    isActive: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    testTag: String
) {
    val palette = JarvisTheme.colors
    val bgColor = if (isActive) activeColor else palette.recessed
    val iconColor = if (isActive) palette.onAccent else palette.textPrimary

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .width(84.dp)
            .testTag(testTag)
            .clickable { onClick() }
            .padding(vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(bgColor)
                .border(
                    0.9.dp,
                    if (isActive) activeColor else palette.border.copy(alpha = 0.78f),
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = iconColor,
                modifier = Modifier.size(23.dp)
            )
        }
        Text(
            text = label,
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            color = if (isActive) activeColor else palette.textPrimary
        )
    }
}
