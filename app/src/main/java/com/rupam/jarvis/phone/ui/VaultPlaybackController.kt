package com.rupam.jarvis.phone.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rupam.jarvis.phone.CallRecorderEngine
import com.rupam.jarvis.phone.data.CallRecordingEntity
import java.io.File

/**
 * Lifecycle-safe Audio Playback Controller for Dual-Vault `.wav` and legacy `.m4a` files.
 * Manages AudioFocusRequest, accurate WAV header duration calculation, speed control,
 * Earpiece/Speaker routing, and clean teardown.
 */
class VaultPlaybackController(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    var activeRecording by mutableStateOf<CallRecordingEntity?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var currentPosMs by mutableIntStateOf(0)
        private set
    var totalDurationMs by mutableIntStateOf(0)
        private set
    var playbackSpeed by mutableFloatStateOf(1.0f)
        private set
    var useSpeakerOutput by mutableStateOf(true)
        private set
    var playbackError by mutableStateOf<String?>(null)
        private set

    private var mediaPlayer: MediaPlayer? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    private val afChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            pause()
        }
    }

    fun selectOrTogglePlay(rec: CallRecordingEntity) {
        if (activeRecording?.id == rec.id && isPlaying) {
            pause()
        } else {
            loadAndPlay(rec, autoPlay = true)
        }
    }

    fun setInitialSelectionIfNone(rec: CallRecordingEntity?) {
        if (activeRecording == null && rec != null) {
            activeRecording = rec
            totalDurationMs = (rec.durationSec.coerceAtLeast(1)) * 1000
        }
    }

    fun togglePlayPause(currentRec: CallRecordingEntity) {
        if (isPlaying) {
            pause()
            return
        }
        val mp = mediaPlayer
        if (mp == null || activeRecording?.id != currentRec.id) {
            loadAndPlay(currentRec, autoPlay = true)
            return
        }
        try {
            requestAudioFocus()
            applyPlaybackSpeed(mp, playbackSpeed)
            mp.start()
            isPlaying = true
        } catch (_: Exception) {
            loadAndPlay(currentRec, autoPlay = true)
        }
    }

    fun loadAndPlay(rec: CallRecordingEntity, autoPlay: Boolean) {
        releasePlayerOnly()
        activeRecording = rec
        playbackError = null

        val primaryFile = File(rec.localMirrorPath ?: rec.filePath)
        val file = if (primaryFile.exists()) primaryFile else File(rec.filePath)

        val probe = CallRecorderEngine.probeAudioFile(file, rec.format, rec.durationSec)
        if (!file.exists() || file.length() <= 64L || probe.status != "VALID") {
            // Try non-destructive on-the-fly WAV repair once before reporting unreadable
            if (file.exists() && (rec.format.equals("WAV", ignoreCase = true) || file.extension.equals("wav", ignoreCase = true))) {
                CallRecorderEngine.finalizeWavHeaderFromDisk(file)
            }
        }

        val repairedProbe = CallRecorderEngine.probeAudioFile(file, rec.format, rec.durationSec)
        if (!file.exists() || file.length() <= 64L) {
            playbackError = "Audio file is missing from persistent storage."
            totalDurationMs = rec.durationSec.coerceAtLeast(0) * 1000
            currentPosMs = 0
            return
        }

        val fallbackSec = maxOf(repairedProbe.durationSec, rec.durationSec, 1)
        totalDurationMs = fallbackSec * 1000
        currentPosMs = 0

        try {
            applyOutputRoute(useSpeakerOutput)
            val mp = MediaPlayer().apply {
                setAudioAttributes(buildAudioAttributes())
                setDataSource(file.absolutePath)
                prepare()
                val mpDur = duration
                if (mpDur > 0) {
                    totalDurationMs = mpDur
                }
                setOnCompletionListener {
                    this@VaultPlaybackController.isPlaying = false
                    currentPosMs = 0
                    abandonAudioFocus()
                }
            }
            mediaPlayer = mp
            if (autoPlay) {
                requestAudioFocus()
                applyPlaybackSpeed(mp, playbackSpeed)
                mp.start()
                isPlaying = true
            }
        } catch (e: Exception) {
            playbackError = "Unable to decode ${rec.format} recording (${e.localizedMessage ?: "corrupt header"})."
            isPlaying = false
            abandonAudioFocus()
        }
    }

    fun pause() {
        try {
            mediaPlayer?.pause()
        } catch (_: Exception) {}
        isPlaying = false
        abandonAudioFocus()
    }

    fun seekToFraction(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        val targetMs = (totalDurationMs * clamped).toInt()
        seekToMs(targetMs)
    }

    fun seekRelativeMs(deltaMs: Int) {
        val next = (currentPosMs + deltaMs).coerceIn(0, totalDurationMs.coerceAtLeast(0))
        seekToMs(next)
    }

    private fun seekToMs(targetMs: Int) {
        currentPosMs = targetMs
        try {
            mediaPlayer?.seekTo(targetMs)
        } catch (_: Exception) {}
    }

    fun cyclePlaybackSpeed() {
        val nextSpeed = when (playbackSpeed) {
            1.0f -> 1.5f
            1.5f -> 2.0f
            else -> 1.0f
        }
        playbackSpeed = nextSpeed
        mediaPlayer?.let { applyPlaybackSpeed(it, nextSpeed) }
    }

    fun toggleOutputRoute() {
        useSpeakerOutput = !useSpeakerOutput
        applyOutputRoute(useSpeakerOutput)
    }

    fun pollPosition() {
        val mp = mediaPlayer ?: return
        try {
            if (mp.isPlaying) {
                currentPosMs = mp.currentPosition
            } else if (isPlaying) {
                isPlaying = false
            }
        } catch (_: Exception) {
            isPlaying = false
        }
    }

    fun onRecordingDeleted(deleted: CallRecordingEntity, remainingReplacement: CallRecordingEntity?) {
        if (activeRecording?.id == deleted.id) {
            release()
            activeRecording = remainingReplacement
        }
    }

    fun release() {
        releasePlayerOnly()
        abandonAudioFocus()
    }

    private fun releasePlayerOnly() {
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {}
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {}
        mediaPlayer = null
        isPlaying = false
    }

    private fun buildAudioAttributes(): AudioAttributes {
        return AudioAttributes.Builder()
            .setUsage(
                if (useSpeakerOutput) AudioAttributes.USAGE_MEDIA
                else AudioAttributes.USAGE_VOICE_COMMUNICATION
            )
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }

    private fun applyOutputRoute(speaker: Boolean) {
        try {
            val am = audioManager ?: return
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = speaker
        } catch (_: Exception) {}
    }

    private fun applyPlaybackSpeed(mp: MediaPlayer, speed: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                mp.playbackParams = PlaybackParams().setSpeed(speed)
            } catch (_: Exception) {}
        }
    }

    private fun requestAudioFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(buildAudioAttributes())
                    .setOnAudioFocusChangeListener(afChangeListener)
                    .build().also { audioFocusRequest = it }
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(afChangeListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            }
        } catch (_: Exception) {}
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(afChangeListener)
            }
        } catch (_: Exception) {}
    }
}
