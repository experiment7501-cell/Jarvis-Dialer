package com.rupam.jarvis.phone

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.UriMatcher
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import com.rupam.jarvis.phone.data.JarvisPhoneDatabase
import com.rupam.jarvis.phone.data.PhoneDataRepository
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.FileNotFoundException

/**
 * Security-hardened ContentProvider exposing recorded calls and metadata via
 * `content://com.rupam.jarvis.phone.recordings.provider/recordings` so JARVIS AI Assistant
 * can query and stream `.wav` / `.m4a` files securely across processes.
 */
class RecordingsContentProvider : ContentProvider() {

    companion object {
        const val AUTHORITY = "com.rupam.jarvis.phone.recordings.provider"
        private const val CODE_RECORDINGS_LIST = 1
        private const val CODE_RECORDING_ITEM = 2

        private val uriMatcher = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(AUTHORITY, "recordings", CODE_RECORDINGS_LIST)
            addURI(AUTHORITY, "recordings/#", CODE_RECORDING_ITEM)
        }

        fun buildRecordingUri(id: Long): Uri =
            Uri.parse("content://$AUTHORITY/recordings/$id")
    }

    override fun onCreate(): Boolean = true

    private fun enforceAuthorizedCaller(ctx: Context, uri: Uri) {
        val callingUid = Binder.getCallingUid()
        if (callingUid == Process.myUid()) return

        val settings = PhoneDataRepository.getInstance(ctx).settings.value
        val suppliedToken = uri.getQueryParameter("token")?.trim().orEmpty()
        val tokenValid = settings.pairingToken.isNotBlank() && suppliedToken == settings.pairingToken

        val callerPackages = try {
            ctx.packageManager.getPackagesForUid(callingUid).orEmpty().toSet()
        } catch (_: Exception) {
            emptySet()
        }
        val cpPkg = callingPackage?.trim().orEmpty()
        val allCallerPkgs = if (cpPkg.isNotBlank()) callerPackages + cpPkg else callerPackages

        val trustedPackages = buildSet {
            addAll(JarvisBridgeClient.KNOWN_ASSISTANT_PACKAGES)
            if (settings.trustedPackageId.isNotBlank()) add(settings.trustedPackageId.trim())
        }
        val isKnownJarvisPackage = allCallerPkgs.any { it in trustedPackages }
        val sameSignatureAsSelf = allCallerPkgs.any { pkg ->
            try {
                @Suppress("DEPRECATION")
                ctx.packageManager.checkSignatures(ctx.packageName, pkg) == PackageManager.SIGNATURE_MATCH
            } catch (_: Exception) {
                false
            }
        }

        if (!(sameSignatureAsSelf || (isKnownJarvisPackage && (tokenValid || settings.autoTrustTokenClients)) || tokenValid)) {
            JarvisBridgeService.appendLog(
                "SECURITY_REJECT",
                "Denied ContentProvider access to uid=$callingUid pkg=${allCallerPkgs.joinToString()}"
            )
            throw SecurityException("Unauthorized caller for $AUTHORITY")
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val ctx = context ?: return MatrixCursor(emptyArray())
        enforceAuthorizedCaller(ctx, uri)

        val dao = JarvisPhoneDatabase.getInstance(ctx).dao()
        val columns = arrayOf(
            "id",
            "callId",
            "callerName",
            "phoneNumber",
            "timestamp",
            "durationSec",
            "callType",
            "aiHandled",
            "source",
            "simSlot",
            "integrityStatus",
            "format",
            "audioSourceUsed",
            "filePath",
            "fileSizeBytes",
            "streamUri"
        )
        val cursor = MatrixCursor(columns)

        runBlocking {
            val items = when (uriMatcher.match(uri)) {
                CODE_RECORDING_ITEM -> {
                    val id = uri.lastPathSegment?.toLongOrNull()
                    listOfNotNull(id?.let { dao.getRecordingById(it) })
                }
                else -> dao.getAllRecordingsSync()
            }

            for (rec in items) {
                cursor.addRow(
                    arrayOf<Any?>(
                        rec.id,
                        rec.callId,
                        rec.callerName,
                        rec.phoneNumber,
                        rec.timestamp,
                        rec.durationSec,
                        rec.callType,
                        if (rec.aiHandled) 1 else 0,
                        rec.source,
                        rec.simSlot,
                        rec.integrityStatus,
                        rec.format,
                        rec.audioSourceUsed,
                        rec.filePath,
                        rec.fileSizeBytes,
                        buildRecordingUri(rec.id).toString()
                    )
                )
            }
        }
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: throw FileNotFoundException("Context unavailable")
        enforceAuthorizedCaller(ctx, uri)

        val id = uri.lastPathSegment?.toLongOrNull()
            ?: throw FileNotFoundException("Invalid recording ID in URI: $uri")

        val recording = runBlocking {
            JarvisPhoneDatabase.getInstance(ctx).dao().getRecordingById(id)
        } ?: throw FileNotFoundException("Recording not found for ID: $id")

        val resolvedPath = recording.localMirrorPath
            ?.takeIf { File(it).exists() && File(it).length() > 0L }
            ?: recording.filePath

        val file = File(resolvedPath)
        if (!file.exists() || file.length() <= 0L) {
            throw FileNotFoundException("Audio file no longer exists on device: $resolvedPath")
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String {
        return when (uriMatcher.match(uri)) {
            CODE_RECORDINGS_LIST -> "vnd.android.cursor.dir/vnd.$AUTHORITY.recordings"
            CODE_RECORDING_ITEM -> {
                val ctx = context ?: return "audio/wav"
                val id = uri.lastPathSegment?.toLongOrNull() ?: return "audio/wav"
                val rec = runBlocking {
                    JarvisPhoneDatabase.getInstance(ctx).dao().getRecordingById(id)
                }
                if (rec?.format.equals("M4A", ignoreCase = true) ||
                    rec?.filePath?.endsWith(".m4a", ignoreCase = true) == true
                ) {
                    "audio/mp4"
                } else {
                    "audio/wav"
                }
            }
            else -> "application/octet-stream"
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
