package com.rupam.jarvis.phone

import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log
import com.rupam.jarvis.phone.data.PhoneDataRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Intercepts incoming caller number before ringing (`ROLE_CALL_SCREENING`),
 * resolves contact name, checks local Room blocklist, and notifies JARVIS AI Bridge immediately.
 */
class JarvisCallScreeningService : CallScreeningService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onScreenCall(callDetails: Call.Details) {
        val phoneNumber = callDetails.handle?.schemeSpecificPart ?: ""
        val repo = PhoneDataRepository.getInstance(applicationContext)

        scope.launch {
            val isEmergency = TelecomCallCoordinator.isEmergencyNumber(phoneNumber)
            val isBlocked = !isEmergency && repo.isBlocked(phoneNumber)
            val callerName = repo.resolveCallerName(phoneNumber)

            if (isBlocked) {
                Log.i("JarvisCallScreening", "Rejecting blocked caller: $phoneNumber ($callerName)")
                val response = CallResponse.Builder()
                    .setDisallowCall(true)
                    .setRejectCall(true)
                    .setSkipCallLog(false)
                    .setSkipNotification(true)
                    .build()
                respondToCall(callDetails, response)
            } else {
                // Immediately notify JARVIS AI Bridge before ringing
                val callId = "screen_${System.currentTimeMillis()}"
                JarvisBridgeService.notifyIncomingCall(
                    callId = callId,
                    phoneNumber = phoneNumber,
                    callerName = callerName
                )
                val response = CallResponse.Builder()
                    .setDisallowCall(false)
                    .setRejectCall(false)
                    .setSkipCallLog(false)
                    .setSkipNotification(false)
                    .build()
                respondToCall(callDetails, response)
            }
        }
    }
}
