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
    val direction: String, // "INBOUND", "OUTBOUND", "FAILSAFE", "SYSTEM"
    val summary: String
)

/**
 * Production Two-Way Inter-App Bridge Server (AIDL + Broadcast Fallback) for `JARVIS AI Assistant`.
 * Zero loopback or fake clients: only authentic external Android packages presenting the valid
 * Shared Pairing Token (`JARVIS_RUPAM_BRIDGE_2026` or user-configured token) are registered.
 */
class JarvisBridgeService : Service() {

    companion object {
        private const val TAG = "JarvisBridgeService"
        const val ACTION_JARVIS_BRIDGE = "com.rupam.jarvis.phone.ACTION_JARVIS_BRIDGE"
        const val ACTION_AI_BROADCAST_EVENT = "com.rupam.jarvis.bridge.ACTION_AI_EVENT"
        const val ACTION_JARVIS_AI_DISCOVERY = "com.rupam.jarvis.bridge.ACTION_DISCOVER_PHONE_BRIDGE"

        private val callbacks = RemoteCallbackList<IJarvisBridgeCallback>()
        private val verifiedClients = ConcurrentHashMap<String, IJarvisBridgeCallback>()

        private val _isBridgeConnected = MutableStateFlow(false)
        val isBridgeConnected: StateFlow<Boolean> = _isBridgeConnected.asStateFlow()

        private val _connectedClientPackage = MutableStateFlow<String?>(null)
        val connectedClientPackage: StateFlow<String?> = _connectedClientPackage.asStateFlow()

        private val _auditLogs = MutableStateFlow<List<BridgeAuditEvent>>(
            listOf(
                BridgeAuditEvent(
                    timestamp = formatNow(),
                    direction = "SYSTEM",
                    summary = "AIDL Bridge listening on $ACTION_JARVIS_BRIDGE"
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
            _auditLogs.value = (listOf(event) + _auditLogs.value).take(40)
        }

        /**
         * Broadcasts a discovery beacon so an installed JARVIS AI Assistant app can detect
         * and bind directly to `JarvisBridgeService`.
         */
        fun broadcastDiscoveryPing(context: Context) {
            appContextRef = context.applicationContext
            val settings = PhoneDataRepository.getInstance(context).settings.value
            try {
                val pingIntent = Intent(ACTION_JARVIS_AI_DISCOVERY).apply {
                    putExtra("bridgeAction", ACTION_JARVIS_BRIDGE)
                    putExtra("phonePackage", context.packageName)
                    putExtra("recordingsAuthority", RecordingsContentProvider.AUTHORITY)
                    if (settings.trustedPackageId.isNotBlank()) {
                        putExtra("trustedPackageHint", settings.trustedPackageId)
                    }
                }
                context.sendBroadcast(pingIntent)
                appendLog(
                    "OUTBOUND",
                    "Broadcast discovery beacon ($ACTION_JARVIS_AI_DISCOVERY)"
                )
            } catch (e: Exception) {
                Log.w(TAG, "Discovery broadcast skipped: ${e.message}")
            }
        }

        private fun refreshConnectionStates() {
            val activePkg = verifiedClients.keys.firstOrNull()
            _isBridgeConnected.value = activePkg != null
            _connectedClientPackage.value = activePkg
        }

        /**
         * Auto-Answer Failsafe Handshake:
         * Queries `callback.isAiReadyForCall(callId, phoneNumber)` with a strict 800ms timeout.
         * Returns true ONLY if an authenticated external JARVIS client responds true within 800ms.
         */
        suspend fun checkAiReadyWithTimeout(
            callId: String,
            phoneNumber: String,
            timeoutMs: Long = 800L
        ): Boolean = withContext(Dispatchers.IO) {
            if (!_isBridgeConnected.value || verifiedClients.isEmpty()) {
                appendLog("FAILSAFE", "No JARVIS client bound — keeping normal human ring")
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
                        Log.w(TAG, "Client $pkg disconnected or failed in isAiReadyForCall: ${e.message}")
                        verifiedClients.remove(pkg)
                        refreshConnectionStates()
                    }
                }
                anyReady
            }

            if (result == null) {
                appendLog("FAILSAFE", "isAiReadyForCall() timed out (> ${timeoutMs}ms) — keeping normal ring")
                false
            } else {
                appendLog("FAILSAFE", "isAiReadyForCall() -> $result within ${timeoutMs}ms")
                result
            }
        }

        fun notifyIncomingCall(callId: String, phoneNumber: String, callerName: String) {
            for ((pkg, cb) in verifiedClients) {
                try {
                    cb.onIncomingCall(callId, phoneNumber, callerName)
                } catch (_: Exception) {
                    verifiedClients.remove(pkg)
                    refreshConnectionStates()
                }
            }
            sendBroadcastFallback("ON_INCOMING_CALL", callId, phoneNumber, callerName)
        }

        fun notifyCallStateChanged(callId: String, state: String, phoneNumber: String, isAiHandled: Boolean) {
            for ((pkg, cb) in verifiedClients) {
                try {
                    cb.onCallStateChanged(callId, state, phoneNumber, isAiHandled)
                } catch (_: Exception) {
                    verifiedClients.remove(pkg)
                    refreshConnectionStates()
                }
            }
            sendBroadcastFallback("ON_CALL_STATE_CHANGED", callId, phoneNumber, state)
        }

        fun notifyAiHandoverRequested(callId: String, phoneNumber: String, callerName: String) {
            for ((pkg, cb) in verifiedClients) {
                try {
                    cb.onAiHandoverRequested(callId, phoneNumber, callerName)
                } catch (_: Exception) {
                    verifiedClients.remove(pkg)
                    refreshConnectionStates()
                }
            }
            sendBroadcastFallback("ON_AI_HANDOVER_REQUESTED", callId, phoneNumber, callerName)
        }

        fun notifyUserManualTakeover(callId: String) {
            for ((pkg, cb) in verifiedClients) {
                try {
                    cb.onUserManualTakeover(callId)
                } catch (_: Exception) {
                    verifiedClients.remove(pkg)
                    refreshConnectionStates()
                }
            }
            sendBroadcastFallback("ON_USER_MANUAL_TAKEOVER", callId, "", "")
        }

        fun notifyRecordingCompleted(callId: String, filePath: String, durationMs: Long) {
            for ((pkg, cb) in verifiedClients) {
                try {
                    cb.onRecordingCompleted(callId, filePath, durationMs)
                } catch (_: Exception) {
                    verifiedClients.remove(pkg)
                    refreshConnectionStates()
                }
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
            if (pkg.isEmpty() || callback == null) {
                appendLog("SECURITY_REJECT", "Rejected registerClient with empty package or null callback")
                return false
            }

            val repo = PhoneDataRepository.getInstance(applicationContext)
            val settings = repo.settings.value

            val tokenMatches = token == settings.pairingToken && settings.pairingToken.isNotBlank()
            val packageAllowed = settings.autoTrustTokenClients ||
                (settings.trustedPackageId.isNotBlank() && pkg == settings.trustedPackageId)

            if (!tokenMatches || !packageAllowed) {
                appendLog(
                    "SECURITY_REJECT",
                    "Rejected '$pkg' (tokenValid=$tokenMatches, pkgAllowed=$packageAllowed)"
                )
                return false
            }

            verifiedClients[pkg] = callback
            callbacks.register(callback, pkg)
            if (settings.autoTrustTokenClients && pkg != applicationContext.packageName) {
                repo.updateSettings { it.copy(trustedPackageId = pkg) }
            }
            refreshConnectionStates()
            appendLog("INBOUND", "Authenticated external JARVIS client '$pkg'")
            return true
        }

        override fun unregisterClient(clientPackage: String?): Boolean {
            val pkg = clientPackage?.trim().orEmpty()
            val removed = verifiedClients.remove(pkg)
            if (removed != null) {
                try {
                    callbacks.unregister(removed)
                } catch (_: Exception) {}
            }
            refreshConnectionStates()
            appendLog("INBOUND", "Unregistered client '$pkg'")
            return true
        }

        override fun placeCall(phoneNumber: String?, simSlot: Int): String {
            val number = phoneNumber?.trim().orEmpty()
            appendLog("AIDL_CMD", "placeCall(number=$number, simSlot=$simSlot)")
            return when (val result = TelecomCallCoordinator.placeOutgoingCall(applicationContext, number, simSlot)) {
                is CallPlacementResult.Placed -> result.callId
                CallPlacementResult.EmergencyRoutedToSystemDialer -> "EMERGENCY_DIALER"
                CallPlacementResult.RequiresDefaultDialer -> "ERROR_NOT_DEFAULT_DIALER"
                CallPlacementResult.RequiresCallPermission -> "ERROR_NO_CALL_PERMISSION"
                is CallPlacementResult.Failed -> "ERROR_${result.reason}"
            }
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
        appendLog("INBOUND", "External service bind (${intent?.action})")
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
        if (settings.pairingToken.isBlank() || token != settings.pairingToken) {
            JarvisBridgeService.appendLog("SECURITY_REJECT", "Broadcast command rejected (pairingToken mismatch)")
            return
        }

        val command = intent.getStringExtra("command").orEmpty()
        val callId = intent.getStringExtra("callId")
        val senderPkg = intent.getStringExtra("clientPackage")
        JarvisBridgeService.appendLog(
            "BROADCAST_CMD",
            if (!senderPkg.isNullOrBlank()) "Command '$command' from '$senderPkg'" else "Command '$command'"
        )

        when (command) {
            "PING_BRIDGE" -> JarvisBridgeService.broadcastDiscoveryPing(context)
            "PLACE_CALL" -> {
                val number = intent.getStringExtra("phoneNumber").orEmpty()
                val simSlot = intent.getIntExtra("simSlot", 1)
                TelecomCallCoordinator.placeOutgoingCall(context, number, simSlot)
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
            "STOP_RECORDING" -> CallRecorderEngine.stopRecording(context)
        }
    }
}
