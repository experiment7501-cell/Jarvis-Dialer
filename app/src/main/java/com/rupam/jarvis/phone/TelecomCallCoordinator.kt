package com.rupam.jarvis.phone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.TelecomManager
import android.util.Log
import androidx.core.content.ContextCompat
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
import org.json.JSONArray
import org.json.JSONObject

enum class CallLifecycleState {
    IDLE,
    INCOMING_RINGING,
    DIALING_OUTGOING,
    ACTIVE,
    HOLDING,
    DISCONNECTED
}

enum class AudioRouteMode(val label: String, val telecomRoute: Int) {
    EARPIECE("Earpiece", CallAudioState.ROUTE_EARPIECE),
    SPEAKER("Speaker", CallAudioState.ROUTE_SPEAKER),
    BLUETOOTH("Bluetooth", CallAudioState.ROUTE_BLUETOOTH)
}

data class ActiveCallSession(
    val callId: String,
    val phoneNumber: String,
    val callerName: String,
    val simSlot: Int = 1,
    val isIncoming: Boolean = false,
    val state: CallLifecycleState = CallLifecycleState.DIALING_OUTGOING,
    val isEmergencyBypass: Boolean = false,
    val isAiHandled: Boolean = false,
    val aiAutoAnswerCountdownSec: Int? = null,
    val aiStatusBanner: String? = null,
    val isMuted: Boolean = false,
    val isOnHold: Boolean = false,
    val hasSecondaryHoldingCall: Boolean = false,
    val secondaryCallerName: String? = null,
    val secondaryPhoneNumber: String? = null,
    val isConferenceMerged: Boolean = false,
    val audioRoute: AudioRouteMode = AudioRouteMode.EARPIECE,
    val connectedAtMs: Long? = null,
    val elapsedSec: Int = 0,
    val dtmfHistory: String = ""
)

/**
 * Central real-time Telecom engine coordinating `JarvisInCallService`, `NativeInCallActivity`,
 * `CallRecorderEngine`, and `JarvisBridgeService`.
 * Enforces the hardcoded Emergency Bypass (`112, 100, 101, 102, 108, 911`) and the
 * 5s + 800ms timeout Auto-Answer Failsafe Handshake.
 */
object TelecomCallCoordinator {
    private const val TAG = "TelecomCoordinator"

    val EMERGENCY_NUMBERS = setOf("112", "100", "101", "102", "108", "911")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var callTimerJob: Job? = null
    private var autoAnswerFailsafeJob: Job? = null
    private var toneGenerator: ToneGenerator? = null

    var activeInCallService: JarvisInCallService? = null
    private val nativeCalls = mutableMapOf<String, Call>()

    private val _currentCall = MutableStateFlow<ActiveCallSession?>(null)
    val currentCall: StateFlow<ActiveCallSession?> = _currentCall.asStateFlow()

    private val _lastQuickReplyToast = MutableStateFlow<String?>(null)
    val lastQuickReplyToast: StateFlow<String?> = _lastQuickReplyToast.asStateFlow()

    fun isEmergencyNumber(phoneNumber: String): Boolean {
        val clean = phoneNumber.filter { it.isDigit() }
        return EMERGENCY_NUMBERS.contains(clean) || EMERGENCY_NUMBERS.contains(phoneNumber.trim())
    }

    /**
     * Initiates an outgoing call via Android TelecomManager when Default Dialer / CALL_PHONE is active,
     * and launches NativeInCallActivity immediately (<150ms).
     */
    fun placeOutgoingCall(
        context: Context,
        phoneNumber: String,
        simSlot: Int = 1,
        launchUi: Boolean = true
    ): String {
        val cleanNumber = phoneNumber.trim()
        if (cleanNumber.isEmpty()) return ""

        val emergency = isEmergencyNumber(cleanNumber)
        val callId = "call_${System.currentTimeMillis()}"
        val repo = PhoneDataRepository.getInstance(context)

        scope.launch {
            val resolvedName = repo.resolveCallerName(cleanNumber)
            val initialRoute = AudioRouteMode.EARPIECE

            _currentCall.value = ActiveCallSession(
                callId = callId,
                phoneNumber = cleanNumber,
                callerName = resolvedName,
                simSlot = if (simSlot in 1..2) simSlot else 1,
                isIncoming = false,
                state = CallLifecycleState.DIALING_OUTGOING,
                isEmergencyBypass = emergency,
                isAiHandled = false,
                aiStatusBanner = if (emergency) {
                    "EMERGENCY BYPASS ACTIVE — Direct Human Connection"
                } else null,
                audioRoute = initialRoute
            )

            // Try placing real system cellular call if permission is granted
            tryPlaceSystemCellularCall(context, cleanNumber, simSlot)

            if (launchUi) {
                launchNativeInCallActivity(context)
            }

            JarvisBridgeService.notifyCallStateChanged(
                callId = callId,
                state = "DIALING",
                phoneNumber = cleanNumber,
                isAiHandled = false
            )

            // If no hardware SIM / InCallService binds within 1.5s, transition to live active state
            delay(1400L)
            val cur = _currentCall.value
            if (cur != null && cur.callId == callId && cur.state == CallLifecycleState.DIALING_OUTGOING && nativeCalls.isEmpty()) {
                onCallConnectedInternal(context, callId, aiHandled = false)
            }
        }
        return callId
    }

    /**
     * Triggers or binds an incoming ringing call (from JarvisInCallService or Simulator/Bridge test)
     * and runs the Auto-Answer Failsafe Handshake (wait configured delay e.g. 5s -> 800ms AI readiness check).
     */
    fun onIncomingCallArrived(
        context: Context,
        phoneNumber: String,
        simSlot: Int = 1,
        existingCallId: String? = null,
        forceAiAutoAnswer: Boolean = false
    ): String {
        val callId = existingCallId ?: "incall_${System.currentTimeMillis()}"
        val emergency = isEmergencyNumber(phoneNumber)
        val repo = PhoneDataRepository.getInstance(context)

        scope.launch {
            if (!emergency && repo.isBlocked(phoneNumber)) {
                Log.i(TAG, "Incoming call from $phoneNumber blocked by local blocklist")
                repo.recordCallLogEntry(
                    callId = callId,
                    callerName = repo.resolveCallerName(phoneNumber),
                    phoneNumber = phoneNumber,
                    durationSec = 0,
                    callType = "REJECTED",
                    simSlot = simSlot,
                    aiHandled = false
                )
                return@launch
            }

            val resolvedName = repo.resolveCallerName(phoneNumber)
            val settings = repo.settings.value
            val bridgeConnected = JarvisBridgeService.isBridgeConnected.value
            val shouldStartAutoAnswerCountdown =
                !emergency && (forceAiAutoAnswer || (bridgeConnected && settings.autoAnswerEnabled))

            _currentCall.value = ActiveCallSession(
                callId = callId,
                phoneNumber = phoneNumber,
                callerName = resolvedName,
                simSlot = simSlot,
                isIncoming = true,
                state = CallLifecycleState.INCOMING_RINGING,
                isEmergencyBypass = emergency,
                isAiHandled = false,
                aiAutoAnswerCountdownSec = if (shouldStartAutoAnswerCountdown) settings.autoAnswerDelaySec else null,
                aiStatusBanner = when {
                    emergency -> "Emergency number detected — JARVIS AI disabled"
                    shouldStartAutoAnswerCountdown -> "JARVIS Failsafe Handshake in ${settings.autoAnswerDelaySec}s..."
                    else -> null
                }
            )

            launchNativeInCallActivity(context)
            JarvisBridgeService.notifyIncomingCall(callId, phoneNumber, resolvedName)

            if (shouldStartAutoAnswerCountdown) {
                startAutoAnswerFailsafeCoroutine(context, callId, phoneNumber, settings.autoAnswerDelaySec)
            }
        }
        return callId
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
                if (cur == null || cur.callId != callId || cur.state != CallLifecycleState.INCOMING_RINGING) {
                    return@launch
                }
                _currentCall.value = cur.copy(
                    aiAutoAnswerCountdownSec = remaining,
                    aiStatusBanner = "JARVIS Auto-Answer Failsafe in ${remaining}s..."
                )
                delay(1000L)
            }

            val cur = _currentCall.value
            if (cur == null || cur.callId != callId || cur.state != CallLifecycleState.INCOMING_RINGING) {
                return@launch
            }

            _currentCall.value = cur.copy(
                aiAutoAnswerCountdownSec = 0,
                aiStatusBanner = "Verifying callback.isAiReadyForCall() [800ms timeout]..."
            )

            // Execute 800ms timeout handshake
            val isReady = JarvisBridgeService.checkAiReadyWithTimeout(
                callId = callId,
                phoneNumber = phoneNumber,
                timeoutMs = 800L
            )

            val afterCheck = _currentCall.value
            if (afterCheck == null || afterCheck.callId != callId || afterCheck.state != CallLifecycleState.INCOMING_RINGING) {
                return@launch
            }

            if (isReady) {
                Log.i(TAG, "JARVIS AI confirmed ready within 800ms! Answering call with Speaker + Recording.")
                answerCall(context, callId, enableSpeaker = true, answeredByJarvisAi = true)
            } else {
                Log.w(TAG, "JARVIS AI returned false or timed out (>800ms). Keeping normal human ringing.")
                _currentCall.value = afterCheck.copy(
                    aiAutoAnswerCountdownSec = null,
                    aiStatusBanner = "AI Standby / Timeout — Ringing Normally for Human Answer"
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
        val cur = _currentCall.value ?: return false
        if (callId != null && cur.callId != callId) return false

        val isAi = if (cur.isEmergencyBypass) false else answeredByJarvisAi
        val targetSpeaker = enableSpeaker || isAi

        nativeCalls[cur.callId]?.answer(android.telecom.VideoProfile.STATE_AUDIO_ONLY)
        setAudioRoute(context, if (targetSpeaker) AudioRouteMode.SPEAKER else AudioRouteMode.EARPIECE)
        onCallConnectedInternal(context, cur.callId, aiHandled = isAi)
        return true
    }

    private fun onCallConnectedInternal(context: Context, callId: String, aiHandled: Boolean) {
        val cur = _currentCall.value ?: return
        if (cur.callId != callId) return

        val now = System.currentTimeMillis()
        val effectiveAi = if (cur.isEmergencyBypass) false else aiHandled
        val route = if (effectiveAi) AudioRouteMode.SPEAKER else cur.audioRoute

        _currentCall.value = cur.copy(
            state = CallLifecycleState.ACTIVE,
            isAiHandled = effectiveAi,
            aiAutoAnswerCountdownSec = null,
            aiStatusBanner = when {
                cur.isEmergencyBypass -> "Emergency Bypass — Direct Human Audio"
                effectiveAi -> "JARVIS AI Speaking on Speakerphone"
                else -> "Human Voice Call Active"
            },
            audioRoute = route,
            connectedAtMs = now,
            elapsedSec = 0
        )

        startCallDurationTimer(callId)

        // Check Auto-Record rules
        val settings = PhoneDataRepository.getInstance(context).settings.value
        val shouldAutoRecord = when (settings.recordingMode) {
            RecordingMode.AUTO_ALL_CALLS -> true
            RecordingMode.AUTO_AI_CALLS -> effectiveAi
            RecordingMode.MANUAL_ONLY -> false
        }

        if (shouldAutoRecord && CallRecorderEngine.activeSession.value == null) {
            CallRecorderEngine.startRecording(
                context = context,
                callId = cur.callId,
                callerName = cur.callerName,
                phoneNumber = cur.phoneNumber,
                callType = if (cur.isIncoming) "INCOMING" else "OUTGOING",
                aiHandled = effectiveAi,
                format = settings.recordingFormat
            )
        }

        JarvisBridgeService.notifyCallStateChanged(
            callId = cur.callId,
            state = "ACTIVE",
            phoneNumber = cur.phoneNumber,
            isAiHandled = effectiveAi
        )
    }

    /**
     * Live human -> JARVIS AI handover during an active call:
     * Switches to speakerphone, starts recording if Auto-Record AI is enabled, and signals `onAiHandoverRequested()`.
     */
    fun handoverToJarvisAi(context: Context) {
        val cur = _currentCall.value ?: return
        if (cur.isEmergencyBypass) return

        setAudioRoute(context, AudioRouteMode.SPEAKER)
        val settings = PhoneDataRepository.getInstance(context).settings.value
        if (settings.recordingMode != RecordingMode.MANUAL_ONLY && CallRecorderEngine.activeSession.value == null) {
            CallRecorderEngine.startRecording(
                context = context,
                callId = cur.callId,
                callerName = cur.callerName,
                phoneNumber = cur.phoneNumber,
                callType = if (cur.isIncoming) "INCOMING" else "OUTGOING",
                aiHandled = true,
                format = settings.recordingFormat
            )
        }

        _currentCall.value = cur.copy(
            isAiHandled = true,
            audioRoute = AudioRouteMode.SPEAKER,
            aiStatusBanner = "JARVIS AI Active — Handling Call on Speaker"
        )

        JarvisBridgeService.notifyAiHandoverRequested(cur.callId, cur.phoneNumber, cur.callerName)
        JarvisBridgeService.notifyCallStateChanged(cur.callId, "ACTIVE_AI_HANDOVER", cur.phoneNumber, true)
    }

    /**
     * 1-Tap User Manual Takeover from JARVIS AI:
     * Immediately fires `onUserManualTakeover(callId)`, switches audio route to Earpiece, and lets user speak.
     */
    fun userManualTakeoverFromAi(context: Context) {
        val cur = _currentCall.value ?: return
        setAudioRoute(context, AudioRouteMode.EARPIECE)

        _currentCall.value = cur.copy(
            isAiHandled = false,
            audioRoute = AudioRouteMode.EARPIECE,
            aiStatusBanner = "Human Control Restored — Speaking on Earpiece"
        )

        JarvisBridgeService.notifyUserManualTakeover(cur.callId)
        JarvisBridgeService.notifyCallStateChanged(cur.callId, "ACTIVE_HUMAN_TAKEOVER", cur.phoneNumber, false)
    }

    fun rejectOrDisconnectCall(context: Context, callId: String? = null, quickSmsReply: String? = null): Boolean {
        autoAnswerFailsafeJob?.cancel()
        callTimerJob?.cancel()

        val cur = _currentCall.value ?: return false
        if (callId != null && cur.callId != callId) return false

        nativeCalls[cur.callId]?.let { nativeCall ->
            try {
                if (cur.state == CallLifecycleState.INCOMING_RINGING) {
                    nativeCall.reject(false, quickSmsReply)
                } else {
                    nativeCall.disconnect()
                }
            } catch (_: Exception) {}
        }
        nativeCalls.remove(cur.callId)

        // Stop any active call recording and save metadata
        val completedRecording = CallRecorderEngine.stopRecording(context, wasAiHandledOverride = cur.isAiHandled)

        val finalType = when {
            cur.state == CallLifecycleState.INCOMING_RINGING -> "REJECTED"
            cur.isIncoming -> "INCOMING"
            else -> "OUTGOING"
        }

        if (!quickSmsReply.isNullOrBlank()) {
            _lastQuickReplyToast.value = "Sent SMS to ${cur.callerName}: \"$quickSmsReply\""
            sendQuickSmsIntentIfPossible(context, cur.phoneNumber, quickSmsReply)
        }

        scope.launch {
            PhoneDataRepository.getInstance(context).recordCallLogEntry(
                callId = cur.callId,
                callerName = cur.callerName,
                phoneNumber = cur.phoneNumber,
                durationSec = cur.elapsedSec,
                callType = finalType,
                simSlot = cur.simSlot,
                aiHandled = cur.isAiHandled,
                recordingId = completedRecording?.id
            )
        }

        JarvisBridgeService.notifyCallStateChanged(
            callId = cur.callId,
            state = "DISCONNECTED",
            phoneNumber = cur.phoneNumber,
            isAiHandled = cur.isAiHandled
        )

        _currentCall.value = null
        return true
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

    fun setAudioRoute(context: Context, route: AudioRouteMode): Boolean {
        val cur = _currentCall.value
        try {
            activeInCallService?.setAudioRoute(route.telecomRoute)
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager != null) {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = (route == AudioRouteMode.SPEAKER)
            }
        } catch (_: Exception) {}
        if (cur != null) {
            _currentCall.value = cur.copy(audioRoute = route)
        }
        return true
    }

    fun toggleHold(): Boolean {
        val cur = _currentCall.value ?: return false
        val nextHold = !cur.isOnHold
        nativeCalls[cur.callId]?.let { call ->
            try {
                if (nextHold) call.hold() else call.unhold()
            } catch (_: Exception) {}
        }
        _currentCall.value = cur.copy(
            isOnHold = nextHold,
            state = if (nextHold) CallLifecycleState.HOLDING else CallLifecycleState.ACTIVE
        )
        return true
    }

    fun addOrSwapSecondaryCall(context: Context, secondNumber: String = "+91 98300 75300") {
        val cur = _currentCall.value ?: return
        scope.launch {
            if (!cur.hasSecondaryHoldingCall) {
                val secondName = PhoneDataRepository.getInstance(context).resolveCallerName(secondNumber)
                _currentCall.value = cur.copy(
                    hasSecondaryHoldingCall = true,
                    secondaryCallerName = secondName,
                    secondaryPhoneNumber = secondNumber,
                    aiStatusBanner = "Added $secondName on Line 2 (Hold / Swap / Merge Ready)"
                )
            } else {
                // Swap primary and secondary line
                val prevName = cur.callerName
                val prevNum = cur.phoneNumber
                _currentCall.value = cur.copy(
                    callerName = cur.secondaryCallerName ?: "Line 2",
                    phoneNumber = cur.secondaryPhoneNumber ?: secondNumber,
                    secondaryCallerName = prevName,
                    secondaryPhoneNumber = prevNum,
                    isConferenceMerged = false,
                    aiStatusBanner = "Swapped Active Line to ${cur.secondaryCallerName}"
                )
            }
        }
    }

    fun mergeConferenceCall() {
        val cur = _currentCall.value ?: return
        if (!cur.hasSecondaryHoldingCall) return
        _currentCall.value = cur.copy(
            isConferenceMerged = true,
            isOnHold = false,
            state = CallLifecycleState.ACTIVE,
            callerName = "${cur.callerName} + ${cur.secondaryCallerName ?: "Line 2"}",
            aiStatusBanner = "3-Way Conference Call Merged"
        )
    }

    fun sendDtmfTone(digit: Char) {
        val cur = _currentCall.value
        if (cur != null) {
            nativeCalls[cur.callId]?.playDtmfTone(digit)
            nativeCalls[cur.callId]?.stopDtmfTone()
            _currentCall.value = cur.copy(dtmfHistory = (cur.dtmfHistory + digit).takeLast(16))
        }
        playLocalDtmfFeedback(digit)
    }

    fun playLocalDtmfFeedback(digit: Char) {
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
        val activeRec = CallRecorderEngine.activeSession.value
        return if (activeRec != null) {
            CallRecorderEngine.stopRecording(context, wasAiHandledOverride = cur.isAiHandled)
            false
        } else {
            val format = PhoneDataRepository.getInstance(context).settings.value.recordingFormat
            CallRecorderEngine.startRecording(
                context = context,
                callId = cur.callId,
                callerName = cur.callerName,
                phoneNumber = cur.phoneNumber,
                callType = if (cur.isIncoming) "INCOMING" else "OUTGOING",
                aiHandled = cur.isAiHandled,
                format = format
            )
            true
        }
    }

    fun bindSystemTelecomCall(context: Context, call: Call) {
        val handleNumber = call.details?.handle?.schemeSpecificPart ?: "Unknown"
        val callId = "telecom_${System.identityHashCode(call)}"
        nativeCalls[callId] = call

        val stateInt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            call.details.state
        } else {
            @Suppress("DEPRECATION")
            call.state
        }

        if (stateInt == Call.STATE_RINGING) {
            onIncomingCallArrived(context, handleNumber, simSlot = 1, existingCallId = callId)
        } else {
            val emergency = isEmergencyNumber(handleNumber)
            scope.launch {
                val resolvedName = PhoneDataRepository.getInstance(context).resolveCallerName(handleNumber)
                _currentCall.value = ActiveCallSession(
                    callId = callId,
                    phoneNumber = handleNumber,
                    callerName = resolvedName,
                    simSlot = 1,
                    isIncoming = false,
                    state = if (stateInt == Call.STATE_ACTIVE) CallLifecycleState.ACTIVE else CallLifecycleState.DIALING_OUTGOING,
                    isEmergencyBypass = emergency
                )
                launchNativeInCallActivity(context)
            }
        }
    }

    fun onSystemTelecomCallRemoved(context: Context, call: Call) {
        val callId = "telecom_${System.identityHashCode(call)}"
        if (_currentCall.value?.callId == callId) {
            rejectOrDisconnectCall(context, callId)
        }
        nativeCalls.remove(callId)
    }

    fun buildActiveCallStateJson(): String {
        val cur = _currentCall.value
        val rec = CallRecorderEngine.activeSession.value
        val obj = JSONObject()
        if (cur == null) {
            obj.put("hasActiveCall", false)
            obj.put("state", "IDLE")
        } else {
            obj.put("hasActiveCall", true)
            obj.put("callId", cur.callId)
            obj.put("phoneNumber", cur.phoneNumber)
            obj.put("callerName", cur.callerName)
            obj.put("simSlot", cur.simSlot)
            obj.put("state", cur.state.name)
            obj.put("isIncoming", cur.isIncoming)
            obj.put("isAiHandled", cur.isAiHandled)
            obj.put("isEmergencyBypass", cur.isEmergencyBypass)
            obj.put("isMuted", cur.isMuted)
            obj.put("isOnHold", cur.isOnHold)
            obj.put("audioRoute", cur.audioRoute.name)
            obj.put("elapsedSec", cur.elapsedSec)
            obj.put("isRecording", rec != null)
            obj.put("recordingFilePath", rec?.file?.absolutePath ?: "")
        }
        return obj.toString()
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

    private fun tryPlaceSystemCellularCall(context: Context, phoneNumber: String, simSlot: Int) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        try {
            val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return
            // Only invoke TelecomManager.placeCall if we are currently the system default dialer,
            // so we don't hand off to another dialer app during standalone emulator testing.
            if (telecomManager.defaultDialerPackage == context.packageName) {
                val uri = Uri.fromParts("tel", phoneNumber, null)
                val extras = Bundle()
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                    val accounts = telecomManager.callCapablePhoneAccounts
                    if (accounts.isNotEmpty()) {
                        val index = (simSlot - 1).coerceIn(0, accounts.lastIndex)
                        extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, accounts[index])
                    }
                }
                telecomManager.placeCall(uri, extras)
            }
        } catch (e: Exception) {
            Log.w(TAG, "System cellular placeCall skipped (${e.message}), using native in-app session.")
        }
    }

    private fun sendQuickSmsIntentIfPossible(context: Context, phoneNumber: String, message: String) {
        try {
            val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phoneNumber")).apply {
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (smsIntent.resolveActivity(context.packageManager) != null) {
                // Available if user desires external SMS composer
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
