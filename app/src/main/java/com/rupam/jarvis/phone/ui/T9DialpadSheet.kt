package com.rupam.jarvis.phone.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.JarvisEmeraldDark
import com.example.ui.theme.JarvisTerracotta
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PlusJakartaSansFamily
import com.example.ui.theme.SculptedClayHighlight
import com.example.ui.theme.SculptedClaySurface
import com.example.ui.theme.WarmCottonRecessed
import com.example.ui.theme.WarmSlateCharcoal
import com.example.ui.theme.WarmTaupeMuted
import com.example.ui.theme.WarmUmberSecondary
import com.rupam.jarvis.phone.TelecomCallCoordinator
import com.rupam.jarvis.phone.data.ContactEntity

/**
 * T9 Smart Predictive Matching Engine:
 * Converts letters to T9 keypad digits (e.g., "Maa" -> "622", so typing "62" matches "Maa").
 */
object T9PredictiveMatcher {
    private val charToT9Digit: Map<Char, Char> = buildMap {
        "abcABC".forEach { put(it, '2') }
        "defDEF".forEach { put(it, '3') }
        "ghiGHI".forEach { put(it, '4') }
        "jklJKL".forEach { put(it, '5') }
        "mnoMNO".forEach { put(it, '6') }
        "pqrsPQRS".forEach { put(it, '7') }
        "tuvTUV".forEach { put(it, '8') }
        "wxyzWXYZ".forEach { put(it, '9') }
        put(' ', '0')
    }

    fun nameToT9Digits(name: String): String {
        val sb = StringBuilder()
        for (c in name) {
            val mapped = charToT9Digit[c]
            if (mapped != null) {
                sb.append(mapped)
            } else if (c.isDigit()) {
                sb.append(c)
            }
        }
        return sb.toString()
    }

    fun filterContactsByT9Query(query: String, contacts: List<ContactEntity>): List<ContactEntity> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return contacts.take(6)
        val digitsOnly = cleanQuery.filter { it.isDigit() }

        return contacts.filter { contact ->
            val t9Name = nameToT9Digits(contact.name)
            val numberMatch = contact.normalizedNumber.contains(digitsOnly.ifEmpty { cleanQuery }) ||
                contact.phoneNumber.contains(cleanQuery)
            val t9Match = digitsOnly.isNotEmpty() && t9Name.contains(digitsOnly)
            t9Match || numberMatch
        }.sortedByDescending { contact ->
            val t9Name = nameToT9Digits(contact.name)
            when {
                digitsOnly.isNotEmpty() && t9Name.startsWith(digitsOnly) -> 3
                digitsOnly.isNotEmpty() && t9Name.contains(digitsOnly) -> 2
                else -> 1
            }
        }
    }
}

/**
 * Ultra-Clean Flagship T9 Smart Dialpad Sheet:
 * Circular sculpted 3D clay keys, live T9 predictive contact strip, Dual-SIM selector,
 * DTMF audio & haptic feedback, and zero developer clutter.
 */
@Composable
fun T9SmartDialpadOverlay(
    query: String,
    onQueryChange: (String) -> Unit,
    contacts: List<ContactEntity>,
    defaultSimPref: Int,
    onPlaceCall: (phoneNumber: String, simSlot: Int) -> Unit,
    onClose: () -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    var selectedSim by remember(defaultSimPref) {
        mutableIntStateOf(if (defaultSimPref in 1..2) defaultSimPref else 1)
    }
    var askEveryTimeMode by remember(defaultSimPref) {
        mutableIntStateOf(if (defaultSimPref == 0) 1 else 0)
    }

    val matchedContacts = remember(query, contacts) {
        T9PredictiveMatcher.filterContactsByT9Query(query, contacts)
    }

    SculptedClayCard(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .testTag("t9_smart_dialpad_sheet"),
        cornerRadius = 32.dp,
        containerColor = SculptedClaySurface,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Bar: Compact Dual-SIM Selector & Close Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(1 to "SIM 1", 2 to "SIM 2", 0 to "Ask").forEach { (slot, label) ->
                        val isSelected = (slot == 0 && askEveryTimeMode == 1) ||
                            (slot != 0 && askEveryTimeMode == 0 && selectedSim == slot)
                        ClayBadgePill(
                            text = label,
                            backgroundColor = if (isSelected) JarvisTerracotta else WarmCottonRecessed,
                            textColor = if (isSelected) SculptedClayHighlight else WarmSlateCharcoal,
                            icon = Icons.Rounded.SimCard,
                            modifier = Modifier
                                .testTag("sim_selector_$slot")
                                .clickable {
                                    if (slot == 0) {
                                        askEveryTimeMode = 1
                                    } else {
                                        askEveryTimeMode = 0
                                        selectedSim = slot
                                    }
                                }
                        )
                    }
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("close_dialpad_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close Dialpad",
                        tint = WarmUmberSecondary
                    )
                }
            }

            // Real-Time T9 Predictive Contact Suggestions (Clean, no debug labels)
            if (matchedContacts.isNotEmpty() && query.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(matchedContacts, key = { it.id }) { contact ->
                        SculptedClayCard(
                            cornerRadius = 18.dp,
                            containerColor = WarmCottonRecessed,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            onClick = {
                                onQueryChange(contact.phoneNumber)
                                onPlaceCall(
                                    contact.phoneNumber,
                                    if (contact.simPreference in 1..2) contact.simPreference else selectedSim
                                )
                            }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AvatarClayMedallion(
                                    name = contact.name,
                                    size = 32.dp,
                                    accentColor = JarvisTerracotta
                                )
                                Column {
                                    Text(
                                        text = contact.name,
                                        fontFamily = PlusJakartaSansFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = WarmSlateCharcoal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = contact.phoneNumber,
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        color = WarmUmberSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Recessed Number Well with Paste & Backspace
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .recessedClayWell(cornerRadius = 22.dp)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = {
                            val clipText = clipboardManager.getText()?.text?.trim().orEmpty()
                            if (clipText.isNotEmpty()) {
                                onQueryChange(clipText)
                            }
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("dialpad_paste_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentPaste,
                            contentDescription = "Paste Number",
                            tint = WarmTaupeMuted
                        )
                    }

                    Text(
                        text = query.ifEmpty { "Dial number or name" },
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = if (query.isEmpty()) 16.sp else 25.sp,
                        color = if (query.isEmpty()) WarmTaupeMuted else WarmSlateCharcoal,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp)
                            .testTag("dialpad_number_display")
                    )

                    IconButton(
                        onClick = {
                            if (query.isNotEmpty()) {
                                onQueryChange(query.dropLast(1))
                            }
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("dialpad_backspace_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Backspace,
                            contentDescription = "Backspace",
                            tint = if (query.isEmpty()) WarmTaupeMuted else WarmSlateCharcoal
                        )
                    }
                }
            }

            // 4x3 Sculpted 3D Clay Circular Keys
            val keyRows = listOf(
                listOf("1" to "", "2" to "ABC", "3" to "DEF"),
                listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
                listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
                listOf("*" to "", "0" to "+", "#" to "")
            )

            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                keyRows.forEach { row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        row.forEach { (digit, letters) ->
                            TactileClayDialKey(
                                digit = digit,
                                letters = letters,
                                onClick = {
                                    TelecomCallCoordinator.playLocalDtmfFeedback(digit.first())
                                    onQueryChange(query + digit)
                                }
                            )
                        }
                    }
                }
            }

            // Clean Flagship Call Action Pill(s)
            if (askEveryTimeMode == 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TactileClayPillButton(
                        text = "Call SIM 1",
                        icon = Icons.Rounded.Call,
                        containerColor = JarvisEmerald,
                        contentColor = SculptedClayHighlight,
                        borderColor = JarvisEmeraldDark,
                        onClick = {
                            val target = query.ifBlank { matchedContacts.firstOrNull()?.phoneNumber ?: return@TactileClayPillButton }
                            onPlaceCall(target, 1)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp),
                        testTag = "dialpad_call_sim1_button"
                    )
                    TactileClayPillButton(
                        text = "Call SIM 2",
                        icon = Icons.Rounded.Call,
                        containerColor = JarvisEmerald,
                        contentColor = SculptedClayHighlight,
                        borderColor = JarvisEmeraldDark,
                        onClick = {
                            val target = query.ifBlank { matchedContacts.firstOrNull()?.phoneNumber ?: return@TactileClayPillButton }
                            onPlaceCall(target, 2)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp),
                        testTag = "dialpad_call_sim2_button"
                    )
                }
            } else {
                TactileClayPillButton(
                    text = "Call • SIM $selectedSim",
                    icon = Icons.Rounded.Call,
                    containerColor = JarvisEmerald,
                    contentColor = SculptedClayHighlight,
                    borderColor = JarvisEmeraldDark,
                    onClick = {
                        val target = query.ifBlank { matchedContacts.firstOrNull()?.phoneNumber ?: return@TactileClayPillButton }
                        onPlaceCall(target, selectedSim)
                    },
                    modifier = Modifier
                        .fillMaxWidth(0.72f)
                        .height(54.dp)
                        .padding(top = 4.dp),
                    testTag = "dialpad_place_call_button"
                )
            }
        }
    }
}
