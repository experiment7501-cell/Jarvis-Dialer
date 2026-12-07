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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.Message
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.FiberManualRecord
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.JarvisAmber
import com.example.ui.theme.JarvisAmberDark
import com.example.ui.theme.JarvisAmberSoft
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.JarvisEmeraldDark
import com.example.ui.theme.JarvisEmeraldSoft
import com.example.ui.theme.JarvisTerracotta
import com.example.ui.theme.JarvisTerracottaDark
import com.example.ui.theme.JarvisTerracottaSoft
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.PlusJakartaSansFamily
import com.example.ui.theme.SculptedClayBorder
import com.example.ui.theme.SculptedClayHighlight
import com.example.ui.theme.SculptedClaySurface
import com.example.ui.theme.WarmCottonCanvas
import com.example.ui.theme.WarmCottonRecessed
import com.example.ui.theme.WarmSlateCharcoal
import com.example.ui.theme.WarmUmberSecondary
import com.rupam.jarvis.phone.ui.AvatarClayMedallion
import com.rupam.jarvis.phone.ui.ClayBadgePill
import com.rupam.jarvis.phone.ui.SculptedClayCard
import com.rupam.jarvis.phone.ui.TactileClayDialKey
import com.rupam.jarvis.phone.ui.TactileClayPillButton
import com.rupam.jarvis.phone.ui.formatDurationSeconds
import com.rupam.jarvis.phone.ui.recessedClayWell

/**
 * 100% Native In-Call Activity styled in JARVIS Warm Cotton & Sculpted 3D Clay.
 * Launches in <150ms over lock screens (`showWhenLocked`, `turnScreenOn`) and manages
 * Proximity Sensor screen-off wake lock when speaking via Earpiece.
 */
class NativeInCallActivity : ComponentActivity() {

    private var proximityWakeLock: PowerManager.WakeLock? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenWindowFlags()
        initProximityWakeLock()
        enableEdgeToEdge()

        setContent {
            MyApplicationTheme {
                val activeCall by TelecomCallCoordinator.currentCall.collectAsStateWithLifecycle()
                val activeRecording by CallRecorderEngine.activeSession.collectAsStateWithLifecycle()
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
    isBridgeConnected: Boolean,
    onMinimizeToDialer: () -> Unit
) {
    val context = LocalContext.current
    var showDtmfKeypad by remember { mutableStateOf(false) }
    var showQuickSmsSheet by remember { mutableStateOf(false) }
    var showAudioRouteSheet by remember { mutableStateOf(false) }

    BackHandler { onMinimizeToDialer() }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = WarmCottonCanvas,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Section: Clean Status Pills + Breathing Ceramic Caller Medallion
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
                        text = "SIM ${session.simSlot} • HD Voice",
                        icon = Icons.Rounded.SimCard,
                        backgroundColor = SculptedClaySurface,
                        textColor = WarmSlateCharcoal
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
                            backgroundColor = JarvisAmberSoft,
                            textColor = JarvisAmberDark,
                            icon = Icons.Rounded.FiberManualRecord,
                            modifier = Modifier.alpha(pulseAlpha)
                        )
                    } else {
                        ClayBadgePill(
                            text = if (isBridgeConnected) "JARVIS Ready" else "Standalone",
                            backgroundColor = if (isBridgeConnected) JarvisEmeraldSoft else WarmCottonRecessed,
                            textColor = if (isBridgeConnected) JarvisEmeraldDark else WarmUmberSecondary,
                            icon = if (isBridgeConnected) Icons.Rounded.AutoAwesome else null
                        )
                    }
                }

                // Emergency Bypass Banner (112, 100, 101, 102, 108, 911)
                if (session.isEmergencyBypass) {
                    SculptedClayCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                        containerColor = JarvisTerracottaSoft,
                        borderColor = JarvisTerracotta,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = "Emergency Bypass",
                                tint = JarvisTerracottaDark
                            )
                            Column {
                                Text(
                                    text = "Emergency Call Bypass",
                                    fontFamily = PlusJakartaSansFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp,
                                    color = JarvisTerracottaDark
                                )
                                Text(
                                    text = "JARVIS automation disabled. Direct human connection active.",
                                    fontFamily = PlusJakartaSansFamily,
                                    fontSize = 11.5.sp,
                                    color = WarmSlateCharcoal
                                )
                            }
                        }
                    }
                }

                // Prominent "Tap to Take Over Call" Banner when JARVIS AI is active (Zero Emojis)
                if (session.state == CallLifecycleState.ACTIVE && session.isAiHandled && !session.isEmergencyBypass) {
                    SculptedClayCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tap_to_take_over_banner"),
                        cornerRadius = 24.dp,
                        containerColor = JarvisAmberSoft,
                        borderColor = JarvisAmber,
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
                                        .background(JarvisAmber),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Person,
                                        contentDescription = "Take Over Call",
                                        tint = WarmSlateCharcoal
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Tap to Take Over Call",
                                        fontFamily = PlusJakartaSansFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        color = WarmSlateCharcoal
                                    )
                                    Text(
                                        text = "JARVIS AI is speaking • Switches audio to Earpiece",
                                        fontFamily = PlusJakartaSansFamily,
                                        fontSize = 11.5.sp,
                                        color = JarvisAmberDark
                                    )
                                }
                            }
                            ClayBadgePill(
                                text = "Take Over",
                                backgroundColor = JarvisTerracotta,
                                textColor = SculptedClayHighlight
                            )
                        }
                    }
                }

                // Breathing Concentric Ceramic Halo + Caller Medallion
                Spacer(modifier = Modifier.height(6.dp))
                val shouldBreathe = session.state == CallLifecycleState.INCOMING_RINGING || session.isAiHandled
                val haloAccent = if (session.isAiHandled) JarvisTerracotta else JarvisEmerald
                val haloTransition = rememberInfiniteTransition(label = "caller_halo")
                val haloScale by haloTransition.animateFloat(
                    initialValue = 1.0f,
                    targetValue = if (shouldBreathe) 1.18f else 1.0f,
                    animationSpec = infiniteRepeatable(tween(1300), RepeatMode.Reverse),
                    label = "caller_halo_scale"
                )

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(126.dp)
                ) {
                    if (shouldBreathe) {
                        Box(
                            modifier = Modifier
                                .size(104.dp)
                                .scale(haloScale)
                                .clip(CircleShape)
                                .background(haloAccent.copy(alpha = 0.14f))
                        )
                    }
                    AvatarClayMedallion(
                        name = session.callerName,
                        size = 96.dp,
                        accentColor = haloAccent
                    )
                }

                Text(
                    text = session.callerName,
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 27.sp,
                    color = WarmSlateCharcoal,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = session.phoneNumber,
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.5.sp,
                    color = WarmUmberSecondary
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
                        color = if (session.isOnHold) JarvisAmberDark else WarmSlateCharcoal
                    )
                }

                if (!session.aiStatusBanner.isNullOrBlank()) {
                    Text(
                        text = session.aiStatusBanner,
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        color = if (session.isAiHandled) JarvisTerracottaDark else WarmUmberSecondary,
                        textAlign = TextAlign.Center
                    )
                }

                // Secondary Holding Line Pill (Swap / Merge)
                if (session.hasSecondaryHoldingCall) {
                    SculptedClayCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                        containerColor = WarmCottonRecessed,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = if (session.isConferenceMerged) "Conference Active" else "On Hold: ${session.secondaryCallerName}",
                                    fontFamily = PlusJakartaSansFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = WarmSlateCharcoal
                                )
                                Text(
                                    text = session.secondaryPhoneNumber.orEmpty(),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    color = WarmUmberSecondary
                                )
                            }
                            if (!session.isConferenceMerged) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TactileClayPillButton(
                                        text = "Swap",
                                        icon = Icons.Rounded.SwapCalls,
                                        onClick = { TelecomCallCoordinator.addOrSwapSecondaryCall(context) }
                                    )
                                    TactileClayPillButton(
                                        text = "Merge",
                                        icon = Icons.AutoMirrored.Rounded.CallMerge,
                                        containerColor = JarvisEmeraldSoft,
                                        contentColor = JarvisEmeraldDark,
                                        onClick = { TelecomCallCoordinator.mergeConferenceCall() }
                                    )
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
                    onAddOrSwapCall = { TelecomCallCoordinator.addOrSwapSecondaryCall(context) },
                    onHandoverToJarvis = { TelecomCallCoordinator.handoverToJarvisAi(context) },
                    onEndCall = { TelecomCallCoordinator.rejectOrDisconnectCall(context, session.callId) }
                )
            }
        }
    }
}

@Composable
private fun IncomingCallClayControls(
    session: ActiveCallSession,
    showQuickSmsSheet: Boolean,
    onToggleQuickSms: () -> Unit,
    onAnswerHuman: () -> Unit,
    onLetJarvisAnswer: () -> Unit,
    onDeclineCall: (String?) -> Unit
) {
    val context = LocalContext.current
    val repo = remember { com.rupam.jarvis.phone.data.PhoneDataRepository.getInstance(context) }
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
                        color = WarmSlateCharcoal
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
                                color = WarmSlateCharcoal
                            )
                        }
                    }
                }
            }
        }

        if (!session.isEmergencyBypass) {
            val countdownSuffix = session.aiAutoAnswerCountdownSec?.let { " • ${it}s" }.orEmpty()
            TactileClayPillButton(
                text = "Let JARVIS Answer$countdownSuffix",
                icon = Icons.Rounded.AutoAwesome,
                containerColor = JarvisTerracottaSoft,
                contentColor = JarvisTerracottaDark,
                borderColor = JarvisTerracotta.copy(alpha = 0.55f),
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
                    containerColor = WarmCottonRecessed,
                    onClick = {
                        TelecomCallCoordinator.silenceIncomingRinger(context, "Ringer silenced")
                    }
                )
            } else {
                ClayBadgePill(
                    text = "Ringer Silenced",
                    backgroundColor = JarvisAmberSoft,
                    textColor = JarvisAmberDark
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
                containerColor = JarvisTerracotta,
                contentColor = SculptedClayHighlight,
                borderColor = JarvisTerracottaDark,
                onClick = { onDeclineCall(null) },
                modifier = Modifier
                    .weight(1f)
                    .height(56.dp),
                testTag = "incoming_decline_button"
            )

            TactileClayPillButton(
                text = "Answer",
                icon = Icons.Rounded.Call,
                containerColor = JarvisEmerald,
                contentColor = SculptedClayHighlight,
                borderColor = JarvisEmeraldDark,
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
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!session.isAiHandled && !session.isEmergencyBypass) {
            TactileClayPillButton(
                text = "Handover to JARVIS AI",
                icon = Icons.Rounded.AutoAwesome,
                containerColor = JarvisTerracottaSoft,
                contentColor = JarvisTerracottaDark,
                borderColor = JarvisTerracotta.copy(alpha = 0.55f),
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AudioRouteMode.entries.forEach { route ->
                        val selected = session.audioRoute == route
                        TactileClayPillButton(
                            text = route.label,
                            containerColor = if (selected) JarvisTerracotta else SculptedClaySurface,
                            contentColor = if (selected) SculptedClayHighlight else WarmSlateCharcoal,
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
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (session.dtmfHistory.isNotEmpty()) {
                        Text(
                            text = session.dtmfHistory,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = WarmSlateCharcoal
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
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            row.forEach { (digit, sub) ->
                                TactileClayDialKey(
                                    digit = digit.toString(),
                                    letters = sub,
                                    onClick = { TelecomCallCoordinator.sendDtmfTone(digit) }
                                )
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
                        activeColor = JarvisTerracotta,
                        onClick = onToggleMute,
                        testTag = "incall_mute_button"
                    )
                    InCallGridTile(
                        label = "Keypad",
                        icon = Icons.Rounded.Dialpad,
                        isActive = showDtmfKeypad,
                        activeColor = JarvisTerracotta,
                        onClick = onToggleDtmf,
                        testTag = "incall_keypad_button"
                    )
                    InCallGridTile(
                        label = session.audioRoute.label,
                        icon = when (session.audioRoute) {
                            AudioRouteMode.SPEAKER -> Icons.AutoMirrored.Rounded.VolumeUp
                            AudioRouteMode.BLUETOOTH -> Icons.AutoMirrored.Rounded.BluetoothSearching
                            AudioRouteMode.EARPIECE -> Icons.Rounded.Hearing
                        },
                        isActive = session.audioRoute == AudioRouteMode.SPEAKER,
                        activeColor = JarvisEmerald,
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
                        activeColor = JarvisAmber,
                        onClick = onToggleRecord,
                        testTag = "incall_record_button"
                    )
                    InCallGridTile(
                        label = if (session.isOnHold) "Resume" else "Hold",
                        icon = Icons.Rounded.Pause,
                        isActive = session.isOnHold,
                        activeColor = JarvisAmber,
                        onClick = onToggleHold,
                        testTag = "incall_hold_button"
                    )
                    InCallGridTile(
                        label = if (session.hasSecondaryHoldingCall) "Swap" else "Add Call",
                        icon = if (session.hasSecondaryHoldingCall) Icons.Rounded.SwapCalls else Icons.Rounded.PersonAdd,
                        isActive = session.hasSecondaryHoldingCall,
                        activeColor = JarvisEmerald,
                        onClick = onAddOrSwapCall,
                        testTag = "incall_add_swap_button"
                    )
                }
            }
        }

        TactileClayPillButton(
            text = "End Call",
            icon = Icons.Rounded.CallEnd,
            containerColor = JarvisTerracotta,
            contentColor = SculptedClayHighlight,
            borderColor = JarvisTerracottaDark,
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
    val bgColor = if (isActive) activeColor else WarmCottonRecessed
    val iconColor = if (isActive) SculptedClayHighlight else WarmSlateCharcoal

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .width(88.dp)
            .testTag(testTag)
            .clickable { onClick() }
            .padding(vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(bgColor)
                .border(
                    0.9.dp,
                    if (isActive) activeColor else SculptedClayBorder.copy(alpha = 0.75f),
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = iconColor,
                modifier = Modifier.size(24.dp)
            )
        }
        Text(
            text = label,
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            color = if (isActive) activeColor else WarmSlateCharcoal
        )
    }
}
