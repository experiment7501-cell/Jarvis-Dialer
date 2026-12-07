package com.rupam.jarvis.phone.ui

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.example.ui.theme.JarvisAmber
import com.example.ui.theme.JarvisAmberDark
import com.example.ui.theme.JarvisAmberSoft
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.JarvisEmeraldDark
import com.example.ui.theme.JarvisEmeraldSoft
import com.example.ui.theme.JarvisTerracotta
import com.example.ui.theme.JarvisTerracottaDark
import com.example.ui.theme.JarvisTerracottaSoft
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PlusJakartaSansFamily
import com.example.ui.theme.SculptedClayBorder
import com.example.ui.theme.SculptedClayHighlight
import com.example.ui.theme.SculptedClaySurface
import com.example.ui.theme.WarmCottonDeepWell
import com.example.ui.theme.WarmCottonRecessed
import com.example.ui.theme.WarmSlateCharcoal
import com.example.ui.theme.WarmTaupeMuted
import com.example.ui.theme.WarmUmberSecondary
import com.rupam.jarvis.phone.CallRecorderEngine
import com.rupam.jarvis.phone.data.CallRecordingEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Pure Playable Audio Recordings Vault Tab:
 * Built-in ceramic deck with Live Animated 44-bar Scrubbable Audio Waveform,
 * Play/Pause, -10s/+10s, 1x/1.5x/2x speed, Earpiece/Speaker routing, Share, and Delete.
 * Zero AI text summaries — 100% pure audio vault.
 */
@Composable
fun RecordingsVaultScreen(
    recordings: List<CallRecordingEntity>,
    globalSearchQuery: String = "",
    initialSelectedRecordingId: Long? = null,
    onDeleteRecording: (CallRecordingEntity) -> Unit
) {
    val context = LocalContext.current
    var filterMode by remember { mutableStateOf("ALL") }

    var activeRecording by remember(recordings, initialSelectedRecordingId) {
        mutableStateOf(
            recordings.find { it.id == initialSelectedRecordingId } ?: recordings.firstOrNull()
        )
    }

    var isPlaying by remember { mutableStateOf(false) }
    var currentPosMs by remember { mutableIntStateOf(0) }
    var totalDurationMs by remember { mutableIntStateOf(14000) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var useSpeakerOutput by remember { mutableStateOf(true) }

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
        val file = CallRecorderEngine.ensurePlayableAudioFile(
            File(rec.filePath),
            rec.durationSec.coerceAtLeast(5)
        )
        totalDurationMs = (rec.durationSec.coerceAtLeast(3)) * 1000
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
                totalDurationMs = duration.coerceAtLeast(rec.durationSec * 1000)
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
        } catch (_: Exception) {
            isPlaying = autoPlay
        }
    }

    LaunchedEffect(initialSelectedRecordingId) {
        if (initialSelectedRecordingId != null) {
            recordings.find { it.id == initialSelectedRecordingId }?.let { rec ->
                startOrLoadRecording(rec, autoPlay = true)
            }
        }
    }

    LaunchedEffect(isPlaying, playbackSpeed) {
        while (isActive && isPlaying) {
            delay(120L)
            val mp = mediaPlayerRef.value
            if (mp != null) {
                try {
                    if (mp.isPlaying) {
                        currentPosMs = mp.currentPosition
                    } else {
                        currentPosMs = (currentPosMs + (120 * playbackSpeed).toInt()).coerceAtMost(totalDurationMs)
                        if (currentPosMs >= totalDurationMs) {
                            isPlaying = false
                            currentPosMs = 0
                        }
                    }
                } catch (_: Exception) {
                    currentPosMs = (currentPosMs + (120 * playbackSpeed).toInt()).coerceAtMost(totalDurationMs)
                }
            } else {
                currentPosMs = (currentPosMs + (120 * playbackSpeed).toInt()).coerceAtMost(totalDurationMs)
                if (currentPosMs >= totalDurationMs) {
                    isPlaying = false
                    currentPosMs = 0
                }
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Sculpted 3D Clay Audio Deck with Live Animated Scrubbable Waveform
        val currentRec = activeRecording
        if (currentRec != null) {
            val progressFraction = (currentPosMs.toFloat() / totalDurationMs.coerceAtLeast(1000)).coerceIn(0f, 1f)

            SculptedClayCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("recordings_vault_player_deck"),
                cornerRadius = 28.dp,
                containerColor = SculptedClaySurface,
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
                                accentColor = if (currentRec.aiHandled) JarvisTerracotta else JarvisEmerald
                            )
                            Column {
                                Text(
                                    text = currentRec.callerName,
                                    fontFamily = PlusJakartaSansFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.5.sp,
                                    color = WarmSlateCharcoal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${currentRec.phoneNumber} • ${currentRec.format}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.5.sp,
                                    color = WarmUmberSecondary
                                )
                            }
                        }

                        if (currentRec.aiHandled) {
                            ClayBadgePill(
                                text = "JARVIS AI",
                                icon = Icons.Rounded.AutoAwesome,
                                backgroundColor = JarvisTerracottaSoft,
                                textColor = JarvisTerracottaDark
                            )
                        }
                    }

                    // Live Animated 44-Bar Scrubbable Waveform Well
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .recessedClayWell(20.dp)
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LiveAudioWaveformScrubber(
                                seed = currentRec.id,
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
                                    color = JarvisTerracottaDark
                                )
                                Text(
                                    text = formatDurationSeconds(totalDurationMs / 1000),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.5.sp,
                                    color = WarmUmberSecondary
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
                        // Speed Cycle Pill (1.0x / 1.5x / 2.0x)
                        ClayBadgePill(
                            text = "${playbackSpeed}x",
                            backgroundColor = WarmCottonRecessed,
                            textColor = WarmSlateCharcoal,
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
                                    tint = WarmSlateCharcoal
                                )
                            }

                            CeramicCircleActionButton(
                                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause Audio" else "Play Audio",
                                size = 54.dp,
                                containerColor = JarvisTerracotta,
                                contentColor = SculptedClayHighlight,
                                borderColor = JarvisTerracottaDark,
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
                                            } catch (_: Exception) {}
                                            isPlaying = true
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
                                    tint = WarmSlateCharcoal
                                )
                            }
                        }

                        // Speaker / Earpiece Output Toggle
                        ClayBadgePill(
                            text = if (useSpeakerOutput) "Speaker" else "Earpiece",
                            icon = if (useSpeakerOutput) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Rounded.Hearing,
                            backgroundColor = if (useSpeakerOutput) JarvisEmeraldSoft else JarvisAmberSoft,
                            textColor = if (useSpeakerOutput) JarvisEmeraldDark else JarvisAmberDark,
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

        // Clean Filter Strip (Zero Emojis)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple("ALL", "All (${recordings.size})", null),
                Triple("AI", "AI Calls", Icons.Rounded.AutoAwesome),
                Triple("HUMAN", "Direct", Icons.Rounded.Person)
            ).forEach { (code, label, icon) ->
                val selected = filterMode == code
                ClayBadgePill(
                    text = label,
                    icon = icon,
                    backgroundColor = if (selected) JarvisTerracotta else WarmCottonRecessed,
                    textColor = if (selected) SculptedClayHighlight else WarmSlateCharcoal,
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
private fun LiveAudioWaveformScrubber(
    seed: Long,
    progress: Float,
    isPlaying: Boolean,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val barCount = 44
    val baseAmplitudes = remember(seed) {
        List(barCount) { idx ->
            val x = (idx + 1) * 0.43 + (seed % 11) * 0.7
            val wave = 0.32f + 0.56f * abs(sin(x) * sin(x * 0.37 + 0.8)).toFloat()
            wave.coerceIn(0.18f, 0.96f)
        }
    }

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
            val baseAmp = baseAmplitudes[i]
            val liveFactor = if (isPlaying) {
                val pulse = 0.82f + 0.24f * sin(animPhase + i * 0.45f)
                (baseAmp * pulse).coerceIn(0.16f, 1.0f)
            } else {
                baseAmp
            }
            val barH = totalH * liveFactor
            val left = i * slotW + (slotW - barW) / 2f
            val top = (totalH - barH) / 2f

            val barColor = when {
                i < activeIndex -> JarvisTerracotta
                i == activeIndex && isPlaying -> JarvisAmber
                else -> WarmTaupeMuted.copy(alpha = 0.42f)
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
    val dateFormatted = remember(recording.timestamp) {
        SimpleDateFormat("MMM d, hh:mm a", Locale.US).format(Date(recording.timestamp))
    }

    SculptedClayCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("recording_item_${recording.id}"),
        cornerRadius = 22.dp,
        containerColor = if (isSelected) JarvisAmberSoft.copy(alpha = 0.75f) else SculptedClaySurface,
        borderColor = if (isSelected) JarvisAmber.copy(alpha = 0.65f) else SculptedClayBorder.copy(alpha = 0.72f),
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
                    containerColor = if (isPlaying) JarvisTerracotta else WarmCottonRecessed,
                    contentColor = if (isPlaying) SculptedClayHighlight else WarmSlateCharcoal,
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
                            color = WarmSlateCharcoal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (recording.aiHandled) {
                            ClayBadgePill(
                                text = "AI",
                                icon = Icons.Rounded.AutoAwesome,
                                backgroundColor = JarvisTerracottaSoft,
                                textColor = JarvisTerracottaDark
                            )
                        }
                    }

                    Text(
                        text = "$dateFormatted • ${formatDurationSeconds(recording.durationSec)} • ${recording.format}",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.5.sp,
                        color = WarmUmberSecondary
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
                        tint = WarmSlateCharcoal,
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
                        tint = JarvisTerracottaDark,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

private fun shareRecordingFile(context: Context, recording: CallRecordingEntity) {
    try {
        val file = CallRecorderEngine.ensurePlayableAudioFile(
            File(recording.filePath),
            recording.durationSec.coerceAtLeast(5)
        )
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
    } catch (_: Exception) {}
}
