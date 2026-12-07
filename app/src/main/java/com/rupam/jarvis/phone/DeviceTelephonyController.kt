package com.rupam.jarvis.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

data class DeviceSimSlot(
    val slotNumber: Int, // 1-based physical/eSIM slot number
    val subscriptionId: Int,
    val displayName: String,
    val carrierName: String,
    val voicemailNumber: String,
    val accountHandle: PhoneAccountHandle?
) {
    val shortLabel: String
        get() = if (carrierName.isNotBlank()) "SIM $slotNumber • $carrierName" else "SIM $slotNumber"
}

data class DeviceTelephonyProfile(
    val simSlots: List<DeviceSimSlot> = emptyList(),
    val hasTelephonyHardware: Boolean = true,
    val hasPhoneStatePermission: Boolean = false,
    val countryIso: String = Locale.getDefault().country.ifBlank { "US" },
    val countryDisplayLabel: String = buildCountryDisplayLabel(Locale.getDefault().country.ifBlank { "US" }),
    val manufacturerLabel: String = formatManufacturerName(Build.MANUFACTURER)
) {
    val isDualSim: Boolean get() = simSlots.size >= 2
    val activeSimCount: Int get() = simSlots.size

    fun labelForSlot(slotNumber: Int): String {
        val match = simSlots.find { it.slotNumber == slotNumber }
        return match?.shortLabel ?: if (simSlots.size == 1) simSlots.first().shortLabel else "SIM $slotNumber"
    }

    fun carrierForSlot(slotNumber: Int): String {
        return simSlots.find { it.slotNumber == slotNumber }?.carrierName.orEmpty()
    }
}

/**
 * Hardware-grounded telephony profiler that dynamically queries Android's
 * SubscriptionManager, TelecomManager, and TelephonyManager so JARVIS Phone
 * adapts cleanly to any single-SIM, dual-SIM, eSIM, or Wi-Fi Android device
 * worldwide with zero hardcoded carriers or OEM labels.
 */
object DeviceTelephonyController {

    private val _profile = MutableStateFlow(DeviceTelephonyProfile())
    val profile: StateFlow<DeviceTelephonyProfile> = _profile.asStateFlow()

    @SuppressLint("MissingPermission")
    fun refresh(context: Context) {
        val appContext = context.applicationContext
        val hasTelephony = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        val hasPhoneState = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        val tm = appContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val telecom = appContext.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        val subMgr = appContext.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager

        val rawCountryIso = listOfNotNull(
            tm?.simCountryIso?.takeIf { it.isNotBlank() },
            tm?.networkCountryIso?.takeIf { it.isNotBlank() },
            Locale.getDefault().country.takeIf { it.isNotBlank() }
        ).firstOrNull()?.uppercase(Locale.US) ?: "US"

        val slots = mutableListOf<DeviceSimSlot>()

        if (hasPhoneState) {
            val phoneAccounts = try {
                telecom?.callCapablePhoneAccounts.orEmpty()
            } catch (_: Exception) {
                emptyList()
            }

            val activeSubs = try {
                subMgr?.activeSubscriptionInfoList.orEmpty().sortedBy { it.simSlotIndex }
            } catch (_: Exception) {
                emptyList()
            }

            if (activeSubs.isNotEmpty()) {
                activeSubs.forEachIndexed { idx, sub ->
                    val slotNum = (sub.simSlotIndex + 1).coerceAtLeast(1)
                    val carrier = sub.carrierName?.toString()?.trim().orEmpty()
                    val display = sub.displayName?.toString()?.trim().orEmpty().ifBlank {
                        carrier.ifBlank { "SIM $slotNum" }
                    }
                    val subTm = try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                            tm?.createForSubscriptionId(sub.subscriptionId)
                        } else tm
                    } catch (_: Exception) {
                        tm
                    }
                    val voicemail = try {
                        subTm?.voiceMailNumber?.trim().orEmpty()
                    } catch (_: Exception) {
                        ""
                    }
                    val handle = phoneAccounts.getOrNull(idx)
                    slots.add(
                        DeviceSimSlot(
                            slotNumber = slotNum,
                            subscriptionId = sub.subscriptionId,
                            displayName = display,
                            carrierName = carrier.ifBlank { display },
                            voicemailNumber = voicemail,
                            accountHandle = handle
                        )
                    )
                }
            } else if (phoneAccounts.isNotEmpty()) {
                phoneAccounts.forEachIndexed { idx, handle ->
                    val account = try {
                        telecom?.getPhoneAccount(handle)
                    } catch (_: Exception) {
                        null
                    }
                    val label = account?.label?.toString()?.trim().orEmpty().ifBlank { "SIM ${idx + 1}" }
                    val voicemail = try {
                        if (idx == 0) tm?.voiceMailNumber?.trim().orEmpty() else ""
                    } catch (_: Exception) {
                        ""
                    }
                    slots.add(
                        DeviceSimSlot(
                            slotNumber = idx + 1,
                            subscriptionId = idx + 1,
                            displayName = label,
                            carrierName = label,
                            voicemailNumber = voicemail,
                            accountHandle = handle
                        )
                    )
                }
            }
        }

        _profile.value = DeviceTelephonyProfile(
            simSlots = slots,
            hasTelephonyHardware = hasTelephony,
            hasPhoneStatePermission = hasPhoneState,
            countryIso = rawCountryIso,
            countryDisplayLabel = buildCountryDisplayLabel(rawCountryIso),
            manufacturerLabel = formatManufacturerName(Build.MANUFACTURER)
        )
    }

    fun resolvePhoneAccountHandle(slotNumber: Int): PhoneAccountHandle? {
        val slots = _profile.value.simSlots
        if (slots.isEmpty()) return null
        return slots.find { it.slotNumber == slotNumber }?.accountHandle
            ?: slots.getOrNull((slotNumber - 1).coerceIn(0, slots.lastIndex))?.accountHandle
    }
}

private fun formatManufacturerName(raw: String?): String {
    val clean = raw?.trim().orEmpty()
    if (clean.isEmpty()) return "Android"
    return clean.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
}

private fun buildCountryDisplayLabel(iso: String): String {
    val upper = iso.uppercase(Locale.US)
    val countryName = Locale("", upper).getDisplayCountry(Locale.US).ifBlank { upper }
    val dialCode = ISO_TO_DIAL_CODE[upper]
    return if (dialCode != null) "$countryName ($dialCode)" else countryName
}

private val ISO_TO_DIAL_CODE = mapOf(
    "IN" to "+91",
    "US" to "+1",
    "CA" to "+1",
    "GB" to "+44",
    "AU" to "+61",
    "DE" to "+49",
    "FR" to "+33",
    "JP" to "+81",
    "KR" to "+82",
    "SG" to "+65",
    "AE" to "+971",
    "SA" to "+966",
    "BR" to "+55",
    "MX" to "+52",
    "ID" to "+62",
    "PH" to "+63",
    "PK" to "+92",
    "BD" to "+880",
    "NP" to "+977",
    "LK" to "+94",
    "MY" to "+60",
    "TH" to "+66",
    "VN" to "+84",
    "IT" to "+39",
    "ES" to "+34",
    "NL" to "+31",
    "RU" to "+7",
    "ZA" to "+27",
    "NG" to "+234",
    "NZ" to "+64"
)
