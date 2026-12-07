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
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.sin

class ExampleUnitTest {

    @Test
    fun t9PredictiveMatcher_matchesNamesAndRejectsBlankQuery() {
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

        assertTrue(T9PredictiveMatcher.filterContactsByT9Query("", contacts).isEmpty())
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
                callerName = "Delivery Support",
                phoneNumber = "+1 415 555 0101",
                timestamp = now - 60_000L,
                durationSec = 14,
                callType = "INCOMING",
                aiHandled = true,
                recordingId = 10L
            ),
            CallLogEntity(
                id = 2,
                callId = "c2",
                callerName = "Delivery Support",
                phoneNumber = "+1 415 555 0101",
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
    fun callRecorderEngine_buildsValidWavHeaderAndExtractsRealPcmWaveformPeaks() {
        val sampleRate = 16_000
        val sampleCount = sampleRate // 1 second of 16-bit mono PCM
        val pcmBytes = ByteArray(sampleCount * 2)
        for (i in 0 until sampleCount) {
            val amplitude = (12_000.0 * sin(2.0 * PI * 440.0 * i / sampleRate)).toInt().toShort()
            pcmBytes[i * 2] = (amplitude.toInt() and 0xFF).toByte()
            pcmBytes[i * 2 + 1] = ((amplitude.toInt() shr 8) and 0xFF).toByte()
        }

        val header = CallRecorderEngine.buildWavHeader(pcmBytes.size.toLong(), sampleRate)
        assertEquals(44, header.size)
        assertEquals("RIFF", String(header, 0, 4))
        assertEquals("WAVE", String(header, 8, 4))

        val tempFile = File.createTempFile("jarvis_pcm_test_", ".wav")
        try {
            FileOutputStream(tempFile).use { fos ->
                fos.write(header)
                fos.write(pcmBytes)
            }
            val peaks = CallRecorderEngine.extractWavPcmPeaks(tempFile, barCount = 44)
            assertEquals(44, peaks.size)
            assertTrue("All extracted waveform peaks should be normalized in [0.14, 0.98]", peaks.all { it in 0.14f..0.98f })
            assertTrue("Non-silent PCM signal should yield noticeable RMS peak amplitude", peaks.max() > 0.3f)
        } finally {
            tempFile.delete()
        }
    }
}
