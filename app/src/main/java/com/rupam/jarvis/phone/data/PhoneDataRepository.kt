package com.rupam.jarvis.phone.data

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.rupam.jarvis.phone.DeviceTelephonyController
import com.rupam.jarvis.phone.JarvisCallingMode
import com.rupam.jarvis.phone.RecordingFormat
import com.rupam.jarvis.phone.RecordingMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class JarvisThemeMode(val label: String) {
    WARM_COTTON_LIGHT("Warm Cotton"),
    WARM_OBSIDIAN_DARK("Warm Dark"),
    FOLLOW_SYSTEM("System")
}

enum class ContactSortOrder(val label: String) {
    FIRST_NAME("First name"),
    LAST_NAME("Last name")
}

enum class ContactNameFormat(val label: String) {
    FIRST_NAME_FIRST("First name first"),
    LAST_NAME_FIRST("Last name first")
}

enum class CallerIdAnnouncementMode(val label: String) {
    ALWAYS("Always"),
    HEADSET_ONLY("Headset only"),
    NEVER("Never")
}

enum class TtyAccessibilityMode(val label: String) {
    TTY_OFF("TTY Off"),
    TTY_FULL("TTY Full"),
    TTY_HCO("TTY HCO"),
    TTY_VCO("TTY VCO")
}

data class JarvisPhoneSettings(
    // Visual Theme
    val themeMode: JarvisThemeMode = JarvisThemeMode.WARM_COTTON_LIGHT,
    // Call Recording
    val recordingMode: RecordingMode = RecordingMode.AUTO_AI_CALLS,
    val recordingFormat: RecordingFormat = RecordingFormat.WAV,
    // JARVIS AI Bridge (Cross-Repo Token Auth)
    val pairingToken: String = "JARVIS_RUPAM_BRIDGE_2026",
    val trustedPackageId: String = "",
    val autoTrustTokenClients: Boolean = true,
    val jarvisCallingMode: JarvisCallingMode = JarvisCallingMode.FULL_AI_ASSISTANT,
    val autoAnswerEnabled: Boolean = true,
    val autoAnswerDelaySec: Int = 5,
    // Calling Accounts & Dual-SIM (0 = Ask Every Time, 1 = SIM 1, 2 = SIM 2)
    val defaultSimPreference: Int = 0,
    val wifiCallingEnabled: Boolean = true,
    // Assistive (Google Phone Parity)
    val callerIdAndSpamEnabled: Boolean = true,
    val filterSpamCallsEnabled: Boolean = true,
    val verifiedCallsEnabled: Boolean = true,
    val callerIdAnnouncementMode: CallerIdAnnouncementMode = CallerIdAnnouncementMode.NEVER,
    val flipToSilenceEnabled: Boolean = true,
    // Display Options (Google Phone Parity)
    val sortOrder: ContactSortOrder = ContactSortOrder.FIRST_NAME,
    val nameFormat: ContactNameFormat = ContactNameFormat.FIRST_NAME_FIRST,
    // Sounds & Vibration (Google Phone Parity)
    val playKeypadTones: Boolean = true,
    val vibrateForCalls: Boolean = true,
    val vibrateOnAnswerAndEnd: Boolean = true,
    // Quick Responses (4 Editable Google Phone SMS Templates)
    val quickResponses: List<String> = listOf(
        "Can't talk right now. What's up?",
        "I'll call you right back.",
        "I'll call you later.",
        "Can't talk now. Call me later?"
    ),
    // Voicemail, Accessibility, Nearby Places & Assisted Dialing
    val customVoicemailNumber: String = "",
    val hearingAidCompatibility: Boolean = false,
    val ttyMode: TtyAccessibilityMode = TtyAccessibilityMode.TTY_OFF,
    val nearbyPlacesEnabled: Boolean = true,
    val assistedDialingEnabled: Boolean = true,
    val blockUnknownPrivateNumbers: Boolean = false,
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

    private val _isSyncingDeviceData = MutableStateFlow(false)
    val isSyncingDeviceData: StateFlow<Boolean> = _isSyncingDeviceData.asStateFlow()

    private var observersRegistered = false
    private var debouncedSyncJob: Job? = null

    private val systemDataObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            super.onChange(selfChange)
            scheduleDebouncedDeviceSync()
        }
    }

    init {
        DeviceTelephonyController.refresh(appContext)
        scope.launch {
            purgeLegacyPrototypeDataIfPresent()
            registerSystemObserversIfPermitted()
            syncSystemContactsAndCallLog()
            repairCorruptedCallLogsIfNeeded()
            JarvisVaultSyncManager.repairAndResyncVault(appContext)
        }
    }

    /**
     * One-time cleanup migration for devices upgrading from an earlier prototype build
     * so zero legacy seeded rows or synthetic audio files remain in production storage.
     */
    private suspend fun purgeLegacyPrototypeDataIfPresent() {
        val migrated = prefs.getBoolean("production_purge_v1_done", false)
        if (migrated) return
        try {
            val legacyCallIds = setOf(
                "call_seed_ai_1",
                "call_seed_ai_1b",
                "call_seed_maa_2",
                "call_seed_maa_2b",
                "call_seed_arjun_3",
                "call_seed_missed_4"
            )
            val allLogs = dao.getAllCallLogsSync()
            allLogs.filter { it.callId in legacyCallIds }.forEach { dao.deleteCallLogById(it.id) }

            val allRecs = dao.getAllRecordingsSync()
            allRecs.filter { it.callId in legacyCallIds || it.audioSourceUsed == "VOICE_RECOGNITION_SYNTH" }
                .forEach { rec ->
                    try {
                        File(rec.filePath).delete()
                    } catch (_: Exception) {}
                    dao.deleteRecordingById(rec.id)
                }

            val legacySeedNumbers = setOf("919830162045", "919876543210", "918045611223", "919903355812")
            dao.getAllContactsSync()
                .filter { it.normalizedNumber in legacySeedNumbers }
                .forEach { dao.deleteContactById(it.id) }

            dao.unblockNumber("911409988776")
        } catch (_: Exception) {
        } finally {
            prefs.edit().putBoolean("production_purge_v1_done", true).apply()
        }
    }

    private fun scheduleDebouncedDeviceSync() {
        debouncedSyncJob?.cancel()
        debouncedSyncJob = scope.launch {
            delay(450L)
            syncSystemContactsAndCallLog()
        }
    }

    fun registerSystemObserversIfPermitted() {
        if (observersRegistered) return
        val hasContacts = hasContactsPermission()
        val hasLogs = hasCallLogPermission()
        if (!hasContacts && !hasLogs) return
        try {
            if (hasContacts) {
                appContext.contentResolver.registerContentObserver(
                    ContactsContract.Contacts.CONTENT_URI,
                    true,
                    systemDataObserver
                )
            }
            if (hasLogs) {
                appContext.contentResolver.registerContentObserver(
                    CallLog.Calls.CONTENT_URI,
                    true,
                    systemDataObserver
                )
            }
            observersRegistered = true
        } catch (_: Exception) {}
    }

    fun hasContactsPermission(): Boolean = hasPermission(Manifest.permission.READ_CONTACTS)
    fun hasCallLogPermission(): Boolean = hasPermission(Manifest.permission.READ_CALL_LOG)
    fun hasRecordAudioPermission(): Boolean = hasPermission(Manifest.permission.RECORD_AUDIO)

    private fun loadSettings(): JarvisPhoneSettings {
        val themeName = prefs.getString("theme_mode", JarvisThemeMode.WARM_COTTON_LIGHT.name)
        val modeName = prefs.getString("recording_mode", RecordingMode.AUTO_AI_CALLS.name)
        val migratedWavDefault = prefs.getBoolean("direct_wav_default_v3", false)
        val formatName = if (!migratedWavDefault) {
            prefs.edit()
                .putString("recording_format", RecordingFormat.WAV.name)
                .putBoolean("direct_wav_default_v3", true)
                .apply()
            RecordingFormat.WAV.name
        } else {
            prefs.getString("recording_format", RecordingFormat.WAV.name)
        }
        val callingModeWire = prefs.getString("jarvis_calling_mode", JarvisCallingMode.FULL_AI_ASSISTANT.wireValue)
        val sortName = prefs.getString("sort_order", ContactSortOrder.FIRST_NAME.name)
        val nameFmt = prefs.getString("name_format", ContactNameFormat.FIRST_NAME_FIRST.name)
        val announceName = prefs.getString("caller_id_announce", CallerIdAnnouncementMode.NEVER.name)
        val ttyName = prefs.getString("tty_mode", TtyAccessibilityMode.TTY_OFF.name)

        val defaultReplies = listOf(
            "Can't talk right now. What's up?",
            "I'll call you right back.",
            "I'll call you later.",
            "Can't talk now. Call me later?"
        )
        val replies = List(4) { idx ->
            prefs.getString("quick_response_$idx", defaultReplies[idx]).orEmpty().ifBlank { defaultReplies[idx] }
        }

        return JarvisPhoneSettings(
            themeMode = JarvisThemeMode.entries.find { it.name == themeName } ?: JarvisThemeMode.WARM_COTTON_LIGHT,
            recordingMode = RecordingMode.entries.find { it.name == modeName } ?: RecordingMode.AUTO_AI_CALLS,
            recordingFormat = RecordingFormat.entries.find { it.name == formatName } ?: RecordingFormat.WAV,
            pairingToken = prefs.getString("pairing_token", "JARVIS_RUPAM_BRIDGE_2026") ?: "JARVIS_RUPAM_BRIDGE_2026",
            trustedPackageId = prefs.getString("trusted_package_id", "").orEmpty(),
            autoTrustTokenClients = prefs.getBoolean("auto_trust_token_clients", true),
            jarvisCallingMode = JarvisCallingMode.fromWire(callingModeWire),
            autoAnswerEnabled = prefs.getBoolean("auto_answer_enabled", true),
            autoAnswerDelaySec = prefs.getInt("auto_answer_delay_sec", 5),
            defaultSimPreference = prefs.getInt("default_sim_pref", 0),
            wifiCallingEnabled = prefs.getBoolean("wifi_calling_enabled", true),
            callerIdAndSpamEnabled = prefs.getBoolean("caller_id_spam", true),
            filterSpamCallsEnabled = prefs.getBoolean("filter_spam_calls", true),
            verifiedCallsEnabled = prefs.getBoolean("verified_calls", true),
            callerIdAnnouncementMode = CallerIdAnnouncementMode.entries.find { it.name == announceName }
                ?: CallerIdAnnouncementMode.NEVER,
            flipToSilenceEnabled = prefs.getBoolean("flip_to_silence", true),
            sortOrder = ContactSortOrder.entries.find { it.name == sortName } ?: ContactSortOrder.FIRST_NAME,
            nameFormat = ContactNameFormat.entries.find { it.name == nameFmt } ?: ContactNameFormat.FIRST_NAME_FIRST,
            playKeypadTones = prefs.getBoolean("play_keypad_tones", true),
            vibrateForCalls = prefs.getBoolean("vibrate_for_calls", true),
            vibrateOnAnswerAndEnd = prefs.getBoolean("vibrate_on_answer_end", true),
            quickResponses = replies,
            customVoicemailNumber = prefs.getString("custom_voicemail_number", "").orEmpty(),
            hearingAidCompatibility = prefs.getBoolean("hearing_aid_compat", false),
            ttyMode = TtyAccessibilityMode.entries.find { it.name == ttyName } ?: TtyAccessibilityMode.TTY_OFF,
            nearbyPlacesEnabled = prefs.getBoolean("nearby_places_enabled", true),
            assistedDialingEnabled = prefs.getBoolean("assisted_dialing_enabled", true),
            blockUnknownPrivateNumbers = prefs.getBoolean("block_unknown_private", false)
        )
    }

    fun updateSettings(transform: (JarvisPhoneSettings) -> JarvisPhoneSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit().apply {
            putString("theme_mode", next.themeMode.name)
            putString("recording_mode", next.recordingMode.name)
            putString("recording_format", next.recordingFormat.name)
            putString("pairing_token", next.pairingToken)
            putString("trusted_package_id", next.trustedPackageId)
            putBoolean("auto_trust_token_clients", next.autoTrustTokenClients)
            putString("jarvis_calling_mode", next.jarvisCallingMode.wireValue)
            putBoolean("auto_answer_enabled", next.autoAnswerEnabled)
            putInt("auto_answer_delay_sec", next.autoAnswerDelaySec)
            putInt("default_sim_pref", next.defaultSimPreference)
            putBoolean("wifi_calling_enabled", next.wifiCallingEnabled)
            putBoolean("caller_id_spam", next.callerIdAndSpamEnabled)
            putBoolean("filter_spam_calls", next.filterSpamCallsEnabled)
            putBoolean("verified_calls", next.verifiedCallsEnabled)
            putString("caller_id_announce", next.callerIdAnnouncementMode.name)
            putBoolean("flip_to_silence", next.flipToSilenceEnabled)
            putString("sort_order", next.sortOrder.name)
            putString("name_format", next.nameFormat.name)
            putBoolean("play_keypad_tones", next.playKeypadTones)
            putBoolean("vibrate_for_calls", next.vibrateForCalls)
            putBoolean("vibrate_on_answer_end", next.vibrateOnAnswerAndEnd)
            next.quickResponses.take(4).forEachIndexed { idx, value ->
                putString("quick_response_$idx", value)
            }
            putString("custom_voicemail_number", next.customVoicemailNumber)
            putBoolean("hearing_aid_compat", next.hearingAidCompatibility)
            putString("tty_mode", next.ttyMode.name)
            putBoolean("nearby_places_enabled", next.nearbyPlacesEnabled)
            putBoolean("assisted_dialing_enabled", next.assistedDialingEnabled)
            putBoolean("block_unknown_private", next.blockUnknownPrivateNumbers)
        }.apply()
    }

    suspend fun resolveCallerName(phoneNumber: String): String = withContext(Dispatchers.IO) {
        val trimmed = phoneNumber.trim()
        if (trimmed.isEmpty()) return@withContext "Private Number"
        if (PhoneNumberMatcher.isUssdOrMmiCode(trimmed)) return@withContext trimmed

        val norm = PhoneNumberMatcher.normalizeDigits(trimmed)
        if (norm.isEmpty()) return@withContext trimmed

        // Layer 1a: Exact indexed Room lookup
        val exactLocal = dao.findContactByNumber(norm)
        if (exactLocal != null && exactLocal.name.isNotBlank()) {
            return@withContext exactLocal.name
        }

        // Layer 1b: Strict canonical Room match (handles +91 / trunk 0 safely, never substring-matches shortcodes)
        val allContacts = dao.getAllContactsSync()
        PhoneNumberMatcher.findBestMatchingContact(trimmed, allContacts)?.let { contact ->
            if (contact.name.isNotBlank()) return@withContext contact.name
        }

        // Layer 2: Official Android ContactsContract.PhoneLookup fallback (double-verified with PhoneNumberMatcher)
        if (hasContactsPermission()) {
            lookupSystemContactNameVerified(trimmed)?.let { return@withContext it }
        }

        return@withContext trimmed
    }

    private fun lookupSystemContactNameVerified(phoneNumber: String): String? {
        return try {
            val lookupUri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(phoneNumber)
            )
            val projection = arrayOf(
                ContactsContract.PhoneLookup.DISPLAY_NAME,
                ContactsContract.PhoneLookup.NUMBER
            )
            appContext.contentResolver.query(lookupUri, projection, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup.NUMBER)
                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                    val matchedNum = if (numIdx >= 0) cursor.getString(numIdx)?.trim().orEmpty() else ""
                    if (name.isNotBlank() &&
                        matchedNum.isNotBlank() &&
                        PhoneNumberMatcher.areSameNumber(phoneNumber, matchedNum)
                    ) {
                        return name
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * One-time self-healing migration that repairs any call log rows previously corrupted
     * by the old substring SQL lookup (e.g., shortcodes like `198` saved with an unrelated contact name).
     */
    private suspend fun repairCorruptedCallLogsIfNeeded() = withContext(Dispatchers.IO) {
        try {
            val allContacts = dao.getAllContactsSync()
            val logs = dao.getAllCallLogsSync()
            for (log in logs) {
                val rawPhone = log.phoneNumber.trim()
                if (rawPhone.isEmpty()) continue
                val strictContact = PhoneNumberMatcher.findBestMatchingContact(rawPhone, allContacts)
                val expectedName = when {
                    strictContact != null -> strictContact.name
                    PhoneNumberMatcher.isUssdOrMmiCode(rawPhone) || PhoneNumberMatcher.isShortServiceCode(rawPhone) -> rawPhone
                    hasContactsPermission() -> lookupSystemContactNameVerified(rawPhone) ?: rawPhone
                    else -> rawPhone
                }
                if (expectedName.isNotBlank() && log.callerName != expectedName) {
                    dao.updateCallLogCallerName(log.id, expectedName)
                }
            }
            prefs.edit().putBoolean("caller_id_repair_v2_done", true).apply()
        } catch (_: Exception) {}
    }

    suspend fun isBlocked(phoneNumber: String): Boolean = withContext(Dispatchers.IO) {
        val trimmed = phoneNumber.trim()
        if (PhoneNumberMatcher.isUssdOrMmiCode(trimmed)) return@withContext false
        val norm = PhoneNumberMatcher.normalizeDigits(trimmed)
        if (norm.isEmpty()) {
            return@withContext _settings.value.blockUnknownPrivateNumbers
        }
        if (dao.isNumberBlocked(norm)) return@withContext true
        return@withContext dao.getBlockedNumbersSync().any { blocked ->
            PhoneNumberMatcher.areSameNumber(trimmed, blocked.rawNumber) ||
                PhoneNumberMatcher.areSameNumber(norm, blocked.normalizedNumber)
        }
    }

    suspend fun saveContact(
        existingId: Long? = null,
        name: String,
        phoneNumber: String,
        isFavorite: Boolean,
        simPreference: Int,
        label: String = "Mobile"
    ) = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        val cleanPhone = phoneNumber.trim()
        val norm = normalizePhoneDigits(cleanPhone)
        val entity = ContactEntity(
            id = existingId ?: 0,
            name = cleanName,
            phoneNumber = cleanPhone,
            normalizedNumber = norm,
            isFavorite = isFavorite,
            simPreference = simPreference,
            label = label
        )
        dao.insertContact(entity)

        if (existingId == null && hasPermission(Manifest.permission.WRITE_CONTACTS)) {
            try {
                val ops = arrayListOf<ContentProviderOperation>()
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
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, cleanName)
                        .build()
                )
                ops.add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(
                            ContactsContract.Data.MIMETYPE,
                            ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
                        )
                        .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, cleanPhone)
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
        dao.insertContact(contact.copy(isFavorite = !contact.isFavorite))
    }

    suspend fun deleteContact(id: Long) = withContext(Dispatchers.IO) {
        dao.deleteContactById(id)
    }

    suspend fun blockNumber(rawNumber: String, label: String = "Blocked Caller") = withContext(Dispatchers.IO) {
        val norm = normalizePhoneDigits(rawNumber)
        if (norm.isNotBlank()) {
            dao.insertBlockedNumber(
                BlockedNumberEntity(
                    normalizedNumber = norm,
                    rawNumber = rawNumber.trim(),
                    label = label
                )
            )
        }
    }

    suspend fun unblockNumber(rawNumber: String) = withContext(Dispatchers.IO) {
        val norm = PhoneNumberMatcher.normalizeDigits(rawNumber)
        if (norm.isNotBlank()) {
            dao.unblockNumber(norm)
        }
        // Also remove any format-equivalent blocked entry (e.g. +91 98765 43210 vs 9876543210)
        dao.getBlockedNumbersSync()
            .filter { blocked ->
                PhoneNumberMatcher.areSameNumber(rawNumber, blocked.rawNumber) ||
                    PhoneNumberMatcher.areSameNumber(norm, blocked.normalizedNumber)
            }
            .forEach { dao.unblockNumber(it.normalizedNumber) }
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
                callerName = callerName.ifBlank { phoneNumber },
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
                val sysType = when (callType) {
                    "INCOMING" -> CallLog.Calls.INCOMING_TYPE
                    "OUTGOING" -> CallLog.Calls.OUTGOING_TYPE
                    "REJECTED" -> CallLog.Calls.REJECTED_TYPE
                    else -> CallLog.Calls.MISSED_TYPE
                }
                val values = ContentValues().apply {
                    put(CallLog.Calls.NUMBER, phoneNumber)
                    put(CallLog.Calls.DATE, now)
                    put(CallLog.Calls.DURATION, durationSec)
                    put(CallLog.Calls.TYPE, sysType)
                }
                appContext.contentResolver.insert(CallLog.Calls.CONTENT_URI, values)
            } catch (_: Exception) {}
        }
    }

    suspend fun deleteCallLogEntry(logId: Long) = withContext(Dispatchers.IO) {
        dao.deleteCallLogById(logId)
    }

    suspend fun clearAllCallHistory() = withContext(Dispatchers.IO) {
        dao.clearAllCallLogs()
        if (hasPermission(Manifest.permission.WRITE_CALL_LOG)) {
            try {
                appContext.contentResolver.delete(CallLog.Calls.CONTENT_URI, null, null)
            } catch (_: Exception) {}
        }
    }

    suspend fun repairAndResyncVault(): VaultDiagnosticsReport {
        return JarvisVaultSyncManager.repairAndResyncVault(appContext)
    }

    suspend fun deleteRecording(recording: CallRecordingEntity) = withContext(Dispatchers.IO) {
        try {
            File(recording.filePath).delete()
            recording.localMirrorPath?.let { File(it).delete() }
        } catch (_: Exception) {}
        dao.deleteRecordingById(recording.id)
    }

    suspend fun syncSystemContactsAndCallLog() = withContext(Dispatchers.IO) {
        DeviceTelephonyController.refresh(appContext)
        registerSystemObserversIfPermitted()
        _isSyncingDeviceData.value = true
        try {
            if (hasPermission(Manifest.permission.READ_CONTACTS)) {
                val existingByNorm = dao.getAllContactsSync().associateBy { it.normalizedNumber }
                val projection = arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.STARRED
                )
                appContext.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    projection,
                    null,
                    null,
                    "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
                )?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    val starIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.STARRED)
                    val seenInBatch = mutableSetOf<String>()
                    var count = 0
                    while (cursor.moveToNext() && count < 5000) {
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                        val num = if (numIdx >= 0) cursor.getString(numIdx)?.trim().orEmpty() else ""
                        val starred = if (starIdx >= 0) cursor.getInt(starIdx) == 1 else false
                        val norm = PhoneNumberMatcher.normalizeDigits(num)
                        if (name.isNotBlank() && norm.isNotBlank() && seenInBatch.add(norm)) {
                            val existing = existingByNorm[norm]
                            if (existing == null) {
                                dao.insertContact(
                                    ContactEntity(
                                        name = name,
                                        phoneNumber = num,
                                        normalizedNumber = norm,
                                        isFavorite = starred,
                                        label = "Device Contact"
                                    )
                                )
                            } else if (existing.name != name || (starred && !existing.isFavorite)) {
                                dao.insertContact(
                                    existing.copy(
                                        name = name,
                                        isFavorite = existing.isFavorite || starred
                                    )
                                )
                            }
                            count++
                        }
                    }
                }
            }

            if (hasPermission(Manifest.permission.READ_CALL_LOG)) {
                val existingCallIds = dao.getAllCallLogsSync().map { it.callId }.toSet()
                val projection = arrayOf(
                    CallLog.Calls._ID,
                    CallLog.Calls.CACHED_NAME,
                    CallLog.Calls.NUMBER,
                    CallLog.Calls.DATE,
                    CallLog.Calls.DURATION,
                    CallLog.Calls.TYPE
                )
                appContext.contentResolver.query(
                    CallLog.Calls.CONTENT_URI,
                    projection,
                    null,
                    null,
                    "${CallLog.Calls.DATE} DESC"
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(CallLog.Calls._ID)
                    val nameIdx = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
                    val numIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                    val dateIdx = cursor.getColumnIndex(CallLog.Calls.DATE)
                    val durIdx = cursor.getColumnIndex(CallLog.Calls.DURATION)
                    val typeIdx = cursor.getColumnIndex(CallLog.Calls.TYPE)
                    var count = 0
                    while (cursor.moveToNext() && count < 150) {
                        val rowId = if (idIdx >= 0) cursor.getLong(idIdx) else count.toLong()
                        val sysKey = "sys_call_$rowId"
                        if (!existingCallIds.contains(sysKey)) {
                            val num = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                            val cachedName = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                            val resolved = cachedName.ifBlank { resolveCallerName(num) }
                            val date = if (dateIdx >= 0) cursor.getLong(dateIdx) else System.currentTimeMillis()
                            val dur = if (durIdx >= 0) cursor.getInt(durIdx) else 0
                            val type = when (if (typeIdx >= 0) cursor.getInt(typeIdx) else CallLog.Calls.INCOMING_TYPE) {
                                CallLog.Calls.OUTGOING_TYPE -> "OUTGOING"
                                CallLog.Calls.INCOMING_TYPE -> "INCOMING"
                                CallLog.Calls.REJECTED_TYPE -> "REJECTED"
                                else -> "MISSED"
                            }
                            if (num.isNotBlank()) {
                                dao.insertCallLog(
                                    CallLogEntity(
                                        callId = sysKey,
                                        callerName = resolved.ifBlank { num },
                                        phoneNumber = num,
                                        timestamp = date,
                                        durationSec = dur,
                                        callType = type,
                                        simSlot = 1
                                    )
                                )
                            }
                        }
                        count++
                    }
                }
            }
            repairCorruptedCallLogsIfNeeded()
        } catch (_: Exception) {
        } finally {
            _isSyncingDeviceData.value = false
        }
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
            return PhoneNumberMatcher.normalizeDigits(phone)
        }

        fun formatContactDisplayName(rawName: String, format: ContactNameFormat): String {
            val parts = rawName.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (parts.size <= 1) return rawName.trim()
            return when (format) {
                ContactNameFormat.FIRST_NAME_FIRST -> rawName.trim()
                ContactNameFormat.LAST_NAME_FIRST -> {
                    val last = parts.last()
                    val rest = parts.dropLast(1).joinToString(" ")
                    "$last, $rest"
                }
            }
        }

        fun extractSortKey(rawName: String, sortOrder: ContactSortOrder): String {
            val parts = rawName.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (parts.isEmpty()) return "#"
            return when (sortOrder) {
                ContactSortOrder.FIRST_NAME -> parts.joinToString(" ").lowercase()
                ContactSortOrder.LAST_NAME -> {
                    if (parts.size <= 1) parts.first().lowercase()
                    else "${parts.last().lowercase()} ${parts.dropLast(1).joinToString(" ").lowercase()}"
                }
            }
        }
    }
}
