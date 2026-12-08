package com.rupam.jarvis.phone

import android.Manifest
import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Pure, unit-testable snapshot of a Telecom Call used to determine the exact notification state.
 */
data class CallSnapshot(
    val callId: String,
    val state: Int,
    val phoneNumber: String,
    val displayName: String,
    val connectedAtMs: Long? = null,
    val isAiHandled: Boolean = false
)

/**
 * Deterministic notification directive resolved from all current Telecom calls.
 */
sealed class CallNotificationDirective {
    data class ShowIncoming(
        val callId: String,
        val phoneNumber: String,
        val displayName: String
    ) : CallNotificationDirective()

    data class ShowOngoing(
        val callId: String,
        val phoneNumber: String,
        val displayName: String,
        val isCallActive: Boolean,
        val connectedAtMs: Long?,
        val statusSubtitle: String
    ) : CallNotificationDirective()

    data object Dismiss : CallNotificationDirective()
}

/**
 * Pure notification decision engine for Android Telecom call states.
 * Filters out `STATE_DISCONNECTED` and `STATE_DISCONNECTING` calls so terminating calls
 * never re-post sticky ongoing notifications or block notification teardown.
 */
object CallNotificationDecisionEngine {

    fun isLiveCallState(state: Int): Boolean {
        return state != Call.STATE_DISCONNECTED &&
            state != Call.STATE_DISCONNECTING
    }

    fun resolveDirective(snapshots: List<CallSnapshot>): CallNotificationDirective {
        val liveCalls = snapshots.filter { isLiveCallState(it.state) }
        if (liveCalls.isEmpty()) {
            return CallNotificationDirective.Dismiss
        }

        val primary = liveCalls.firstOrNull { it.state == Call.STATE_RINGING }
            ?: liveCalls.firstOrNull { it.state == Call.STATE_ACTIVE }
            ?: liveCalls.firstOrNull {
                it.state == Call.STATE_DIALING ||
                    it.state == Call.STATE_CONNECTING ||
                    it.state == Call.STATE_SELECT_PHONE_ACCOUNT
            }
            ?: liveCalls.firstOrNull { it.state == Call.STATE_HOLDING }
            ?: liveCalls.first()

        val cleanName = primary.displayName.ifBlank { primary.phoneNumber.ifBlank { "Unknown Caller" } }

        return if (primary.state == Call.STATE_RINGING) {
            CallNotificationDirective.ShowIncoming(
                callId = primary.callId,
                phoneNumber = primary.phoneNumber,
                displayName = cleanName
            )
        } else {
            val isConnected = primary.state == Call.STATE_ACTIVE || primary.state == Call.STATE_HOLDING
            val subtitle = when {
                primary.isAiHandled && primary.state == Call.STATE_ACTIVE -> "JARVIS AI Speaking • Speakerphone"
                primary.state == Call.STATE_HOLDING -> "Call on Hold"
                primary.state == Call.STATE_ACTIVE -> "Ongoing Call"
                else -> "Calling..."
            }
            CallNotificationDirective.ShowOngoing(
                callId = primary.callId,
                phoneNumber = primary.phoneNumber,
                displayName = cleanName,
                isCallActive = isConnected,
                connectedAtMs = primary.connectedAtMs,
                statusSubtitle = subtitle
            )
        }
    }
}

/**
 * Production Android Telecom `InCallService`.
 * Uses deterministic call IDs via `TelecomCallCoordinator.getOrCreateCallId`,
 * maintains clean `Call.Callback` registration/unregistration, triggers the 2s reconciliation
 * watchdog, and supports Android 14–17 `phoneCall|microphone` foreground promotion.
 */
class JarvisInCallService : InCallService() {

    companion object {
        private const val TAG = "JarvisInCallService"
        private const val CHANNEL_ID = "jarvis_incall_high_priority"
        const val NOTIFICATION_ID = 4091
        const val ACTION_NOTIF_ANSWER = "com.rupam.jarvis.phone.ACTION_NOTIF_ANSWER"
        const val ACTION_NOTIF_DECLINE = "com.rupam.jarvis.phone.ACTION_NOTIF_DECLINE"
        const val ACTION_NOTIF_HANGUP = "com.rupam.jarvis.phone.ACTION_NOTIF_HANGUP"

        fun dismissCallNotification(context: Context) {
            try {
                TelecomCallCoordinator.activeInCallService?.stopForegroundAndCancelNotification()
            } catch (_: Exception) {}
            try {
                val nm = context.applicationContext.getSystemService(NotificationManager::class.java)
                nm?.cancel(NOTIFICATION_ID)
            } catch (_: Exception) {}
        }

        fun refreshCallNotification() {
            try {
                TelecomCallCoordinator.activeInCallService?.syncNotificationWithLiveCalls()
            } catch (_: Exception) {}
        }

        fun clearNotificationIfIdle(context: Context) {
            val service = TelecomCallCoordinator.activeInCallService
            val hasLiveServiceCalls = service?.hasAnyLiveCalls() == true
            val hasCoordinatorCall = TelecomCallCoordinator.hasLiveTelecomCall()
            if (!hasLiveServiceCalls && !hasCoordinatorCall) {
                dismissCallNotification(context)
            }
        }
    }

    private val trackedCalls = LinkedHashSet<Call>()

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            super.onStateChanged(call, state)
            if (state == Call.STATE_DISCONNECTED || state == Call.STATE_DISCONNECTING) {
                if (state == Call.STATE_DISCONNECTED) {
                    trackedCalls.remove(call)
                    TelecomCallCoordinator.onSystemTelecomCallRemoved(applicationContext, call)
                } else {
                    TelecomCallCoordinator.onSystemTelecomCallUpdated(applicationContext, call, state)
                }
                syncNotificationWithLiveCalls(
                    excludingCall = if (state == Call.STATE_DISCONNECTED) call else null
                )
            } else {
                trackedCalls.add(call)
                TelecomCallCoordinator.onSystemTelecomCallUpdated(applicationContext, call, state)
                syncNotificationWithLiveCalls()
            }
        }

        override fun onDetailsChanged(call: Call, details: Call.Details?) {
            super.onDetailsChanged(call, details)
            val state = extractCallState(call, details)
            if (state == Call.STATE_DISCONNECTED || state == Call.STATE_DISCONNECTING) {
                if (state == Call.STATE_DISCONNECTED) {
                    trackedCalls.remove(call)
                    TelecomCallCoordinator.onSystemTelecomCallRemoved(applicationContext, call)
                }
                syncNotificationWithLiveCalls(
                    excludingCall = if (state == Call.STATE_DISCONNECTED) call else null
                )
            } else {
                TelecomCallCoordinator.onSystemTelecomCallUpdated(applicationContext, call, state)
                syncNotificationWithLiveCalls()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        TelecomCallCoordinator.activeInCallService = this
        JarvisBridgeService.setAppContext(applicationContext)
        DeviceTelephonyController.refresh(applicationContext)
        ensureNotificationChannel()
    }

    override fun onBringToForeground(showDialpad: Boolean) {
        super.onBringToForeground(showDialpad)
        TelecomCallCoordinator.launchNativeInCallActivity(applicationContext)
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        trackedCalls.add(call)
        call.registerCallback(callCallback)
        TelecomCallCoordinator.onSystemTelecomCallAdded(applicationContext, call)
        syncNotificationWithLiveCalls()
    }

    override fun onCallRemoved(call: Call) {
        try {
            call.unregisterCallback(callCallback)
        } catch (_: Exception) {}
        trackedCalls.remove(call)
        TelecomCallCoordinator.onSystemTelecomCallRemoved(applicationContext, call)
        super.onCallRemoved(call)
        syncNotificationWithLiveCalls(excludingCall = call)
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        super.onCallAudioStateChanged(audioState)
        audioState ?: return
        TelecomCallCoordinator.syncAudioStateFromTelecom(audioState)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        trackedCalls.forEach {
            try {
                it.unregisterCallback(callCallback)
            } catch (_: Exception) {}
        }
        trackedCalls.clear()
        stopForegroundAndCancelNotification()
        TelecomCallCoordinator.onInCallServiceUnbound(applicationContext)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        trackedCalls.forEach {
            try {
                it.unregisterCallback(callCallback)
            } catch (_: Exception) {}
        }
        trackedCalls.clear()
        stopForegroundAndCancelNotification()
        if (TelecomCallCoordinator.activeInCallService === this) {
            TelecomCallCoordinator.activeInCallService = null
        }
        super.onDestroy()
    }

    fun snapshotLiveSystemCallIds(): Set<String> {
        val systemCalls = try {
            calls.orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        return systemCalls
            .filter { CallNotificationDecisionEngine.isLiveCallState(extractCallState(it, it.details)) }
            .map { TelecomCallCoordinator.getOrCreateCallId(it) }
            .toSet()
    }

    fun hasAnyLiveCalls(): Boolean {
        val allCalls = collectCurrentCalls(excludingCall = null)
        return allCalls.any { CallNotificationDecisionEngine.isLiveCallState(extractCallState(it, it.details)) }
    }

    private fun collectCurrentCalls(excludingCall: Call?): List<Call> {
        val systemCalls = try {
            calls.orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        return (systemCalls + trackedCalls)
            .distinct()
            .filter { it !== excludingCall }
    }

    fun syncNotificationWithLiveCalls(excludingCall: Call? = null) {
        val activeSession = TelecomCallCoordinator.currentCall.value
        val snapshots = collectCurrentCalls(excludingCall).map { call ->
            val callId = TelecomCallCoordinator.getOrCreateCallId(call)
            val state = extractCallState(call, call.details)
            val rawNumber = call.details?.handle?.schemeSpecificPart?.ifBlank { "Private Number" } ?: "Private Number"
            val matchedSession = activeSession?.takeIf {
                it.callId == callId ||
                    com.rupam.jarvis.phone.data.PhoneNumberMatcher.areSameNumber(it.phoneNumber, rawNumber)
            }
            val resolvedName = matchedSession?.callerName?.takeIf { it.isNotBlank() }
                ?: call.details?.callerDisplayName?.takeIf { it.isNotBlank() }
                ?: rawNumber
            CallSnapshot(
                callId = callId,
                state = state,
                phoneNumber = rawNumber,
                displayName = resolvedName,
                connectedAtMs = matchedSession?.connectedAtMs,
                isAiHandled = matchedSession?.isAiHandled == true
            )
        }

        when (val directive = CallNotificationDecisionEngine.resolveDirective(snapshots)) {
            is CallNotificationDirective.Dismiss -> {
                stopForegroundAndCancelNotification()
            }
            is CallNotificationDirective.ShowIncoming -> {
                postIncomingCallNotification(directive)
            }
            is CallNotificationDirective.ShowOngoing -> {
                postOngoingCallNotification(directive)
            }
        }
    }

    fun stopForegroundAndCancelNotification() {
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {}
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.cancel(NOTIFICATION_ID)
        } catch (_: Exception) {}
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Incoming & Ongoing Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Lock-screen incoming and active call controls for JARVIS Phone"
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildContentPendingIntent(): PendingIntent {
        val fullScreenIntent = Intent(this, NativeInCallActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
        }
        val optionsBundle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                ActivityOptions.makeBasic()
                    .setPendingIntentCreatorBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                    .toBundle()
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
        return PendingIntent.getActivity(
            this,
            100,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            optionsBundle
        )
    }

    private fun postIncomingCallNotification(directive: CallNotificationDirective.ShowIncoming) {
        ensureNotificationChannel()
        val contentPendingIntent = buildContentPendingIntent()

        val answerIntent = PendingIntent.getBroadcast(
            this,
            101,
            Intent(this, CallNotificationActionReceiver::class.java).apply {
                action = ACTION_NOTIF_ANSWER
                putExtra("callId", directive.callId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val declineIntent = PendingIntent.getBroadcast(
            this,
            102,
            Intent(this, CallNotificationActionReceiver::class.java).apply {
                action = ACTION_NOTIF_DECLINE
                putExtra("callId", directive.callId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val person = Person.Builder()
            .setName(directive.displayName)
            .setImportant(true)
            .build()

        val callStyleNotification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle(directive.displayName)
            .setContentText("Incoming call")
            .setContentIntent(contentPendingIntent)
            .setFullScreenIntent(contentPendingIntent, true)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(person, declineIntent, answerIntent))
            .build()

        val fallbackNotification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle(directive.displayName)
            .setContentText("Incoming call")
            .setContentIntent(contentPendingIntent)
            .setFullScreenIntent(contentPendingIntent, true)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Decline", declineIntent)
            .addAction(android.R.drawable.sym_action_call, "Answer", answerIntent)
            .build()

        promoteToForegroundWithFallback(callStyleNotification, fallbackNotification)
    }

    private fun postOngoingCallNotification(directive: CallNotificationDirective.ShowOngoing) {
        ensureNotificationChannel()
        val contentPendingIntent = buildContentPendingIntent()

        val hangupIntent = PendingIntent.getBroadcast(
            this,
            103,
            Intent(this, CallNotificationActionReceiver::class.java).apply {
                action = ACTION_NOTIF_HANGUP
                putExtra("callId", directive.callId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val person = Person.Builder()
            .setName(directive.displayName)
            .setImportant(true)
            .build()

        val whenTimestamp = directive.connectedAtMs ?: System.currentTimeMillis()

        val callStyleNotification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle(directive.displayName)
            .setContentText(directive.statusSubtitle)
            .setContentIntent(contentPendingIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .setWhen(whenTimestamp)
            .setUsesChronometer(directive.isCallActive)
            .setStyle(NotificationCompat.CallStyle.forOngoingCall(person, hangupIntent))
            .build()

        val fallbackNotification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle(directive.displayName)
            .setContentText(directive.statusSubtitle)
            .setContentIntent(contentPendingIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setWhen(whenTimestamp)
            .setUsesChronometer(directive.isCallActive)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Hang Up", hangupIntent)
            .build()

        promoteToForegroundWithFallback(callStyleNotification, fallbackNotification)
    }

    private fun promoteToForegroundWithFallback(
        callStyleNotification: Notification,
        fallbackNotification: Notification
    ) {
        val nm = getSystemService(NotificationManager::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val hasMic = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                val fgsType = if (hasMic) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                }
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    callStyleNotification,
                    fgsType
                )
            } else {
                startForeground(NOTIFICATION_ID, callStyleNotification)
            }
            nm?.notify(NOTIFICATION_ID, callStyleNotification)
        } catch (e: Exception) {
            Log.w(TAG, "CallStyle startForeground fallback engaged: ${e.message}")
            try {
                nm?.notify(NOTIFICATION_ID, fallbackNotification)
            } catch (_: Exception) {}
        }
    }

    private fun extractCallState(call: Call, details: Call.Details?): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            details?.state ?: call.details?.state ?: Call.STATE_NEW
        } else {
            @Suppress("DEPRECATION")
            call.state
        }
    }
}

class CallNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val callId = intent.getStringExtra("callId")
        when (intent.action) {
            JarvisInCallService.ACTION_NOTIF_ANSWER -> {
                val answered = TelecomCallCoordinator.answerCall(
                    context = context,
                    callId = callId,
                    enableSpeaker = false,
                    answeredByJarvisAi = false
                )
                if (answered) {
                    JarvisInCallService.refreshCallNotification()
                    TelecomCallCoordinator.launchNativeInCallActivity(context)
                } else if (!TelecomCallCoordinator.hasLiveTelecomCall()) {
                    JarvisInCallService.dismissCallNotification(context)
                }
            }
            JarvisInCallService.ACTION_NOTIF_DECLINE,
            JarvisInCallService.ACTION_NOTIF_HANGUP -> {
                val disconnected = TelecomCallCoordinator.rejectOrDisconnectCall(context, callId)
                if (!disconnected || !TelecomCallCoordinator.hasLiveTelecomCall()) {
                    JarvisInCallService.dismissCallNotification(context)
                } else {
                    JarvisInCallService.refreshCallNotification()
                }
            }
        }
    }
}
