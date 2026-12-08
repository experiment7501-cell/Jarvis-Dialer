package com.rupam.jarvis.phone.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

object RecordingSourceTag {
    const val JARVIS = "JARVIS"
    const val DIRECT = "DIRECT"
}

object RecordingIntegrityStatus {
    const val VALID = "VALID"
    const val CORRUPT = "CORRUPT"
    const val MISSING_FILE = "MISSING_FILE"
}

@Entity(tableName = "call_recordings")
data class CallRecordingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val callId: String,
    val callerName: String,
    val phoneNumber: String,
    val timestamp: Long,
    val durationSec: Int,
    val callType: String, // "INCOMING", "OUTGOING"
    val aiHandled: Boolean,
    val format: String, // "WAV" or "M4A"
    val audioSourceUsed: String, // "VOICE_COMMUNICATION", "VOICE_RECOGNITION", "MIC", "JARVIS_BRIDGE"
    val filePath: String,
    val fileSizeBytes: Long,
    val source: String = if (aiHandled) RecordingSourceTag.JARVIS else RecordingSourceTag.DIRECT,
    val simSlot: Int = 1,
    val remoteAuthority: String? = null,
    val remoteId: String? = null,
    val localMirrorPath: String? = null,
    val integrityStatus: String = RecordingIntegrityStatus.VALID
) {
    val isJarvisSource: Boolean
        get() = source == RecordingSourceTag.JARVIS || aiHandled

    val hasValidAudio: Boolean
        get() = integrityStatus == RecordingIntegrityStatus.VALID
}

@Entity(tableName = "contacts")
data class ContactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val systemContactId: Long? = null,
    val name: String,
    val phoneNumber: String,
    val normalizedNumber: String,
    val isFavorite: Boolean = false,
    val simPreference: Int = 0, // 0 = Ask/Default, 1 = SIM 1, 2 = SIM 2
    val label: String = "Mobile"
)

@Entity(tableName = "call_logs")
data class CallLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val callId: String,
    val callerName: String,
    val phoneNumber: String,
    val timestamp: Long,
    val durationSec: Int,
    val callType: String, // "INCOMING", "OUTGOING", "MISSED", "REJECTED"
    val simSlot: Int = 1,
    val aiHandled: Boolean = false,
    val recordingId: Long? = null
)

@Entity(tableName = "blocked_numbers")
data class BlockedNumberEntity(
    @PrimaryKey val normalizedNumber: String,
    val rawNumber: String,
    val label: String = "Blocked Caller",
    val blockedAt: Long = System.currentTimeMillis()
)

@Dao
interface JarvisPhoneDao {
    // Recordings
    @Query("SELECT * FROM call_recordings ORDER BY timestamp DESC")
    fun observeRecordings(): Flow<List<CallRecordingEntity>>

    @Query("SELECT * FROM call_recordings ORDER BY timestamp DESC")
    suspend fun getAllRecordingsSync(): List<CallRecordingEntity>

    @Query("SELECT * FROM call_recordings WHERE id = :id LIMIT 1")
    suspend fun getRecordingById(id: Long): CallRecordingEntity?

    @Query("SELECT * FROM call_recordings WHERE remoteAuthority = :remoteAuthority AND remoteId = :remoteId LIMIT 1")
    suspend fun findRecordingByRemoteKey(remoteAuthority: String, remoteId: String): CallRecordingEntity?

    @Query("SELECT * FROM call_recordings WHERE callId = :callId AND source = :source LIMIT 1")
    suspend fun findRecordingByCallAndSource(callId: String, source: String): CallRecordingEntity?

    @Query("SELECT * FROM call_recordings WHERE filePath = :filePath LIMIT 1")
    suspend fun findRecordingByFilePath(filePath: String): CallRecordingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecording(recording: CallRecordingEntity): Long

    @Update
    suspend fun updateRecording(recording: CallRecordingEntity)

    @Query("UPDATE call_recordings SET integrityStatus = :integrityStatus, durationSec = :durationSec, fileSizeBytes = :fileSizeBytes WHERE id = :id")
    suspend fun updateRecordingIntegrity(
        id: Long,
        integrityStatus: String,
        durationSec: Int,
        fileSizeBytes: Long
    )

    @Query("DELETE FROM call_recordings WHERE id = :id")
    suspend fun deleteRecordingById(id: Long)

    // Contacts
    @Query("SELECT * FROM contacts ORDER BY name COLLATE NOCASE ASC")
    fun observeContacts(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE isFavorite = 1 ORDER BY name COLLATE NOCASE ASC")
    fun observeFavorites(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllContactsSync(): List<ContactEntity>

    @Query("SELECT * FROM contacts WHERE normalizedNumber = :digits LIMIT 1")
    suspend fun findContactByNumber(digits: String): ContactEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContact(contact: ContactEntity): Long

    @Update
    suspend fun updateContact(contact: ContactEntity)

    @Query("DELETE FROM contacts WHERE id = :id")
    suspend fun deleteContactById(id: Long)

    @Query("UPDATE contacts SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun setContactFavorite(id: Long, isFavorite: Boolean)

    // Call Logs
    @Query("SELECT * FROM call_logs ORDER BY timestamp DESC")
    fun observeCallLogs(): Flow<List<CallLogEntity>>

    @Query("SELECT * FROM call_logs ORDER BY timestamp DESC")
    suspend fun getAllCallLogsSync(): List<CallLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCallLog(log: CallLogEntity): Long

    @Query("UPDATE call_logs SET callerName = :callerName WHERE id = :id")
    suspend fun updateCallLogCallerName(id: Long, callerName: String)

    @Query("UPDATE call_logs SET recordingId = :recordingId, aiHandled = :aiHandled WHERE callId = :callId")
    suspend fun attachRecordingToCallLog(callId: String, recordingId: Long, aiHandled: Boolean)

    @Query("DELETE FROM call_logs WHERE id = :id")
    suspend fun deleteCallLogById(id: Long)

    @Query("DELETE FROM call_logs")
    suspend fun clearAllCallLogs()

    // Blocked Numbers
    @Query("SELECT * FROM blocked_numbers ORDER BY blockedAt DESC")
    fun observeBlockedNumbers(): Flow<List<BlockedNumberEntity>>

    @Query("SELECT * FROM blocked_numbers ORDER BY blockedAt DESC")
    suspend fun getBlockedNumbersSync(): List<BlockedNumberEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM blocked_numbers WHERE normalizedNumber = :normalized)")
    suspend fun isNumberBlocked(normalized: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBlockedNumber(entity: BlockedNumberEntity)

    @Query("DELETE FROM blocked_numbers WHERE normalizedNumber = :normalized")
    suspend fun unblockNumber(normalized: String)
}

@Database(
    entities = [
        CallRecordingEntity::class,
        ContactEntity::class,
        CallLogEntity::class,
        BlockedNumberEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class JarvisPhoneDatabase : RoomDatabase() {
    abstract fun dao(): JarvisPhoneDao

    companion object {
        @Volatile
        private var INSTANCE: JarvisPhoneDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN source TEXT NOT NULL DEFAULT 'DIRECT'")
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN simSlot INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN remoteAuthority TEXT")
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN remoteId TEXT")
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN localMirrorPath TEXT")
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN integrityStatus TEXT NOT NULL DEFAULT 'VALID'")
                db.execSQL("UPDATE call_recordings SET source = CASE WHEN aiHandled = 1 THEN 'JARVIS' ELSE 'DIRECT' END")
            }
        }

        fun getInstance(context: Context): JarvisPhoneDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    JarvisPhoneDatabase::class.java,
                    "jarvis_phone.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
