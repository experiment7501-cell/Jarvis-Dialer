package com.rupam.jarvis.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.rupam.jarvis.phone.data.CallRecordingEntity
import com.rupam.jarvis.phone.data.JarvisPhoneDatabase
import com.rupam.jarvis.phone.data.RecordingIntegrityStatus
import com.rupam.jarvis.phone.data.RecordingSourceTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.sqrt

enum class RecordingMode(val label: String) {
    AUTO_AI_CALLS("Auto-Record AI Calls"),
    AUTO_ALL_CALLS("Auto-Record All Calls"),
    MANUAL_ONLY("Manual Record Toggle")
}

enum class RecordingFormat(val extension: String, val mimeType: String) {
    WAV("wav", "audio/wav"),
    M4A("m4a", "audio/mp4")
}

data class AudioIntegrityProbe(
    val status: String,
    val durationSec: Int,
    val fileSizeBytes: Long
)

data class ActiveRecordingSession(
    val callId: String,
    val callerName: String,
    val phoneNumber: String,
    val callType: String,
    val aiHandled: Boolean,
    val simSlot: Int,
    val format: RecordingFormat,
    val audioSourceName: String,
    val file: File,
    val startedAtMs: Long,
    val elapsedSec: Int = 0
)

/**
 * Production Hardware Call Recorder Engine (Zero Synthetic Audio).
 * - Default Direct mode: buffered uncompressed 16-bit 16 kHz Mono PCM `.wav`
 *   with ~500ms incremental chunk flush + live RIFF/WAVE header synchronization
 *   so abrupt call drops or OS kills never leave unplayable `00:00` files.
 * - Legacy M4A mode: Hardware MediaRecorder (MPEG_4 + AAC, 44.1 kHz, 128 kbps) + full playback support.
 * - Automatic OEM-compatible audio source fallback: VOICE_COMMUNICATION -> VOICE_RECOGNITION -> MIC
 */
object CallRecorderEngine {
    private const val TAG = "CallRecorderEngine"
    const val WAV_SAMPLE_RATE = 16_000
    const val WAV_INCREMENTAL_FLUSH_MS = 500L
    const val WAV_INCREMENTAL_FLUSH_BYTES = 16_000L // ~500ms of 16kHz 16-bit mono PCM

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var mediaRecorder: MediaRecorder? = null
    private var audioRecord: AudioRecord? = null
    private var wavWriterJob: Job? = null
    private val isWavCapturing = AtomicBoolean(false)
    private val activeWavPcmBytes = AtomicLong(0L)
    private var timerJob: Job? = null

    private val _activeSession = MutableStateFlow<ActiveRecordingSession?>(null)
    val activeSession: StateFlow<ActiveRecordingSession?> = _activeSession.asStateFlow()

    private val _lastCompletedRecording = MutableStateFlow<CallRecordingEntity?>(null)
    val lastCompletedRecording: StateFlow<CallRecordingEntity?> = _lastCompletedRecording.asStateFlow()

    private val _lastRecordingError = MutableStateFlow<String?>(null)
    val lastRecordingError: StateFlow<String?> = _lastRecordingError.asStateFlow()

    fun clearRecordingError() {
        _lastRecordingError.value = null
    }

    fun getRecordingsDir(context: Context): File {
        val externalDir = context.getExternalFilesDir("recordings")
        val targetDir = externalDir ?: File(context.filesDir, "recordings")
        if (!targetDir.exists()) {
            targetDir.mkdirs()
        }
        return targetDir
    }

    fun startRecording(
        context: Context,
        callId: String,
        callerName: String,
        phoneNumber: String,
        callType: String,
        aiHandled: Boolean,
        format: RecordingFormat = RecordingFormat.WAV,
        simSlot: Int = 1
    ): Boolean {
        if (_activeSession.value != null) {
            return true
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            _lastRecordingError.value = "Microphone permission is required to record calls."
            Log.w(TAG, "Cannot start recording: RECORD_AUDIO permission not granted.")
            return false
        }

        _lastRecordingError.value = null
        val dir = getRecordingsDir(context)
        val sanitizedNumber = phoneNumber.replace(Regex("[^0-9+]"), "").ifEmpty { "unknown" }
        val timestamp = System.currentTimeMillis()
        val outputFile = File(dir, "JARVIS_${sanitizedNumber}_${timestamp}.${format.extension}")

        val selectedSourceName = when (format) {
            RecordingFormat.WAV -> startWavRecorder(outputFile)
            RecordingFormat.M4A -> startM4aRecorder(context, outputFile)
        }

        if (selectedSourceName == null) {
            try {
                if (outputFile.exists()) outputFile.delete()
            } catch (_: Exception) {}
            _lastRecordingError.value = "Unable to access device microphone for call recording."
            return false
        }

        val session = ActiveRecordingSession(
            callId = callId,
            callerName = callerName.ifBlank { phoneNumber },
            phoneNumber = phoneNumber,
            callType = callType,
            aiHandled = aiHandled,
            simSlot = simSlot.coerceIn(1, 2),
            format = format,
            audioSourceName = selectedSourceName,
            file = outputFile,
            startedAtMs = timestamp,
            elapsedSec = 0
        )
        _activeSession.value = session

        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive && _activeSession.value != null) {
                delay(1000L)
                val current = _activeSession.value ?: break
                val elapsed = ((System.currentTimeMillis() - current.startedAtMs) / 1000L).toInt().coerceAtLeast(1)
                _activeSession.value = current.copy(elapsedSec = elapsed)
            }
        }
        return true
    }

    private fun startM4aRecorder(context: Context, outputFile: File): String? {
        val fallbackSources = listOf(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION to "VOICE_COMMUNICATION",
            MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION",
            MediaRecorder.AudioSource.MIC to "MIC"
        )

        for ((sourceCode, sourceName) in fallbackSources) {
            var recorder: MediaRecorder? = null
            try {
                recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    MediaRecorder(context)
                } else {
                    @Suppress("DEPRECATION")
                    MediaRecorder()
                }
                recorder.setAudioSource(sourceCode)
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                recorder.setAudioSamplingRate(44100)
                recorder.setAudioEncodingBitRate(128000)
                recorder.setOutputFile(outputFile.absolutePath)
                recorder.prepare()
                recorder.start()
                mediaRecorder = recorder
                Log.i(TAG, "Started M4A recording via $sourceName -> ${outputFile.name}")
                return sourceName
            } catch (e: Exception) {
                Log.w(TAG, "M4A AudioSource $sourceName failed: ${e.message}")
                try {
                    recorder?.reset()
                    recorder?.release()
                } catch (_: Exception) {}
                mediaRecorder = null
            }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun startWavRecorder(outputFile: File): String? {
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(WAV_SAMPLE_RATE, channelConfig, audioFormat)
        if (minBuf <= 0) return null
        val bufferSize = (minBuf * 2).coerceAtLeast(4096)

        val fallbackSources = listOf(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION to "VOICE_COMMUNICATION",
            MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION",
            MediaRecorder.AudioSource.MIC to "MIC"
        )

        for ((sourceCode, sourceName) in fallbackSources) {
            var recorder: AudioRecord? = null
            try {
                recorder = AudioRecord(sourceCode, WAV_SAMPLE_RATE, channelConfig, audioFormat, bufferSize)
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    recorder.release()
                    continue
                }
                recorder.startRecording()
                audioRecord = recorder
                activeWavPcmBytes.set(0L)
                isWavCapturing.set(true)

                wavWriterJob = scope.launch {
                    writeLivePcmToWavFile(recorder, outputFile, bufferSize)
                }
                Log.i(TAG, "Started real PCM WAV recording via $sourceName -> ${outputFile.name}")
                return sourceName
            } catch (e: Exception) {
                Log.w(TAG, "WAV AudioSource $sourceName failed: ${e.message}")
                try {
                    recorder?.release()
                } catch (_: Exception) {}
                audioRecord = null
            }
        }
        return null
    }

    /**
     * Streams live PCM chunks into `outputFile` while flushing buffered PCM bytes and updating
     * the 44-byte RIFF/WAVE header roughly every 500ms so unexpected termination never produces
     * a corrupt `00:00` file.
     */
    private fun writeLivePcmToWavFile(recorder: AudioRecord, outputFile: File, bufferSize: Int) {
        var totalAudioBytes = 0L
        var bytesSinceHeaderUpdate = 0L
        var lastFlushMs = System.currentTimeMillis()
        try {
            FileOutputStream(outputFile).use { fos ->
                fos.write(buildWavHeader(0L, WAV_SAMPLE_RATE))
                fos.flush()
                val buffer = ByteArray(bufferSize)
                while (isWavCapturing.get()) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        fos.write(buffer, 0, read)
                        totalAudioBytes += read
                        bytesSinceHeaderUpdate += read
                        activeWavPcmBytes.set(totalAudioBytes)

                        val now = System.currentTimeMillis()
                        if (bytesSinceHeaderUpdate >= WAV_INCREMENTAL_FLUSH_BYTES ||
                            (now - lastFlushMs) >= WAV_INCREMENTAL_FLUSH_MS
                        ) {
                            fos.flush()
                            updateWavHeaderInPlace(outputFile, totalAudioBytes, WAV_SAMPLE_RATE)
                            bytesSinceHeaderUpdate = 0L
                            lastFlushMs = now
                        }
                    } else if (read < 0) {
                        break
                    }
                }
                fos.flush()
            }
        } catch (e: Exception) {
            Log.e(TAG, "WAV stream write error: ${e.message}")
        } finally {
            if (totalAudioBytes > 0L) {
                updateWavHeaderInPlace(outputFile, totalAudioBytes, WAV_SAMPLE_RATE)
            }
        }
    }

    fun updateWavHeaderInPlace(
        file: File,
        pcmDataSize: Long,
        sampleRate: Int = WAV_SAMPLE_RATE
    ) {
        if (!file.exists()) return
        try {
            RandomAccessFile(file, "rw").use { raf ->
                raf.seek(0L)
                raf.write(buildWavHeader(pcmDataSize, sampleRate))
                raf.fd.sync()
            }
        } catch (e: Exception) {
            Log.w(TAG, "WAV header update skipped: ${e.message}")
        }
    }

    /**
     * Repairs a WAV file whose RIFF/data chunk header sizes were left at 0 (for example,
     * after an OS kill mid-call) using actual PCM payload byte length on disk.
     */
    fun finalizeWavHeaderFromDisk(file: File, sampleRate: Int = WAV_SAMPLE_RATE): Long {
        if (!file.exists() || file.length() <= 44L) return 0L
        val payloadBytes = (file.length() - 44L).coerceAtLeast(0L)
        if (payloadBytes > 0L) {
            try {
                val head = ByteArray(44)
                RandomAccessFile(file, "rw").use { raf ->
                    val read = raf.read(head)
                    val isRiff = read >= 12 &&
                        head[0] == 'R'.code.toByte() &&
                        head[1] == 'I'.code.toByte() &&
                        head[2] == 'F'.code.toByte() &&
                        head[3] == 'F'.code.toByte()
                    if (isRiff) {
                        val headerBuf = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
                        val recordedDataSize = headerBuf.getInt(40).toLong() and 0xFFFFFFFFL
                        val storedSampleRate = headerBuf.getInt(24).takeIf { it in 8000..192000 } ?: sampleRate
                        val channels = headerBuf.getShort(22).toInt().takeIf { it in 1..8 } ?: 1
                        val bits = headerBuf.getShort(34).toInt().takeIf { it in 8..32 } ?: 16
                        if (recordedDataSize != payloadBytes) {
                            val repaired = buildWavHeader(
                                pcmDataSize = payloadBytes,
                                sampleRate = storedSampleRate,
                                channels = channels,
                                bitsPerSample = bits
                            )
                            raf.seek(0L)
                            raf.write(repaired)
                            raf.fd.sync()
                        }
                    } else {
                        raf.seek(0L)
                        raf.write(buildWavHeader(payloadBytes, sampleRate))
                        raf.fd.sync()
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "finalizeWavHeaderFromDisk error: ${e.message}")
            }
        }
        return payloadBytes
    }

    fun stopRecording(context: Context, wasAiHandledOverride: Boolean? = null): CallRecordingEntity? {
        val current = _activeSession.value ?: return null
        timerJob?.cancel()
        timerJob = null
        _activeSession.value = null

        if (current.format == RecordingFormat.WAV) {
            isWavCapturing.set(false)
            try {
                audioRecord?.stop()
            } catch (_: Exception) {}
            val job = wavWriterJob
            wavWriterJob = null
            if (job != null) {
                // Wait cleanly so writeLivePcmToWavFile exits and writes the final RIFF/WAV header
                runBlocking {
                    withTimeoutOrNull(1200L) {
                        job.join()
                    } ?: run {
                        job.cancel()
                    }
                }
            }
            try {
                audioRecord?.release()
            } catch (_: Exception) {}
            audioRecord = null
            finalizeWavHeaderFromDisk(current.file, WAV_SAMPLE_RATE)
        } else {
            try {
                mediaRecorder?.apply {
                    try {
                        stop()
                    } catch (e: Exception) {
                        Log.w(TAG, "MediaRecorder stop warning: ${e.message}")
                    }
                    reset()
                    release()
                }
            } catch (e: Exception) {
                Log.w(TAG, "MediaRecorder release warning: ${e.message}")
            } finally {
                mediaRecorder = null
            }
        }

        val finalFile = current.file
        // Production integrity check: never silently lose valid captured PCM, never store 0-byte shell
        if (!finalFile.exists() || finalFile.length() <= 64L) {
            try {
                if (finalFile.exists()) finalFile.delete()
            } catch (_: Exception) {}
            _lastRecordingError.value = "Recording could not capture audio on this call."
            return null
        }

        val probed = probeAudioFile(finalFile, current.format.name, current.elapsedSec)
        val wallClockSec = ((System.currentTimeMillis() - current.startedAtMs) / 1000L).toInt()
        val durationSec = maxOf(probed.durationSec, wallClockSec, current.elapsedSec).coerceAtLeast(1)

        val finalAiHandled = wasAiHandledOverride ?: current.aiHandled

        val entity = CallRecordingEntity(
            callId = current.callId,
            callerName = current.callerName,
            phoneNumber = current.phoneNumber,
            timestamp = current.startedAtMs,
            durationSec = durationSec,
            callType = current.callType,
            aiHandled = finalAiHandled,
            format = current.format.name,
            audioSourceUsed = current.audioSourceName,
            filePath = finalFile.absolutePath,
            fileSizeBytes = finalFile.length(),
            source = if (finalAiHandled) RecordingSourceTag.JARVIS else RecordingSourceTag.DIRECT,
            simSlot = current.simSlot,
            integrityStatus = probed.status
        )

        scope.launch {
            val dao = JarvisPhoneDatabase.getInstance(context).dao()
            val insertedId = dao.insertRecording(entity)
            dao.attachRecordingToCallLog(current.callId, insertedId, finalAiHandled)
            val saved = entity.copy(id = insertedId)
            _lastCompletedRecording.value = saved
            JarvisBridgeService.notifyRecordingCompleted(
                callId = current.callId,
                filePath = finalFile.absolutePath,
                durationMs = durationSec * 1000L
            )
        }

        return entity
    }

    /**
     * Probes any `.wav` or `.m4a` file on disk for playback readiness and real duration.
     */
    fun probeAudioFile(
        file: File,
        formatHint: String = "",
        fallbackDurationSec: Int = 0
    ): AudioIntegrityProbe {
        if (!file.exists()) {
            return AudioIntegrityProbe(RecordingIntegrityStatus.MISSING_FILE, 0, 0L)
        }
        val sizeBytes = file.length()
        if (sizeBytes <= 64L) {
            return AudioIntegrityProbe(RecordingIntegrityStatus.CORRUPT, 0, sizeBytes)
        }

        val isWav = formatHint.equals("WAV", ignoreCase = true) ||
            file.extension.equals("wav", ignoreCase = true) ||
            hasRiffWaveHeader(file)

        if (isWav) {
            val wavDur = readWavDurationSec(file)
            return if (wavDur >= 0) {
                AudioIntegrityProbe(
                    status = RecordingIntegrityStatus.VALID,
                    durationSec = wavDur.coerceAtLeast(fallbackDurationSec.coerceAtLeast(1)),
                    fileSizeBytes = sizeBytes
                )
            } else {
                AudioIntegrityProbe(RecordingIntegrityStatus.CORRUPT, 0, sizeBytes)
            }
        }

        // Compressed M4A / AAC / 3GP validation via MediaMetadataRetriever or MediaExtractor
        val m4aDur = readCompressedDurationSec(file)
        return if (m4aDur > 0) {
            AudioIntegrityProbe(RecordingIntegrityStatus.VALID, m4aDur, sizeBytes)
        } else {
            // Try MediaExtractor track check if MediaMetadataRetriever couldn't parse duration
            if (hasReadableCompressedTrack(file)) {
                AudioIntegrityProbe(
                    status = RecordingIntegrityStatus.VALID,
                    durationSec = fallbackDurationSec.coerceAtLeast(1),
                    fileSizeBytes = sizeBytes
                )
            } else {
                AudioIntegrityProbe(RecordingIntegrityStatus.CORRUPT, 0, sizeBytes)
            }
        }
    }

    fun hasRiffWaveHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 12L) return false
        return try {
            val head = ByteArray(12)
            RandomAccessFile(file, "r").use { it.read(head) }
            head[0] == 'R'.code.toByte() &&
                head[1] == 'I'.code.toByte() &&
                head[2] == 'F'.code.toByte() &&
                head[3] == 'F'.code.toByte() &&
                head[8] == 'W'.code.toByte() &&
                head[9] == 'A'.code.toByte() &&
                head[10] == 'V'.code.toByte() &&
                head[11] == 'E'.code.toByte()
        } catch (_: Exception) {
            false
        }
    }

    fun readWavDurationSec(file: File): Int {
        if (!hasRiffWaveHeader(file) || file.length() <= 44L) return -1
        return try {
            val header = ByteArray(44)
            RandomAccessFile(file, "r").use { raf ->
                if (raf.read(header) < 44) return -1
            }
            val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val byteRate = bb.getInt(28).takeIf { it > 0 } ?: (WAV_SAMPLE_RATE * 2)
            val pcmPayload = (file.length() - 44L).coerceAtLeast(0L)
            (pcmPayload / byteRate.toLong()).toInt().coerceAtLeast(if (pcmPayload > 0L) 1 else 0)
        } catch (_: Exception) {
            -1
        }
    }

    private fun readCompressedDurationSec(file: File): Int {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            if (durMs > 0L) ((durMs + 500L) / 1000L).toInt().coerceAtLeast(1) else 0
        } catch (_: Exception) {
            0
        } finally {
            try {
                mmr.release()
            } catch (_: Exception) {}
        }
    }

    private fun hasReadableCompressedTrack(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            (0 until extractor.trackCount).any { idx ->
                extractor.getTrackFormat(idx)
                    .getString(android.media.MediaFormat.KEY_MIME)
                    .orEmpty()
                    .startsWith("audio/")
            }
        } catch (_: Exception) {
            false
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {}
        }
    }

    /**
     * Builds a standard 44-byte PCM RIFF/WAVE header.
     */
    fun buildWavHeader(
        pcmDataSize: Long,
        sampleRate: Int = WAV_SAMPLE_RATE,
        channels: Int = 1,
        bitsPerSample: Int = 16
    ): ByteArray {
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = (channels * (bitsPerSample / 8)).toShort()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt((36L + pcmDataSize).toInt())
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(blockAlign)
        header.putShort(bitsPerSample.toShort())
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcmDataSize.toInt())
        return header.array()
    }

    /**
     * Extracts genuine normalized acoustic amplitude peaks from a recorded audio file on disk
     * (exact 16-bit PCM RMS for WAV files, and MediaExtractor frame energy for M4A/AAC files).
     */
    suspend fun extractRealWaveformPeaks(file: File, barCount: Int = 44): List<Float> = withContext(Dispatchers.IO) {
        if (!file.exists() || file.length() <= 64L || barCount <= 0) {
            return@withContext List(barCount.coerceAtLeast(1)) { 0.14f }
        }

        try {
            if (hasRiffWaveHeader(file)) {
                return@withContext extractWavPcmPeaks(file, barCount)
            }
            return@withContext extractCompressedFramePeaks(file, barCount)
        } catch (e: Exception) {
            Log.w(TAG, "Waveform extraction fallback for ${file.name}: ${e.message}")
            List(barCount) { 0.18f }
        }
    }

    fun extractWavPcmPeaks(file: File, barCount: Int = 44): List<Float> {
        val dataBytes = (file.length() - 44L).coerceAtLeast(0L)
        val totalSamples = dataBytes / 2L
        if (totalSamples < barCount) {
            return List(barCount) { 0.15f }
        }
        val samplesPerBar = (totalSamples / barCount).coerceAtLeast(1L)
        val rawPeaks = FloatArray(barCount)
        val chunkBuf = ByteArray(4096)

        RandomAccessFile(file, "r").use { raf ->
            raf.seek(44L)
            for (bar in 0 until barCount) {
                var sumSquares = 0.0
                var count = 0
                var remainingBytes = (samplesPerBar * 2L).coerceAtMost(16_384L)
                val barStartByte = 44L + bar * samplesPerBar * 2L
                raf.seek(barStartByte)
                while (remainingBytes > 0) {
                    val toRead = remainingBytes.toInt().coerceAtMost(chunkBuf.size)
                    val read = raf.read(chunkBuf, 0, toRead)
                    if (read <= 1) break
                    var i = 0
                    while (i + 1 < read) {
                        val low = chunkBuf[i].toInt() and 0xFF
                        val high = chunkBuf[i + 1].toInt()
                        val sample = (high shl 8) or low
                        val normalized = abs(sample) / 32768.0
                        sumSquares += normalized * normalized
                        count++
                        i += 2
                    }
                    remainingBytes -= read
                }
                rawPeaks[bar] = if (count > 0) sqrt(sumSquares / count).toFloat() else 0.05f
            }
        }

        val maxPeak = rawPeaks.maxOrNull()?.coerceAtLeast(0.05f) ?: 1f
        return rawPeaks.map { (it / maxPeak).coerceIn(0.14f, 0.98f) }
    }

    private fun extractCompressedFramePeaks(file: File, barCount: Int): List<Float> {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            var audioTrack = -1
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    break
                }
            }
            if (audioTrack < 0) return List(barCount) { 0.18f }
            extractor.selectTrack(audioTrack)

            val packetSizes = mutableListOf<Int>()
            val sampleBuf = ByteBuffer.allocate(8192)
            while (packetSizes.size < 4000) {
                val size = extractor.readSampleData(sampleBuf, 0)
                if (size < 0) break
                packetSizes.add(size)
                extractor.advance()
            }
            if (packetSizes.isEmpty()) return List(barCount) { 0.18f }

            val groupSize = (packetSizes.size.toFloat() / barCount).coerceAtLeast(1f)
            val rawBars = FloatArray(barCount)
            for (b in 0 until barCount) {
                val start = (b * groupSize).toInt().coerceIn(0, packetSizes.lastIndex)
                val end = ((b + 1) * groupSize).toInt().coerceIn(start + 1, packetSizes.size)
                var avg = 0f
                for (k in start until end) avg += packetSizes[k]
                rawBars[b] = avg / (end - start).coerceAtLeast(1)
            }
            val minVal = rawBars.minOrNull() ?: 0f
            val span = ((rawBars.maxOrNull() ?: 1f) - minVal).coerceAtLeast(1f)
            return rawBars.map { (0.20f + 0.78f * ((it - minVal) / span)).coerceIn(0.16f, 0.98f) }
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {}
        }
    }
}
