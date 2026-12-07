package com.rupam.jarvis.phone.ui

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.example.ui.theme.JarvisTheme
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PlusJakartaSansFamily
import com.rupam.jarvis.phone.CallRecorderEngine
import com.rupam.jarvis.phone.data.CallRecordingEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

/**
 * Production Audio Recordings Vault Tab:
 * - Zero fake/seeded recordings and zero synthetic sine-wave fallback
 * - Extracts genuine acoustic peak amplitudes directly from each M4A/WAV file on disk
 * - Full hardware MediaPlayer deck: Play/Pause, -10s/+10s, 1x/1.5x/2x speed, Speaker/Earpiece, Share, Delete
 */
@Composable
fun RecordingsVaultScreen(
    recordings: List<CallRecordingEntity>,
    globalSearchQuery: String = "",
    initialSelectedRecordingId: Long? = null,
    onDeleteRecording: (CallRecordingEntity) -> Unit
) {
    val context = LocalContext.current
    val palette = JarvisTheme.colors
    var filterMode by remember { mutableStateOf("ALL") }

    var activeRecording by remember(recordings, initialSelectedRecordingId) {
        mutableStateOf(
            recordings.find { it.id == initialSelectedRecordingId } ?: recordings.firstOrNull()
        )
    }

    var isPlaying by remember { mutableStateOf(false) }
    var currentPosMs by remember { mutableIntStateOf(0) }
    var totalDurationMs by remember { mutableIntStateOf(0) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var useSpeakerOutput by remember { mutableStateOf(true) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var waveformPeaks by remember { mutableStateOf(List(44) { 0.16f }) }

    val mediaPlayerRef = remember { mutableStateOf<MediaPlayer?>(null) }

    fun releasePlayer() {
        try {
            mediaPlayerRef.value?.stop()
        } catch (_: Exception) {}
        try {
            mediaPlayerRef.value?.release()
        } catch (_: Exception) {}
        mediaPlayerRef.value = null
        isPlaying = false
    }

    fun seekToFraction(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        val targetMs = (totalDurationMs * clamped).toInt()
        currentPosMs = targetMs
        try {
            mediaPlayerRef.value?.seekTo(targetMs)
        } catch (_: Exception) {}
    }

    fun startOrLoadRecording(rec: CallRecordingEntity, autoPlay: Boolean) {
        releasePlayer()
        activeRecording = rec
        playbackError = null
        val file = File(rec.filePath)
        if (!file.exists() || file.length() <= 64L) {
            playbackError = "Audio file is no longer available on device storage."
            totalDurationMs = rec.durationSec * 1000
            currentPosMs = 0
            return
        }

        totalDurationMs = (rec.durationSec.coerceAtLeast(1)) * 1000
        currentPosMs = 0

        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager != null) {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = useSpeakerOutput
            }

            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(
                            if (useSpeakerOutput) AudioAttributes.USAGE_MEDIA
                            else AudioAttributes.USAGE_VOICE_COMMUNICATION
                        )
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                prepare()
                totalDurationMs = duration.coerceAtLeast(1000)
                setOnCompletionListener {
                    isPlaying = false
                    currentPosMs = 0
                }
            }
            mediaPlayerRef.value = mp
            if (autoPlay) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    try {
                        mp.playbackParams = PlaybackParams().setSpeed(playbackSpeed)
                    } catch (_: Exception) {}
                }
                mp.start()
                isPlaying = true
            }
        } catch (e: Exception) {
            playbackError = "Unable to decode audio recording (${e.localizedMessage ?: "codec error"})."
            isPlaying = false
        }
    }

    // Load genuine acoustic amplitude envelope from disk whenever activeRecording changes
    LaunchedEffect(activeRecording?.filePath) {
        val path = activeRecording?.filePath
        waveformPeaks = if (path != null) {
            CallRecorderEngine.extractRealWaveformPeaks(File(path), barCount = 44)
        } else {
            List(44) { 0.16f }
        }
    }

    LaunchedEffect(initialSelectedRecordingId) {
        if (initialSelectedRecordingId != null) {
            recordings.find { it.id == initialSelectedRecordingId }?.let { rec ->
                startOrLoadRecording(rec, autoPlay = true)
            }
        }
    }

    LaunchedEffect(isPlaying) {
        while (isActive && isPlaying) {
            delay(120L)
            val mp = mediaPlayerRef.value ?: break
            try {
                if (mp.isPlaying) {
                    currentPosMs = mp.currentPosition
                } else {
                    isPlaying = false
                }
            } catch (_: Exception) {
                isPlaying = false
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { releasePlayer() }
    }

    val filteredRecordings = remember(recordings, globalSearchQuery, filterMode) {
        recordings.filter { rec ->
            val matchesSearch = globalSearchQuery.isBlank() ||
                rec.callerName.contains(globalSearchQuery, ignoreCase = true) ||
                rec.phoneNumber.contains(globalSearchQuery, ignoreCase = true)
            val matchesFilter = when (filterMode) {
                "AI" -> rec.aiHandled
                "HUMAN" -> !rec.aiHandled
                else -> true
            }
            matchesSearch && matchesFilter
        }
    }

    if (recordings.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            SculptedClayCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                cornerRadius = 26.dp,
                contentPadding = PaddingValues(28.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "No Call Recordings",
                        tint = palette.textMuted,
                        modifier = Modifier.size(38.dp)
                    )
                    Text(
                        text = "No call recordings yet",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Real call recordings captured via the Record button or auto-record rules will appear here with acoustic waveforms.",
                        fontFamily = PlusJakartaSansFamily,
                        fontSize = 13.sp,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Sculpted 3D Clay Audio Deck with Real Waveform Scrubber
        val currentRec = activeRecording
        if (currentRec != null) {
            val progressFraction = if (totalDurationMs > 0) {
                (currentPosMs.toFloat() / totalDurationMs).coerceIn(0f, 1f)
            } else 0f

            SculptedClayCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("recordings_vault_player_deck"),
                cornerRadius = 28.dp,
                containerColor = palette.surface,
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            AvatarClayMedallion(
                                name = currentRec.callerName,
                                size = 44.dp,
                                accentColor = if (currentRec.aiHandled) palette.terracotta else palette.emerald
                            )
                            Column {
                                Text(
                                    text = currentRec.callerName,
                                    fontFamily = PlusJakartaSansFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.5.sp,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${currentRec.phoneNumber} • ${currentRec.format}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.5.sp,
                                    color = palette.textSecondary
                                )
                            }
                        }

                        if (currentRec.aiHandled) {
                            ClayBadgePill(
                                text = "JARVIS",
                                icon = Icons.Rounded.RecordVoiceOver,
                                backgroundColor = palette.terracottaSoft,
                                textColor = palette.terracottaDark
                            )
                        }
                    }

                    if (!playbackError.isNullOrBlank()) {
                        Text(
                            text = playbackError.orEmpty(),
                            fontFamily = PlusJakartaSansFamily,
                            fontSize = 12.sp,
                            color = palette.terracottaDark
                        )
                    }

                    // Authentic File-Extracted 44-Bar Scrubbable Waveform Well
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .recessedClayWell(20.dp)
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            RealAudioWaveformScrubber(
                                amplitudes = waveformPeaks,
                                progress = progressFraction,
                                isPlaying = isPlaying,
                                onSeek = { seekToFraction(it) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("recording_waveform_scrubber")
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = formatDurationSeconds(currentPosMs / 1000),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    color = palette.terracottaDark
                                )
                                Text(
                                    text = formatDurationSeconds(
                                        (if (totalDurationMs > 0) totalDurationMs / 1000 else currentRec.durationSec)
                                    ),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.5.sp,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }

                    // Centered Transport & Utility Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ClayBadgePill(
                            text = "${playbackSpeed}x",
                            backgroundColor = palette.recessed,
                            textColor = palette.textPrimary,
                            modifier = Modifier
                                .testTag("player_speed_toggle")
                                .clickable {
                                    val nextSpeed = when (playbackSpeed) {
                                        1.0f -> 1.5f
                                        1.5f -> 2.0f
                                        else -> 1.0f
                                    }
                                    playbackSpeed = nextSpeed
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                        try {
                                            mediaPlayerRef.value?.playbackParams =
                                                PlaybackParams().setSpeed(nextSpeed)
                                        } catch (_: Exception) {}
                                    }
                                }
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    val next = (currentPosMs - 10_000).coerceAtLeast(0)
                                    currentPosMs = next
                                    try {
                                        mediaPlayerRef.value?.seekTo(next)
                                    } catch (_: Exception) {}
                                },
                                modifier = Modifier.testTag("player_rewind_10s")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Replay10,
                                    contentDescription = "Rewind 10 seconds",
                                    tint = palette.textPrimary
                                )
                            }

                            CeramicCircleActionButton(
                                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause Audio" else "Play Audio",
                                size = 54.dp,
                                containerColor = palette.terracotta,
                                contentColor = palette.onAccent,
                                borderColor = palette.terracottaDark,
                                onClick = {
                                    if (isPlaying) {
                                        try {
                                            mediaPlayerRef.value?.pause()
                                        } catch (_: Exception) {}
                                        isPlaying = false
                                    } else {
                                        if (mediaPlayerRef.value == null || activeRecording?.id != currentRec.id) {
                                            startOrLoadRecording(currentRec, autoPlay = true)
                                        } else {
                                            try {
                                                mediaPlayerRef.value?.start()
                                                isPlaying = true
                                            } catch (_: Exception) {
                                                startOrLoadRecording(currentRec, autoPlay = true)
                                            }
                                        }
                                    }
                                },
                                testTag = "player_play_pause_button"
                            )

                            IconButton(
                                onClick = {
                                    val next = (currentPosMs + 10_000).coerceAtMost(totalDurationMs)
                                    currentPosMs = next
                                    try {
                                        mediaPlayerRef.value?.seekTo(next)
                                    } catch (_: Exception) {}
                                },
                                modifier = Modifier.testTag("player_forward_10s")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Forward10,
                                    contentDescription = "Forward 10 seconds",
                                    tint = palette.textPrimary
                                )
                            }
                        }

                        ClayBadgePill(
                            text = if (useSpeakerOutput) "Speaker" else "Earpiece",
                            icon = if (useSpeakerOutput) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Rounded.Hearing,
                            backgroundColor = if (useSpeakerOutput) palette.emeraldSoft else palette.amberSoft,
                            textColor = if (useSpeakerOutput) palette.emeraldDark else palette.amberDark,
                            modifier = Modifier
                                .testTag("player_output_route_toggle")
                                .clickable {
                                    useSpeakerOutput = !useSpeakerOutput
                                    val audioManager =
                                        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                                    if (audioManager != null) {
                                        @Suppress("DEPRECATION")
                                        audioManager.isSpeakerphoneOn = useSpeakerOutput
                                    }
                                }
                        )
                    }
                }
            }
        }

        // Filter Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple("ALL", "All (${recordings.size})", null),
                Triple("AI", "JARVIS", Icons.Rounded.RecordVoiceOver),
                Triple("HUMAN", "Direct", Icons.Rounded.Person)
            ).forEach { (code, label, icon) ->
                val selected = filterMode == code
                ClayBadgePill(
                    text = label,
                    icon = icon,
                    backgroundColor = if (selected) palette.terracotta else palette.recessed,
                    textColor = if (selected) palette.onAccent else palette.textPrimary,
                    modifier = Modifier.clickable { filterMode = code }
                )
            }
        }

        // Recordings Vault List
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 116.dp)
        ) {
            items(filteredRecordings, key = { it.id }) { rec ->
                val isSelected = activeRecording?.id == rec.id
                RecordingVaultRowCard(
                    recording = rec,
                    isSelected = isSelected,
                    isPlaying = isSelected && isPlaying,
                    onPlaySelect = {
                        if (isSelected && isPlaying) {
                            try {
                                mediaPlayerRef.value?.pause()
                            } catch (_: Exception) {}
                            isPlaying = false
                        } else {
                            startOrLoadRecording(rec, autoPlay = true)
                        }
                    },
                    onShare = { shareRecordingFile(context, rec) },
                    onDelete = {
                        if (activeRecording?.id == rec.id) {
                            releasePlayer()
                            activeRecording = recordings.firstOrNull { it.id != rec.id }
                        }
                        onDeleteRecording(rec)
                    }
                )
            }
        }
    }
}

@Composable
private fun RealAudioWaveformScrubber(
    amplitudes: List<Float>,
    progress: Float,
    isPlaying: Boolean,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = JarvisTheme.colors
    val barCount = amplitudes.size.coerceAtLeast(1)

    val infiniteTransition = rememberInfiniteTransition(label = "waveform_phase")
    val animPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "waveform_phase_val"
    )

    Canvas(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    if (size.width > 0) {
                        onSeek(offset.x / size.width.toFloat())
                    }
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    if (size.width > 0) {
                        onSeek(change.position.x / size.width.toFloat())
                    }
                }
            }
    ) {
        val totalW = size.width
        val totalH = size.height
        if (totalW <= 0f || totalH <= 0f) return@Canvas

        val slotW = totalW / barCount
        val barW = (slotW * 0.56f).coerceAtLeast(3f)
        val activeIndex = (progress * barCount).toInt()

        for (i in 0 until barCount) {
            val baseAmp = amplitudes[i]
            val liveFactor = if (isPlaying && i == activeIndex) {
                val pulse = 0.88f + 0.16f * sin(animPhase)
                (baseAmp * pulse).coerceIn(0.14f, 1.0f)
            } else {
                baseAmp
            }
            val barH = totalH * liveFactor
            val left = i * slotW + (slotW - barW) / 2f
            val top = (totalH - barH) / 2f

            val barColor = when {
                i < activeIndex -> palette.terracotta
                i == activeIndex && isPlaying -> palette.amber
                else -> palette.textMuted.copy(alpha = 0.44f)
            }

            drawRoundRect(
                color = barColor,
                topLeft = Offset(left, top),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

@Composable
private fun RecordingVaultRowCard(
    recording: CallRecordingEntity,
    isSelected: Boolean,
    isPlaying: Boolean,
    onPlaySelect: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = JarvisTheme.colors
    val dateFormatted = remember(recording.timestamp) {
        SimpleDateFormat("MMM d, hh:mm a", Locale.US).format(Date(recording.timestamp))
    }

    SculptedClayCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("recording_item_${recording.id}"),
        cornerRadius = 22.dp,
        containerColor = if (isSelected) palette.amberSoft.copy(alpha = 0.78f) else palette.surface,
        borderColor = if (isSelected) palette.amber.copy(alpha = 0.65f) else palette.border.copy(alpha = 0.75f),
        onClick = onPlaySelect,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                CeramicCircleActionButton(
                    icon = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                    contentDescription = "Play Recording",
                    size = 42.dp,
                    containerColor = if (isPlaying) palette.terracotta else palette.recessed,
                    contentColor = if (isPlaying) palette.onAccent else palette.textPrimary,
                    onClick = onPlaySelect
                )

                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = recording.callerName,
                            fontFamily = PlusJakartaSansFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.5.sp,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (recording.aiHandled) {
                            ClayBadgePill(
                                text = "JARVIS",
                                icon = Icons.Rounded.RecordVoiceOver,
                                backgroundColor = palette.terracottaSoft,
                                textColor = palette.terracottaDark
                            )
                        }
                    }

                    Text(
                        text = "$dateFormatted • ${formatDurationSeconds(recording.durationSec)} • ${recording.format}",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.5.sp,
                        color = palette.textSecondary
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onShare,
                    modifier = Modifier.testTag("share_recording_${recording.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Share Audio File",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_recording_${recording.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete Recording",
                        tint = palette.terracottaDark,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

private fun shareRecordingFile(context: Context, recording: CallRecordingEntity) {
    try {
        val file = File(recording.filePath)
        if (!file.exists() || file.length() <= 64L) {
            Toast.makeText(context, "Recording file not found on device.", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(
            context,
            "com.rupam.jarvis.phone.fileprovider",
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = if (recording.format.equals("WAV", ignoreCase = true)) "audio/wav" else "audio/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "JARVIS Call Recording - ${recording.callerName}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Share Call Recording"))
    } catch (_: Exception) {
        Toast.makeText(context, "Unable to share recording.", Toast.LENGTH_SHORT).show()
    }
}
