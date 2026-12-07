package com.example

import com.rupam.jarvis.phone.CallRecorderEngine
import com.rupam.jarvis.phone.TelecomCallCoordinator
import com.rupam.jarvis.phone.data.CallLogEntity
import com.rupam.jarvis.phone.data.ContactEntity
import com.rupam.jarvis.phone.data.ContactNameFormat
import com.rupam.jarvis.phone.data.ContactSortOrder
import com.rupam.jarvis.phone.data.PhoneDataRepository
import com.rupam.jarvis.phone.ui.SmartRecentsGrouper
import com.rupam.jarvis.phone.ui.T9PredictiveMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExampleUnitTest {

    @Test
    fun t9PredictiveMatcher_matchesMaaWith62() {
        val contacts = listOf(
            ContactEntity(
                id = 1,
                name = "Maa",
                phoneNumber = "+91 98301 62045",
                normalizedNumber = "919830162045",
                isFavorite = true
            ),
            ContactEntity(
                id = 2,
                name = "Arjun Mehta",
                phoneNumber = "+91 98765 43210",
                normalizedNumber = "919876543210",
                isFavorite = false
            )
        )

        assertEquals("622", T9PredictiveMatcher.nameToT9Digits("Maa"))
        val filtered = T9PredictiveMatcher.filterContactsByT9Query("62", contacts)
        assertTrue(filtered.isNotEmpty())
        assertEquals("Maa", filtered.first().name)
    }

    @Test
    fun smartRecentsGrouper_groupsByDayAndCollapsesConsecutiveCalls() {
        val now = System.currentTimeMillis()
        val oneDayMs = 24L * 60L * 60L * 1000L
        val logs = listOf(
            CallLogEntity(
                id = 1,
                callId = "c1",
                callerName = "BlueDart Courier Hub",
                phoneNumber = "+91 80456 11223",
                timestamp = now - 60_000L,
                durationSec = 14,
                callType = "INCOMING",
                aiHandled = true,
                recordingId = 10L
            ),
            CallLogEntity(
                id = 2,
                callId = "c2",
                callerName = "BlueDart Courier Hub",
                phoneNumber = "+91 80456 11223",
                timestamp = now - 120_000L,
                durationSec = 8,
                callType = "INCOMING",
                aiHandled = false,
                recordingId = null
            ),
            CallLogEntity(
                id = 3,
                callId = "c3",
                callerName = "Arjun Mehta",
                phoneNumber = "+91 98765 43210",
                timestamp = now - oneDayMs,
                durationSec = 22,
                callType = "OUTGOING"
            ),
            CallLogEntity(
                id = 4,
                callId = "c4",
                callerName = "Priya Sharma",
                phoneNumber = "+91 99033 55812",
                timestamp = now - (oneDayMs * 3),
                durationSec = 0,
                callType = "MISSED"
            )
        )

        val grouped = SmartRecentsGrouper.groupByDayAndCollapse(logs)
        assertTrue(grouped.containsKey("Today"))
        assertTrue(grouped.containsKey("Yesterday"))
        assertTrue(grouped.containsKey("Earlier"))
        assertEquals(1, grouped["Today"]?.size)
        assertEquals(2, grouped["Today"]?.first()?.count)
        assertEquals(10L, grouped["Today"]?.first()?.recordingId)
        assertTrue(grouped["Today"]?.first()?.anyAiHandled == true)
    }

    @Test
    fun emergencyNumbers_alwaysBypassJarvisAutomation() {
        val emergencyList = listOf("112", "100", "101", "102", "108", "911")
        for (num in emergencyList) {
            assertTrue("Expected $num to trigger emergency bypass", TelecomCallCoordinator.isEmergencyNumber(num))
        }
        assertFalse(TelecomCallCoordinator.isEmergencyNumber("+91 98301 62045"))
    }

    @Test
    fun googlePhoneDisplayOptions_formatAndSortContacts() {
        assertEquals(
            "Arjun Mehta",
            PhoneDataRepository.formatContactDisplayName("Arjun Mehta", ContactNameFormat.FIRST_NAME_FIRST)
        )
        assertEquals(
            "Mehta, Arjun",
            PhoneDataRepository.formatContactDisplayName("Arjun Mehta", ContactNameFormat.LAST_NAME_FIRST)
        )
        assertEquals(
            "arjun mehta",
            PhoneDataRepository.extractSortKey("Arjun Mehta", ContactSortOrder.FIRST_NAME)
        )
        assertEquals(
            "mehta arjun",
            PhoneDataRepository.extractSortKey("Arjun Mehta", ContactSortOrder.LAST_NAME)
        )
    }

    @Test
    fun callRecorderEngine_writesNonZeroPlayableAudioFile() {
        val tempFile = File.createTempFile("jarvis_test_rec_", ".wav")
        try {
            CallRecorderEngine.writeAcousticVoiceSimulationWav(tempFile, durationSec = 4, seedFreq = 320.0)
            assertTrue(tempFile.exists())
            assertTrue("Expected non-zero WAV audio file > 10KB", tempFile.length() > 10_000L)
        } finally {
            tempFile.delete()
        }
    }
}
