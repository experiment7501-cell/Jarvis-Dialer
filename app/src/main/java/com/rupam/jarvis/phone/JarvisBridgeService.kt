package com.rupam.jarvis.phone

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.RemoteCallbackList
import android.os.SystemClock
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

        private val callbacks = object : RemoteCallbackList<IJarvisBridgeCallback>() {
            override fun onCallbackDied(callback: IJarvisBridgeCallback?, cookie: Any?) {
                val pkg = cookie as? String
                if (!pkg.isNullOrBlank()) {
                    verifiedClients.remove(pkg)
                    refreshConnectionStates()
                    appContextRef?.let { JarvisBridgeClient.onInboundClientDisconnected(it) }
                    appendLog("SYSTEM", "Client '$pkg' process died — detached cleanly")
                }
            }
        }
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
            _auditLogs.value = (listOf(event) + _auditLogs.value).take(50)
        }

        fun setAppContext(context: Context) {
            appContextRef = context.applicationContext
        }

        /**
         * Broadcasts a discovery beacon so an installed JARVIS AI Assistant app can detect
         * and bind directly to `JarvisBridgeService`.
         */
        fun broadcastDiscoveryPing(context: Context) {
            appContextRef = context.applicationContext
            val settings = PhoneDataRepository.getInstance(context).settings.value
            try {
                val nowMs = System.currentTimeMillis()
                val pingIntent = Intent(ACTION_JARVIS_AI_DISCOVERY).apply {
                    putExtra("bridgeAction", ACTION_JARVIS_BRIDGE)
                    putExtra("phonePackage", context.packageName)
                    putExtra("recordingsAuthority", RecordingsContentProvider.AUTHORITY)
                    putExtra("pingSeqTimestamp", nowMs)
                    putExtra("callingMode", settings.jarvisCallingMode.wireValue)
                    if (settings.trustedPackageId.isNotBlank()) {
                        putExtra("trustedPackageHint", settings.trustedPackageId)
                    }
                }
                context.sendBroadcast(pingIntent)
                appendLog("OUTBOUND", "Broadcast discovery beacon ($ACTION_JARVIS_AI_DISCOVERY)")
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
         * Measures round-trip Binder ping latency against a bound JARVIS client when connected.
         */
        fun measureBoundClientPingLatencyMs(): Long? {
            if (verifiedClients.isEmpty()) return null
            val start = SystemClock.elapsedRealtime()
            val cur = TelecomCallCoordinator.currentCall.value
            val probeCallId = cur?.callId ?: ""
            val probeNum = cur?.phoneNumber ?: ""
            var responded = false
            for ((pkg, cb) in verifiedClients) {
                try {
                    cb.isAiReadyForCall(probeCallId, probeNum)
                    responded = true
                    break
                } catch (e: Exception) {
                    Log.w(TAG, "Ping failed on $pkg: ${e.message}")
                    verifiedClients.remove(pkg)
                    refreshConnectionStates()
                }
            }
            return if (responded) (SystemClock.elapsedRealtime() - start).coerceAtLeast(1L) else null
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

            val startedMs = SystemClock.elapsedRealtime()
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
                val rtt = (SystemClock.elapsedRealtime() - startedMs).coerceAtLeast(1L)
                appContextRef?.let {
                    JarvisBridgeClient.onPongReceived(it, verifiedClients.keys.firstOrNull(), 0L)
                }
                appendLog("FAILSAFE", "isAiReadyForCall() -> $result in ${rtt}ms")
                result
            }
        }

        fun notifyIncomingCall(callId: String, phoneNumber: String, callerName: String) {
            var delivered = false
            for ((pkg, cb) in verifiedClients) {
                try {
                    cb.onIncomingCall(callId, phoneNumber, callerName)
                    delivered = true
                } catch (_: Exception) {
                    verifiedClients.remove(pkg)
                    refreshConnectionStates()
                }
            }
            if (!delivered) {
                JarvisBridgeClient.enqueueEvent(
                    BufferedBridgeEvent(
                        idempotencyKey = "INCOMING:$callId",
                        eventType = "ON_INCOMING_CALL",
                        callId = callId,
                        state = "INCOMING_RINGING",
                        phoneNumber = phoneNumber,
                        callerName = callerName
                    )
                )
            }
            sendBroadcastFallback("ON_INCOMING_CALL", callId, phoneNumber, callerName)
        }

        fun notifyCallStateChanged(callId: String, state: String, phoneNumber: String, isAiHandled: Boolean) {
            var delivered = false
            for ((pkg, cb) in verifiedClients) {
                try {
                    cb.onCallStateChanged(callId, state, phoneNumber, isAiHandled)
                    delivered = true
                } catch (_: Exception) {
                    verifiedClients.remove(pkg)
                    refreshConnectionStates()
                }
            }
            if (!delivered) {
                JarvisBridgeClient.enqueueEvent(
                    BufferedBridgeEvent(
                        idempotencyKey = "STATE:$callId:$state:$isAiHandled",
                        eventType = "ON_CALL_STATE_CHANGED",
                        callId = callId,
                        state = state,
                        phoneNumber = phoneNumber,
                        isAiHandled = isAiHandled
                    )
                )
            }
            sendBroadcastFallback("ON_CALL_STATE_CHANGED", callId, phoneNumber, state, isAiHandled = isAiHandled)
        }

        /**
         * Triple-Guard Call Teardown Notification:
         * Emits BOTH AIDL `DISCONNECTED` callback AND explicit `CALL_ENDED` + `ON_CALL_STATE_CHANGED`
         * broadcasts carrying disconnect cause + duration so JARVIS AI never retains ghost calls.
         */
        fun notifyCallEnded(
            callId: String,
            phoneNumber: String,
            callerName: String,
            isAiHandled: Boolean,
            disconnectInfo: CallDisconnectInfo,
            durationSec: Int
        ) {
            var delivered = false
            for ((pkg, cb) in verifiedClients) {
                try {
                    cb.onCallStateChanged(callId, "DISCONNECTED", phoneNumber, isAiHandled)
                    delivered = true
                } catch (_: Exception) {
                    verifiedClients.remove(pkg)
                    refreshConnectionStates()
                }
            }
            if (!delivered) {
                JarvisBridgeClient.enqueueEvent(
                    BufferedBridgeEvent(
                        idempotencyKey = "ENDED:$callId",
                        eventType = "CALL_ENDED",
                        callId = callId,
                        state = "DISCONNECTED",
                        phoneNumber = phoneNumber,
                        callerName = callerName,
                        isAiHandled = isAiHandled,
                        disconnectCode = disconnectInfo.code,
                        disconnectReason = disconnectInfo.summary(),
                        durationSec = durationSec
                    )
                )
            }
            // Emit explicit CALL_ENDED + legacy DISCONNECTED fallback broadcasts
            sendBroadcastFallback(
                eventType = "CALL_ENDED",
                callId = callId,
                arg1 = phoneNumber,
                arg2 = disconnectInfo.summary().ifBlank { "DISCONNECTED" },
                isAiHandled = isAiHandled,
                disconnectCode = disconnectInfo.code,
                disconnectReason = disconnectInfo.summary(),
                durationSec = durationSec
            )
            sendBroadcastFallback(
                eventType = "ON_CALL_STATE_CHANGED",
                callId = callId,
                arg1 = phoneNumber,
                arg2 = "DISCONNECTED",
                isAiHandled = isAiHandled,
                disconnectCode = disconnectInfo.code,
                disconnectReason = disconnectInfo.summary(),
                durationSec = durationSec
            )
            appendLog("OUTBOUND", "CALL_ENDED callId=$callId dur=${durationSec}s (${disconnectInfo.summary()})")
        }

        fun notifyAiHandoverRequested(callId: String, phoneNumber: String, callerName: String) {
            var delivered = false
            for ((pkg, cb) in verifiedClients) {
                try {
                    cb.onAiHandoverRequested(callId, phoneNumber, callerName)
                    delivered = true
                } catch (_: Exception) {
                    verifiedClients.remove(pkg)
                    refreshConnectionStates()
                }
            }
            if (!delivered) {
                JarvisBridgeClient.enqueueEvent(
                    BufferedBridgeEvent(
                        idempotencyKey = "AI_HANDOVER:$callId:${System.currentTimeMillis() / 500L}",
                        eventType = "ON_AI_HANDOVER_REQUESTED",
                        callId = callId,
                        state = "ACTIVE_AI_HANDOVER",
                        phoneNumber = phoneNumber,
                        callerName = callerName,
                        isAiHandled = true
                    )
                )
            }
            sendBroadcastFallback("ON_AI_HANDOVER_REQUESTED", callId, phoneNumber, callerName, isAiHandled = true)
        }

        fun notifyUserManualTakeover(callId: String) {
            var delivered = false
            for ((pkg, cb) in verifiedClients) {
                try {
                    cb.onUserManualTakeover(callId)
                    delivered = true
                } catch (_: Exception) {
                    verifiedClients.remove(pkg)
                    refreshConnectionStates()
                }
            }
            if (!delivered) {
                JarvisBridgeClient.enqueueEvent(
                    BufferedBridgeEvent(
                        idempotencyKey = "AI_TAKEOVER:$callId:${System.currentTimeMillis() / 500L}",
                        eventType = "AI_TAKEOVER",
                        callId = callId,
                        state = "ACTIVE_HUMAN_TAKEOVER",
                        phoneNumber = "",
                        isAiHandled = false
                    )
                )
            }
            sendBroadcastFallback("AI_TAKEOVER", callId, "", "HUMAN_TAKEOVER", isAiHandled = false)
            sendBroadcastFallback("ON_USER_MANUAL_TAKEOVER", callId, "", "", isAiHandled = false)
        }

        fun notifyRecordingCompleted(callId: String, filePath: String, durationMs: Long) {
            var delivered = false
            for ((pkg, cb) in verifiedClients) {
                try {
                    cb.onRecordingCompleted(callId, filePath, durationMs)
                    delivered = true
                } catch (_: Exception) {
                    verifiedClients.remove(pkg)
                    refreshConnectionStates()
                }
            }
            if (!delivered) {
                JarvisBridgeClient.enqueueEvent(
                    BufferedBridgeEvent(
                        idempotencyKey = "REC_DONE:$callId:$filePath",
                        eventType = "ON_RECORDING_COMPLETED",
                        callId = callId,
                        state = "RECORDING_COMPLETED",
                        phoneNumber = "",
                        filePath = filePath,
                        durationMs = durationMs
                    )
                )
            }
            sendBroadcastFallback(
                eventType = "ON_RECORDING_COMPLETED",
                callId = callId,
                arg1 = filePath,
                arg2 = durationMs.toString(),
                durationSec = (durationMs / 1000L).toInt()
            )
        }

        /**
         * Immediately synchronizes the live snapshot (`IDLE` if no call exists) and replays
         * buffered events whenever `com.jarvis.assistant` binds or reconnects.
         */
        fun pushLiveSnapshotAndFlushBuffer(
            pkg: String,
            callback: IJarvisBridgeCallback
        ) {
            try {
                val cur = TelecomCallCoordinator.currentCall.value
                if (cur == null || cur.state == CallLifecycleState.DISCONNECTED || cur.state == CallLifecycleState.IDLE) {
                    callback.onCallStateChanged("", "IDLE", "", false)
                    sendBroadcastFallback("LIVE_SNAPSHOT", "", "", "IDLE", isAiHandled = false)
                    appendLog("OUTBOUND", "Pushed live IDLE snapshot to reconnected '$pkg'")
                } else {
                    callback.onCallStateChanged(cur.callId, cur.state.name, cur.phoneNumber, cur.isAiHandled)
                    appendLog("OUTBOUND", "Pushed live ${cur.state.name} snapshot (${cur.callId}) to '$pkg'")
                }

                val buffered = JarvisBridgeClient.drainBufferedEvents()
                for (ev in buffered) {
                    when (ev.eventType) {
                        "ON_INCOMING_CALL" -> callback.onIncomingCall(ev.callId, ev.phoneNumber, ev.callerName)
                        "CALL_ENDED" -> callback.onCallStateChanged(ev.callId, "DISCONNECTED", ev.phoneNumber, ev.isAiHandled)
                        "AI_TAKEOVER" -> callback.onUserManualTakeover(ev.callId)
                        "ON_AI_HANDOVER_REQUESTED" -> callback.onAiHandoverRequested(ev.callId, ev.phoneNumber, ev.callerName)
                        "ON_RECORDING_COMPLETED" -> callback.onRecordingCompleted(ev.callId, ev.filePath, ev.durationMs)
                        else -> callback.onCallStateChanged(ev.callId, ev.state, ev.phoneNumber, ev.isAiHandled)
                    }
                }
                if (buffered.isNotEmpty()) {
                    appendLog("OUTBOUND", "Replayed ${buffered.size} ring-buffered event(s) to '$pkg'")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed snapshot push to $pkg: ${e.message}")
            }
        }

        private fun sendBroadcastFallback(
            eventType: String,
            callId: String,
            arg1: String,
            arg2: String,
            isAiHandled: Boolean = false,
            disconnectCode: Int = 0,
            disconnectReason: String = "",
            durationSec: Int = 0
        ) {
            val ctx = appContextRef ?: return
            try {
                val intent = Intent(ACTION_AI_BROADCAST_EVENT).apply {
                    putExtra("event", eventType)
                    putExtra("callId", callId)
                    putExtra("arg1", arg1)
                    putExtra("arg2", arg2)
                    putExtra("phoneNumber", arg1)
                    putExtra("isAiHandled", isAiHandled)
                    putExtra("disconnectCode", disconnectCode)
                    putExtra("disconnectReason", disconnectReason)
                    putExtra("durationSec", durationSec)
                    putExtra("timestampMs", System.currentTimeMillis())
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
                    put("source", rec.source)
                    put("simSlot", rec.simSlot)
                    put("integrityStatus", rec.integrityStatus)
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
        JarvisBridgeClient.initializeAndScheduleReconnect(applicationContext)
    }

    private fun isCallerUidVerifiedForPackage(declaredPkg: String): Boolean {
        val callingUid = Binder.getCallingUid()
        if (callingUid == android.os.Process.myUid()) return true
        return try {
            val packagesForUid = packageManager.getPackagesForUid(callingUid).orEmpty()
            packagesForUid.contains(declaredPkg)
        } catch (_: Exception) {
            false
        }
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

            if (!isCallerUidVerifiedForPackage(pkg)) {
                appendLog("SECURITY_REJECT", "Rejected spoofed UID for package '$pkg'")
                return false
            }

            val repo = PhoneDataRepository.getInstance(applicationContext)
            val settings = repo.settings.value

            val tokenMatches = token == settings.pairingToken && settings.pairingToken.isNotBlank()
            val packageAllowed = settings.autoTrustTokenClients ||
                (settings.trustedPackageId.isNotBlank() && pkg == settings.trustedPackageId) ||
                JarvisBridgeClient.KNOWN_ASSISTANT_PACKAGES.contains(pkg)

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
            JarvisBridgeClient.onInboundClientConnected(applicationContext, pkg)
            appendLog("INBOUND", "Authenticated external JARVIS client '$pkg'")

            // Immediately push real live call state (IDLE if empty) + flush missed Ring-Buffer events
            pushLiveSnapshotAndFlushBuffer(pkg, callback)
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
            JarvisBridgeClient.onInboundClientDisconnected(applicationContext)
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
            return TelecomCallCoordinator.rejectOrDisconnectCall(
                context = applicationContext,
                callId = callId,
                enforceCallIdMatch = !callId.isNullOrBlank()
            )
        }

        override fun disconnectCall(callId: String?): Boolean {
            appendLog("AIDL_CMD", "disconnectCall(callId=$callId)")
            return TelecomCallCoordinator.rejectOrDisconnectCall(
                context = applicationContext,
                callId = callId,
                enforceCallIdMatch = !callId.isNullOrBlank()
            )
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
            // Never allow dual AudioRecord contention when FULL_AI_ASSISTANT owns the call
            if (!TelecomCallCoordinator.shouldDialerRecordActiveCall(
                    recordingMode = settings.recordingMode,
                    isAiHandled = cur.isAiHandled,
                    callingMode = cur.callingMode,
                    isManualTrigger = true
                )
            ) {
                appendLog("FAILSAFE", "Deferred Dialer recorder: FULL_AI_ASSISTANT owns active call ${cur.callId}")
                return false
            }
            return CallRecorderEngine.startRecording(
                context = applicationContext,
                callId = callId ?: cur.callId,
                callerName = cur.callerName,
                phoneNumber = cur.phoneNumber,
                callType = if (cur.isIncoming) "INCOMING" else "OUTGOING",
                aiHandled = cur.isAiHandled,
                format = settings.recordingFormat,
                simSlot = cur.simSlot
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

        override fun takeOverCall(callId: String?): Boolean {
            appendLog("AIDL_CMD", "takeOverCall(callId=$callId)")
            return TelecomCallCoordinator.userManualTakeoverFromAi(
                context = applicationContext,
                requestedCallId = callId
            )
        }

        override fun setCallingMode(mode: String?): Boolean {
            val parsed = JarvisCallingMode.fromWire(mode)
            appendLog("AIDL_CMD", "setCallingMode(mode=${parsed.wireValue})")
            TelecomCallCoordinator.updateCallingMode(applicationContext, parsed)
            return true
        }

        override fun endCall(callId: String?): Boolean {
            appendLog("AIDL_CMD", "endCall(callId=$callId)")
            return TelecomCallCoordinator.rejectOrDisconnectCall(
                context = applicationContext,
                callId = callId,
                enforceCallIdMatch = true
            )
        }

        override fun pingBridge(): Long {
            val now = System.currentTimeMillis()
            JarvisBridgeClient.onPongReceived(applicationContext, verifiedClients.keys.firstOrNull(), now)
            return now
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
        JarvisBridgeService.setAppContext(context)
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
            "PONG_BRIDGE" -> {
                val seq = intent.getLongExtra("pingSeqTimestamp", 0L)
                JarvisBridgeClient.onPongReceived(context, senderPkg, seq)
            }
            "SET_CALLING_MODE" -> {
                val mode = JarvisCallingMode.fromWire(intent.getStringExtra("callingMode"))
                TelecomCallCoordinator.updateCallingMode(context, mode)
            }
            "AI_TAKEOVER", "TAKE_OVER_CALL" -> {
                TelecomCallCoordinator.userManualTakeoverFromAi(context, callId)
            }
            "PLACE_CALL" -> {
                val number = intent.getStringExtra("phoneNumber").orEmpty()
                val simSlot = intent.getIntExtra("simSlot", 1)
                TelecomCallCoordinator.placeOutgoingCall(context, number, simSlot)
            }
            "ANSWER_CALL" -> {
                val speaker = intent.getBooleanExtra("enableSpeaker", true)
                TelecomCallCoordinator.answerCall(context, callId, enableSpeaker = speaker, answeredByJarvisAi = true)
            }
            "REJECT_CALL", "DISCONNECT_CALL", "END_CALL" -> {
                TelecomCallCoordinator.rejectOrDisconnectCall(
                    context = context,
                    callId = callId,
                    enforceCallIdMatch = !callId.isNullOrBlank()
                )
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
                if (cur != null && TelecomCallCoordinator.shouldDialerRecordActiveCall(
                        recordingMode = settings.recordingMode,
                        isAiHandled = cur.isAiHandled,
                        callingMode = cur.callingMode,
                        isManualTrigger = true
                    )
                ) {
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
            "STOP_RECORDING" -> CallRecorderEngine.stopRecording(context)
        }
    }
}
