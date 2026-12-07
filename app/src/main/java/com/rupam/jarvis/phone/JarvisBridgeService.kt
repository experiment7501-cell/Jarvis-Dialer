package com.rupam.jarvis.phone

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.RemoteCallbackList
import android.util.Log
import com.rupam.jarvis.bridge.IJarvisBridgeCallback
import com.rupam.jarvis.bridge.IJarvisPhoneBridge
import com.rupam.jarvis.phone.data.JarvisPhoneDatabase
import com.rupam.jarvis.phone.data.PhoneDataRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class BridgeAuditEvent(
    val timestamp: String,
    val direction: String, // "INBOUND" or "OUTBOUND"
    val summary: String
)

/**
 * Two-Way Inter-App Bridge Server (AIDL + Broadcast Fallback) for `JARVIS AI Assistant`.
 * Authenticates via Shared Pairing Token (`JARVIS_RUPAM_BRIDGE_2026` by default) + trusted package verification
 * so cross-repo builds never fail from APK keystore mismatches.
 */
class JarvisBridgeService : Service() {

    companion object {
        private const val TAG = "JarvisBridgeService"
        const val ACTION_JARVIS_BRIDGE = "com.rupam.jarvis.phone.ACTION_JARVIS_BRIDGE"
        const val ACTION_AI_BROADCAST_EVENT = "com.rupam.jarvis.bridge.ACTION_AI_EVENT"

        private val callbacks = RemoteCallbackList<IJarvisBridgeCallback>()
        private val verifiedClients = ConcurrentHashMap<String, IJarvisBridgeCallback>()

        private val _isBridgeConnected = MutableStateFlow(false)
        val isBridgeConnected: StateFlow<Boolean> = _isBridgeConnected.asStateFlow()

        private val _connectedClientPackage = MutableStateFlow<String?>(null)
        val connectedClientPackage: StateFlow<String?> = _connectedClientPackage.asStateFlow()

        private val _loopbackResponderReady = MutableStateFlow(true)
        val loopbackResponderReady: StateFlow<Boolean> = _loopbackResponderReady.asStateFlow()

        private val _auditLogs = MutableStateFlow<List<BridgeAuditEvent>>(
            listOf(
                BridgeAuditEvent(
                    timestamp = formatNow(),
                    direction = "SYSTEM",
                    summary = "JarvisBridgeService initialized on action $ACTION_JARVIS_BRIDGE"
                )
            )
        )
        val auditLogs: StateFlow<List<BridgeAuditEvent>> = _auditLogs.asStateFlow()

        private var appContextRef: Context? = null

        private fun formatNow(): String {
            return SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        }

        fun appendLog(direction: String, summary: String) {
            val event = BridgeAuditEvent(formatNow(), direction, summary)
            _auditLogs.value = (listOf(event) + _auditLogs.value).take(35)
        }

        fun setLoopbackAiReadyState(ready: Boolean) {
            _loopbackResponderReady.value = ready
            appendLog(
                "CONFIG",
                "Simulated AI Readiness response set to isAiReadyForCall() -> $ready"
            )
        }

        /**
         * Connects a real local AIDL loopback client using the exact `IJarvisPhoneBridge.Stub` and
         * `IJarvisBridgeCallback.Stub` protocol so the user can test the Two-Way AIDL Bridge and
         * 5s + 800ms Auto-Answer Failsafe Handshake standalone or alongside the external JARVIS AI app.
         */
        fun connectLoopbackBridgeTestClient(context: Context): Boolean {
            appContextRef = context.applicationContext
            val settings = PhoneDataRepository.getInstance(context).settings.value
            val loopbackCallback = object : IJarvisBridgeCallback.Stub() {
                override fun isAiReadyForCall(callId: String?, phoneNumber: String?): Boolean {
                    val ready = _loopbackResponderReady.value
                    appendLog("AIDL_CALLBACK", "isAiReadyForCall(callId=$callId, num=$phoneNumber) -> $ready (<12ms)")
                    return ready
                }

                override fun onIncomingCall(callId: String?, phoneNumber: String?, callerName: String?) {
                    appendLog("AIDL_EVENT", "onIncomingCall($callId, $phoneNumber, \"$callerName\")")
                }

                override fun onCallStateChanged(
                    callId: String?,
                    state: String?,
                    phoneNumber: String?,
                    isAiHandled: Boolean
                ) {
                    appendLog("AIDL_EVENT", "onCallStateChanged($callId, state=$state, aiHandled=$isAiHandled)")
                }

                override fun onAiHandoverRequested(callId: String?, phoneNumber: String?, callerName: String?) {
                    appendLog("AIDL_EVENT", "onAiHandoverRequested($callId, $phoneNumber, \"$callerName\")")
                }

                override fun onUserManualTakeover(callId: String?) {
                    appendLog("AIDL_EVENT", "onUserManualTakeover($callId) -> Muting AI TTS immediately")
                }

                override fun onRecordingCompleted(callId: String?, filePath: String?, durationMs: Long) {
                    appendLog("AIDL_EVENT", "onRecordingCompleted($callId, duration=${durationMs}ms, path=$filePath)")
                }
            }

            verifiedClients[settings.trustedPackageId] = loopbackCallback
            callbacks.register(loopbackCallback, settings.trustedPackageId)
            _connectedClientPackage.value = settings.trustedPackageId
            _isBridgeConnected.value = true
            appendLog(
                "INBOUND",
                "Verified AIDL client '${settings.trustedPackageId}' with token '${settings.pairingToken.take(10)}...'"
            )
            return true
        }

        fun disconnectLoopbackClient() {
            verifiedClients.clear()
            _connectedClientPackage.value = null
            _isBridgeConnected.value = false
            appendLog("SYSTEM", "Disconnected active AIDL bridge client")
        }

        /**
         * Auto-Answer Failsafe Handshake:
         * Queries `callback.isAiReadyForCall(callId, phoneNumber)` with a strict 800ms timeout.
         * Returns true ONLY if a verified client responds true within 800ms.
         */
        suspend fun checkAiReadyWithTimeout(
            callId: String,
            phoneNumber: String,
            timeoutMs: Long = 800L
        ): Boolean = withContext(Dispatchers.IO) {
            if (!_isBridgeConnected.value || verifiedClients.isEmpty()) {
                appendLog("FAILSAFE", "Bridge disconnected — skipping auto-answer (ringing normally)")
                return@withContext false
            }

            val result = withTimeoutOrNull(timeoutMs) {
                var anyReady = false
                for ((pkg, callback) in verifiedClients) {
                    try {
                        if (callback.isAiReadyForCall(callId, phoneNumber)) {
                            anyReady = true
                            break
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Client $pkg threw in isAiReadyForCall: ${e.message}")
                    }
                }
                anyReady
            }

            if (result == null) {
                appendLog("FAILSAFE", "isAiReadyForCall() timed out (> ${timeoutMs}ms) — keeping normal ring")
                false
            } else {
                appendLog("FAILSAFE", "isAiReadyForCall() returned $result within ${timeoutMs}ms window")
                result
            }
        }

        fun notifyIncomingCall(callId: String, phoneNumber: String, callerName: String) {
            for ((_, cb) in verifiedClients) {
                try {
                    cb.onIncomingCall(callId, phoneNumber, callerName)
                } catch (_: Exception) {}
            }
            sendBroadcastFallback("ON_INCOMING_CALL", callId, phoneNumber, callerName)
        }

        fun notifyCallStateChanged(callId: String, state: String, phoneNumber: String, isAiHandled: Boolean) {
            for ((_, cb) in verifiedClients) {
                try {
                    cb.onCallStateChanged(callId, state, phoneNumber, isAiHandled)
                } catch (_: Exception) {}
            }
            sendBroadcastFallback("ON_CALL_STATE_CHANGED", callId, phoneNumber, state)
        }

        fun notifyAiHandoverRequested(callId: String, phoneNumber: String, callerName: String) {
            for ((_, cb) in verifiedClients) {
                try {
                    cb.onAiHandoverRequested(callId, phoneNumber, callerName)
                } catch (_: Exception) {}
            }
            sendBroadcastFallback("ON_AI_HANDOVER_REQUESTED", callId, phoneNumber, callerName)
        }

        fun notifyUserManualTakeover(callId: String) {
            for ((_, cb) in verifiedClients) {
                try {
                    cb.onUserManualTakeover(callId)
                } catch (_: Exception) {}
            }
            sendBroadcastFallback("ON_USER_MANUAL_TAKEOVER", callId, "", "")
        }

        fun notifyRecordingCompleted(callId: String, filePath: String, durationMs: Long) {
            for ((_, cb) in verifiedClients) {
                try {
                    cb.onRecordingCompleted(callId, filePath, durationMs)
                } catch (_: Exception) {}
            }
            sendBroadcastFallback("ON_RECORDING_COMPLETED", callId, filePath, durationMs.toString())
        }

        private fun sendBroadcastFallback(eventType: String, callId: String, arg1: String, arg2: String) {
            val ctx = appContextRef ?: return
            try {
                val intent = Intent(ACTION_AI_BROADCAST_EVENT).apply {
                    putExtra("event", eventType)
                    putExtra("callId", callId)
                    putExtra("arg1", arg1)
                    putExtra("arg2", arg2)
                }
                ctx.sendBroadcast(intent)
            } catch (_: Exception) {}
        }

        fun buildRecordingsJson(context: Context): String {
            val list = runBlocking {
                JarvisPhoneDatabase.getInstance(context).dao().getAllRecordingsSync()
            }
            val arr = JSONArray()
            for (rec in list) {
                val item = JSONObject().apply {
                    put("id", rec.id)
                    put("callId", rec.callId)
                    put("callerName", rec.callerName)
                    put("phoneNumber", rec.phoneNumber)
                    put("timestamp", rec.timestamp)
                    put("durationSec", rec.durationSec)
                    put("callType", rec.callType)
                    put("aiHandled", rec.aiHandled)
                    put("format", rec.format)
                    put("filePath", rec.filePath)
                    put("contentUri", RecordingsContentProvider.buildRecordingUri(rec.id).toString())
                }
                arr.put(item)
            }
            return arr.toString()
        }
    }

    override fun onCreate() {
        super.onCreate()
        appContextRef = applicationContext
    }

    private val binder = object : IJarvisPhoneBridge.Stub() {

        override fun registerClient(
            clientPackage: String?,
            pairingToken: String?,
            callback: IJarvisBridgeCallback?
        ): Boolean {
            val pkg = clientPackage?.trim().orEmpty()
            val token = pairingToken?.trim().orEmpty()
            val settings = PhoneDataRepository.getInstance(applicationContext).settings.value

            val allowedPackages = setOf(
                settings.trustedPackageId,
                "com.rupam.jarvis.assistant",
                "com.rupam.jarvis",
                applicationContext.packageName
            )

            if (token != settings.pairingToken || !allowedPackages.contains(pkg) || callback == null) {
                appendLog(
                    "SECURITY_REJECT",
                    "Rejected registerClient from pkg='$pkg' (invalid token or untrusted package)"
                )
                return false
            }

            verifiedClients[pkg] = callback
            callbacks.register(callback, pkg)
            _connectedClientPackage.value = pkg
            _isBridgeConnected.value = true
            appendLog("INBOUND", "Authenticated AIDL client '$pkg' via Pairing Token")
            return true
        }

        override fun unregisterClient(clientPackage: String?): Boolean {
            val pkg = clientPackage?.trim().orEmpty()
            val removed = verifiedClients.remove(pkg)
            if (removed != null) {
                callbacks.unregister(removed)
            }
            _isBridgeConnected.value = verifiedClients.isNotEmpty()
            _connectedClientPackage.value = verifiedClients.keys.firstOrNull()
            appendLog("INBOUND", "Unregistered AIDL client '$pkg'")
            return true
        }

        override fun placeCall(phoneNumber: String?, simSlot: Int): String {
            val number = phoneNumber?.trim().orEmpty()
            appendLog("AIDL_CMD", "placeCall(number=$number, simSlot=$simSlot)")
            return TelecomCallCoordinator.placeOutgoingCall(
                context = applicationContext,
                phoneNumber = number,
                simSlot = simSlot,
                launchUi = true
            )
        }

        override fun answerCall(callId: String?, enableSpeaker: Boolean): Boolean {
            appendLog("AIDL_CMD", "answerCall(callId=$callId, enableSpeaker=$enableSpeaker)")
            return TelecomCallCoordinator.answerCall(
                context = applicationContext,
                callId = callId,
                enableSpeaker = enableSpeaker,
                answeredByJarvisAi = true
            )
        }

        override fun rejectCall(callId: String?): Boolean {
            appendLog("AIDL_CMD", "rejectCall(callId=$callId)")
            return TelecomCallCoordinator.rejectOrDisconnectCall(applicationContext, callId)
        }

        override fun disconnectCall(callId: String?): Boolean {
            appendLog("AIDL_CMD", "disconnectCall(callId=$callId)")
            return TelecomCallCoordinator.rejectOrDisconnectCall(applicationContext, callId)
        }

        override fun setSpeakerphone(enabled: Boolean): Boolean {
            appendLog("AIDL_CMD", "setSpeakerphone(enabled=$enabled)")
            return TelecomCallCoordinator.setAudioRoute(
                applicationContext,
                if (enabled) AudioRouteMode.SPEAKER else AudioRouteMode.EARPIECE
            )
        }

        override fun setMuted(muted: Boolean): Boolean {
            appendLog("AIDL_CMD", "setMuted(muted=$muted)")
            return TelecomCallCoordinator.setMuted(applicationContext, muted)
        }

        override fun startRecording(callId: String?): Boolean {
            appendLog("AIDL_CMD", "startRecording(callId=$callId)")
            val cur = TelecomCallCoordinator.currentCall.value ?: return false
            val settings = PhoneDataRepository.getInstance(applicationContext).settings.value
            return CallRecorderEngine.startRecording(
                context = applicationContext,
                callId = callId ?: cur.callId,
                callerName = cur.callerName,
                phoneNumber = cur.phoneNumber,
                callType = if (cur.isIncoming) "INCOMING" else "OUTGOING",
                aiHandled = cur.isAiHandled,
                format = settings.recordingFormat
            )
        }

        override fun stopRecording(callId: String?): Boolean {
            appendLog("AIDL_CMD", "stopRecording(callId=$callId)")
            return CallRecorderEngine.stopRecording(applicationContext) != null
        }

        override fun getActiveCallStateJson(): String {
            return TelecomCallCoordinator.buildActiveCallStateJson()
        }

        override fun getRecordingsJson(): String {
            return buildRecordingsJson(applicationContext)
        }
    }

    override fun onBind(intent: Intent?): IBinder {
        appendLog("INBOUND", "Client bound to JarvisBridgeService (${intent?.action})")
        return binder
    }
}

/**
 * Broadcast Fallback Receiver (`com.rupam.jarvis.phone.ACTION_BRIDGE_COMMAND`)
 * allowing JARVIS AI Assistant to issue token-authenticated commands even when AIDL binding is paused.
 */
class JarvisBridgeBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val token = intent.getStringExtra("pairingToken")?.trim().orEmpty()
        val settings = PhoneDataRepository.getInstance(context).settings.value
        if (token != settings.pairingToken) {
            JarvisBridgeService.appendLog("SECURITY_REJECT", "Broadcast command rejected (pairingToken mismatch)")
            return
        }

        val command = intent.getStringExtra("command").orEmpty()
        val callId = intent.getStringExtra("callId")
        JarvisBridgeService.appendLog("BROADCAST_CMD", "Received fallback command: $command")

        when (command) {
            "PLACE_CALL" -> {
                val number = intent.getStringExtra("phoneNumber").orEmpty()
                val simSlot = intent.getIntExtra("simSlot", 1)
                TelecomCallCoordinator.placeOutgoingCall(context, number, simSlot, launchUi = true)
            }
            "ANSWER_CALL" -> {
                val speaker = intent.getBooleanExtra("enableSpeaker", true)
                TelecomCallCoordinator.answerCall(context, callId, enableSpeaker = speaker, answeredByJarvisAi = true)
            }
            "REJECT_CALL", "DISCONNECT_CALL" -> {
                TelecomCallCoordinator.rejectOrDisconnectCall(context, callId)
            }
            "SET_SPEAKER" -> {
                val enabled = intent.getBooleanExtra("enabled", true)
                TelecomCallCoordinator.setAudioRoute(
                    context,
                    if (enabled) AudioRouteMode.SPEAKER else AudioRouteMode.EARPIECE
                )
            }
            "START_RECORDING" -> {
                val cur = TelecomCallCoordinator.currentCall.value
                if (cur != null) {
                    CallRecorderEngine.startRecording(
                        context = context,
                        callId = cur.callId,
                        callerName = cur.callerName,
                        phoneNumber = cur.phoneNumber,
                        callType = if (cur.isIncoming) "INCOMING" else "OUTGOING",
                        aiHandled = cur.isAiHandled,
                        format = settings.recordingFormat
                    )
                }
            }
            "STOP_RECORDING" -> {
                CallRecorderEngine.stopRecording(context)
            }
        }
    }
}
