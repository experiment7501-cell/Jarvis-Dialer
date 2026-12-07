package com.rupam.jarvis.phone.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JarvisTheme
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PlusJakartaSansFamily
import com.rupam.jarvis.phone.DeviceTelephonyProfile
import com.rupam.jarvis.phone.TelecomCallCoordinator
import com.rupam.jarvis.phone.data.ContactEntity

/**
 * T9 Smart Predictive Matching Engine:
 * Converts letters to T9 keypad digits (e.g., typing "62" matches names starting with M/N/O + A/B/C).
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
        if (cleanQuery.isEmpty() || com.rupam.jarvis.phone.data.PhoneNumberMatcher.isUssdOrMmiCode(cleanQuery)) {
            return emptyList()
        }
        val digitsOnly = cleanQuery.filter { it.isDigit() }
        if (digitsOnly.isEmpty()) return emptyList()

        return contacts.filter { contact ->
            val t9Name = nameToT9Digits(contact.name)
            val numberMatch = contact.normalizedNumber.contains(digitsOnly) ||
                contact.phoneNumber.contains(cleanQuery)
            val t9Match = t9Name.contains(digitsOnly)
            t9Match || numberMatch
        }.sortedByDescending { contact ->
            val t9Name = nameToT9Digits(contact.name)
            when {
                t9Name.startsWith(digitsOnly) -> 4
                contact.normalizedNumber.startsWith(digitsOnly) ||
                    contact.normalizedNumber.takeLast(10).startsWith(digitsOnly) -> 3
                t9Name.contains(digitsOnly) -> 2
                else -> 1
            }
        }
    }
}

/**
 * Universal Adaptive T9 Smart Dialpad Sheet:
 * - Scales key diameters automatically for compact 320dp phones through tablets
 * - Dynamically adapts Single-SIM vs Dual-SIM call pills from live `DeviceTelephonyProfile`
 * - Respects user DTMF keypad tone preference and Light/Dark Clay palette
 */
@Composable
fun T9SmartDialpadOverlay(
    query: String,
    onQueryChange: (String) -> Unit,
    contacts: List<ContactEntity>,
    telephonyProfile: DeviceTelephonyProfile,
    defaultSimPref: Int,
    onPlaceCall: (phoneNumber: String, simSlot: Int) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val palette = JarvisTheme.colors
    val clipboardManager = LocalClipboardManager.current
    val isDualSim = telephonyProfile.isDualSim

    var selectedSim by remember(defaultSimPref, isDualSim) {
        mutableIntStateOf(
            if (!isDualSim) telephonyProfile.simSlots.firstOrNull()?.slotNumber ?: 1
            else if (defaultSimPref in 1..2) defaultSimPref else 1
        )
    }
    var askEveryTimeMode by remember(defaultSimPref, isDualSim) {
        mutableIntStateOf(if (isDualSim && defaultSimPref == 0) 1 else 0)
    }

    val matchedContacts = remember(query, contacts) {
        T9PredictiveMatcher.filterContactsByT9Query(query, contacts)
    }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter
    ) {
        SculptedClayCard(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .navigationBarsPadding()
                .testTag("t9_smart_dialpad_sheet"),
            cornerRadius = 32.dp,
            containerColor = palette.surface,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val keySize = when {
                    maxWidth < 310.dp -> 58.dp
                    maxWidth < 350.dp -> 64.dp
                    else -> 70.dp
                }
                val keyHorizontalGap = when {
                    maxWidth < 310.dp -> 14.dp
                    maxWidth < 350.dp -> 18.dp
                    else -> 24.dp
                }
                val keyVerticalGap = if (maxWidth < 330.dp) 8.dp else 10.dp

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Top Bar: Real Hardware SIM Selector (only shown on Dual-SIM devices) + Close
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isDualSim) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val sim1 = telephonyProfile.simSlots.getOrNull(0)
                                val sim2 = telephonyProfile.simSlots.getOrNull(1)
                                listOf(
                                    Triple(sim1?.slotNumber ?: 1, sim1?.carrierName?.ifBlank { "SIM 1" } ?: "SIM 1", 1),
                                    Triple(sim2?.slotNumber ?: 2, sim2?.carrierName?.ifBlank { "SIM 2" } ?: "SIM 2", 2),
                                    Triple(0, "Ask", 0)
                                ).forEach { (slot, label, tagId) ->
                                    val isSelected = (slot == 0 && askEveryTimeMode == 1) ||
                                        (slot != 0 && askEveryTimeMode == 0 && selectedSim == slot)
                                    ClayBadgePill(
                                        text = label,
                                        backgroundColor = if (isSelected) palette.terracotta else palette.recessed,
                                        textColor = if (isSelected) palette.onAccent else palette.textPrimary,
                                        icon = Icons.Rounded.SimCard,
                                        modifier = Modifier
                                            .testTag("sim_selector_$tagId")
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
                        } else {
                            val singleCarrier = telephonyProfile.simSlots.firstOrNull()?.carrierName
                            ClayBadgePill(
                                text = singleCarrier?.ifBlank { "Keypad" } ?: "Keypad",
                                backgroundColor = palette.recessed,
                                textColor = palette.textSecondary,
                                icon = if (singleCarrier != null) Icons.Rounded.SimCard else null
                            )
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
                                tint = palette.textSecondary
                            )
                        }
                    }

                    // Real-Time T9 Predictive Contact Suggestions
                    if (matchedContacts.isNotEmpty() && query.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(matchedContacts, key = { it.id }) { contact ->
                                SculptedClayCard(
                                    cornerRadius = 18.dp,
                                    containerColor = palette.recessed,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    onClick = {
                                        onQueryChange(contact.phoneNumber)
                                        val targetSlot = if (isDualSim && contact.simPreference in 1..2) {
                                            contact.simPreference
                                        } else {
                                            selectedSim
                                        }
                                        onPlaceCall(contact.phoneNumber, targetSlot)
                                    }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        AvatarClayMedallion(
                                            name = contact.name,
                                            size = 32.dp,
                                            accentColor = palette.terracotta
                                        )
                                        Column {
                                            Text(
                                                text = contact.name,
                                                fontFamily = PlusJakartaSansFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp,
                                                color = palette.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = contact.phoneNumber,
                                                fontFamily = JetBrainsMonoFamily,
                                                fontSize = 11.sp,
                                                color = palette.textSecondary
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
                                    tint = palette.textMuted
                                )
                            }

                            Text(
                                text = query.ifEmpty { "Enter number" },
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = if (query.isEmpty()) 16.sp else 24.sp,
                                color = if (query.isEmpty()) palette.textMuted else palette.textPrimary,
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
                                    tint = if (query.isEmpty()) palette.textMuted else palette.textPrimary
                                )
                            }
                        }
                    }

                    // 4x3 Adaptive Sculpted 3D Clay Circular Keys
                    val keyRows = listOf(
                        listOf("1" to "", "2" to "ABC", "3" to "DEF"),
                        listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
                        listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
                        listOf("*" to "", "0" to "+", "#" to "")
                    )

                    Column(
                        verticalArrangement = Arrangement.spacedBy(keyVerticalGap),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        keyRows.forEach { row ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(keyHorizontalGap),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                row.forEach { (digit, letters) ->
                                    TactileClayDialKey(
                                        digit = digit,
                                        letters = letters,
                                        keySize = keySize,
                                        onClick = {
                                            TelecomCallCoordinator.playLocalDtmfFeedback(digit.first(), context)
                                            onQueryChange(query + digit)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Adaptive Single-SIM or Dual-SIM Call Action Pill(s)
                    if (isDualSim && askEveryTimeMode == 1) {
                        val sim1 = telephonyProfile.simSlots.getOrNull(0)
                        val sim2 = telephonyProfile.simSlots.getOrNull(1)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TactileClayPillButton(
                                text = sim1?.carrierName?.ifBlank { "SIM 1" } ?: "SIM 1",
                                icon = Icons.Rounded.Call,
                                containerColor = palette.emerald,
                                contentColor = palette.onAccent,
                                borderColor = palette.emeraldDark,
                                onClick = {
                                    val target = query.ifBlank { matchedContacts.firstOrNull()?.phoneNumber ?: return@TactileClayPillButton }
                                    onPlaceCall(target, sim1?.slotNumber ?: 1)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(54.dp),
                                testTag = "dialpad_call_sim1_button"
                            )
                            TactileClayPillButton(
                                text = sim2?.carrierName?.ifBlank { "SIM 2" } ?: "SIM 2",
                                icon = Icons.Rounded.Call,
                                containerColor = palette.emerald,
                                contentColor = palette.onAccent,
                                borderColor = palette.emeraldDark,
                                onClick = {
                                    val target = query.ifBlank { matchedContacts.firstOrNull()?.phoneNumber ?: return@TactileClayPillButton }
                                    onPlaceCall(target, sim2?.slotNumber ?: 2)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(54.dp),
                                testTag = "dialpad_call_sim2_button"
                            )
                        }
                    } else {
                        val callButtonLabel = if (isDualSim) {
                            "Call • ${telephonyProfile.carrierForSlot(selectedSim).ifBlank { "SIM $selectedSim" }}"
                        } else {
                            "Call"
                        }
                        TactileClayPillButton(
                            text = callButtonLabel,
                            icon = Icons.Rounded.Call,
                            containerColor = palette.emerald,
                            contentColor = palette.onAccent,
                            borderColor = palette.emeraldDark,
                            onClick = {
                                val target = query.ifBlank { matchedContacts.firstOrNull()?.phoneNumber ?: return@TactileClayPillButton }
                                onPlaceCall(target, selectedSim)
                            },
                            modifier = Modifier
                                .fillMaxWidth(0.76f)
                                .height(54.dp)
                                .padding(top = 4.dp),
                            testTag = "dialpad_place_call_button"
                        )
                    }
                }
            }
        }
    }
}
