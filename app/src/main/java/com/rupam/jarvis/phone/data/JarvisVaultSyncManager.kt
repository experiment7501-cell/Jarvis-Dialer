package com.rupam.jarvis.phone.data

import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.util.Log
import com.rupam.jarvis.phone.CallRecorderEngine
import com.rupam.jarvis.phone.JarvisBridgeClient
import com.rupam.jarvis.phone.JarvisBridgeService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class RemoteJarvisRecordingItem(
    val remoteAuthority: String,
    val remoteId: String,
    val callId: String,
    val callerName: String,
    val phoneNumber: String,
    val timestamp: Long,
    val durationSec: Int,
    val callType: String,
    val simSlot: Int,
    val format: String,
    val fileSizeBytes: Long,
    val streamUri: Uri?,
    val remoteFilePath: String,
    val streamUriString: String = streamUri?.toString().orEmpty()
)

data class VaultDiagnosticsReport(
    val dbTotalCount: Int = 0,
    val validCount: Int = 0,
    val corruptCount: Int = 0,
    val missingFileCount: Int = 0,
    val jarvisCount: Int = 0,
    val directCount: Int = 0,
    val mirroredNewCount: Int = 0,
    val recoveredOrphanCount: Int = 0,
    val discoveredProviders: List<String> = emptyList(),
    val lastSyncMessage: String = "Ready",
    val syncedAtMs: Long = 0L
)

/**
 * Non-destructive Dual-Vault Sync & Integrity Repair Engine.
 * - Auto-discovers JARVIS AI Assistant recording providers via PackageManager + <queries>
 * - Mirrors remote 16kHz `.wav` recordings into persistent app storage (`recordings/`)
 * - Never wipes or resets local DB rows when JARVIS is offline, unmounted, or empty
 * - Audits local files on disk to repair unfinalized WAV headers and badge corrupt/missing items
 */
object JarvisVaultSyncManager {
    private const val TAG = "JarvisVaultSync"

    private val _diagnostics = MutableStateFlow(VaultDiagnosticsReport())
    val diagnostics: StateFlow<VaultDiagnosticsReport> = _diagnostics.asStateFlow()

    private val _isRepairing = MutableStateFlow(false)
    val isRepairing: StateFlow<Boolean> = _isRepairing.asStateFlow()

    fun discoverJarvisRecordingAuthorities(context: Context): List<String> {
        val settings = PhoneDataRepository.getInstance(context).settings.value
        val candidatePackages = buildList {
            if (settings.trustedPackageId.isNotBlank()) add(settings.trustedPackageId.trim())
            addAll(JarvisBridgeClient.KNOWN_ASSISTANT_PACKAGES)
        }.distinct()

        val candidateAuthorities = linkedSetOf<String>()
        for (pkg in candidatePackages) {
            candidateAuthorities.add("$pkg.recordings.provider")
            candidateAuthorities.add("$pkg.provider.recordings")
            candidateAuthorities.add("$pkg.recordings")
            candidateAuthorities.add("$pkg.callrecordings.provider")
        }

        val pm = context.packageManager
        val discovered = mutableListOf<String>()
        for (authority in candidateAuthorities) {
            try {
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.resolveContentProvider(authority, PackageManager.ComponentInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.resolveContentProvider(authority, 0)
                }
                if (info != null && info.packageName != context.packageName) {
                    discovered.add(authority)
                }
            } catch (_: Exception) {}
        }
        return discovered.distinct()
    }

    suspend fun repairAndResyncVault(context: Context): VaultDiagnosticsReport = withContext(Dispatchers.IO) {
        _isRepairing.value = true
        try {
            val appContext = context.applicationContext
            val dao = JarvisPhoneDatabase.getInstance(appContext).dao()

            // Step 1: Audit all existing local DB entries and repair unfinalized WAV headers (NON-DESTRUCTIVE)
            val existingRows = dao.getAllRecordingsSync()
            for (row in existingRows) {
                val targetFile = File(row.localMirrorPath ?: row.filePath)
                if (targetFile.exists() &&
                    (row.format.equals("WAV", ignoreCase = true) || targetFile.extension.equals("wav", ignoreCase = true))
                ) {
                    CallRecorderEngine.finalizeWavHeaderFromDisk(targetFile)
                }
                val probe = CallRecorderEngine.probeAudioFile(targetFile, row.format, row.durationSec)
                val updatedDuration = if (probe.durationSec > 0) probe.durationSec else row.durationSec
                if (probe.status != row.integrityStatus ||
                    updatedDuration != row.durationSec ||
                    probe.fileSizeBytes != row.fileSizeBytes
                ) {
                    dao.updateRecordingIntegrity(
                        id = row.id,
                        integrityStatus = probe.status,
                        durationSec = updatedDuration,
                        fileSizeBytes = probe.fileSizeBytes
                    )
                }
            }

            // Step 2: Recover any orphaned recording files on disk not currently referenced in Room
            val recoveredOrphans = recoverOrphanFilesOnDisk(appContext, dao)

            // Step 3: Auto-discover JARVIS AI Assistant providers & non-destructively mirror remote WAVs
            val discoveredAuthorities = discoverJarvisRecordingAuthorities(appContext)
            var mirroredCount = 0
            val pairingToken = PhoneDataRepository.getInstance(appContext).settings.value.pairingToken

            for (authority in discoveredAuthorities) {
                val remoteItems = queryRemoteProvider(appContext, authority, pairingToken)
                if (remoteItems.isNotEmpty()) {
                    mirroredCount += mergeRemoteItemsNonDestructively(
                        context = appContext,
                        dao = dao,
                        items = remoteItems
                    ) { remoteUri ->
                        openRemoteInputStream(appContext, remoteUri)
                    }
                }
            }

            // Step 4: Compile final integrity telemetry snapshot
            val finalRows = dao.getAllRecordingsSync()
            val report = VaultDiagnosticsReport(
                dbTotalCount = finalRows.size,
                validCount = finalRows.count { it.integrityStatus == RecordingIntegrityStatus.VALID },
                corruptCount = finalRows.count { it.integrityStatus == RecordingIntegrityStatus.CORRUPT },
                missingFileCount = finalRows.count { it.integrityStatus == RecordingIntegrityStatus.MISSING_FILE },
                jarvisCount = finalRows.count { it.isJarvisSource },
                directCount = finalRows.count { !it.isJarvisSource },
                mirroredNewCount = mirroredCount,
                recoveredOrphanCount = recoveredOrphans,
                discoveredProviders = discoveredAuthorities,
                lastSyncMessage = buildSyncStatusSummary(
                    discoveredCount = discoveredAuthorities.size,
                    mirroredNewCount = mirroredCount,
                    recoveredOrphans = recoveredOrphans,
                    corruptCount = finalRows.count { it.integrityStatus == RecordingIntegrityStatus.CORRUPT }
                ),
                syncedAtMs = System.currentTimeMillis()
            )
            _diagnostics.value = report
            JarvisBridgeService.appendLog("SYSTEM", "Vault audit complete: ${report.lastSyncMessage}")
            report
        } finally {
            _isRepairing.value = false
        }
    }

    /**
     * Pure/unit-testable non-destructive upsert & local audio mirroring:
     * NEVER deletes existing DB rows if `items` is empty or fails to open remote stream.
     */
    suspend fun mergeRemoteItemsNonDestructively(
        context: Context,
        dao: JarvisPhoneDao,
        items: List<RemoteJarvisRecordingItem>,
        streamOpener: (Uri) -> java.io.InputStream?
    ): Int {
        if (items.isEmpty()) return 0
        val dir = CallRecorderEngine.getRecordingsDir(context)
        return mergeRemoteItemsToDirectory(
            recordingsDir = dir,
            dao = dao,
            items = items
        ) { uriStr ->
            if (uriStr.isBlank()) null else streamOpener(Uri.parse(uriStr))
        }
    }

    suspend fun mergeRemoteItemsToDirectory(
        recordingsDir: File,
        dao: JarvisPhoneDao,
        items: List<RemoteJarvisRecordingItem>,
        streamOpenerByUrl: (String) -> java.io.InputStream?
    ): Int {
        if (items.isEmpty()) return 0
        if (!recordingsDir.exists()) recordingsDir.mkdirs()
        var newlyAddedOrMirrored = 0

        for (item in items) {
            val existingByRemote = dao.findRecordingByRemoteKey(item.remoteAuthority, item.remoteId)
            val existingByCall = dao.findRecordingByCallAndSource(item.callId, RecordingSourceTag.JARVIS)
            val existing = existingByRemote ?: existingByCall

            val safeKey = "${item.remoteAuthority}_${item.remoteId}"
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .takeLast(64)
            val ext = if (item.format.equals("M4A", ignoreCase = true)) "m4a" else "wav"
            val mirrorFile = File(recordingsDir, "JARVIS_SYNC_${safeKey}.$ext")

            val alreadyMirrored = mirrorFile.exists() && mirrorFile.length() > 64L
            var mirrorSucceeded = alreadyMirrored
            val resolvedStreamUrl = item.streamUriString.ifBlank { item.streamUri?.toString().orEmpty() }
            if (!alreadyMirrored && resolvedStreamUrl.isNotBlank()) {
                mirrorSucceeded = copyStreamAtomically(resolvedStreamUrl, mirrorFile, streamOpenerByUrl)
                if (mirrorSucceeded && ext == "wav") {
                    CallRecorderEngine.finalizeWavHeaderFromDisk(mirrorFile)
                }
            }

            val resolvedPath = when {
                mirrorSucceeded -> mirrorFile.absolutePath
                existing?.localMirrorPath != null && File(existing.localMirrorPath).exists() -> existing.localMirrorPath
                item.remoteFilePath.isNotBlank() && File(item.remoteFilePath).exists() -> item.remoteFilePath
                else -> mirrorFile.absolutePath
            }

            val probe = CallRecorderEngine.probeAudioFile(
                file = File(resolvedPath),
                formatHint = item.format,
                fallbackDurationSec = item.durationSec
            )

            if (existing == null) {
                dao.insertRecording(
                    CallRecordingEntity(
                        callId = item.callId,
                        callerName = item.callerName.ifBlank { item.phoneNumber.ifBlank { "JARVIS Call" } },
                        phoneNumber = item.phoneNumber,
                        timestamp = item.timestamp,
                        durationSec = if (probe.durationSec > 0) probe.durationSec else item.durationSec,
                        callType = item.callType.ifBlank { "INCOMING" },
                        aiHandled = true,
                        format = item.format.ifBlank { "WAV" }.uppercase(),
                        audioSourceUsed = "JARVIS_BRIDGE",
                        filePath = resolvedPath,
                        fileSizeBytes = if (probe.fileSizeBytes > 0L) probe.fileSizeBytes else item.fileSizeBytes,
                        source = RecordingSourceTag.JARVIS,
                        simSlot = item.simSlot.coerceIn(1, 2),
                        remoteAuthority = item.remoteAuthority,
                        remoteId = item.remoteId,
                        localMirrorPath = if (mirrorSucceeded) mirrorFile.absolutePath else null,
                        integrityStatus = probe.status
                    )
                )
                newlyAddedOrMirrored++
            } else {
                dao.updateRecording(
                    existing.copy(
                        callerName = item.callerName.ifBlank { existing.callerName },
                        durationSec = maxOf(existing.durationSec, probe.durationSec, item.durationSec),
                        filePath = resolvedPath,
                        fileSizeBytes = maxOf(existing.fileSizeBytes, probe.fileSizeBytes, item.fileSizeBytes),
                        source = RecordingSourceTag.JARVIS,
                        aiHandled = true,
                        simSlot = item.simSlot.coerceIn(1, 2),
                        remoteAuthority = item.remoteAuthority,
                        remoteId = item.remoteId,
                        localMirrorPath = if (mirrorSucceeded) mirrorFile.absolutePath else existing.localMirrorPath,
                        integrityStatus = probe.status
                    )
                )
                if (mirrorSucceeded && !alreadyMirrored) {
                    newlyAddedOrMirrored++
                }
            }
        }

        return newlyAddedOrMirrored
    }

    private suspend fun recoverOrphanFilesOnDisk(context: Context, dao: JarvisPhoneDao): Int {
        val dir = CallRecorderEngine.getRecordingsDir(context)
        val diskFiles = dir.listFiles()?.filter {
            it.isFile && (it.extension.equals("wav", ignoreCase = true) || it.extension.equals("m4a", ignoreCase = true))
        }.orEmpty()

        var recovered = 0
        for (file in diskFiles) {
            if (dao.findRecordingByFilePath(file.absolutePath) != null) continue
            if (file.name.startsWith("JARVIS_SYNC_")) continue
            if (file.length() <= 64L) continue

            val isWav = file.extension.equals("wav", ignoreCase = true)
            if (isWav) {
                CallRecorderEngine.finalizeWavHeaderFromDisk(file)
            }
            val probe = CallRecorderEngine.probeAudioFile(file, if (isWav) "WAV" else "M4A", 1)
            val parsedNumber = file.nameWithoutExtension
                .removePrefix("JARVIS_")
                .substringBeforeLast("_")
                .ifBlank { "Recovered Call" }

            dao.insertRecording(
                CallRecordingEntity(
                    callId = "recovered_${file.nameWithoutExtension}",
                    callerName = parsedNumber,
                    phoneNumber = parsedNumber,
                    timestamp = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                    durationSec = probe.durationSec.coerceAtLeast(1),
                    callType = "INCOMING",
                    aiHandled = false,
                    format = if (isWav) "WAV" else "M4A",
                    audioSourceUsed = "DISK_RECOVERY",
                    filePath = file.absolutePath,
                    fileSizeBytes = file.length(),
                    source = RecordingSourceTag.DIRECT,
                    simSlot = 1,
                    integrityStatus = probe.status
                )
            )
            recovered++
        }
        return recovered
    }

    private fun queryRemoteProvider(
        context: Context,
        authority: String,
        pairingToken: String
    ): List<RemoteJarvisRecordingItem> {
        val candidatePaths = listOf("recordings", "call_recordings")
        for (path in candidatePaths) {
            val baseUri = Uri.parse("content://$authority/$path")
            val tokenizedUri = baseUri.buildUpon().appendQueryParameter("token", pairingToken).build()
            val uris = listOf(tokenizedUri, baseUri)
            for (queryUri in uris) {
                try {
                    context.contentResolver.query(queryUri, null, null, null, null)?.use { cursor ->
                        return parseRemoteCursor(cursor, authority, pairingToken)
                    }
                } catch (e: SecurityException) {
                    Log.w(TAG, "Auth rejected on $queryUri: ${e.message}")
                } catch (e: Exception) {
                    Log.d(TAG, "Probe $queryUri skipped: ${e.message}")
                }
            }
        }
        return emptyList()
    }

    private fun parseRemoteCursor(
        cursor: Cursor,
        authority: String,
        pairingToken: String
    ): List<RemoteJarvisRecordingItem> {
        val list = mutableListOf<RemoteJarvisRecordingItem>()
        while (cursor.moveToNext()) {
            val remoteId = cursor.getStringOrNull("id")
                ?: cursor.getStringOrNull("_id")
                ?: cursor.getStringOrNull("callId")
                ?: cursor.position.toString()
            val callId = cursor.getStringOrNull("callId") ?: "jarvis_$remoteId"
            val phone = cursor.getStringOrNull("phoneNumber")
                ?: cursor.getStringOrNull("number")
                ?: ""
            val caller = cursor.getStringOrNull("callerName")
                ?: cursor.getStringOrNull("contactName")
                ?: phone.ifBlank { "JARVIS Call" }
            val ts = cursor.getLongOrNull("timestamp")
                ?: cursor.getLongOrNull("createdAt")
                ?: System.currentTimeMillis()
            val durMs = cursor.getLongOrNull("durationMs") ?: 0L
            val durSec = cursor.getIntOrNull("durationSec")
                ?: if (durMs > 0L) ((durMs + 500L) / 1000L).toInt().coerceAtLeast(1) else 0
            val callType = cursor.getStringOrNull("callType") ?: "INCOMING"
            val simSlot = cursor.getIntOrNull("simSlot") ?: 1
            val format = cursor.getStringOrNull("format") ?: "WAV"
            val size = cursor.getLongOrNull("fileSizeBytes") ?: 0L
            val streamStr = cursor.getStringOrNull("streamUri") ?: cursor.getStringOrNull("contentUri")
            val remoteFilePath = cursor.getStringOrNull("filePath").orEmpty()

            val streamUri = when {
                !streamStr.isNullOrBlank() -> Uri.parse(streamStr).buildUpon()
                    .appendQueryParameter("token", pairingToken)
                    .build()
                else -> Uri.parse("content://$authority/recordings/$remoteId")
                    .buildUpon()
                    .appendQueryParameter("token", pairingToken)
                    .build()
            }

            list.add(
                RemoteJarvisRecordingItem(
                    remoteAuthority = authority,
                    remoteId = remoteId,
                    callId = callId,
                    callerName = caller,
                    phoneNumber = phone,
                    timestamp = ts,
                    durationSec = durSec,
                    callType = callType,
                    simSlot = simSlot,
                    format = format,
                    fileSizeBytes = size,
                    streamUri = streamUri,
                    remoteFilePath = remoteFilePath
                )
            )
        }
        return list
    }

    private fun openRemoteInputStream(context: Context, uri: Uri): java.io.InputStream? {
        return try {
            context.contentResolver.openInputStream(uri)
        } catch (_: Exception) {
            null
        }
    }

    private fun copyStreamAtomically(
        uriString: String,
        destFile: File,
        streamOpener: (String) -> java.io.InputStream?
    ): Boolean {
        val tmp = File(destFile.parentFile, "${destFile.name}.tmp")
        return try {
            val input = streamOpener(uriString) ?: return false
            input.use { ins ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val read = ins.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        total += read
                    }
                    out.fd.sync()
                    if (total <= 64L) {
                        tmp.delete()
                        return false
                    }
                }
            }
            if (destFile.exists()) destFile.delete()
            tmp.renameTo(destFile)
        } catch (e: Exception) {
            Log.w(TAG, "Failed mirroring $uriString: ${e.message}")
            try {
                if (tmp.exists()) tmp.delete()
            } catch (_: Exception) {}
            false
        }
    }

    private fun buildSyncStatusSummary(
        discoveredCount: Int,
        mirroredNewCount: Int,
        recoveredOrphans: Int,
        corruptCount: Int
    ): String {
        val parts = mutableListOf<String>()
        if (discoveredCount > 0) {
            parts.add("Synced $discoveredCount JARVIS provider(s), +$mirroredNewCount new")
        } else {
            parts.add("JARVIS provider offline (local Vault preserved)")
        }
        if (recoveredOrphans > 0) parts.add("+$recoveredOrphans recovered from disk")
        if (corruptCount > 0) parts.add("$corruptCount legacy file(s) flagged")
        return parts.joinToString(" • ")
    }

    private fun Cursor.getStringOrNull(colName: String): String? {
        val idx = getColumnIndex(colName)
        return if (idx >= 0 && !isNull(idx)) getString(idx) else null
    }

    private fun Cursor.getLongOrNull(colName: String): Long? {
        val idx = getColumnIndex(colName)
        return if (idx >= 0 && !isNull(idx)) getLong(idx) else null
    }

    private fun Cursor.getIntOrNull(colName: String): Int? {
        val idx = getColumnIndex(colName)
        return if (idx >= 0 && !isNull(idx)) getInt(idx) else null
    }
}
