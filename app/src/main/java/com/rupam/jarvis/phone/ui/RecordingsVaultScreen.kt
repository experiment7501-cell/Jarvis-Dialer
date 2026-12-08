package com.rupam.jarvis.phone.ui

import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.JarvisTheme
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PlusJakartaSansFamily
import com.rupam.jarvis.phone.CallRecorderEngine
import com.rupam.jarvis.phone.data.CallRecordingEntity
import com.rupam.jarvis.phone.data.JarvisVaultSyncManager
import com.rupam.jarvis.phone.data.RecordingIntegrityStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

/**
 * Production Dual-Vault Screen (`All` | `JARVIS` | `Direct`):
 * - Non-destructive bidirectional sync + WAV header auto-repair
 * - Dedicated `VaultPlaybackController` (AudioFocus, 1x/1.5x/2x, -10s/+10s, Earpiece/Speaker)
 * - Genuine acoustic peak waveforms, SIM slot & integrity diagnostic badges, Share & Delete Confirmation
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
    val scope = rememberCoroutineScope()
    val diagnostics by JarvisVaultSyncManager.diagnostics.collectAsStateWithLifecycle()
    val isRepairing by JarvisVaultSyncManager.isRepairing.collectAsStateWithLifecycle()

    val controller = remember { VaultPlaybackController(context) }
    var filterMode by remember { mutableStateOf("ALL") }
    var waveformPeaks by remember { mutableStateOf(List(44) { 0.16f }) }
    var pendingDeleteRecording by remember { mutableStateOf<CallRecordingEntity?>(null) }

    LaunchedEffect(recordings, initialSelectedRecordingId) {
        val target = recordings.find { it.id == initialSelectedRecordingId } ?: recordings.firstOrNull()
        controller.setInitialSelectionIfNone(target)
    }

    LaunchedEffect(initialSelectedRecordingId) {
        if (initialSelectedRecordingId != null) {
            recordings.find { it.id == initialSelectedRecordingId }?.let { rec ->
                controller.loadAndPlay(rec, autoPlay = true)
            }
        }
    }

    LaunchedEffect(controller.activeRecording?.filePath, controller.activeRecording?.localMirrorPath) {
        val rec = controller.activeRecording
        val path = rec?.localMirrorPath ?: rec?.filePath
        waveformPeaks = if (path != null) {
            CallRecorderEngine.extractRealWaveformPeaks(File(path), barCount = 44)
        } else {
            List(44) { 0.16f }
        }
    }

    LaunchedEffect(controller.isPlaying) {
        while (isActive && controller.isPlaying) {
            delay(120L)
            controller.pollPosition()
        }
    }

    DisposableEffect(Unit) {
        onDispose { controller.release() }
    }

    val jarvisCount = remember(recordings) { recordings.count { it.isJarvisSource } }
    val directCount = remember(recordings) { recordings.count { !it.isJarvisSource } }

    val filteredRecordings = remember(recordings, globalSearchQuery, filterMode) {
        recordings.filter { rec ->
            val matchesSearch = globalSearchQuery.isBlank() ||
                rec.callerName.contains(globalSearchQuery, ignoreCase = true) ||
                rec.phoneNumber.contains(globalSearchQuery, ignoreCase = true)
            val matchesFilter = when (filterMode) {
                "JARVIS" -> rec.isJarvisSource
                "DIRECT" -> !rec.isJarvisSource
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
                contentPadding = PaddingValues(26.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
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
                        text = "Direct 16kHz WAV recordings and mirrored JARVIS AI call audio will appear here in persistent storage.",
                        fontFamily = PlusJakartaSansFamily,
                        fontSize = 13.sp,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center
                    )
                    TactileClayPillButton(
                        text = if (isRepairing) "Syncing Vault..." else "Sync JARVIS & Scan Storage",
                        icon = Icons.Rounded.Sync,
                        containerColor = palette.tealSoft,
                        contentColor = palette.tealDark,
                        onClick = {
                            if (!isRepairing) {
                                scope.launch { JarvisVaultSyncManager.repairAndResyncVault(context) }
                            }
                        },
                        testTag = "vault_sync_empty_button"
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
        // Sync & Integrity Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = diagnostics.lastSyncMessage,
                fontFamily = PlusJakartaSansFamily,
                fontSize = 11.5.sp,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            )
            ClayBadgePill(
                text = if (isRepairing) "Syncing..." else "Sync Vault",
                icon = Icons.Rounded.Sync,
                backgroundColor = palette.tealSoft,
                textColor = palette.tealDark,
                modifier = Modifier
                    .testTag("vault_sync_repair_button")
                    .clickable(enabled = !isRepairing) {
                        scope.launch { JarvisVaultSyncManager.repairAndResyncVault(context) }
                    }
            )
        }

        // Sculpted 3D Clay Audio Deck with Real Waveform Scrubber
        val currentRec = controller.activeRecording
        if (currentRec != null) {
            val progressFraction = if (controller.totalDurationMs > 0) {
                (controller.currentPosMs.toFloat() / controller.totalDurationMs).coerceIn(0f, 1f)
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
                                accentColor = if (currentRec.isJarvisSource) palette.teal else palette.emerald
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
                                    text = "${currentRec.phoneNumber} • SIM ${currentRec.simSlot} • ${currentRec.format}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.5.sp,
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (currentRec.isJarvisSource) {
                            ClayBadgePill(
                                text = "JARVIS",
                                icon = Icons.Rounded.RecordVoiceOver,
                                backgroundColor = palette.tealSoft,
                                textColor = palette.tealDark
                            )
                        }
                    }

                    if (!controller.playbackError.isNullOrBlank()) {
                        Text(
                            text = controller.playbackError.orEmpty(),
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
                                isPlaying = controller.isPlaying,
                                activeBarColor = if (currentRec.isJarvisSource) palette.teal else palette.terracotta,
                                onSeek = { controller.seekToFraction(it) },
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
                                    text = formatDurationSeconds(controller.currentPosMs / 1000),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    color = if (currentRec.isJarvisSource) palette.tealDark else palette.terracottaDark
                                )
                                Text(
                                    text = formatDurationSeconds(
                                        if (controller.totalDurationMs > 0) controller.totalDurationMs / 1000
                                        else currentRec.durationSec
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
                            text = "${controller.playbackSpeed}x",
                            backgroundColor = palette.recessed,
                            textColor = palette.textPrimary,
                            modifier = Modifier
                                .testTag("player_speed_toggle")
                                .clickable { controller.cyclePlaybackSpeed() }
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            IconButton(
                                onClick = { controller.seekRelativeMs(-10_000) },
                                modifier = Modifier.testTag("player_rewind_10s")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Replay10,
                                    contentDescription = "Rewind 10 seconds",
                                    tint = palette.textPrimary
                                )
                            }

                            CeramicCircleActionButton(
                                icon = if (controller.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (controller.isPlaying) "Pause Audio" else "Play Audio",
                                size = 54.dp,
                                containerColor = if (currentRec.isJarvisSource) palette.teal else palette.terracotta,
                                contentColor = palette.onAccent,
                                borderColor = if (currentRec.isJarvisSource) palette.tealDark else palette.terracottaDark,
                                onClick = { controller.togglePlayPause(currentRec) },
                                testTag = "player_play_pause_button"
                            )

                            IconButton(
                                onClick = { controller.seekRelativeMs(10_000) },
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
                            text = if (controller.useSpeakerOutput) "Speaker" else "Earpiece",
                            icon = if (controller.useSpeakerOutput) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Rounded.Hearing,
                            backgroundColor = if (controller.useSpeakerOutput) palette.emeraldSoft else palette.amberSoft,
                            textColor = if (controller.useSpeakerOutput) palette.emeraldDark else palette.amberDark,
                            modifier = Modifier
                                .testTag("player_output_route_toggle")
                                .clickable { controller.toggleOutputRoute() }
                        )
                    }
                }
            }
        }

        // Dual-Vault Filter Strip: All (N) | JARVIS (N) | Direct (N)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple("ALL", "All (${recordings.size})", null),
                Triple("JARVIS", "JARVIS ($jarvisCount)", Icons.Rounded.RecordVoiceOver),
                Triple("DIRECT", "Direct ($directCount)", Icons.Rounded.Person)
            ).forEach { (code, label, icon) ->
                val selected = filterMode == code
                val bgColor = when {
                    selected && code == "JARVIS" -> palette.teal
                    selected -> palette.terracotta
                    else -> palette.recessed
                }
                ClayBadgePill(
                    text = label,
                    icon = icon,
                    backgroundColor = bgColor,
                    textColor = if (selected) palette.onAccent else palette.textPrimary,
                    modifier = Modifier
                        .testTag("vault_filter_${code.lowercase()}")
                        .clickable { filterMode = code }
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
                val isSelected = controller.activeRecording?.id == rec.id
                RecordingVaultRowCard(
                    recording = rec,
                    isSelected = isSelected,
                    isPlaying = isSelected && controller.isPlaying,
                    onPlaySelect = { controller.selectOrTogglePlay(rec) },
                    onShare = { shareRecordingFile(context, rec) },
                    onDelete = { pendingDeleteRecording = rec }
                )
            }
        }
    }

    val deleteTarget = pendingDeleteRecording
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteRecording = null },
            containerColor = palette.surface,
            title = {
                Text(
                    text = "Delete recording?",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
            },
            text = {
                Text(
                    text = "Permanently delete the ${deleteTarget.format} call recording for ${deleteTarget.callerName} (${formatDurationSeconds(deleteTarget.durationSec)})?",
                    fontFamily = PlusJakartaSansFamily,
                    fontSize = 13.5.sp,
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                TactileClayPillButton(
                    text = "Delete",
                    icon = Icons.Rounded.DeleteOutline,
                    containerColor = palette.terracotta,
                    contentColor = palette.onAccent,
                    onClick = {
                        pendingDeleteRecording = null
                        val nextRec = recordings.firstOrNull { it.id != deleteTarget.id }
                        controller.onRecordingDeleted(deleteTarget, nextRec)
                        onDeleteRecording(deleteTarget)
                    },
                    testTag = "confirm_delete_recording_button"
                )
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteRecording = null }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun RealAudioWaveformScrubber(
    amplitudes: List<Float>,
    progress: Float,
    isPlaying: Boolean,
    activeBarColor: androidx.compose.ui.graphics.Color,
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
                i < activeIndex -> activeBarColor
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
        containerColor = when {
            isSelected && recording.isJarvisSource -> palette.tealSoft.copy(alpha = 0.72f)
            isSelected -> palette.amberSoft.copy(alpha = 0.78f)
            else -> palette.surface
        },
        borderColor = when {
            isSelected && recording.isJarvisSource -> palette.teal.copy(alpha = 0.7f)
            isSelected -> palette.amber.copy(alpha = 0.65f)
            else -> palette.border.copy(alpha = 0.75f)
        },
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
                    containerColor = when {
                        isPlaying && recording.isJarvisSource -> palette.teal
                        isPlaying -> palette.terracotta
                        else -> palette.recessed
                    },
                    contentColor = if (isPlaying) palette.onAccent else palette.textPrimary,
                    onClick = onPlaySelect
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (recording.isJarvisSource) {
                            ClayBadgePill(
                                text = "JARVIS",
                                icon = Icons.Rounded.RecordVoiceOver,
                                backgroundColor = palette.tealSoft,
                                textColor = palette.tealDark
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "$dateFormatted • ${formatDurationSeconds(recording.durationSec)} • ${recording.format}",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ClayBadgePill(
                            text = "SIM ${recording.simSlot.coerceIn(1, 2)}",
                            icon = Icons.Rounded.SimCard,
                            backgroundColor = palette.recessed,
                            textColor = palette.textSecondary
                        )
                        if (!recording.hasValidAudio) {
                            val label = if (recording.integrityStatus == RecordingIntegrityStatus.MISSING_FILE) {
                                "Missing File"
                            } else {
                                "Unreadable / 0s"
                            }
                            ClayBadgePill(
                                text = label,
                                icon = Icons.Rounded.WarningAmber,
                                backgroundColor = palette.amberSoft,
                                textColor = palette.amberDark
                            )
                        }
                    }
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
        val primary = File(recording.localMirrorPath ?: recording.filePath)
        val file = if (primary.exists()) primary else File(recording.filePath)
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
            type = if (recording.format.equals("WAV", ignoreCase = true) || file.extension.equals("wav", ignoreCase = true)) {
                "audio/wav"
            } else {
                "audio/mp4"
            }
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "JARVIS Call Recording - ${recording.callerName}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Share Call Recording"))
    } catch (_: Exception) {
        Toast.makeText(context, "Unable to share recording.", Toast.LENGTH_SHORT).show()
    }
}
