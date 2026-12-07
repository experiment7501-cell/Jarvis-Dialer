package com.rupam.jarvis.phone.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.automirrored.rounded.Message
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.example.ui.theme.WarmCottonCanvas
import com.example.ui.theme.WarmCottonRecessed
import com.example.ui.theme.WarmSlateCharcoal
import com.example.ui.theme.WarmTaupeMuted
import com.example.ui.theme.WarmUmberSecondary
import com.rupam.jarvis.phone.data.BlockedNumberEntity
import com.rupam.jarvis.phone.data.CallLogEntity
import com.rupam.jarvis.phone.data.ContactEntity
import com.rupam.jarvis.phone.data.PhoneDataRepository
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class GroupedRecentCall(
    val primaryLog: CallLogEntity,
    val count: Int,
    val recordingId: Long?,
    val anyAiHandled: Boolean
)

/**
 * Pure Kotlin Smart Grouping Engine:
 * Partitions call logs into Today, Yesterday, and Earlier buckets, and collapses
 * consecutive calls from the same normalized phone number & call type.
 */
object SmartRecentsGrouper {
    fun groupByDayAndCollapse(logs: List<CallLogEntity>): Map<String, List<GroupedRecentCall>> {
        val buckets = linkedMapOf<String, MutableList<CallLogEntity>>()
        val todayCal = Calendar.getInstance()
        val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }

        for (log in logs) {
            val cal = Calendar.getInstance().apply { timeInMillis = log.timestamp }
            val section = when {
                isSameDay(cal, todayCal) -> "Today"
                isSameDay(cal, yesterdayCal) -> "Yesterday"
                else -> "Earlier"
            }
            buckets.getOrPut(section) { mutableListOf() }.add(log)
        }

        val result = linkedMapOf<String, List<GroupedRecentCall>>()
        for ((section, sectionLogs) in buckets) {
            val collapsed = mutableListOf<GroupedRecentCall>()
            for (log in sectionLogs) {
                val norm = PhoneDataRepository.normalizePhoneDigits(log.phoneNumber)
                val last = collapsed.lastOrNull()
                if (last != null &&
                    PhoneDataRepository.normalizePhoneDigits(last.primaryLog.phoneNumber) == norm &&
                    last.primaryLog.callType == log.callType
                ) {
                    collapsed[collapsed.lastIndex] = last.copy(
                        count = last.count + 1,
                        recordingId = last.recordingId ?: log.recordingId,
                        anyAiHandled = last.anyAiHandled || log.aiHandled
                    )
                } else {
                    collapsed.add(
                        GroupedRecentCall(
                            primaryLog = log,
                            count = 1,
                            recordingId = log.recordingId,
                            anyAiHandled = log.aiHandled
                        )
                    )
                }
            }
            if (collapsed.isNotEmpty()) {
                result[section] = collapsed
            }
        }
        return result
    }

    private fun isSameDay(a: Calendar, b: Calendar): Boolean {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }
}

/**
 * Tab 1: Favorites — Serene, clutter-free speed-dial ceramic cards.
 */
@Composable
fun FavoritesTabScreen(
    favorites: List<ContactEntity>,
    onPlaceCall: (String, Int) -> Unit,
    onOpenContactDetail: (ContactEntity) -> Unit,
    onToggleFavorite: (ContactEntity) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Speed Dial",
                fontFamily = PlusJakartaSansFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = WarmSlateCharcoal
            )
            Text(
                text = "${favorites.size} pinned",
                fontFamily = PlusJakartaSansFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                color = WarmUmberSecondary
            )
        }

        if (favorites.isEmpty()) {
            SculptedClayCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 26.dp,
                contentPadding = PaddingValues(28.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.StarOutline,
                        contentDescription = "No Favorites",
                        tint = WarmTaupeMuted,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "No pinned favorites yet",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        color = WarmSlateCharcoal
                    )
                    Text(
                        text = "Star contacts from the Contacts tab for instant one-tap calling.",
                        fontFamily = PlusJakartaSansFamily,
                        fontSize = 13.sp,
                        color = WarmUmberSecondary
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 116.dp)
            ) {
                items(favorites, key = { it.id }) { contact ->
                    val simSlot = if (contact.simPreference in 1..2) contact.simPreference else 1
                    SculptedClayCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("favorite_card_${contact.id}"),
                        cornerRadius = 26.dp,
                        onClick = { onOpenContactDetail(contact) },
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ClayBadgePill(
                                    text = "SIM $simSlot",
                                    backgroundColor = WarmCottonRecessed,
                                    textColor = WarmUmberSecondary,
                                    icon = Icons.Rounded.SimCard
                                )
                                IconButton(
                                    onClick = { onToggleFavorite(contact) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Star,
                                        contentDescription = "Remove Favorite",
                                        tint = JarvisAmber,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            AvatarClayMedallion(
                                name = contact.name,
                                size = 56.dp,
                                accentColor = JarvisTerracotta
                            )

                            Text(
                                text = contact.name,
                                fontFamily = PlusJakartaSansFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = WarmSlateCharcoal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Text(
                                text = contact.label,
                                fontFamily = PlusJakartaSansFamily,
                                fontSize = 11.5.sp,
                                color = WarmUmberSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            TactileClayPillButton(
                                text = "Call",
                                icon = Icons.Rounded.Call,
                                containerColor = JarvisEmeraldSoft,
                                contentColor = JarvisEmeraldDark,
                                borderColor = JarvisEmerald.copy(alpha = 0.25f),
                                onClick = { onPlaceCall(contact.phoneNumber, simSlot) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Tab 2: Recents — Smart Grouped Call History (Today / Yesterday / Earlier)
 * with consecutive call collapsing, crisp Material vector AI & Recording badges,
 * and an expandable hairline-separated action tray.
 */
@Composable
fun RecentsTabScreen(
    callLogs: List<CallLogEntity>,
    contacts: List<ContactEntity>,
    blockedNumbers: List<BlockedNumberEntity>,
    onPlaceCall: (String, Int) -> Unit,
    onPlayRecordingId: (Long) -> Unit,
    onOpenContactDetail: (ContactEntity) -> Unit,
    onBlockOrUnblock: (String, Boolean) -> Unit
) {
    val context = LocalContext.current
    var expandedLogId by remember { mutableStateOf<Long?>(null) }
    var filterType by remember { mutableStateOf("ALL") }

    val blockedSet = remember(blockedNumbers) {
        blockedNumbers.map { it.normalizedNumber }.toSet()
    }

    val filteredLogs = remember(callLogs, filterType) {
        callLogs.filter { log ->
            when (filterType) {
                "AI" -> log.aiHandled
                "MISSED" -> log.callType == "MISSED" || log.callType == "REJECTED"
                "RECORDED" -> log.recordingId != null
                else -> true
            }
        }
    }

    val groupedSections = remember(filteredLogs) {
        SmartRecentsGrouper.groupByDayAndCollapse(filteredLogs)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Clean Material Vector Filter Pills (Zero Emojis)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                Triple("ALL", "All", null),
                Triple("AI", "AI Handled", Icons.Rounded.AutoAwesome),
                Triple("RECORDED", "Recorded", Icons.Rounded.GraphicEq),
                Triple("MISSED", "Missed", Icons.AutoMirrored.Rounded.CallMissed)
            ).forEach { (code, label, icon) ->
                val selected = filterType == code
                ClayBadgePill(
                    text = label,
                    icon = icon,
                    backgroundColor = if (selected) JarvisTerracotta else WarmCottonRecessed,
                    textColor = if (selected) SculptedClayHighlight else WarmSlateCharcoal,
                    modifier = Modifier.clickable { filterType = code }
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 116.dp)
        ) {
            groupedSections.forEach { (sectionTitle, groupedItems) ->
                item(key = "section_$sectionTitle") {
                    Text(
                        text = sectionTitle.uppercase(Locale.US),
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 1.1.sp,
                        color = WarmTaupeMuted,
                        modifier = Modifier.padding(start = 6.dp, top = 6.dp, bottom = 2.dp)
                    )
                }

                items(groupedItems, key = { it.primaryLog.id }) { grouped ->
                    val log = grouped.primaryLog
                    val isExpanded = expandedLogId == log.id
                    val norm = PhoneDataRepository.normalizePhoneDigits(log.phoneNumber)
                    val isBlocked = blockedSet.contains(norm)
                    val timeStr = remember(log.timestamp) {
                        SimpleDateFormat("hh:mm a", Locale.US).format(Date(log.timestamp))
                    }
                    val matchingContact = remember(contacts, norm) {
                        contacts.find { it.normalizedNumber.takeLast(10) == norm.takeLast(10) }
                    }

                    SculptedClayCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("recent_call_card_${log.id}"),
                        cornerRadius = 24.dp,
                        onClick = { expandedLogId = if (isExpanded) null else log.id },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                    AvatarClayMedallion(
                                        name = log.callerName,
                                        size = 46.dp,
                                        accentColor = when {
                                            log.callType == "MISSED" || log.callType == "REJECTED" -> JarvisTerracotta
                                            grouped.anyAiHandled -> JarvisAmberDark
                                            else -> JarvisEmerald
                                        }
                                    )

                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = if (grouped.count > 1) "${log.callerName} (${grouped.count})" else log.callerName,
                                                fontFamily = PlusJakartaSansFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 15.sp,
                                                color = if (log.callType == "MISSED") JarvisTerracottaDark else WarmSlateCharcoal,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Icon(
                                                imageVector = when (log.callType) {
                                                    "OUTGOING" -> Icons.AutoMirrored.Rounded.CallMade
                                                    "INCOMING" -> Icons.AutoMirrored.Rounded.CallReceived
                                                    else -> Icons.AutoMirrored.Rounded.CallMissed
                                                },
                                                contentDescription = log.callType,
                                                tint = if (log.callType == "MISSED" || log.callType == "REJECTED") {
                                                    JarvisTerracotta
                                                } else {
                                                    JarvisEmerald
                                                },
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = "$timeStr • SIM ${log.simSlot}",
                                                fontFamily = JetBrainsMonoFamily,
                                                fontSize = 11.5.sp,
                                                color = WarmUmberSecondary
                                            )
                                            if (log.durationSec > 0) {
                                                Text(
                                                    text = "• ${formatDurationSeconds(log.durationSec)}",
                                                    fontFamily = JetBrainsMonoFamily,
                                                    fontSize = 11.5.sp,
                                                    color = WarmTaupeMuted
                                                )
                                            }
                                        }

                                        // Clean Material Vector Badges (AI Handled & Recording)
                                        if (grouped.anyAiHandled || grouped.recordingId != null || isBlocked) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                modifier = Modifier.padding(top = 2.dp)
                                            ) {
                                                if (grouped.anyAiHandled) {
                                                    ClayBadgePill(
                                                        text = "JARVIS AI",
                                                        icon = Icons.Rounded.AutoAwesome,
                                                        backgroundColor = JarvisTerracottaSoft,
                                                        textColor = JarvisTerracottaDark
                                                    )
                                                }
                                                if (grouped.recordingId != null) {
                                                    ClayBadgePill(
                                                        text = "Play Audio",
                                                        icon = Icons.Rounded.PlayArrow,
                                                        backgroundColor = JarvisAmberSoft,
                                                        textColor = JarvisAmberDark,
                                                        modifier = Modifier
                                                            .testTag("recent_play_recording_badge_${log.id}")
                                                            .clickable {
                                                                onPlayRecordingId(grouped.recordingId)
                                                            }
                                                    )
                                                }
                                                if (isBlocked) {
                                                    ClayBadgePill(
                                                        text = "Blocked",
                                                        icon = Icons.Rounded.Block,
                                                        backgroundColor = JarvisTerracottaSoft,
                                                        textColor = JarvisTerracottaDark
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                CeramicCircleActionButton(
                                    icon = Icons.Rounded.Call,
                                    contentDescription = "Call ${log.callerName}",
                                    size = 44.dp,
                                    containerColor = JarvisEmeraldSoft,
                                    contentColor = JarvisEmeraldDark,
                                    borderColor = JarvisEmerald.copy(alpha = 0.25f),
                                    onClick = { onPlaceCall(log.phoneNumber, log.simSlot) },
                                    testTag = "recent_quick_call_${log.id}"
                                )
                            }

                            // Expandable Quick Actions Strip
                            AnimatedVisibility(visible = isExpanded) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    HorizontalDivider(color = SculptedClayBorder.copy(alpha = 0.65f))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RecentsDrawerActionItem(
                                            icon = Icons.Rounded.Call,
                                            label = "SIM 1",
                                            tint = JarvisEmeraldDark,
                                            onClick = { onPlaceCall(log.phoneNumber, 1) }
                                        )
                                        RecentsDrawerActionItem(
                                            icon = Icons.AutoMirrored.Rounded.Message,
                                            label = "Message",
                                            tint = WarmSlateCharcoal,
                                            onClick = {
                                                try {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${log.phoneNumber}"))
                                                    )
                                                } catch (_: Exception) {}
                                            }
                                        )
                                        if (grouped.recordingId != null) {
                                            RecentsDrawerActionItem(
                                                icon = Icons.Rounded.GraphicEq,
                                                label = "Recording",
                                                tint = JarvisAmberDark,
                                                onClick = { onPlayRecordingId(grouped.recordingId) }
                                            )
                                        }
                                        RecentsDrawerActionItem(
                                            icon = Icons.Rounded.Person,
                                            label = "Profile",
                                            tint = WarmSlateCharcoal,
                                            onClick = {
                                                val target = matchingContact ?: ContactEntity(
                                                    id = 0,
                                                    name = log.callerName,
                                                    phoneNumber = log.phoneNumber,
                                                    normalizedNumber = norm,
                                                    simPreference = log.simSlot
                                                )
                                                onOpenContactDetail(target)
                                            }
                                        )
                                        RecentsDrawerActionItem(
                                            icon = Icons.Rounded.Block,
                                            label = if (isBlocked) "Unblock" else "Block",
                                            tint = JarvisTerracottaDark,
                                            onClick = { onBlockOrUnblock(log.phoneNumber, !isBlocked) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentsDrawerActionItem(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = label,
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            color = tint
        )
    }
}

/**
 * Tab 3: Contacts — A–Z Sticky Section Headers + Right-Edge Alphabet Quick-Jump Scroller
 * + Full Contact Detail Profile Sheet + Create/Edit Contact Modal.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContactsTabScreen(
    contacts: List<ContactEntity>,
    onPlaceCall: (String, Int) -> Unit,
    onOpenContactDetail: (ContactEntity) -> Unit,
    onCreateContact: () -> Unit
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val groupedByLetter = remember(contacts) {
        contacts.groupBy { c ->
            val first = c.name.trim().firstOrNull()?.uppercaseChar() ?: '#'
            if (first in 'A'..'Z') first.toString() else "#"
        }.toSortedMap()
    }

    val alphabetLetters = remember(groupedByLetter) { groupedByLetter.keys.toList() }

    // Map each letter to its flat item index in LazyColumn for smooth instant jump
    val letterIndexMap = remember(groupedByLetter) {
        val map = mutableMapOf<String, Int>()
        var idx = 0
        groupedByLetter.forEach { (letter, list) ->
            map[letter] = idx
            idx += 1 + list.size
        }
        map
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 34.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Directory (${contacts.size})",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = WarmSlateCharcoal
                )

                ClayBadgePill(
                    text = "New Contact",
                    icon = Icons.Rounded.PersonAdd,
                    backgroundColor = JarvisTerracottaSoft,
                    textColor = JarvisTerracottaDark,
                    modifier = Modifier
                        .testTag("add_new_contact_button")
                        .clickable { onCreateContact() }
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 116.dp)
            ) {
                groupedByLetter.forEach { (letter, sectionContacts) ->
                    stickyHeader(key = "header_$letter") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(WarmCottonCanvas.copy(alpha = 0.94f))
                                .padding(vertical = 4.dp, horizontal = 6.dp)
                        ) {
                            Text(
                                text = letter,
                                fontFamily = PlusJakartaSansFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = JarvisTerracottaDark
                            )
                        }
                    }

                    items(sectionContacts, key = { it.id }) { contact ->
                        SculptedClayCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("contact_row_${contact.id}"),
                            cornerRadius = 22.dp,
                            onClick = { onOpenContactDetail(contact) },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp)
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
                                    AvatarClayMedallion(
                                        name = contact.name,
                                        size = 44.dp,
                                        accentColor = JarvisTerracotta
                                    )
                                    Column {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Text(
                                                text = contact.name,
                                                fontFamily = PlusJakartaSansFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 15.sp,
                                                color = WarmSlateCharcoal,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (contact.isFavorite) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Star,
                                                    contentDescription = "Favorite",
                                                    tint = JarvisAmber,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = contact.phoneNumber,
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 12.sp,
                                            color = WarmUmberSecondary
                                        )
                                    }
                                }

                                CeramicCircleActionButton(
                                    icon = Icons.Rounded.Call,
                                    contentDescription = "Call ${contact.name}",
                                    size = 42.dp,
                                    containerColor = JarvisEmeraldSoft,
                                    contentColor = JarvisEmeraldDark,
                                    borderColor = JarvisEmerald.copy(alpha = 0.25f),
                                    onClick = {
                                        val sim = if (contact.simPreference in 1..2) contact.simPreference else 1
                                        onPlaceCall(contact.phoneNumber, sim)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Slim Right-Edge A-Z Quick Jump Index Rail
        if (alphabetLetters.size > 1) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(WarmCottonRecessed.copy(alpha = 0.78f))
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                alphabetLetters.forEach { letter ->
                    Text(
                        text = letter,
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.5.sp,
                        color = JarvisTerracottaDark,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                val targetIndex = letterIndexMap[letter] ?: 0
                                scope.launch { listState.animateScrollToItem(targetIndex) }
                            }
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

/**
 * Full Flagship Contact Detail Profile Bottom Sheet:
 * Shows large monogram medallion, Dual-SIM Call, SMS, Favorite toggle,
 * per-contact call timeline, Edit, Block/Unblock, and Delete.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactDetailProfileSheet(
    contact: ContactEntity,
    callHistory: List<CallLogEntity>,
    isBlocked: Boolean,
    onDismiss: () -> Unit,
    onPlaceCall: (String, Int) -> Unit,
    onToggleFavorite: (ContactEntity) -> Unit,
    onEditContact: (ContactEntity) -> Unit,
    onDeleteContact: (Long) -> Unit,
    onToggleBlock: (String, Boolean) -> Unit,
    onPlayRecordingId: (Long) -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val norm = PhoneDataRepository.normalizePhoneDigits(contact.phoneNumber)

    val matchingCalls = remember(callHistory, norm) {
        callHistory.filter {
            PhoneDataRepository.normalizePhoneDigits(it.phoneNumber).takeLast(10) == norm.takeLast(10)
        }.take(6)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = WarmCottonCanvas,
        modifier = Modifier.testTag("contact_detail_profile_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header Actions Row (Favorite, Edit, Close)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (contact.id > 0L) {
                        CeramicCircleActionButton(
                            icon = if (contact.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            contentDescription = "Toggle Favorite",
                            size = 42.dp,
                            contentColor = if (contact.isFavorite) JarvisAmber else WarmUmberSecondary,
                            onClick = { onToggleFavorite(contact) }
                        )
                        CeramicCircleActionButton(
                            icon = Icons.Rounded.Edit,
                            contentDescription = "Edit Contact",
                            size = 42.dp,
                            onClick = { onEditContact(contact) }
                        )
                    }
                }
                CeramicCircleActionButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close Profile",
                    size = 42.dp,
                    onClick = onDismiss
                )
            }

            AvatarClayMedallion(
                name = contact.name,
                size = 84.dp,
                accentColor = JarvisTerracotta
            )

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = contact.name,
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 23.sp,
                    color = WarmSlateCharcoal
                )
                Text(
                    text = contact.phoneNumber,
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                    color = WarmUmberSecondary
                )
                Text(
                    text = contact.label,
                    fontFamily = PlusJakartaSansFamily,
                    fontSize = 12.sp,
                    color = WarmTaupeMuted,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            // Primary Dual-SIM Call & SMS Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TactileClayPillButton(
                    text = "SIM 1",
                    icon = Icons.Rounded.Call,
                    containerColor = JarvisEmerald,
                    contentColor = SculptedClayHighlight,
                    borderColor = JarvisEmeraldDark,
                    onClick = {
                        onDismiss()
                        onPlaceCall(contact.phoneNumber, 1)
                    },
                    modifier = Modifier.weight(1f)
                )
                TactileClayPillButton(
                    text = "SIM 2",
                    icon = Icons.Rounded.Call,
                    containerColor = JarvisEmeraldSoft,
                    contentColor = JarvisEmeraldDark,
                    onClick = {
                        onDismiss()
                        onPlaceCall(contact.phoneNumber, 2)
                    },
                    modifier = Modifier.weight(1f)
                )
                CeramicCircleActionButton(
                    icon = Icons.AutoMirrored.Rounded.Message,
                    contentDescription = "Send SMS",
                    size = 48.dp,
                    onClick = {
                        try {
                            context.startActivity(
                                Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${contact.phoneNumber}"))
                            )
                        } catch (_: Exception) {}
                    }
                )
            }

            // Recent Calls Timeline for this Contact
            SculptedClayCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "RECENT ACTIVITY",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 1.sp,
                        color = WarmTaupeMuted
                    )
                    if (matchingCalls.isEmpty()) {
                        Text(
                            text = "No recent calls logged with ${contact.name}.",
                            fontFamily = PlusJakartaSansFamily,
                            fontSize = 13.sp,
                            color = WarmUmberSecondary
                        )
                    } else {
                        matchingCalls.forEach { call ->
                            val dateStr = SimpleDateFormat("MMM d, hh:mm a", Locale.US).format(Date(call.timestamp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = when (call.callType) {
                                            "OUTGOING" -> Icons.AutoMirrored.Rounded.CallMade
                                            "INCOMING" -> Icons.AutoMirrored.Rounded.CallReceived
                                            else -> Icons.AutoMirrored.Rounded.CallMissed
                                        },
                                        contentDescription = call.callType,
                                        tint = if (call.callType == "MISSED") JarvisTerracotta else JarvisEmerald,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "$dateStr • SIM ${call.simSlot}",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 12.sp,
                                            color = WarmSlateCharcoal
                                        )
                                        if (call.aiHandled) {
                                            Text(
                                                text = "Answered via JARVIS AI",
                                                fontFamily = PlusJakartaSansFamily,
                                                fontSize = 11.sp,
                                                color = JarvisTerracottaDark
                                            )
                                        }
                                    }
                                }
                                if (call.recordingId != null) {
                                    ClayBadgePill(
                                        text = "Play",
                                        icon = Icons.Rounded.PlayArrow,
                                        backgroundColor = JarvisAmberSoft,
                                        textColor = JarvisAmberDark,
                                        modifier = Modifier.clickable {
                                            onDismiss()
                                            onPlayRecordingId(call.recordingId)
                                        }
                                    )
                                } else {
                                    Text(
                                        text = if (call.durationSec > 0) formatDurationSeconds(call.durationSec) else call.callType,
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.5.sp,
                                        color = WarmUmberSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Block & Delete Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TactileClayPillButton(
                    text = if (isBlocked) "Unblock Caller" else "Block Caller",
                    icon = Icons.Rounded.Block,
                    containerColor = JarvisTerracottaSoft,
                    contentColor = JarvisTerracottaDark,
                    onClick = { onToggleBlock(contact.phoneNumber, !isBlocked) },
                    modifier = Modifier.weight(1f)
                )
                if (contact.id > 0L) {
                    TactileClayPillButton(
                        text = "Delete",
                        icon = Icons.Rounded.DeleteOutline,
                        containerColor = WarmCottonRecessed,
                        contentColor = WarmSlateCharcoal,
                        onClick = {
                            onDeleteContact(contact.id)
                            onDismiss()
                        },
                        modifier = Modifier.weight(0.7f)
                    )
                }
            }
        }
    }
}

@Composable
fun ContactEditorDialog(
    initialContact: ContactEntity?,
    onDismiss: () -> Unit,
    onConfirm: (Long?, String, String, Boolean, Int) -> Unit
) {
    var name by remember(initialContact) { mutableStateOf(initialContact?.name.orEmpty()) }
    var phone by remember(initialContact) { mutableStateOf(initialContact?.phoneNumber.orEmpty()) }
    var isFav by remember(initialContact) { mutableStateOf(initialContact?.isFavorite ?: false) }
    var simPref by remember(initialContact) { mutableIntStateOf(initialContact?.simPreference ?: 1) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SculptedClaySurface,
        title = {
            Text(
                text = if (initialContact == null) "New Contact" else "Edit Contact",
                fontFamily = PlusJakartaSansFamily,
                fontWeight = FontWeight.Bold,
                color = WarmSlateCharcoal
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .recessedClayWell(16.dp)
                        .padding(12.dp)
                ) {
                    BasicTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            fontFamily = PlusJakartaSansFamily,
                            fontSize = 15.sp,
                            color = WarmSlateCharcoal
                        ),
                        decorationBox = { inner ->
                            if (name.isEmpty()) {
                                Text("Full Name", color = WarmUmberSecondary)
                            }
                            inner()
                        }
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .recessedClayWell(16.dp)
                        .padding(12.dp)
                ) {
                    BasicTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 15.sp,
                            color = WarmSlateCharcoal
                        ),
                        decorationBox = { inner ->
                            if (phone.isEmpty()) {
                                Text("Phone Number (+91 ...)", color = WarmUmberSecondary)
                            }
                            inner()
                        }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClayBadgePill(
                        text = if (isFav) "Pinned Favorite" else "Add to Favorites",
                        icon = if (isFav) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        backgroundColor = if (isFav) JarvisAmberSoft else WarmCottonRecessed,
                        textColor = if (isFav) JarvisAmberDark else WarmSlateCharcoal,
                        modifier = Modifier.clickable { isFav = !isFav }
                    )
                    ClayBadgePill(
                        text = "SIM $simPref",
                        icon = Icons.Rounded.SimCard,
                        backgroundColor = WarmCottonRecessed,
                        textColor = WarmSlateCharcoal,
                        modifier = Modifier.clickable { simPref = if (simPref == 1) 2 else 1 }
                    )
                }
            }
        },
        confirmButton = {
            TactileClayPillButton(
                text = "Save Contact",
                containerColor = JarvisEmerald,
                contentColor = SculptedClayHighlight,
                onClick = {
                    if (name.isNotBlank() && phone.isNotBlank()) {
                        onConfirm(initialContact?.id, name, phone, isFav, simPref)
                    }
                }
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = WarmUmberSecondary)
            }
        }
    )
}
