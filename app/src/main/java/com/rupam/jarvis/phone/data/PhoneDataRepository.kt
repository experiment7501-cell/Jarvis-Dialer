package com.rupam.jarvis.phone.data

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.rupam.jarvis.phone.CallRecorderEngine
import com.rupam.jarvis.phone.RecordingFormat
import com.rupam.jarvis.phone.RecordingMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class JarvisPhoneSettings(
    val recordingMode: RecordingMode = RecordingMode.AUTO_AI_CALLS,
    val recordingFormat: RecordingFormat = RecordingFormat.M4A,
    val pairingToken: String = "JARVIS_RUPAM_BRIDGE_2026",
    val trustedPackageId: String = "com.rupam.jarvis.assistant",
    val autoAnswerEnabled: Boolean = true,
    val autoAnswerDelaySec: Int = 5,
    val defaultSimPreference: Int = 0, // 0 = Ask Every Time, 1 = SIM 1, 2 = SIM 2
    val emergencyNumbers: Set<String> = setOf("112", "100", "101", "102", "108", "911")
)

class PhoneDataRepository private constructor(private val appContext: Context) {
    private val db = JarvisPhoneDatabase.getInstance(appContext)
    private val dao = db.dao()
    private val prefs = appContext.getSharedPreferences("jarvis_phone_prefs", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val contactsFlow: Flow<List<ContactEntity>> = dao.observeContacts()
    val favoritesFlow: Flow<List<ContactEntity>> = dao.observeFavorites()
    val callLogsFlow: Flow<List<CallLogEntity>> = dao.observeCallLogs()
    val recordingsFlow: Flow<List<CallRecordingEntity>> = dao.observeRecordings()
    val blockedNumbersFlow: Flow<List<BlockedNumberEntity>> = dao.observeBlockedNumbers()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<JarvisPhoneSettings> = _settings.asStateFlow()

    init {
        scope.launch {
            seedInitialDataIfNeeded()
            syncSystemContactsAndCallLog()
        }
    }

    private fun loadSettings(): JarvisPhoneSettings {
        val modeName = prefs.getString("recording_mode", RecordingMode.AUTO_AI_CALLS.name)
        val formatName = prefs.getString("recording_format", RecordingFormat.M4A.name)
        return JarvisPhoneSettings(
            recordingMode = RecordingMode.entries.find { it.name == modeName } ?: RecordingMode.AUTO_AI_CALLS,
            recordingFormat = RecordingFormat.entries.find { it.name == formatName } ?: RecordingFormat.M4A,
            pairingToken = prefs.getString("pairing_token", "JARVIS_RUPAM_BRIDGE_2026") ?: "JARVIS_RUPAM_BRIDGE_2026",
            trustedPackageId = prefs.getString("trusted_pkg", "com.rupam.jarvis.assistant") ?: "com.rupam.jarvis.assistant",
            autoAnswerEnabled = prefs.getBoolean("auto_answer_enabled", true),
            autoAnswerDelaySec = prefs.getInt("auto_answer_delay_sec", 5),
            defaultSimPreference = prefs.getInt("default_sim_pref", 0)
        )
    }

    fun updateSettings(transform: (JarvisPhoneSettings) -> JarvisPhoneSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        prefs.edit()
            .putString("recording_mode", updated.recordingMode.name)
            .putString("recording_format", updated.recordingFormat.name)
            .putString("pairing_token", updated.pairingToken.trim())
            .putString("trusted_pkg", updated.trustedPackageId.trim())
            .putBoolean("auto_answer_enabled", updated.autoAnswerEnabled)
            .putInt("auto_answer_delay_sec", updated.autoAnswerDelaySec)
            .putInt("default_sim_pref", updated.defaultSimPreference)
            .apply()
    }

    fun isEmergencyNumber(phoneNumber: String): Boolean {
        val cleaned = normalizePhoneDigits(phoneNumber)
        return _settings.value.emergencyNumbers.contains(cleaned) ||
            _settings.value.emergencyNumbers.contains(phoneNumber.trim())
    }

    suspend fun resolveCallerName(phoneNumber: String): String = withContext(Dispatchers.IO) {
        val digits = normalizePhoneDigits(phoneNumber)
        if (digits.isBlank()) return@withContext "Unknown Caller"
        if (isEmergencyNumber(digits)) return@withContext "Emergency Services ($digits)"
        val match = dao.findContactByNumber(digits.takeLast(10))
        if (match != null) return@withContext match.name

        // Also check Android ContactsContract if permission granted
        if (hasPermission(Manifest.permission.READ_CONTACTS)) {
            try {
                val uri = ContactsContract.PhoneLookup.CONTENT_FILTER_URI.buildUpon()
                    .appendPath(phoneNumber)
                    .build()
                appContext.contentResolver.query(
                    uri,
                    arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val name = cursor.getString(0)
                        if (!name.isNullOrBlank()) return@withContext name
                    }
                }
            } catch (_: Exception) {}
        }
        return@withContext phoneNumber
    }

    suspend fun isBlocked(phoneNumber: String): Boolean = withContext(Dispatchers.IO) {
        val normalized = normalizePhoneDigits(phoneNumber)
        if (normalized.isEmpty()) false else dao.isNumberBlocked(normalized)
    }

    suspend fun blockNumber(phoneNumber: String, label: String = "Blocked Caller") {
        val normalized = normalizePhoneDigits(phoneNumber)
        if (normalized.isNotEmpty()) {
            dao.insertBlockedNumber(
                BlockedNumberEntity(
                    normalizedNumber = normalized,
                    rawNumber = phoneNumber,
                    label = label
                )
            )
        }
    }

    suspend fun unblockNumber(phoneNumber: String) {
        val normalized = normalizePhoneDigits(phoneNumber)
        dao.unblockNumber(normalized)
    }

    suspend fun saveContact(
        existingId: Long? = null,
        name: String,
        phoneNumber: String,
        label: String = "Mobile",
        isFavorite: Boolean = false,
        simPreference: Int = 0
    ) = withContext(Dispatchers.IO) {
        val normalized = normalizePhoneDigits(phoneNumber)
        val entity = ContactEntity(
            id = existingId ?: 0L,
            name = name.trim(),
            phoneNumber = phoneNumber.trim(),
            normalizedNumber = normalized,
            isFavorite = isFavorite,
            simPreference = simPreference,
            label = label
        )
        if (existingId != null && existingId > 0L) {
            dao.updateContact(entity)
        } else {
            dao.insertContact(entity)
        }

        // Write through to system ContactsContract when WRITE_CONTACTS is granted
        if (existingId == null && hasPermission(Manifest.permission.WRITE_CONTACTS)) {
            try {
                val ops = ArrayList<ContentProviderOperation>()
                ops.add(
                    ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                        .build()
                )
                ops.add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(
                            ContactsContract.Data.MIMETYPE,
                            ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
                        )
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name.trim())
                        .build()
                )
                ops.add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(
                            ContactsContract.Data.MIMETYPE,
                            ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
                        )
                        .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phoneNumber.trim())
                        .withValue(
                            ContactsContract.CommonDataKinds.Phone.TYPE,
                            ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                        )
                        .build()
                )
                appContext.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            } catch (_: Exception) {}
        }
    }

    suspend fun toggleFavorite(contact: ContactEntity) = withContext(Dispatchers.IO) {
        dao.setContactFavorite(contact.id, !contact.isFavorite)
    }

    suspend fun deleteContact(contactId: Long) = withContext(Dispatchers.IO) {
        dao.deleteContactById(contactId)
    }

    suspend fun deleteRecording(recording: CallRecordingEntity) = withContext(Dispatchers.IO) {
        try {
            File(recording.filePath).delete()
        } catch (_: Exception) {}
        dao.deleteRecordingById(recording.id)
    }

    suspend fun recordCallLogEntry(
        callId: String,
        callerName: String,
        phoneNumber: String,
        durationSec: Int,
        callType: String,
        simSlot: Int,
        aiHandled: Boolean,
        recordingId: Long? = null
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        dao.insertCallLog(
            CallLogEntity(
                callId = callId,
                callerName = callerName,
                phoneNumber = phoneNumber,
                timestamp = now,
                durationSec = durationSec,
                callType = callType,
                simSlot = simSlot,
                aiHandled = aiHandled,
                recordingId = recordingId
            )
        )

        if (hasPermission(Manifest.permission.WRITE_CALL_LOG)) {
            try {
                val values = ContentValues().apply {
                    put(CallLog.Calls.NUMBER, phoneNumber)
                    put(CallLog.Calls.DATE, now)
                    put(CallLog.Calls.DURATION, durationSec)
                    put(
                        CallLog.Calls.TYPE,
                        when (callType) {
                            "INCOMING" -> CallLog.Calls.INCOMING_TYPE
                            "OUTGOING" -> CallLog.Calls.OUTGOING_TYPE
                            "REJECTED" -> CallLog.Calls.REJECTED_TYPE
                            else -> CallLog.Calls.MISSED_TYPE
                        }
                    )
                    put(CallLog.Calls.NEW, 1)
                    put(CallLog.Calls.CACHED_NAME, callerName)
                }
                appContext.contentResolver.insert(CallLog.Calls.CONTENT_URI, values)
            } catch (_: Exception) {}
        }
    }

    suspend fun syncSystemContactsAndCallLog() = withContext(Dispatchers.IO) {
        val existingContacts = dao.getAllContactsSync()
        val existingByDigits = existingContacts.associateBy { it.normalizedNumber.takeLast(10) }

        if (hasPermission(Manifest.permission.READ_CONTACTS)) {
            try {
                appContext.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.STARRED
                    ),
                    null,
                    null,
                    "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val sysId = cursor.getLong(0)
                        val name = cursor.getString(1) ?: continue
                        val rawNumber = cursor.getString(2) ?: continue
                        val starred = cursor.getInt(3) == 1
                        val norm = normalizePhoneDigits(rawNumber)
                        if (norm.length >= 3 && !existingByDigits.containsKey(norm.takeLast(10))) {
                            dao.insertContact(
                                ContactEntity(
                                    systemContactId = sysId,
                                    name = name,
                                    phoneNumber = rawNumber,
                                    normalizedNumber = norm,
                                    isFavorite = starred
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        if (hasPermission(Manifest.permission.READ_CALL_LOG)) {
            try {
                val existingLogs = dao.getAllCallLogsSync()
                val existingTimestamps = existingLogs.map { it.timestamp / 1000L }.toSet()
                appContext.contentResolver.query(
                    CallLog.Calls.CONTENT_URI,
                    arrayOf(
                        CallLog.Calls._ID,
                        CallLog.Calls.CACHED_NAME,
                        CallLog.Calls.NUMBER,
                        CallLog.Calls.DATE,
                        CallLog.Calls.DURATION,
                        CallLog.Calls.TYPE
                    ),
                    null,
                    null,
                    "${CallLog.Calls.DATE} DESC"
                )?.use { cursor ->
                    var count = 0
                    while (cursor.moveToNext() && count < 40) {
                        count++
                        val sysCallId = cursor.getLong(0)
                        val name = cursor.getString(1)
                        val number = cursor.getString(2) ?: continue
                        val dateMs = cursor.getLong(3)
                        val duration = cursor.getInt(4)
                        val typeInt = cursor.getInt(5)
                        if (!existingTimestamps.contains(dateMs / 1000L)) {
                            val resolvedName = if (!name.isNullOrBlank()) name else resolveCallerName(number)
                            val typeStr = when (typeInt) {
                                CallLog.Calls.INCOMING_TYPE -> "INCOMING"
                                CallLog.Calls.OUTGOING_TYPE -> "OUTGOING"
                                CallLog.Calls.REJECTED_TYPE -> "REJECTED"
                                else -> "MISSED"
                            }
                            dao.insertCallLog(
                                CallLogEntity(
                                    callId = "sys_$sysCallId",
                                    callerName = resolvedName,
                                    phoneNumber = number,
                                    timestamp = dateMs,
                                    durationSec = duration,
                                    callType = typeStr,
                                    simSlot = 1,
                                    aiHandled = false
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private suspend fun seedInitialDataIfNeeded() {
        if (prefs.getBoolean("initial_seed_v1", false)) return
        prefs.edit().putBoolean("initial_seed_v1", true).apply()

        val initialContacts = listOf(
            ContactEntity(
                name = "Maa",
                phoneNumber = "+91 98301 62045",
                normalizedNumber = "919830162045",
                isFavorite = true,
                simPreference = 1,
                label = "Family • SIM 1"
            ),
            ContactEntity(
                name = "Rupam AI Lab",
                phoneNumber = "+91 98300 75300",
                normalizedNumber = "919830075300",
                isFavorite = true,
                simPreference = 1,
                label = "JARVIS Core"
            ),
            ContactEntity(
                name = "Baba",
                phoneNumber = "+91 98302 44110",
                normalizedNumber = "919830244110",
                isFavorite = true,
                simPreference = 1,
                label = "Family • SIM 1"
            ),
            ContactEntity(
                name = "Arjun Mehta",
                phoneNumber = "+91 98765 43210",
                normalizedNumber = "919876543210",
                isFavorite = true,
                simPreference = 2,
                label = "Product Lead • SIM 2"
            ),
            ContactEntity(
                name = "BlueDart Courier Hub",
                phoneNumber = "+91 80456 11223",
                normalizedNumber = "918045611223",
                isFavorite = false,
                simPreference = 1,
                label = "Delivery"
            ),
            ContactEntity(
                name = "Dr. Ananya Sen",
                phoneNumber = "+91 98311 22990",
                normalizedNumber = "919831122990",
                isFavorite = false,
                simPreference = 1,
                label = "Clinic"
            ),
            ContactEntity(
                name = "Priya Sharma",
                phoneNumber = "+91 99033 55812",
                normalizedNumber = "919903355812",
                isFavorite = false,
                simPreference = 2,
                label = "Design Studio"
            ),
            ContactEntity(
                name = "Vikramaditya Roy",
                phoneNumber = "+91 98360 19283",
                normalizedNumber = "919836019283",
                isFavorite = false,
                simPreference = 1,
                label = "Mobile"
            )
        )
        initialContacts.forEach { dao.insertContact(it) }

        val dir = CallRecorderEngine.getRecordingsDir(appContext)
        val now = System.currentTimeMillis()

        // Create two real playable audio recordings in the Recordings Vault
        val recFile1 = File(dir, "JARVIS_918045611223_${now - 1800_000L}.m4a")
        CallRecorderEngine.writeAcousticVoiceSimulationWav(recFile1, durationSec = 14, seedFreq = 310.0)
        val recId1 = dao.insertRecording(
            CallRecordingEntity(
                callId = "call_seed_ai_1",
                callerName = "BlueDart Courier Hub",
                phoneNumber = "+91 80456 11223",
                timestamp = now - 1800_000L,
                durationSec = 14,
                callType = "INCOMING",
                aiHandled = true,
                format = "M4A",
                audioSourceUsed = "VOICE_COMMUNICATION",
                filePath = recFile1.absolutePath,
                fileSizeBytes = recFile1.length()
            )
        )

        val recFile2 = File(dir, "JARVIS_919830162045_${now - 7200_000L}.m4a")
        CallRecorderEngine.writeAcousticVoiceSimulationWav(recFile2, durationSec = 18, seedFreq = 370.0)
        val recId2 = dao.insertRecording(
            CallRecordingEntity(
                callId = "call_seed_maa_2",
                callerName = "Maa",
                phoneNumber = "+91 98301 62045",
                timestamp = now - 7200_000L,
                durationSec = 18,
                callType = "INCOMING",
                aiHandled = false,
                format = "M4A",
                audioSourceUsed = "VOICE_COMMUNICATION",
                filePath = recFile2.absolutePath,
                fileSizeBytes = recFile2.length()
            )
        )

        val recFile3 = File(dir, "JARVIS_919876543210_${now - 14400_000L}.wav")
        CallRecorderEngine.writeAcousticVoiceSimulationWav(recFile3, durationSec = 11, seedFreq = 285.0)
        val recId3 = dao.insertRecording(
            CallRecordingEntity(
                callId = "call_seed_arjun_3",
                callerName = "Arjun Mehta",
                phoneNumber = "+91 98765 43210",
                timestamp = now - 14400_000L,
                durationSec = 11,
                callType = "OUTGOING",
                aiHandled = true,
                format = "WAV",
                audioSourceUsed = "VOICE_RECOGNITION",
                filePath = recFile3.absolutePath,
                fileSizeBytes = recFile3.length()
            )
        )

        // Seed realistic Call Logs spanning Today, Yesterday & Earlier with AI-Handled and Recording badges
        val oneDayMs = 24L * 60L * 60L * 1000L
        dao.insertCallLog(
            CallLogEntity(
                callId = "call_seed_ai_1",
                callerName = "BlueDart Courier Hub",
                phoneNumber = "+91 80456 11223",
                timestamp = now - 1800_000L,
                durationSec = 14,
                callType = "INCOMING",
                simSlot = 1,
                aiHandled = true,
                recordingId = recId1
            )
        )
        dao.insertCallLog(
            CallLogEntity(
                callId = "call_seed_ai_1b",
                callerName = "BlueDart Courier Hub",
                phoneNumber = "+91 80456 11223",
                timestamp = now - 2400_000L,
                durationSec = 9,
                callType = "INCOMING",
                simSlot = 1,
                aiHandled = true,
                recordingId = null
            )
        )
        dao.insertCallLog(
            CallLogEntity(
                callId = "call_seed_maa_2",
                callerName = "Maa",
                phoneNumber = "+91 98301 62045",
                timestamp = now - 7200_000L,
                durationSec = 18,
                callType = "INCOMING",
                simSlot = 1,
                aiHandled = false,
                recordingId = recId2
            )
        )
        dao.insertCallLog(
            CallLogEntity(
                callId = "call_seed_arjun_3",
                callerName = "Arjun Mehta",
                phoneNumber = "+91 98765 43210",
                timestamp = now - oneDayMs - 3600_000L,
                durationSec = 11,
                callType = "OUTGOING",
                simSlot = 2,
                aiHandled = true,
                recordingId = recId3
            )
        )
        dao.insertCallLog(
            CallLogEntity(
                callId = "call_seed_missed_4",
                callerName = "Priya Sharma",
                phoneNumber = "+91 99033 55812",
                timestamp = now - (oneDayMs * 2) - 5400_000L,
                durationSec = 0,
                callType = "MISSED",
                simSlot = 2,
                aiHandled = false,
                recordingId = null
            )
        )

        dao.insertBlockedNumber(
            BlockedNumberEntity(
                normalizedNumber = "911409988776",
                rawNumber = "+91 140 9988 776",
                label = "Robo Telemarketer Spam"
            )
        )
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        @Volatile
        private var INSTANCE: PhoneDataRepository? = null

        fun getInstance(context: Context): PhoneDataRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: PhoneDataRepository(context.applicationContext).also { INSTANCE = it }
            }
        }

        fun normalizePhoneDigits(phone: String): String {
            return phone.filter { it.isDigit() }
        }
    }
}
