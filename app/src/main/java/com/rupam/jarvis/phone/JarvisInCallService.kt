package com.rupam.jarvis.phone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import androidx.core.app.NotificationCompat
import androidx.core.app.Person

/**
 * Production Android Telecom `InCallService`.
 * Tracks real `android.telecom.Call` lifecycles via `Call.Callback`, posts Android
 * `NotificationCompat.CallStyle` notifications (Answer / Decline / Hang Up) with
 * lock-screen full-screen intent support across Android 8–15 and all OEMs.
 */
class JarvisInCallService : InCallService() {

    companion object {
        private const val CHANNEL_ID = "jarvis_incall_high_priority"
        private const val NOTIFICATION_ID = 4091
        const val ACTION_NOTIF_ANSWER = "com.rupam.jarvis.phone.ACTION_NOTIF_ANSWER"
        const val ACTION_NOTIF_DECLINE = "com.rupam.jarvis.phone.ACTION_NOTIF_DECLINE"
        const val ACTION_NOTIF_HANGUP = "com.rupam.jarvis.phone.ACTION_NOTIF_HANGUP"
    }

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            super.onStateChanged(call, state)
            if (state == Call.STATE_DISCONNECTED) {
                TelecomCallCoordinator.onSystemTelecomCallRemoved(applicationContext, call)
            } else {
                TelecomCallCoordinator.onSystemTelecomCallUpdated(applicationContext, call, state)
                updateCallStyleNotification(call, state)
            }
        }

        override fun onDetailsChanged(call: Call, details: Call.Details?) {
            super.onDetailsChanged(call, details)
            val state = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                details?.state ?: Call.STATE_NEW
            } else {
                @Suppress("DEPRECATION")
                call.state
            }
            if (state != Call.STATE_DISCONNECTED) {
                TelecomCallCoordinator.onSystemTelecomCallUpdated(applicationContext, call, state)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        TelecomCallCoordinator.activeInCallService = this
        DeviceTelephonyController.refresh(applicationContext)
        ensureNotificationChannel()
    }

    override fun onDestroy() {
        if (TelecomCallCoordinator.activeInCallService === this) {
            TelecomCallCoordinator.activeInCallService = null
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm?.cancel(NOTIFICATION_ID)
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        call.registerCallback(callCallback)
        val state = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            call.details.state
        } else {
            @Suppress("DEPRECATION")
            call.state
        }
        updateCallStyleNotification(call, state)
        TelecomCallCoordinator.onSystemTelecomCallAdded(applicationContext, call)
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callCallback)
        TelecomCallCoordinator.onSystemTelecomCallRemoved(applicationContext, call)
        if (calls.isEmpty()) {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.cancel(NOTIFICATION_ID)
        }
        super.onCallRemoved(call)
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        super.onCallAudioStateChanged(audioState)
        audioState ?: return
        // One-way sync from Telecom into coordinator (prevents audio route feedback loops)
        TelecomCallCoordinator.syncAudioStateFromTelecom(audioState)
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

    private fun updateCallStyleNotification(call: Call, state: Int) {
        val phoneNumber = call.details?.handle?.schemeSpecificPart?.ifBlank { "Private Number" } ?: "Private Number"
        val displayName = call.details?.callerDisplayName?.takeIf { it.isNotBlank() } ?: phoneNumber
        val callId = "telecom_${System.identityHashCode(call)}"

        val fullScreenIntent = Intent(this, NativeInCallActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            100,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val person = Person.Builder()
            .setName(displayName)
            .setImportant(true)
            .build()

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentIntent(contentPendingIntent)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)

        if (state == Call.STATE_RINGING) {
            val answerIntent = PendingIntent.getBroadcast(
                this,
                101,
                Intent(this, CallNotificationActionReceiver::class.java).apply {
                    action = ACTION_NOTIF_ANSWER
                    putExtra("callId", callId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val declineIntent = PendingIntent.getBroadcast(
                this,
                102,
                Intent(this, CallNotificationActionReceiver::class.java).apply {
                    action = ACTION_NOTIF_DECLINE
                    putExtra("callId", callId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder
                .setFullScreenIntent(contentPendingIntent, true)
                .setStyle(NotificationCompat.CallStyle.forIncomingCall(person, declineIntent, answerIntent))
        } else {
            val hangupIntent = PendingIntent.getBroadcast(
                this,
                103,
                Intent(this, CallNotificationActionReceiver::class.java).apply {
                    action = ACTION_NOTIF_HANGUP
                    putExtra("callId", callId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder
                .setUsesChronometer(state == Call.STATE_ACTIVE)
                .setStyle(NotificationCompat.CallStyle.forOngoingCall(person, hangupIntent))
        }

        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID, builder.build())
    }
}

/**
 * Handles Answer / Decline / Hang Up taps directly from the Android CallStyle lock-screen notification.
 */
class CallNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val callId = intent.getStringExtra("callId")
        when (intent.action) {
            JarvisInCallService.ACTION_NOTIF_ANSWER -> {
                TelecomCallCoordinator.answerCall(
                    context = context,
                    callId = callId,
                    enableSpeaker = false,
                    answeredByJarvisAi = false
                )
                TelecomCallCoordinator.launchNativeInCallActivity(context)
            }
            JarvisInCallService.ACTION_NOTIF_DECLINE,
            JarvisInCallService.ACTION_NOTIF_HANGUP -> {
                TelecomCallCoordinator.rejectOrDisconnectCall(context, callId)
            }
        }
    }
}
