package com.rupam.jarvis.phone

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.rupam.jarvis.phone.data.JarvisPhoneDatabase
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.FileNotFoundException

/**
 * Exposes recorded calls and metadata via `content://com.rupam.jarvis.phone.recordings.provider/recordings`
 * so JARVIS AI Assistant can query and stream audio files directly across processes.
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

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val ctx = context ?: return MatrixCursor(emptyArray())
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
        val id = uri.lastPathSegment?.toLongOrNull()
            ?: throw FileNotFoundException("Invalid recording ID in URI: $uri")

        val recording = runBlocking {
            JarvisPhoneDatabase.getInstance(ctx).dao().getRecordingById(id)
        } ?: throw FileNotFoundException("Recording not found for ID: $id")

        val file = File(recording.filePath)
        if (!file.exists() || file.length() <= 0L) {
            throw FileNotFoundException("Audio file no longer exists on device: ${recording.filePath}")
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String {
        return when (uriMatcher.match(uri)) {
            CODE_RECORDINGS_LIST -> "vnd.android.cursor.dir/vnd.$AUTHORITY.recordings"
            CODE_RECORDING_ITEM -> "audio/mp4"
            else -> "application/octet-stream"
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
