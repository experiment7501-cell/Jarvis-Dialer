package com.example

import android.telecom.DisconnectCause
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rupam.jarvis.phone.AudioRouteMode
import com.rupam.jarvis.phone.BufferedBridgeEvent
import com.rupam.jarvis.phone.CallDisconnectInfo
import com.rupam.jarvis.phone.CallLifecycleState
import com.rupam.jarvis.phone.CallRecorderEngine
import com.rupam.jarvis.phone.CallRegistryEntry
import com.rupam.jarvis.phone.CallSessionRegistry
import com.rupam.jarvis.phone.JarvisBridgeClient
import com.rupam.jarvis.phone.JarvisCallingMode
import com.rupam.jarvis.phone.RecordingMode
import com.rupam.jarvis.phone.TelecomCallCoordinator
import com.rupam.jarvis.phone.data.BlockedNumberEntity
import com.rupam.jarvis.phone.data.CallLogEntity
import com.rupam.jarvis.phone.data.CallRecordingEntity
import com.rupam.jarvis.phone.data.ContactEntity
import com.rupam.jarvis.phone.data.JarvisPhoneDao
import com.rupam.jarvis.phone.data.JarvisPhoneDatabase
import com.rupam.jarvis.phone.data.JarvisVaultSyncManager
import com.rupam.jarvis.phone.data.RecordingIntegrityStatus
import com.rupam.jarvis.phone.data.RecordingSourceTag
import com.rupam.jarvis.phone.data.RemoteJarvisRecordingItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

class Phase3CompanionTest {

    private lateinit var tempWorkspaceDir: File

    @Before
    fun setUp() {
        CallSessionRegistry.clearAll()
        JarvisBridgeClient.clearQueueForTest()
        tempWorkspaceDir = File(System.getProperty("java.io.tmpdir"), "jarvis_phase3_test_${System.nanoTime()}").apply {
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        CallSessionRegistry.clearAll()
        JarvisBridgeClient.clearQueueForTest()
        tempWorkspaceDir.deleteRecursively()
    }

    @Test
    fun ghostCallElimination_registryStateMachineAndReconcileWatchdog() {
        val callId = CallSessionRegistry.computeDeterministicCallId(
            identityHash = 4242,
            phoneNumber = "+91 98301 62045",
            creationTimeMs = 1_700_000_000_000L,
            isIncoming = true
        )
        assertEquals(
            callId,
            CallSessionRegistry.computeDeterministicCallId(
                identityHash = 4242,
                phoneNumber = "+91 98301 62045",
                creationTimeMs = 1_700_000_000_000L,
                isIncoming = true
            )
        )

        val registered = CallSessionRegistry.registerOrUpdate(
            CallRegistryEntry(
                callId = callId,
                phoneNumber = "+919830162045",
                callerName = "Maa",
                simSlot = 1,
                carrierLabel = "SIM 1",
                isIncoming = true,
                state = CallLifecycleState.INCOMING_RINGING,
                createdAtMs = 1_700_000_000_000L
            )
        )
        assertEquals(CallLifecycleState.INCOMING_RINGING, registered.state)

        // Transition to ACTIVE sets connectedAtMs
        val active = CallSessionRegistry.transitionState(
            callId = callId,
            targetState = CallLifecycleState.ACTIVE,
            nowMs = 1_700_000_005_000L
        )
        assertNotNull(active)
        assertEquals(CallLifecycleState.ACTIVE, active?.state)
        assertEquals(1_700_000_005_000L, active?.connectedAtMs)
        assertEquals(10, active?.computeDurationSec(nowMs = 1_700_000_015_000L))

        // Cannot regress back from ACTIVE -> INCOMING_RINGING or from DISCONNECTED -> ACTIVE
        assertEquals(
            CallLifecycleState.ACTIVE,
            CallSessionRegistry.enforceTransition(CallLifecycleState.ACTIVE, CallLifecycleState.INCOMING_RINGING)
        )
        assertEquals(
            CallLifecycleState.DISCONNECTED,
            CallSessionRegistry.enforceTransition(CallLifecycleState.DISCONNECTED, CallLifecycleState.ACTIVE)
        )

        // Live system still includes callId -> watchdog clears 0 orphans
        assertTrue(CallSessionRegistry.reconcileAgainstLiveCallIds(setOf(callId)).isEmpty())
        assertTrue(CallSessionRegistry.hasAnyActiveEntries())

        // OS drops call silently -> live system is empty -> watchdog evicts ghost call once
        val orphaned = CallSessionRegistry.reconcileAgainstLiveCallIds(emptySet())
        assertEquals(1, orphaned.size)
        assertEquals(callId, orphaned.first().callId)
        assertEquals(CallLifecycleState.DISCONNECTED, orphaned.first().state)
        assertFalse(CallSessionRegistry.hasAnyActiveEntries())
    }

    @Test
    fun singleOwnerAudioAndTakeoverPolicies_preventHardwareContention() {
        // 1. Auto-answer allowed ONLY in FULL_AI_ASSISTANT for connected non-emergency calls
        assertTrue(
            TelecomCallCoordinator.shouldAutoAnswerOnRing(
                isEmergency = false,
                isBridgeConnected = true,
                autoAnswerEnabled = true,
                callingMode = JarvisCallingMode.FULL_AI_ASSISTANT
            )
        )
        assertFalse(
            TelecomCallCoordinator.shouldAutoAnswerOnRing(
                isEmergency = false,
                isBridgeConnected = true,
                autoAnswerEnabled = true,
                callingMode = JarvisCallingMode.SMART_DIAL_AND_ANNOUNCE
            )
        )
        assertFalse(
            TelecomCallCoordinator.shouldAutoAnswerOnRing(
                isEmergency = true,
                isBridgeConnected = true,
                autoAnswerEnabled = true,
                callingMode = JarvisCallingMode.FULL_AI_ASSISTANT
            )
        )

        // 2. Dialer MUST NOT record when FULL_AI_ASSISTANT owns the call (even on manual tap!)
        assertFalse(
            TelecomCallCoordinator.shouldDialerRecordActiveCall(
                recordingMode = RecordingMode.AUTO_ALL_CALLS,
                isAiHandled = true,
                callingMode = JarvisCallingMode.FULL_AI_ASSISTANT,
                isManualTrigger = true
            )
        )
        // Human call with AUTO_ALL_CALLS -> record in Dialer
        assertTrue(
            TelecomCallCoordinator.shouldDialerRecordActiveCall(
                recordingMode = RecordingMode.AUTO_ALL_CALLS,
                isAiHandled = false,
                callingMode = JarvisCallingMode.FULL_AI_ASSISTANT,
                isManualTrigger = false
            )
        )
        // Human call with AUTO_AI_CALLS -> only record on manual toggle
        assertFalse(
            TelecomCallCoordinator.shouldDialerRecordActiveCall(
                recordingMode = RecordingMode.AUTO_AI_CALLS,
                isAiHandled = false,
                callingMode = JarvisCallingMode.FULL_AI_ASSISTANT,
                isManualTrigger = false
            )
        )

        // 3. Restored audio route on 1-Tap Take Over prioritizes Bluetooth -> Headset -> Earpiece (never Speaker)
        assertEquals(
            AudioRouteMode.BLUETOOTH,
            TelecomCallCoordinator.resolveRestoredHumanRoute(
                preAiAudioRoute = AudioRouteMode.SPEAKER,
                supportedRoutes = setOf(AudioRouteMode.EARPIECE, AudioRouteMode.SPEAKER, AudioRouteMode.BLUETOOTH)
            )
        )
        assertEquals(
            AudioRouteMode.WIRED_HEADSET,
            TelecomCallCoordinator.resolveRestoredHumanRoute(
                preAiAudioRoute = AudioRouteMode.SPEAKER,
                supportedRoutes = setOf(AudioRouteMode.EARPIECE, AudioRouteMode.SPEAKER, AudioRouteMode.WIRED_HEADSET)
            )
        )
        assertEquals(
            AudioRouteMode.EARPIECE,
            TelecomCallCoordinator.resolveRestoredHumanRoute(
                preAiAudioRoute = AudioRouteMode.SPEAKER,
                supportedRoutes = setOf(AudioRouteMode.EARPIECE, AudioRouteMode.SPEAKER)
            )
        )
    }

    @Test
    fun crashSafeWavHeaderRepair_recoversAbruptlyInterruptedPcmFile() {
        val tempWav = File(tempWorkspaceDir, "abrupt_crash_test.wav")
        // Simulate abrupt OS kill: 0-size RIFF placeholder + 32,000 bytes PCM (1 sec at 16kHz 16-bit mono)
        FileOutputStream(tempWav).use { fos ->
            fos.write(CallRecorderEngine.buildWavHeader(0L, CallRecorderEngine.WAV_SAMPLE_RATE))
            fos.write(ByteArray(32_000) { 0x1A })
        }

        val repairedPcmBytes = CallRecorderEngine.finalizeWavHeaderFromDisk(tempWav)
        assertEquals(32_000L, repairedPcmBytes)
        assertTrue(CallRecorderEngine.hasRiffWaveHeader(tempWav))

        val headerBytes = RandomAccessFile(tempWav, "r").use { raf ->
            ByteArray(44).also { raf.readFully(it) }
        }
        val bb = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(32_036, bb.getInt(4))
        assertEquals(32_000, bb.getInt(40))

        assertEquals(1, CallRecorderEngine.readWavDurationSec(tempWav))
        val probe = CallRecorderEngine.probeAudioFile(tempWav, "WAV", 0)
        assertEquals(RecordingIntegrityStatus.VALID, probe.status)
        assertEquals(1, probe.durationSec)

        val missingProbe = CallRecorderEngine.probeAudioFile(File(tempWorkspaceDir, "missing.wav"), "WAV", 0)
        assertEquals(RecordingIntegrityStatus.MISSING_FILE, missingProbe.status)
    }

    @Test
    fun nonDestructiveMigrationAndDualVaultSync_preserveAllUserRecordings() = runTest {
        // 1. Verify MIGRATION_1_2 uses purely additive ALTER TABLE statements (zero DROP/DELETE/TRUNCATE)
        val executedSql = mutableListOf<String>()
        val stubDb = createCapturingSqlDatabase(executedSql)
        JarvisPhoneDatabase.MIGRATION_1_2.migrate(stubDb)

        assertTrue(executedSql.any { it.contains("ALTER TABLE call_recordings ADD COLUMN source") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE call_recordings ADD COLUMN simSlot") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE call_recordings ADD COLUMN remoteAuthority") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE call_recordings ADD COLUMN remoteId") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE call_recordings ADD COLUMN localMirrorPath") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE call_recordings ADD COLUMN integrityStatus") })
        assertTrue(executedSql.any { it.contains("UPDATE call_recordings SET source") })
        assertFalse(executedSql.any { it.uppercase(Locale.US).contains("DROP TABLE") })
        assertFalse(executedSql.any { it.uppercase(Locale.US).contains("DELETE FROM") })

        // 2. Verify non-destructive Dual-Vault provider sync with real file mirroring
        val fakeDao = InMemoryVaultDao()
        val existingDirect = CallRecordingEntity(
            id = 1L,
            callId = "legacy_direct_1",
            callerName = "Arjun Mehta",
            phoneNumber = "+919876543210",
            timestamp = 1_700_000_100_000L,
            durationSec = 12,
            callType = "INCOMING",
            aiHandled = false,
            format = "WAV",
            audioSourceUsed = "VOICE_COMMUNICATION",
            filePath = "/storage/direct_1.wav",
            fileSizeBytes = 24_000L,
            source = RecordingSourceTag.DIRECT
        )
        fakeDao.insertRecording(existingDirect)

        // Sync with empty remote list MUST preserve existing DB rows
        val addedOnEmpty = JarvisVaultSyncManager.mergeRemoteItemsToDirectory(
            recordingsDir = tempWorkspaceDir,
            dao = fakeDao,
            items = emptyList(),
            streamOpenerByUrl = { null }
        )
        assertEquals(0, addedOnEmpty)
        assertEquals(1, fakeDao.getAllRecordingsSync().size)

        // Sync from discovered JARVIS provider mirrors real WAV stream atomically
        val wavPayload = CallRecorderEngine.buildWavHeader(32_000L) + ByteArray(32_000) { 0x22 }
        val remoteStreamUrl = "content://com.jarvis.assistant.recordings.provider/recordings/r99?token=JARVIS_RUPAM_BRIDGE_2026"
        val mirroredCount = JarvisVaultSyncManager.mergeRemoteItemsToDirectory(
            recordingsDir = tempWorkspaceDir,
            dao = fakeDao,
            items = listOf(
                RemoteJarvisRecordingItem(
                    remoteAuthority = "com.jarvis.assistant.recordings.provider",
                    remoteId = "r99",
                    callId = "jarvis_call_99",
                    callerName = "Priya Sharma",
                    phoneNumber = "+919903355812",
                    timestamp = 1_700_000_300_000L,
                    durationSec = 1,
                    callType = "INCOMING",
                    simSlot = 2,
                    format = "WAV",
                    fileSizeBytes = wavPayload.size.toLong(),
                    streamUri = null,
                    remoteFilePath = "",
                    streamUriString = remoteStreamUrl
                )
            ),
            streamOpenerByUrl = { url ->
                if (url == remoteStreamUrl) ByteArrayInputStream(wavPayload) else null
            }
        )
        assertEquals(1, mirroredCount)

        val allAfterSync = fakeDao.getAllRecordingsSync()
        assertEquals(2, allAfterSync.size)
        val mirroredEntity = allAfterSync.first { it.callId == "jarvis_call_99" }
        assertEquals(RecordingSourceTag.JARVIS, mirroredEntity.source)
        assertEquals(2, mirroredEntity.simSlot)
        assertNotNull(mirroredEntity.localMirrorPath)
        val mirroredFile = File(mirroredEntity.localMirrorPath!!)
        assertTrue(mirroredFile.exists())
        assertTrue(CallRecorderEngine.hasRiffWaveHeader(mirroredFile))
        assertEquals(1, CallRecorderEngine.readWavDurationSec(mirroredFile))
    }

    @Test
    fun bridgeRingBuffer_enforcesIdempotencyAndFifoOrder() {
        JarvisBridgeClient.enqueueEvent(
            BufferedBridgeEvent(
                idempotencyKey = "end:call_1",
                eventType = "CALL_ENDED",
                callId = "call_1",
                state = "DISCONNECTED",
                phoneNumber = "+919830162045",
                disconnectCode = DisconnectCause.REMOTE,
                disconnectReason = "REMOTE",
                durationSec = 42
            )
        )
        // Duplicate key ignored idempotently
        JarvisBridgeClient.enqueueEvent(
            BufferedBridgeEvent(
                idempotencyKey = "end:call_1",
                eventType = "CALL_ENDED",
                callId = "call_1",
                state = "DISCONNECTED",
                phoneNumber = "+919830162045"
            )
        )
        JarvisBridgeClient.enqueueEvent(
            BufferedBridgeEvent(
                idempotencyKey = "rec:call_1",
                eventType = "RECORDING_READY",
                callId = "call_1",
                state = "COMPLETED",
                phoneNumber = "+919830162045",
                filePath = "/storage/test.wav",
                durationMs = 42_000L
            )
        )

        assertEquals(2, JarvisBridgeClient.peekQueuedCount())
        val drained = JarvisBridgeClient.drainBufferedEvents()
        assertEquals(2, drained.size)
        assertEquals("CALL_ENDED", drained[0].eventType)
        assertEquals("RECORDING_READY", drained[1].eventType)
        assertEquals(0, JarvisBridgeClient.peekQueuedCount())

        val dcSummary = CallDisconnectInfo(DisconnectCause.REMOTE, "Carrier Hangup").summary()
        assertTrue(dcSummary.contains("REMOTE"))
    }
}

private class InMemoryVaultDao : JarvisPhoneDao {
    private val recordings = mutableListOf<CallRecordingEntity>()
    private val flow = MutableStateFlow<List<CallRecordingEntity>>(emptyList())
    private var nextId = 1L

    override fun observeRecordings(): Flow<List<CallRecordingEntity>> = flow
    override suspend fun getAllRecordingsSync(): List<CallRecordingEntity> = recordings.toList()
    override suspend fun getRecordingById(id: Long): CallRecordingEntity? = recordings.firstOrNull { it.id == id }
    override suspend fun findRecordingByRemoteKey(remoteAuthority: String, remoteId: String): CallRecordingEntity? =
        recordings.firstOrNull { it.remoteAuthority == remoteAuthority && it.remoteId == remoteId }
    override suspend fun findRecordingByCallAndSource(callId: String, source: String): CallRecordingEntity? =
        recordings.firstOrNull { it.callId == callId && it.source == source }
    override suspend fun findRecordingByFilePath(filePath: String): CallRecordingEntity? =
        recordings.firstOrNull { it.filePath == filePath }

    override suspend fun insertRecording(recording: CallRecordingEntity): Long {
        val assignedId = if (recording.id == 0L) {
            nextId++
        } else {
            if (recording.id >= nextId) nextId = recording.id + 1
            recording.id
        }
        val assigned = recording.copy(id = assignedId)
        recordings.removeAll { it.id == assigned.id }
        recordings.add(assigned)
        flow.value = recordings.toList()
        return assigned.id
    }

    override suspend fun updateRecording(recording: CallRecordingEntity) {
        recordings.replaceAll { if (it.id == recording.id) recording else it }
        flow.value = recordings.toList()
    }

    override suspend fun updateRecordingIntegrity(id: Long, integrityStatus: String, durationSec: Int, fileSizeBytes: Long) {
        recordings.replaceAll {
            if (it.id == id) it.copy(integrityStatus = integrityStatus, durationSec = durationSec, fileSizeBytes = fileSizeBytes) else it
        }
        flow.value = recordings.toList()
    }

    override suspend fun deleteRecordingById(id: Long) {
        recordings.removeAll { it.id == id }
        flow.value = recordings.toList()
    }

    override fun observeContacts(): Flow<List<ContactEntity>> = MutableStateFlow(emptyList())
    override fun observeFavorites(): Flow<List<ContactEntity>> = MutableStateFlow(emptyList())
    override suspend fun getAllContactsSync(): List<ContactEntity> = emptyList()
    override suspend fun findContactByNumber(digits: String): ContactEntity? = null
    override suspend fun insertContact(contact: ContactEntity): Long = 0L
    override suspend fun updateContact(contact: ContactEntity) {}
    override suspend fun deleteContactById(id: Long) {}
    override suspend fun setContactFavorite(id: Long, isFavorite: Boolean) {}
    override fun observeCallLogs(): Flow<List<CallLogEntity>> = MutableStateFlow(emptyList())
    override suspend fun getAllCallLogsSync(): List<CallLogEntity> = emptyList()
    override suspend fun insertCallLog(log: CallLogEntity): Long = 0L
    override suspend fun updateCallLogCallerName(id: Long, callerName: String) {}
    override suspend fun attachRecordingToCallLog(callId: String, recordingId: Long, aiHandled: Boolean) {}
    override suspend fun deleteCallLogById(id: Long) {}
    override suspend fun clearAllCallLogs() {}
    override fun observeBlockedNumbers(): Flow<List<BlockedNumberEntity>> = MutableStateFlow(emptyList())
    override suspend fun getBlockedNumbersSync(): List<BlockedNumberEntity> = emptyList()
    override suspend fun isNumberBlocked(normalized: String): Boolean = false
    override suspend fun insertBlockedNumber(entity: BlockedNumberEntity) {}
    override suspend fun unblockNumber(normalized: String) {}
}

private fun createCapturingSqlDatabase(capturedSql: MutableList<String>): SupportSQLiteDatabase {
    return java.lang.reflect.Proxy.newProxyInstance(
        SupportSQLiteDatabase::class.java.classLoader,
        arrayOf(SupportSQLiteDatabase::class.java)
    ) { _, method, args ->
        if (method.name == "execSQL" && args != null && args.isNotEmpty() && args[0] is String) {
            capturedSql.add(args[0] as String)
            Unit
        } else {
            when (method.returnType) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                Long::class.javaPrimitiveType -> 0L
                Void.TYPE -> Unit
                else -> null
            }
        }
    } as SupportSQLiteDatabase
}
