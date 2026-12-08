package com.rupam.jarvis.phone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.util.Log
import androidx.core.content.ContextCompat
import com.rupam.jarvis.phone.data.CallerIdAnnouncementMode
import com.rupam.jarvis.phone.data.PhoneDataRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.IdentityHashMap
import java.util.Locale

enum class AudioRouteMode(val label: String, val telecomRoute: Int) {
    EARPIECE("Earpiece", CallAudioState.ROUTE_EARPIECE),
    WIRED_HEADSET("Headset", CallAudioState.ROUTE_WIRED_HEADSET),
    SPEAKER("Speaker", CallAudioState.ROUTE_SPEAKER),
    BLUETOOTH("Bluetooth", CallAudioState.ROUTE_BLUETOOTH)
}

sealed class CallPlacementResult {
    data class Placed(val callId: String) : CallPlacementResult()
    data object RequiresDefaultDialer : CallPlacementResult()
    data object RequiresCallPermission : CallPlacementResult()
    data object EmergencyRoutedToSystemDialer : CallPlacementResult()
    data class Failed(val reason: String) : CallPlacementResult()
}

data class ActiveCallSession(
    val callId: String,
    val phoneNumber: String,
    val callerName: String,
    val simSlot: Int = 1,
    val carrierLabel: String = "",
    val isIncoming: Boolean = false,
    val state: CallLifecycleState = CallLifecycleState.DIALING_OUTGOING,
    val isEmergencyBypass: Boolean = false,
    val isAiHandled: Boolean = false,
    val callingMode: JarvisCallingMode = JarvisCallingMode.FULL_AI_ASSISTANT,
    val isRingerSilenced: Boolean = false,
    val aiAutoAnswerCountdownSec: Int? = null,
    val aiStatusBanner: String? = null,
    val isMuted: Boolean = false,
    val isOnHold: Boolean = false,
    val hasSecondaryHoldingCall: Boolean = false,
    val secondaryCallId: String? = null,
    val secondaryCallerName: String? = null,
    val secondaryPhoneNumber: String? = null,
    val canConferenceMerge: Boolean = false,
    val isConferenceMerged: Boolean = false,
    val audioRoute: AudioRouteMode = AudioRouteMode.EARPIECE,
    val preAiAudioRoute: AudioRouteMode = AudioRouteMode.EARPIECE,
    val supportedAudioRoutes: Set<AudioRouteMode> = setOf(AudioRouteMode.EARPIECE, AudioRouteMode.SPEAKER),
    val connectedAtMs: Long? = null,
    val elapsedSec: Int = 0,
    val dtmfHistory: String = ""
)

/**
 * Production Android Telecom Coordinator (Zero Simulated Calls / Zero Fake Timers).
 * - Synchronized with `CallSessionRegistry` + 2s Active-Call Reconciliation Watchdog
 * - Zero-Contention Audio Policy: defers Dialer recorder while RINGING or when
 *   `FULL_AI_ASSISTANT` owns the call, and executes `<150ms` manual Take Over
 *   with pre-AI Bluetooth/Earpiece restoration and 150ms mic-release settle guard.
 */
object TelecomCallCoordinator {
    private const val TAG = "TelecomCoordinator"
    const val AI_HANDOFF_SETTLE_MS = 150L

    val EMERGENCY_NUMBERS = setOf("112", "100", "101", "102", "108", "911")

    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    private var callTimerJob: Job? = null
    private var autoAnswerFailsafeJob: Job? = null
    private var provisionalBindJob: Job? = null
    private var postTakeoverRecordJob: Job? = null
    private var watchdogJob: Job? = null
    private var toneGenerator: ToneGenerator? = null

    private var ttsEngine: TextToSpeech? = null
    private var isTtsReady = false
    private var sensorManager: SensorManager? = null
    private var flipListenerRegistered = false
    private var sawFaceUpDuringRing = false
    private var lastAiRouteChangeElapsedMs = 0L

    var activeInCallService: JarvisInCallService? = null
    private val nativeCalls = LinkedHashMap<String, Call>()
    private val callToDeterministicId = IdentityHashMap<Call, String>()

    private val _currentCall = MutableStateFlow<ActiveCallSession?>(null)
    val currentCall: StateFlow<ActiveCallSession?> = _currentCall.asStateFlow()

    private val _lastQuickReplyToast = MutableStateFlow<String?>(null)
    val lastQuickReplyToast: StateFlow<String?> = _lastQuickReplyToast.asStateFlow()

    // ========================================================================
    // Pure Unit-Testable Decision Policies (Phase 3)
    // ========================================================================

    fun shouldAutoAnswerOnRing(
        isEmergency: Boolean,
        isBridgeConnected: Boolean,
        autoAnswerEnabled: Boolean,
        callingMode: JarvisCallingMode
    ): Boolean {
        return !isEmergency &&
            isBridgeConnected &&
            autoAnswerEnabled &&
            callingMode == JarvisCallingMode.FULL_AI_ASSISTANT
    }

    /**
     * Zero-Contention Recorder Policy:
     * When `FULL_AI_ASSISTANT` actively owns a call (`isAiHandled == true`), Jarvis-Dialer MUST
     * defer microphone capture to `com.jarvis.assistant`'s Phase 3 dual-track WAV pipeline.
     * Dialer only records Direct human calls (via `AUTO_ALL_CALLS` or manual tap).
     */
    fun shouldDialerRecordActiveCall(
        recordingMode: RecordingMode,
        isAiHandled: Boolean,
        callingMode: JarvisCallingMode,
        isManualTrigger: Boolean = false
    ): Boolean {
        if (isAiHandled && callingMode == JarvisCallingMode.FULL_AI_ASSISTANT) {
            return false
        }
        if (isManualTrigger) return true
        return recordingMode == RecordingMode.AUTO_ALL_CALLS
    }

    fun resolveRestoredHumanRoute(
        preAiAudioRoute: AudioRouteMode,
        supportedRoutes: Set<AudioRouteMode>
    ): AudioRouteMode {
        if (AudioRouteMode.BLUETOOTH in supportedRoutes) return AudioRouteMode.BLUETOOTH
        if (AudioRouteMode.WIRED_HEADSET in supportedRoutes) return AudioRouteMode.WIRED_HEADSET
        if (preAiAudioRoute != AudioRouteMode.SPEAKER && preAiAudioRoute in supportedRoutes) {
            return preAiAudioRoute
        }
        return AudioRouteMode.EARPIECE
    }

    // ========================================================================
    // Deterministic ID & Live Reconciliation
    // ========================================================================

    @Synchronized
    fun getOrCreateCallId(call: Call): String {
        callToDeterministicId[call]?.let { return it }
        val details = call.details
        val number = details?.handle?.schemeSpecificPart.orEmpty()
        val creationMs = details?.creationTimeMillis?.takeIf { it > 0L } ?: System.currentTimeMillis()
        val stateInt = extractTelecomState(call)
        val isIncoming = stateInt == Call.STATE_RINGING ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                details?.callDirection == Call.Details.DIRECTION_INCOMING)
        val id = CallSessionRegistry.computeDeterministicCallId(
            identityHash = System.identityHashCode(call),
            phoneNumber = number,
            creationTimeMs = creationMs,
            isIncoming = isIncoming
        )
        callToDeterministicId[call] = id
        return id
    }

    fun hasLiveTelecomCall(): Boolean {
        val anyLiveNative = nativeCalls.values.any { call ->
            CallNotificationDecisionEngine.isLiveCallState(extractTelecomState(call))
        }
        if (anyLiveNative) return true
        val cur = _currentCall.value
        return cur != null &&
            cur.state != CallLifecycleState.DISCONNECTED &&
            cur.state != CallLifecycleState.IDLE
    }

    fun startReconciliationWatchdog(context: Context) {
        if (watchdogJob?.isActive == true) return
        val appContext = context.applicationContext
        watchdogJob = scope.launch {
            while (isActive) {
                delay(CallSessionRegistry.WATCHDOG_INTERVAL_MS)
                val service = activeInCallService
                val cur = _currentCall.value
                if (!CallSessionRegistry.hasAnyActiveEntries() && cur == null && nativeCalls.isEmpty()) {
                    watchdogJob = null
                    break
                }
                if (service != null) {
                    val liveSystemIds = service.snapshotLiveSystemCallIds()
                    reconcileCallsWithSystem(appContext, liveSystemIds)
                }
            }
        }
    }

    fun reconcileCallsWithSystem(context: Context, liveSystemCallIds: Set<String>) {
        val orphanedEntries = CallSessionRegistry.reconcileAgainstLiveCallIds(liveSystemCallIds)
        val iterator = nativeCalls.entries.iterator()
        while (iterator.hasNext()) {
            val (id, call) = iterator.next()
            val state = extractTelecomState(call)
            if (!liveSystemCallIds.contains(id) || state == Call.STATE_DISCONNECTED) {
                iterator.remove()
                callToDeterministicId.remove(call)
            }
        }

        for (orphan in orphanedEntries) {
            JarvisBridgeService.appendLog(
                "FAILSAFE",
                "Watchdog cleared ghost session ${orphan.callId} (dur=${orphan.computeDurationSec()}s)"
            )
            val cur = _currentCall.value
            if (cur != null && cur.callId == orphan.callId) {
                finalizeAndClearCallSession(context, cur, orphan.disconnectInfo)
            } else {
                JarvisBridgeService.notifyCallEnded(
                    callId = orphan.callId,
                    phoneNumber = orphan.phoneNumber,
                    callerName = orphan.callerName,
                    isAiHandled = orphan.isAiHandled,
                    disconnectInfo = orphan.disconnectInfo,
                    durationSec = orphan.computeDurationSec()
                )
            }
        }

        val current = _currentCall.value
        if (current != null &&
            !current.callId.startsWith("pending_") &&
            !liveSystemCallIds.contains(current.callId)
        ) {
            JarvisBridgeService.appendLog(
                "FAILSAFE",
                "Watchdog evicted stale UI session ${current.callId}"
            )
            finalizeAndClearCallSession(context, current, CallDisconnectInfo())
        }

        if (liveSystemCallIds.isEmpty() && _currentCall.value == null) {
            JarvisInCallService.dismissCallNotification(context)
        }
    }

    fun onInCallServiceUnbound(context: Context) {
        provisionalBindJob?.cancel()
        postTakeoverRecordJob?.cancel()
        watchdogJob?.cancel()
        nativeCalls.clear()
        callToDeterministicId.clear()
        CallSessionRegistry.clearAll()
        val cur = _currentCall.value
        if (cur != null) {
            finalizeAndClearCallSession(context, cur, CallDisconnectInfo())
        } else {
            JarvisInCallService.dismissCallNotification(context)
        }
    }

    private val flipToSilenceSensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            event ?: return
            if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
            val z = event.values.getOrNull(2) ?: return
            if (z > 3.0f) {
                sawFaceUpDuringRing = true
            } else if (sawFaceUpDuringRing && z < -8.0f) {
                silenceIncomingRinger(reason = "Flip to Silence engaged")
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    fun isEmergencyNumber(phoneNumber: String): Boolean {
        val clean = phoneNumber.filter { it.isDigit() }
        return EMERGENCY_NUMBERS.contains(clean) || EMERGENCY_NUMBERS.contains(phoneNumber.trim())
    }

    fun isDefaultDialer(context: Context): Boolean {
        return try {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            tm?.defaultDialerPackage == context.packageName
        } catch (_: Exception) {
            false
        }
    }

    fun updateCallingMode(context: Context, mode: JarvisCallingMode) {
        PhoneDataRepository.getInstance(context).updateSettings { it.copy(jarvisCallingMode = mode) }
        val cur = _currentCall.value ?: return
        val nextCur = cur.copy(callingMode = mode)
        _currentCall.value = nextCur
        CallSessionRegistry.markAiHandled(cur.callId, cur.isAiHandled, mode)

        if (mode == JarvisCallingMode.SMART_DIAL_AND_ANNOUNCE &&
            cur.state == CallLifecycleState.INCOMING_RINGING
        ) {
            autoAnswerFailsafeJob?.cancel()
            _currentCall.value = nextCur.copy(
                aiAutoAnswerCountdownSec = null,
                aiStatusBanner = "Smart Dial & Announce — Ringing for Human Answer"
            )
        } else if (cur.isAiHandled && mode == JarvisCallingMode.FULL_AI_ASSISTANT) {
            // Ensure Dialer relinquishes local recorder immediately if assistant took full control
            if (CallRecorderEngine.activeSession.value?.callId == cur.callId) {
                CallRecorderEngine.stopRecording(context, wasAiHandledOverride = true)
            }
        }
    }

    fun silenceIncomingRinger(context: Context? = null, reason: String = "Ringer silenced") {
        val cur = _currentCall.value ?: return
        if (cur.state != CallLifecycleState.INCOMING_RINGING || cur.isRingerSilenced) return
        try {
            ttsEngine?.stop()
            if (context != null) {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                    @Suppress("DEPRECATION")
                    tm?.silenceRinger()
                }
            }
        } catch (_: Exception) {}
        _currentCall.value = cur.copy(
            isRingerSilenced = true,
            aiStatusBanner = reason
        )
        unregisterFlipToSilenceSensor()
    }

    private fun registerFlipToSilenceSensorIfEnabled(context: Context) {
        val settings = PhoneDataRepository.getInstance(context).settings.value
        if (!settings.flipToSilenceEnabled) return
        try {
            val sm = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
            val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
            sensorManager = sm
            sawFaceUpDuringRing = false
            sm.registerListener(flipToSilenceSensorListener, accel, SensorManager.SENSOR_DELAY_NORMAL)
            flipListenerRegistered = true
        } catch (_: Exception) {}
    }

    private fun unregisterFlipToSilenceSensor() {
        if (flipListenerRegistered) {
            try {
                sensorManager?.unregisterListener(flipToSilenceSensorListener)
            } catch (_: Exception) {}
            flipListenerRegistered = false
        }
    }

    private fun announceCallerIdIfEnabled(context: Context, callerName: String) {
        val settings = PhoneDataRepository.getInstance(context).settings.value
        val mode = settings.callerIdAnnouncementMode
        if (mode == CallerIdAnnouncementMode.NEVER) return

        if (mode == CallerIdAnnouncementMode.HEADSET_ONLY) {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val hasHeadset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && am != null) {
                am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { dev ->
                    dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                        dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
                }
            } else {
                @Suppress("DEPRECATION")
                am?.isWiredHeadsetOn == true || am?.isBluetoothA2dpOn == true || am?.isBluetoothScoOn == true
            }
            if (!hasHeadset) return
        }

        val phrase = "Incoming call from $callerName"
        try {
            if (ttsEngine == null) {
                ttsEngine = TextToSpeech(context.applicationContext) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        isTtsReady = true
                        ttsEngine?.language = Locale.getDefault()
                        ttsEngine?.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, "jarvis_caller_id")
                    }
                }
            } else if (isTtsReady) {
                ttsEngine?.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, "jarvis_caller_id")
            }
        } catch (_: Exception) {}
    }

    private fun vibrateOnCallEventIfEnabled(context: Context) {
        val settings = PhoneDataRepository.getInstance(context).settings.value
        if (!settings.vibrateOnAnswerAndEnd) return
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(45L)
            }
        } catch (_: Exception) {}
    }

    fun placeOutgoingCall(
        context: Context,
        phoneNumber: String,
        simSlot: Int = 1
    ): CallPlacementResult {
        val cleanNumber = phoneNumber.trim()
        if (cleanNumber.isEmpty()) return CallPlacementResult.Failed("Phone number is empty.")

        val emergency = isEmergencyNumber(cleanNumber)

        if (!isDefaultDialer(context)) {
            if (emergency) {
                return try {
                    val dialIntent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", cleanNumber, null)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(dialIntent)
                    CallPlacementResult.EmergencyRoutedToSystemDialer
                } catch (e: Exception) {
                    CallPlacementResult.Failed(e.message ?: "Unable to launch emergency dialer.")
                }
            }
            return CallPlacementResult.RequiresDefaultDialer
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            return CallPlacementResult.RequiresCallPermission
        }

        return try {
            val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                ?: return CallPlacementResult.Failed("Telecom service unavailable on this device.")

            DeviceTelephonyController.refresh(context)
            val uri = Uri.fromParts("tel", cleanNumber, null)
            val extras = Bundle()
            DeviceTelephonyController.resolvePhoneAccountHandle(simSlot)?.let { handle ->
                extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
            }
            telecomManager.placeCall(uri, extras)

            val pendingCallId = "pending_${System.currentTimeMillis()}"
            val carrierLabel = DeviceTelephonyController.profile.value.labelForSlot(simSlot)
            val settings = PhoneDataRepository.getInstance(context).settings.value

            if (_currentCall.value == null) {
                val now = System.currentTimeMillis()
                _currentCall.value = ActiveCallSession(
                    callId = pendingCallId,
                    phoneNumber = cleanNumber,
                    callerName = cleanNumber,
                    simSlot = simSlot,
                    carrierLabel = carrierLabel,
                    isIncoming = false,
                    state = CallLifecycleState.DIALING_OUTGOING,
                    isEmergencyBypass = emergency,
                    callingMode = settings.jarvisCallingMode,
                    aiStatusBanner = if (emergency) "Emergency Bypass — Direct Human Connection" else "Connecting cellular line..."
                )
                CallSessionRegistry.registerOrUpdate(
                    CallRegistryEntry(
                        callId = pendingCallId,
                        phoneNumber = cleanNumber,
                        callerName = cleanNumber,
                        simSlot = simSlot,
                        carrierLabel = carrierLabel,
                        isIncoming = false,
                        state = CallLifecycleState.DIALING_OUTGOING,
                        createdAtMs = now,
                        callingMode = settings.jarvisCallingMode,
                        isProvisional = true
                    )
                )
                startReconciliationWatchdog(context)

                scope.launch {
                    val resolvedName = PhoneDataRepository.getInstance(context).resolveCallerName(cleanNumber)
                    val cur = _currentCall.value
                    if (cur != null && cur.callId == pendingCallId) {
                        _currentCall.value = cur.copy(callerName = resolvedName)
                    }
                }
                provisionalBindJob?.cancel()
                provisionalBindJob = scope.launch {
                    delay(CallSessionRegistry.PROVISIONAL_STALE_TIMEOUT_MS)
                    val cur = _currentCall.value
                    if (cur != null && cur.callId == pendingCallId && nativeCalls.isEmpty()) {
                        CallSessionRegistry.remove(pendingCallId)
                        _currentCall.value = null
                        JarvisInCallService.dismissCallNotification(context)
                    }
                }
            }

            launchNativeInCallActivity(context)
            CallPlacementResult.Placed(pendingCallId)
        } catch (_: SecurityException) {
            CallPlacementResult.RequiresCallPermission
        } catch (e: Exception) {
            Log.e(TAG, "TelecomManager.placeCall failed: ${e.message}")
            CallPlacementResult.Failed(e.message ?: "Failed to place cellular call.")
        }
    }

    fun onSystemTelecomCallAdded(context: Context, call: Call) {
        provisionalBindJob?.cancel()
        val callId = getOrCreateCallId(call)
        nativeCalls[callId] = call
        val stateInt = extractTelecomState(call)
        val handleNumber = call.details?.handle?.schemeSpecificPart?.ifBlank { "Private Number" } ?: "Private Number"
        val initialDisplayName = call.details?.callerDisplayName?.takeIf { it.isNotBlank() } ?: handleNumber
        val emergency = isEmergencyNumber(handleNumber)
        val repo = PhoneDataRepository.getInstance(context)
        val settings = repo.settings.value
        val detectedSlot = resolveSimSlotForCall(call)
        val carrierLabel = DeviceTelephonyController.profile.value.labelForSlot(detectedSlot)
        val isIncomingDirection = stateInt == Call.STATE_RINGING ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                call.details?.callDirection == Call.Details.DIRECTION_INCOMING)

        val existing = _currentCall.value
        val isReplacingProvisional = existing != null && existing.callId.startsWith("pending_")
        if (isReplacingProvisional && existing != null) {
            CallSessionRegistry.remove(existing.callId)
        }

        if (existing != null && !isReplacingProvisional && existing.callId != callId && stateInt != Call.STATE_RINGING) {
            CallSessionRegistry.registerOrUpdate(
                CallRegistryEntry(
                    callId = callId,
                    phoneNumber = handleNumber,
                    callerName = initialDisplayName,
                    simSlot = detectedSlot,
                    carrierLabel = carrierLabel,
                    isIncoming = isIncomingDirection,
                    state = mapTelecomState(stateInt),
                    createdAtMs = call.details?.creationTimeMillis ?: System.currentTimeMillis(),
                    callingMode = settings.jarvisCallingMode
                )
            )
            refreshMultiCallState(context)
            launchNativeInCallActivity(context)
            startReconciliationWatchdog(context)
            return
        }

        val initialName = if (isReplacingProvisional && existing?.callerName?.isNotBlank() == true) {
            existing.callerName
        } else {
            initialDisplayName
        }

        if (stateInt == Call.STATE_RINGING) {
            val bridgeConnected = JarvisBridgeService.isBridgeConnected.value
            val shouldAutoAnswer = shouldAutoAnswerOnRing(
                isEmergency = emergency,
                isBridgeConnected = bridgeConnected,
                autoAnswerEnabled = settings.autoAnswerEnabled,
                callingMode = settings.jarvisCallingMode
            )

            // STRICT SINGLE-OWNER POLICY: NEVER open AudioRecord/MediaRecorder during RINGING
            CallSessionRegistry.registerOrUpdate(
                CallRegistryEntry(
                    callId = callId,
                    phoneNumber = handleNumber,
                    callerName = initialName,
                    simSlot = detectedSlot,
                    carrierLabel = carrierLabel,
                    isIncoming = true,
                    state = CallLifecycleState.INCOMING_RINGING,
                    createdAtMs = call.details?.creationTimeMillis ?: System.currentTimeMillis(),
                    callingMode = settings.jarvisCallingMode
                )
            )

            _currentCall.value = ActiveCallSession(
                callId = callId,
                phoneNumber = handleNumber,
                callerName = initialName,
                simSlot = detectedSlot,
                carrierLabel = carrierLabel,
                isIncoming = true,
                state = CallLifecycleState.INCOMING_RINGING,
                isEmergencyBypass = emergency,
                isAiHandled = false,
                callingMode = settings.jarvisCallingMode,
                aiAutoAnswerCountdownSec = if (shouldAutoAnswer) settings.autoAnswerDelaySec else null,
                aiStatusBanner = when {
                    emergency -> "Emergency number — Direct Human Connection"
                    settings.jarvisCallingMode == JarvisCallingMode.SMART_DIAL_AND_ANNOUNCE && bridgeConnected ->
                        "Smart Dial & Announce — JARVIS Announcing Caller"
                    shouldAutoAnswer -> "JARVIS Failsafe Handshake in ${settings.autoAnswerDelaySec}s..."
                    else -> null
                }
            )

            registerFlipToSilenceSensorIfEnabled(context)
            launchNativeInCallActivity(context)
            startReconciliationWatchdog(context)

            if (shouldAutoAnswer) {
                startAutoAnswerFailsafeCoroutine(context, callId, handleNumber, settings.autoAnswerDelaySec)
            }

            scope.launch {
                val resolvedName = call.details?.callerDisplayName?.takeIf { it.isNotBlank() }
                    ?: repo.resolveCallerName(handleNumber)
                val cur = _currentCall.value
                if (cur != null && cur.callId == callId) {
                    _currentCall.value = cur.copy(callerName = resolvedName)
                    JarvisInCallService.refreshCallNotification()
                }
                announceCallerIdIfEnabled(context, resolvedName)
                JarvisBridgeService.notifyIncomingCall(callId, handleNumber, resolvedName)
            }
        } else {
            val lifecycleState = mapTelecomState(stateInt)
            val connectTime = call.details?.connectTimeMillis?.takeIf { it > 0L }
                ?: if (lifecycleState == CallLifecycleState.ACTIVE) System.currentTimeMillis() else null

            CallSessionRegistry.registerOrUpdate(
                CallRegistryEntry(
                    callId = callId,
                    phoneNumber = handleNumber,
                    callerName = initialName,
                    simSlot = detectedSlot,
                    carrierLabel = carrierLabel,
                    isIncoming = isIncomingDirection,
                    state = lifecycleState,
                    createdAtMs = call.details?.creationTimeMillis ?: System.currentTimeMillis(),
                    connectedAtMs = connectTime,
                    callingMode = settings.jarvisCallingMode
                )
            )

            _currentCall.value = ActiveCallSession(
                callId = callId,
                phoneNumber = handleNumber,
                callerName = initialName,
                simSlot = detectedSlot,
                carrierLabel = carrierLabel,
                isIncoming = isIncomingDirection,
                state = lifecycleState,
                isEmergencyBypass = emergency,
                isAiHandled = if (isReplacingProvisional) (existing?.isAiHandled == true) else false,
                callingMode = settings.jarvisCallingMode,
                aiStatusBanner = if (emergency) "Emergency Bypass — Direct Human Connection" else null,
                connectedAtMs = connectTime
            )
            launchNativeInCallActivity(context)
            startReconciliationWatchdog(context)
            JarvisBridgeService.notifyCallStateChanged(callId, lifecycleState.name, handleNumber, false)
            if (lifecycleState == CallLifecycleState.ACTIVE) {
                onCallBecameActive(context, callId)
            }

            scope.launch {
                val resolvedName = call.details?.callerDisplayName?.takeIf { it.isNotBlank() }
                    ?: repo.resolveCallerName(handleNumber)
                val cur = _currentCall.value
                if (cur != null && cur.callId == callId && cur.callerName != resolvedName) {
                    _currentCall.value = cur.copy(callerName = resolvedName)
                    JarvisInCallService.refreshCallNotification()
                }
            }
        }
        refreshMultiCallState(context)
    }

    fun onSystemTelecomCallUpdated(context: Context, call: Call, stateInt: Int) {
        provisionalBindJob?.cancel()
        val callId = getOrCreateCallId(call)
        if (stateInt == Call.STATE_DISCONNECTED) {
            onSystemTelecomCallRemoved(context, call)
            return
        }
        nativeCalls[callId] = call
        val mappedState = mapTelecomState(stateInt)
        val telecomConnectMs = call.details?.connectTimeMillis?.takeIf { it > 0L }

        CallSessionRegistry.transitionState(
            callId = callId,
            targetState = mappedState
        )

        val cur = _currentCall.value
        if (cur == null || cur.callId.startsWith("pending_")) {
            onSystemTelecomCallAdded(context, call)
            return
        }

        if (cur.callId != callId) {
            refreshMultiCallState(context)
            return
        }

        val wasActive = cur.connectedAtMs != null
        val isNowActive = mappedState == CallLifecycleState.ACTIVE
        val isNowHolding = mappedState == CallLifecycleState.HOLDING
        val resolvedConnectMs = when {
            telecomConnectMs != null -> telecomConnectMs
            isNowActive && !wasActive -> System.currentTimeMillis()
            else -> cur.connectedAtMs
        }

        _currentCall.value = cur.copy(
            state = mappedState,
            isOnHold = isNowHolding,
            connectedAtMs = resolvedConnectMs,
            aiAutoAnswerCountdownSec = if (isNowActive) null else cur.aiAutoAnswerCountdownSec,
            aiStatusBanner = if (mappedState == CallLifecycleState.DISCONNECTING) "Ending call..." else cur.aiStatusBanner
        )

        if (mappedState == CallLifecycleState.DISCONNECTING) {
            JarvisBridgeService.notifyCallStateChanged(callId, "DISCONNECTING", cur.phoneNumber, cur.isAiHandled)
        } else if (isNowActive && !wasActive) {
            autoAnswerFailsafeJob?.cancel()
            unregisterFlipToSilenceSensor()
            try {
                ttsEngine?.stop()
            } catch (_: Exception) {}
            vibrateOnCallEventIfEnabled(context)
            onCallBecameActive(context, callId)
        }

        refreshMultiCallState(context)
        JarvisInCallService.refreshCallNotification()
    }

    fun onSystemTelecomCallRemoved(context: Context, call: Call) {
        provisionalBindJob?.cancel()
        val callId = getOrCreateCallId(call)
        val disconnectInfo = CallSessionRegistry.extractDisconnectInfo(call)
        val regRemoved = CallSessionRegistry.remove(callId)
        nativeCalls.remove(callId)
        callToDeterministicId.remove(call)

        val cur = _currentCall.value
        if (cur == null) {
            if (regRemoved != null) {
                JarvisBridgeService.notifyCallEnded(
                    callId = regRemoved.callId,
                    phoneNumber = regRemoved.phoneNumber,
                    callerName = regRemoved.callerName,
                    isAiHandled = regRemoved.isAiHandled,
                    disconnectInfo = disconnectInfo,
                    durationSec = regRemoved.computeDurationSec()
                )
            }
            if (nativeCalls.isEmpty()) {
                JarvisInCallService.dismissCallNotification(context)
            }
            return
        }

        if (cur.callId == callId || cur.callId.startsWith("pending_") || nativeCalls.isEmpty()) {
            finalizeAndClearCallSession(context, cur, disconnectInfo)
            val nextRemaining = nativeCalls.values.firstOrNull {
                CallNotificationDecisionEngine.isLiveCallState(extractTelecomState(it))
            }
            if (nextRemaining != null) {
                onSystemTelecomCallAdded(context, nextRemaining)
            } else {
                nativeCalls.clear()
                callToDeterministicId.clear()
                JarvisInCallService.dismissCallNotification(context)
            }
        } else {
            // Secondary call disconnected while primary remained live
            if (regRemoved != null) {
                JarvisBridgeService.notifyCallEnded(
                    callId = regRemoved.callId,
                    phoneNumber = regRemoved.phoneNumber,
                    callerName = regRemoved.callerName,
                    isAiHandled = regRemoved.isAiHandled,
                    disconnectInfo = disconnectInfo,
                    durationSec = regRemoved.computeDurationSec()
                )
            }
            refreshMultiCallState(context)
            JarvisInCallService.refreshCallNotification()
        }
    }

    /**
     * One-way synchronization of real Telecom `CallAudioState` into UI state (never loops back).
     * Records user's pre-AI Bluetooth/Wired/Earpiece route so Take Over restores it accurately.
     */
    fun syncAudioStateFromTelecom(audioState: CallAudioState) {
        val cur = _currentCall.value ?: return
        val activeRoute = when (audioState.route) {
            CallAudioState.ROUTE_SPEAKER -> AudioRouteMode.SPEAKER
            CallAudioState.ROUTE_BLUETOOTH -> AudioRouteMode.BLUETOOTH
            CallAudioState.ROUTE_WIRED_HEADSET -> AudioRouteMode.WIRED_HEADSET
            else -> AudioRouteMode.EARPIECE
        }
        val mask = audioState.supportedRouteMask
        val supported = buildSet {
            if ((mask and CallAudioState.ROUTE_EARPIECE) != 0) add(AudioRouteMode.EARPIECE)
            if ((mask and CallAudioState.ROUTE_WIRED_HEADSET) != 0) add(AudioRouteMode.WIRED_HEADSET)
            if ((mask and CallAudioState.ROUTE_SPEAKER) != 0) add(AudioRouteMode.SPEAKER)
            if ((mask and CallAudioState.ROUTE_BLUETOOTH) != 0) add(AudioRouteMode.BLUETOOTH)
            if (isEmpty()) {
                add(AudioRouteMode.EARPIECE)
                add(AudioRouteMode.SPEAKER)
            }
        }
        val nextPreAiRoute = if (!cur.isAiHandled && activeRoute != AudioRouteMode.SPEAKER) {
            activeRoute
        } else if (cur.preAiAudioRoute !in supported) {
            resolveRestoredHumanRoute(cur.preAiAudioRoute, supported)
        } else {
            cur.preAiAudioRoute
        }
        _currentCall.value = cur.copy(
            isMuted = audioState.isMuted,
            audioRoute = activeRoute,
            preAiAudioRoute = nextPreAiRoute,
            supportedAudioRoutes = supported
        )
    }

    private fun startAutoAnswerFailsafeCoroutine(
        context: Context,
        callId: String,
        phoneNumber: String,
        delaySec: Int
    ) {
        autoAnswerFailsafeJob?.cancel()
        autoAnswerFailsafeJob = scope.launch {
            for (remaining in delaySec downTo 1) {
                val cur = _currentCall.value
                if (cur == null ||
                    cur.callId != callId ||
                    cur.state != CallLifecycleState.INCOMING_RINGING ||
                    cur.callingMode == JarvisCallingMode.SMART_DIAL_AND_ANNOUNCE
                ) {
                    return@launch
                }
                _currentCall.value = cur.copy(
                    aiAutoAnswerCountdownSec = remaining,
                    aiStatusBanner = "JARVIS Auto-Answer Failsafe in ${remaining}s..."
                )
                delay(1000L)
            }

            val cur = _currentCall.value
            if (cur == null ||
                cur.callId != callId ||
                cur.state != CallLifecycleState.INCOMING_RINGING ||
                cur.callingMode == JarvisCallingMode.SMART_DIAL_AND_ANNOUNCE
            ) {
                return@launch
            }

            _currentCall.value = cur.copy(
                aiAutoAnswerCountdownSec = 0,
                aiStatusBanner = "Checking JARVIS AI readiness..."
            )

            val isReady = JarvisBridgeService.checkAiReadyWithTimeout(
                callId = callId,
                phoneNumber = phoneNumber,
                timeoutMs = 800L
            )

            val afterCheck = _currentCall.value
            if (afterCheck == null ||
                afterCheck.callId != callId ||
                afterCheck.state != CallLifecycleState.INCOMING_RINGING ||
                afterCheck.callingMode == JarvisCallingMode.SMART_DIAL_AND_ANNOUNCE
            ) {
                return@launch
            }

            if (isReady) {
                answerCall(context, callId, enableSpeaker = true, answeredByJarvisAi = true)
            } else {
                _currentCall.value = afterCheck.copy(
                    aiAutoAnswerCountdownSec = null,
                    aiStatusBanner = "JARVIS AI Standby — Ringing for Human Answer"
                )
            }
        }
    }

    fun answerCall(
        context: Context,
        callId: String? = null,
        enableSpeaker: Boolean = false,
        answeredByJarvisAi: Boolean = false
    ): Boolean {
        autoAnswerFailsafeJob?.cancel()
        unregisterFlipToSilenceSensor()
        try {
            ttsEngine?.stop()
        } catch (_: Exception) {}

        val cur = _currentCall.value ?: return false
        if (callId != null && cur.callId != callId && nativeCalls.size > 1) return false
        val nativeCall = nativeCalls[cur.callId] ?: nativeCalls.values.firstOrNull() ?: return false

        val isAi = if (cur.isEmergencyBypass) false else answeredByJarvisAi
        val targetRoute = if (enableSpeaker || isAi) {
            AudioRouteMode.SPEAKER
        } else {
            resolveRestoredHumanRoute(cur.preAiAudioRoute, cur.supportedAudioRoutes)
        }

        // If AI takes the call, ensure Dialer never holds AudioRecord open
        if (isAi && cur.callingMode == JarvisCallingMode.FULL_AI_ASSISTANT &&
            CallRecorderEngine.activeSession.value != null
        ) {
            CallRecorderEngine.stopRecording(context, wasAiHandledOverride = false)
        }

        CallSessionRegistry.markAiHandled(cur.callId, isAi, cur.callingMode)
        _currentCall.value = cur.copy(
            isAiHandled = isAi,
            aiAutoAnswerCountdownSec = null,
            aiStatusBanner = if (isAi) "JARVIS AI Answering on Speakerphone..." else null
        )

        try {
            nativeCall.answer(VideoProfile.STATE_AUDIO_ONLY)
            applyAiAudioRouteWithSettleGuard(context, targetRoute, forceIfAlready = false)
            if (isAi) {
                if (!JarvisBridgeService.isBridgeConnected.value) {
                    JarvisBridgeService.broadcastDiscoveryPing(context)
                }
                JarvisBridgeService.notifyAiHandoverRequested(cur.callId, cur.phoneNumber, cur.callerName)
            }
            JarvisInCallService.refreshCallNotification()
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to answer Telecom call: ${e.message}")
            return false
        }
    }

    private fun onCallBecameActive(context: Context, callId: String) {
        val cur = _currentCall.value ?: return
        if (cur.callId != callId) return

        val effectiveAi = if (cur.isEmergencyBypass) false else cur.isAiHandled
        _currentCall.value = cur.copy(
            aiStatusBanner = when {
                cur.isEmergencyBypass -> "Emergency Bypass — Direct Human Audio"
                effectiveAi && cur.callingMode == JarvisCallingMode.FULL_AI_ASSISTANT ->
                    "JARVIS AI Active • Dual-Track Audio Managed by JARVIS"
                effectiveAi -> "JARVIS Announce Active"
                else -> null
            }
        )

        startCallDurationTimer(callId)

        val settings = PhoneDataRepository.getInstance(context).settings.value
        val shouldRecordInDialer = shouldDialerRecordActiveCall(
            recordingMode = settings.recordingMode,
            isAiHandled = effectiveAi,
            callingMode = cur.callingMode,
            isManualTrigger = false
        )

        if (shouldRecordInDialer && CallRecorderEngine.activeSession.value == null) {
            CallRecorderEngine.startRecording(
                context = context,
                callId = cur.callId,
                callerName = cur.callerName,
                phoneNumber = cur.phoneNumber,
                callType = if (cur.isIncoming) "INCOMING" else "OUTGOING",
                aiHandled = effectiveAi,
                format = settings.recordingFormat,
                simSlot = cur.simSlot
            )
        }

        JarvisBridgeService.notifyCallStateChanged(
            callId = cur.callId,
            state = "ACTIVE",
            phoneNumber = cur.phoneNumber,
            isAiHandled = effectiveAi
        )
        JarvisInCallService.refreshCallNotification()
    }

    fun handoverToJarvisAi(context: Context) {
        val cur = _currentCall.value ?: return
        if (cur.isEmergencyBypass) return
        postTakeoverRecordJob?.cancel()

        // Zero-Contention Rule: if Dialer was recording directly, release mic before handing call to FULL_AI_ASSISTANT
        if (cur.callingMode == JarvisCallingMode.FULL_AI_ASSISTANT &&
            CallRecorderEngine.activeSession.value != null
        ) {
            CallRecorderEngine.stopRecording(context, wasAiHandledOverride = true)
        }

        applyAiAudioRouteWithSettleGuard(context, AudioRouteMode.SPEAKER, forceIfAlready = false)

        val bridgeLinked = JarvisBridgeService.isBridgeConnected.value
        if (!bridgeLinked) {
            JarvisBridgeService.broadcastDiscoveryPing(context)
        }

        CallSessionRegistry.markAiHandled(cur.callId, true, cur.callingMode)
        _currentCall.value = cur.copy(
            isAiHandled = true,
            audioRoute = AudioRouteMode.SPEAKER,
            aiStatusBanner = if (bridgeLinked) {
                "JARVIS AI Active — Handling Call on Speaker"
            } else {
                "JARVIS AI Mode Active (Speakerphone) — Wake Signal Sent"
            }
        )

        JarvisBridgeService.notifyAiHandoverRequested(cur.callId, cur.phoneNumber, cur.callerName)
        JarvisBridgeService.notifyCallStateChanged(cur.callId, "ACTIVE_AI_HANDOVER", cur.phoneNumber, true)
        JarvisInCallService.refreshCallNotification()
    }

    /**
     * `<150ms` Manual Take Over (triggered by Dialer button OR AIDL/Broadcast `AI_TAKEOVER`).
     * Notifies `com.jarvis.assistant` immediately, restores pre-AI Bluetooth/Wired/Earpiece route
     * cleanly without fighting speakerphone, and respects user Auto-Record settings AFTER the 150ms
     * mic release window completes.
     */
    fun userManualTakeoverFromAi(context: Context, requestedCallId: String? = null): Boolean {
        val cur = _currentCall.value ?: return false
        if (!requestedCallId.isNullOrBlank() && cur.callId != requestedCallId) {
            JarvisBridgeService.appendLog(
                "FAILSAFE",
                "Ignored stale takeover for $requestedCallId (active=${cur.callId})"
            )
            return false
        }

        val restoredRoute = resolveRestoredHumanRoute(cur.preAiAudioRoute, cur.supportedAudioRoutes)
        CallSessionRegistry.markAiHandled(cur.callId, false, cur.callingMode)

        _currentCall.value = cur.copy(
            isAiHandled = false,
            audioRoute = restoredRoute,
            aiStatusBanner = "Human Control Restored • Switched to ${restoredRoute.label}"
        )

        // 1. Immediately command JARVIS AI Assistant to drop mic / audio capture (`<150ms` target)
        JarvisBridgeService.notifyUserManualTakeover(cur.callId)
        JarvisBridgeService.notifyCallStateChanged(cur.callId, "ACTIVE_HUMAN_TAKEOVER", cur.phoneNumber, false)

        // 2. Restore user's pre-AI route cleanly (Bluetooth -> Headset -> Earpiece)
        setAudioRoute(context, restoredRoute)
        JarvisInCallService.refreshCallNotification()

        // 3. Respect user Auto-Record setting ONLY AFTER 150ms mic-release handoff completes
        postTakeoverRecordJob?.cancel()
        val targetCallId = cur.callId
        postTakeoverRecordJob = scope.launch {
            delay(AI_HANDOFF_SETTLE_MS)
            val latest = _currentCall.value ?: return@launch
            if (latest.callId != targetCallId || latest.isAiHandled) return@launch
            if (latest.state != CallLifecycleState.ACTIVE) return@launch

            val settings = PhoneDataRepository.getInstance(context).settings.value
            val shouldRecordHumanCall = shouldDialerRecordActiveCall(
                recordingMode = settings.recordingMode,
                isAiHandled = false,
                callingMode = latest.callingMode,
                isManualTrigger = false
            )
            if (shouldRecordHumanCall && CallRecorderEngine.activeSession.value == null) {
                CallRecorderEngine.startRecording(
                    context = context,
                    callId = latest.callId,
                    callerName = latest.callerName,
                    phoneNumber = latest.phoneNumber,
                    callType = if (latest.isIncoming) "INCOMING" else "OUTGOING",
                    aiHandled = false,
                    format = settings.recordingFormat,
                    simSlot = latest.simSlot
                )
            }
        }
        return true
    }

    fun rejectOrDisconnectCall(
        context: Context,
        callId: String? = null,
        quickSmsReply: String? = null,
        enforceCallIdMatch: Boolean = false
    ): Boolean {
        provisionalBindJob?.cancel()
        val cur = _currentCall.value
        if (cur == null) {
            if (enforceCallIdMatch && !callId.isNullOrBlank()) {
                val matchedCall = nativeCalls[callId] ?: return false
                try {
                    matchedCall.disconnect()
                } catch (_: Exception) {}
                nativeCalls.remove(callId)
                CallSessionRegistry.remove(callId)
                if (nativeCalls.isEmpty()) JarvisInCallService.dismissCallNotification(context)
                return true
            }
            val strayCall = nativeCalls.values.firstOrNull()
            if (strayCall != null) {
                try {
                    strayCall.disconnect()
                } catch (_: Exception) {}
                nativeCalls.clear()
                callToDeterministicId.clear()
            }
            CallSessionRegistry.clearAll()
            JarvisInCallService.dismissCallNotification(context)
            return strayCall != null
        }

        if (enforceCallIdMatch && !callId.isNullOrBlank() && cur.callId != callId) {
            val secondaryTarget = nativeCalls[callId]
            if (secondaryTarget == null) {
                JarvisBridgeService.appendLog(
                    "FAILSAFE",
                    "Ignored stale endCall($callId); current call is ${cur.callId}"
                )
                return false
            }
        }

        if (!callId.isNullOrBlank() &&
            cur.callId != callId &&
            !cur.callId.startsWith("pending_") &&
            nativeCalls.containsKey(callId)
        ) {
            val targetCall = nativeCalls[callId]
            if (targetCall != null) {
                try {
                    targetCall.disconnect()
                } catch (_: Exception) {
                    nativeCalls.remove(callId)
                }
                return true
            }
        }

        if (!quickSmsReply.isNullOrBlank()) {
            _lastQuickReplyToast.value = "Quick Reply to ${cur.callerName}: \"$quickSmsReply\""
            sendQuickSmsIntentIfPossible(context, cur.phoneNumber, quickSmsReply)
        }

        val nativeCall = nativeCalls[cur.callId] ?: nativeCalls.values.firstOrNull()
        if (nativeCall != null) {
            CallSessionRegistry.transitionState(cur.callId, CallLifecycleState.DISCONNECTING)
            _currentCall.value = cur.copy(
                state = CallLifecycleState.DISCONNECTING,
                aiStatusBanner = "Disconnecting..."
            )
            try {
                if (cur.state == CallLifecycleState.INCOMING_RINGING) {
                    nativeCall.reject(!quickSmsReply.isNullOrBlank(), quickSmsReply)
                } else {
                    nativeCall.disconnect()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Telecom disconnect error: ${e.message}")
                nativeCalls.remove(cur.callId)
                CallSessionRegistry.remove(cur.callId)
                finalizeAndClearCallSession(context, cur, CallDisconnectInfo())
            }
        } else {
            CallSessionRegistry.remove(cur.callId)
            finalizeAndClearCallSession(context, cur, CallDisconnectInfo())
        }
        return true
    }

    private fun finalizeAndClearCallSession(
        context: Context,
        cur: ActiveCallSession,
        disconnectInfo: CallDisconnectInfo
    ) {
        provisionalBindJob?.cancel()
        autoAnswerFailsafeJob?.cancel()
        postTakeoverRecordJob?.cancel()
        callTimerJob?.cancel()
        unregisterFlipToSilenceSensor()
        try {
            ttsEngine?.stop()
        } catch (_: Exception) {}

        vibrateOnCallEventIfEnabled(context)
        val completedRecording = CallRecorderEngine.stopRecording(context, wasAiHandledOverride = cur.isAiHandled)

        val finalType = when {
            cur.state == CallLifecycleState.INCOMING_RINGING -> "REJECTED"
            cur.isIncoming -> "INCOMING"
            else -> "OUTGOING"
        }

        val exactDurationSec = cur.connectedAtMs?.let { anchor ->
            ((System.currentTimeMillis() - anchor) / 1000L).toInt().coerceAtLeast(cur.elapsedSec)
        } ?: cur.elapsedSec

        scope.launch {
            PhoneDataRepository.getInstance(context).recordCallLogEntry(
                callId = cur.callId,
                callerName = cur.callerName,
                phoneNumber = cur.phoneNumber,
                durationSec = exactDurationSec,
                callType = finalType,
                simSlot = cur.simSlot,
                aiHandled = cur.isAiHandled,
                recordingId = completedRecording?.id
            )
        }

        // Triple-Guard Teardown broadcast + AIDL callback
        JarvisBridgeService.notifyCallEnded(
            callId = cur.callId,
            phoneNumber = cur.phoneNumber,
            callerName = cur.callerName,
            isAiHandled = cur.isAiHandled,
            disconnectInfo = disconnectInfo,
            durationSec = exactDurationSec
        )

        if (_currentCall.value?.callId == cur.callId) {
            _currentCall.value = null
        }

        val anyRemainingLive = nativeCalls.values.any {
            CallNotificationDecisionEngine.isLiveCallState(extractTelecomState(it))
        }
        if (!anyRemainingLive) {
            JarvisInCallService.dismissCallNotification(context)
        }
    }

    fun setMuted(context: Context, muted: Boolean): Boolean {
        val cur = _currentCall.value ?: return false
        try {
            activeInCallService?.setMuted(muted)
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            audioManager?.isMicrophoneMute = muted
        } catch (_: Exception) {}
        _currentCall.value = cur.copy(isMuted = muted)
        return true
    }

    private fun applyAiAudioRouteWithSettleGuard(
        context: Context,
        route: AudioRouteMode,
        forceIfAlready: Boolean
    ) {
        val cur = _currentCall.value
        val nowElapsed = SystemClock.elapsedRealtime()
        if (!forceIfAlready && cur?.audioRoute == route) {
            return
        }
        if (!forceIfAlready && (nowElapsed - lastAiRouteChangeElapsedMs) < AI_HANDOFF_SETTLE_MS) {
            return
        }
        lastAiRouteChangeElapsedMs = nowElapsed
        setAudioRoute(context, route)
    }

    fun setAudioRoute(context: Context, route: AudioRouteMode): Boolean {
        val cur = _currentCall.value
        if (cur?.audioRoute == route) return true
        try {
            @Suppress("DEPRECATION")
            activeInCallService?.setAudioRoute(route.telecomRoute)
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager != null) {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = (route == AudioRouteMode.SPEAKER)
            }
        } catch (_: Exception) {}
        if (cur != null) {
            val nextPreAi = if (!cur.isAiHandled && route != AudioRouteMode.SPEAKER) route else cur.preAiAudioRoute
            _currentCall.value = cur.copy(
                audioRoute = route,
                preAiAudioRoute = nextPreAi
            )
        }
        return true
    }

    fun toggleHold(): Boolean {
        val cur = _currentCall.value ?: return false
        val nativeCall = nativeCalls[cur.callId] ?: return false
        val nextHold = !cur.isOnHold
        return try {
            if (nextHold) nativeCall.hold() else nativeCall.unhold()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun swapRealCalls(): Boolean {
        val cur = _currentCall.value ?: return false
        val primary = nativeCalls[cur.callId] ?: return false
        val secondaryId = cur.secondaryCallId ?: return false
        val secondary = nativeCalls[secondaryId] ?: return false
        return try {
            primary.hold()
            secondary.unhold()
            _currentCall.value = cur.copy(
                callId = secondaryId,
                callerName = cur.secondaryCallerName ?: cur.secondaryPhoneNumber.orEmpty(),
                phoneNumber = cur.secondaryPhoneNumber.orEmpty(),
                secondaryCallId = cur.callId,
                secondaryCallerName = cur.callerName,
                secondaryPhoneNumber = cur.phoneNumber,
                isOnHold = false,
                state = CallLifecycleState.ACTIVE
            )
            true
        } catch (_: Exception) {
            false
        }
    }

    fun mergeConferenceCall(): Boolean {
        val cur = _currentCall.value ?: return false
        val primary = nativeCalls[cur.callId] ?: return false
        val secondaryId = cur.secondaryCallId ?: return false
        val secondary = nativeCalls[secondaryId] ?: return false
        return try {
            primary.conference(secondary)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun refreshMultiCallState(context: Context) {
        val cur = _currentCall.value ?: return
        val primaryCall = nativeCalls[cur.callId]
        val otherEntry = nativeCalls.entries.firstOrNull { it.key != cur.callId }

        if (otherEntry == null) {
            val isConf = primaryCall?.children?.isNotEmpty() == true
            _currentCall.value = cur.copy(
                hasSecondaryHoldingCall = false,
                secondaryCallId = null,
                secondaryCallerName = null,
                secondaryPhoneNumber = null,
                canConferenceMerge = false,
                isConferenceMerged = isConf
            )
            return
        }

        val secCall = otherEntry.value
        val secNum = secCall.details?.handle?.schemeSpecificPart?.ifBlank { "Line 2" } ?: "Line 2"
        val canMerge = primaryCall?.conferenceableCalls?.contains(secCall) == true

        scope.launch {
            val secName = secCall.details?.callerDisplayName?.takeIf { it.isNotBlank() }
                ?: PhoneDataRepository.getInstance(context).resolveCallerName(secNum)
            val latest = _currentCall.value ?: return@launch
            _currentCall.value = latest.copy(
                hasSecondaryHoldingCall = true,
                secondaryCallId = otherEntry.key,
                secondaryCallerName = secName,
                secondaryPhoneNumber = secNum,
                canConferenceMerge = canMerge
            )
        }
    }

    fun sendDtmfTone(digit: Char, context: Context? = null) {
        val cur = _currentCall.value
        if (cur != null) {
            nativeCalls[cur.callId]?.playDtmfTone(digit)
            nativeCalls[cur.callId]?.stopDtmfTone()
            _currentCall.value = cur.copy(dtmfHistory = (cur.dtmfHistory + digit).takeLast(16))
        }
        playLocalDtmfFeedback(digit, context)
    }

    fun playLocalDtmfFeedback(digit: Char, context: Context? = null) {
        if (context != null) {
            val playTones = PhoneDataRepository.getInstance(context).settings.value.playKeypadTones
            if (!playTones) return
        }
        val toneType = when (digit) {
            '0' -> ToneGenerator.TONE_DTMF_0
            '1' -> ToneGenerator.TONE_DTMF_1
            '2' -> ToneGenerator.TONE_DTMF_2
            '3' -> ToneGenerator.TONE_DTMF_3
            '4' -> ToneGenerator.TONE_DTMF_4
            '5' -> ToneGenerator.TONE_DTMF_5
            '6' -> ToneGenerator.TONE_DTMF_6
            '7' -> ToneGenerator.TONE_DTMF_7
            '8' -> ToneGenerator.TONE_DTMF_8
            '9' -> ToneGenerator.TONE_DTMF_9
            '*' -> ToneGenerator.TONE_DTMF_S
            '#' -> ToneGenerator.TONE_DTMF_P
            else -> ToneGenerator.TONE_DTMF_1
        }
        try {
            if (toneGenerator == null) {
                toneGenerator = ToneGenerator(AudioManager.STREAM_DTMF, 70)
            }
            toneGenerator?.startTone(toneType, 95)
        } catch (_: Exception) {}
    }

    fun toggleRecordingForCurrentCall(context: Context): Boolean {
        val cur = _currentCall.value ?: return false
        val settings = PhoneDataRepository.getInstance(context).settings.value
        if (cur.isAiHandled && cur.callingMode == JarvisCallingMode.FULL_AI_ASSISTANT) {
            return false
        }
        val activeRec = CallRecorderEngine.activeSession.value
        return if (activeRec != null) {
            CallRecorderEngine.stopRecording(context, wasAiHandledOverride = cur.isAiHandled)
            false
        } else {
            CallRecorderEngine.startRecording(
                context = context,
                callId = cur.callId,
                callerName = cur.callerName,
                phoneNumber = cur.phoneNumber,
                callType = if (cur.isIncoming) "INCOMING" else "OUTGOING",
                aiHandled = cur.isAiHandled,
                format = settings.recordingFormat,
                simSlot = cur.simSlot
            )
        }
    }

    fun buildActiveCallStateJson(): String {
        val cur = _currentCall.value
        val rec = CallRecorderEngine.activeSession.value
        val obj = JSONObject()
        if (cur == null || cur.state == CallLifecycleState.DISCONNECTED || cur.state == CallLifecycleState.IDLE) {
            obj.put("hasActiveCall", false)
            obj.put("state", "IDLE")
            obj.put("callId", "")
        } else {
            val liveElapsed = cur.connectedAtMs?.let { anchor ->
                ((System.currentTimeMillis() - anchor) / 1000L).toInt().coerceAtLeast(cur.elapsedSec)
            } ?: cur.elapsedSec
            obj.put("hasActiveCall", true)
            obj.put("callId", cur.callId)
            obj.put("phoneNumber", cur.phoneNumber)
            obj.put("callerName", cur.callerName)
            obj.put("simSlot", cur.simSlot)
            obj.put("carrierLabel", cur.carrierLabel)
            obj.put("state", cur.state.name)
            obj.put("callingMode", cur.callingMode.wireValue)
            obj.put("isIncoming", cur.isIncoming)
            obj.put("isAiHandled", cur.isAiHandled)
            obj.put("isEmergencyBypass", cur.isEmergencyBypass)
            obj.put("isRingerSilenced", cur.isRingerSilenced)
            obj.put("isMuted", cur.isMuted)
            obj.put("isOnHold", cur.isOnHold)
            obj.put("audioRoute", cur.audioRoute.name)
            obj.put("connectedAtMs", cur.connectedAtMs ?: 0L)
            obj.put("elapsedSec", liveElapsed)
            obj.put("isRecording", rec != null)
            obj.put("recordingFilePath", rec?.file?.absolutePath ?: "")
        }
        return obj.toString()
    }

    private fun extractTelecomState(call: Call): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            call.details.state
        } else {
            @Suppress("DEPRECATION")
            call.state
        }
    }

    private fun mapTelecomState(state: Int): CallLifecycleState {
        return when (state) {
            Call.STATE_RINGING -> CallLifecycleState.INCOMING_RINGING
            Call.STATE_DIALING, Call.STATE_CONNECTING -> CallLifecycleState.DIALING_OUTGOING
            Call.STATE_ACTIVE -> CallLifecycleState.ACTIVE
            Call.STATE_HOLDING -> CallLifecycleState.HOLDING
            Call.STATE_DISCONNECTING -> CallLifecycleState.DISCONNECTING
            Call.STATE_DISCONNECTED -> CallLifecycleState.DISCONNECTED
            else -> CallLifecycleState.DIALING_OUTGOING
        }
    }

    private fun resolveSimSlotForCall(call: Call): Int {
        val handle = call.details?.accountHandle ?: return 1
        val slots = DeviceTelephonyController.profile.value.simSlots
        slots.find { it.accountHandle == handle }?.let { return it.slotNumber }
        val handleId = handle.id.orEmpty()
        slots.find { handleId.contains(it.subscriptionId.toString()) }?.let { return it.slotNumber }
        return 1
    }

    private fun startCallDurationTimer(callId: String) {
        callTimerJob?.cancel()
        callTimerJob = scope.launch {
            while (isActive) {
                delay(1000L)
                val cur = _currentCall.value ?: break
                if (cur.callId != callId) break
                val startMs = cur.connectedAtMs ?: System.currentTimeMillis()
                val elapsed = ((System.currentTimeMillis() - startMs) / 1000L).toInt().coerceAtLeast(1)
                _currentCall.value = cur.copy(elapsedSec = elapsed)
            }
        }
    }

    private fun sendQuickSmsIntentIfPossible(context: Context, phoneNumber: String, message: String) {
        try {
            val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phoneNumber")).apply {
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (smsIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(smsIntent)
            }
        } catch (_: Exception) {}
    }

    fun launchNativeInCallActivity(context: Context) {
        try {
            val intent = Intent(context, NativeInCallActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch NativeInCallActivity: ${e.message}")
        }
    }
}
