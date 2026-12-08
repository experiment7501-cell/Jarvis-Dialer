package com.rupam.jarvis.phone

import android.telecom.Call
import android.telecom.DisconnectCause
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class CallLifecycleState {
    IDLE,
    INCOMING_RINGING,
    DIALING_OUTGOING,
    ACTIVE,
    HOLDING,
    DISCONNECTING,
    DISCONNECTED
}

enum class JarvisCallingMode(val wireValue: String, val label: String) {
    FULL_AI_ASSISTANT("FULL_AI_ASSISTANT", "Full AI Assistant"),
    SMART_DIAL_AND_ANNOUNCE("SMART_DIAL_AND_ANNOUNCE", "Smart Dial & Announce");

    companion object {
        fun fromWire(raw: String?): JarvisCallingMode {
            val normalized = raw?.trim()?.uppercase().orEmpty()
            return entries.firstOrNull {
                it.wireValue == normalized || it.name == normalized
            } ?: FULL_AI_ASSISTANT
        }
    }
}

data class CallDisconnectInfo(
    val code: Int = DisconnectCause.UNKNOWN,
    val label: String = "",
    val reason: String = ""
) {
    fun summary(): String {
        val codeName = when (code) {
            DisconnectCause.LOCAL -> "LOCAL"
            DisconnectCause.REMOTE -> "REMOTE"
            DisconnectCause.MISSED -> "MISSED"
            DisconnectCause.REJECTED -> "REJECTED"
            DisconnectCause.BUSY -> "BUSY"
            DisconnectCause.CANCELED -> "CANCELED"
            DisconnectCause.ERROR -> "ERROR"
            DisconnectCause.RESTRICTED -> "RESTRICTED"
            DisconnectCause.CONNECTION_MANAGER_NOT_SUPPORTED -> "UNSUPPORTED"
            else -> "NORMAL"
        }
        return listOf(codeName, label, reason)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(": ")
    }
}

data class CallRegistryEntry(
    val callId: String,
    val phoneNumber: String,
    val callerName: String,
    val simSlot: Int,
    val carrierLabel: String,
    val isIncoming: Boolean,
    val state: CallLifecycleState,
    val createdAtMs: Long,
    val connectedAtMs: Long? = null,
    val isAiHandled: Boolean = false,
    val callingMode: JarvisCallingMode = JarvisCallingMode.FULL_AI_ASSISTANT,
    val isProvisional: Boolean = false,
    val lastUpdatedMs: Long = System.currentTimeMillis(),
    val disconnectInfo: CallDisconnectInfo = CallDisconnectInfo()
) {
    fun computeDurationSec(nowMs: Long = System.currentTimeMillis()): Int {
        val anchor = connectedAtMs ?: return 0
        return ((nowMs - anchor) / 1000L).toInt().coerceAtLeast(0)
    }
}

/**
 * Atomic per-call state machine registry with deterministic IDs and lightweight
 * 2-second active-call reconciliation support to guarantee zero ghost calls.
 */
object CallSessionRegistry {
    const val WATCHDOG_INTERVAL_MS = 2_000L
    const val PROVISIONAL_STALE_TIMEOUT_MS = 10_000L

    private val entries = ConcurrentHashMap<String, CallRegistryEntry>()

    @Synchronized
    fun computeDeterministicCallId(
        identityHash: Int,
        phoneNumber: String,
        creationTimeMs: Long,
        isIncoming: Boolean
    ): String {
        val normalized = phoneNumber.filter { it.isDigit() || it == '+' }.ifBlank { "private" }
        val seed = "$normalized|$creationTimeMs|$isIncoming|$identityHash"
        val hashPrefix = UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString().take(8)
        return "telecom_${hashPrefix}_${identityHash.toUInt()}"
    }

    @Synchronized
    fun registerOrUpdate(entry: CallRegistryEntry): CallRegistryEntry {
        val existing = entries[entry.callId]
        val next = if (existing == null) {
            entry
        } else {
            val guardedState = enforceTransition(existing.state, entry.state)
            entry.copy(
                state = guardedState,
                connectedAtMs = existing.connectedAtMs ?: entry.connectedAtMs,
                lastUpdatedMs = System.currentTimeMillis()
            )
        }
        entries[next.callId] = next
        return next
    }

    @Synchronized
    fun transitionState(
        callId: String,
        targetState: CallLifecycleState,
        nowMs: Long = System.currentTimeMillis(),
        disconnectInfo: CallDisconnectInfo? = null
    ): CallRegistryEntry? {
        val current = entries[callId] ?: return null
        val allowed = enforceTransition(current.state, targetState)
        val connectedAt = when {
            current.connectedAtMs != null -> current.connectedAtMs
            allowed == CallLifecycleState.ACTIVE -> nowMs
            else -> null
        }
        val updated = current.copy(
            state = allowed,
            connectedAtMs = connectedAt,
            lastUpdatedMs = nowMs,
            disconnectInfo = disconnectInfo ?: current.disconnectInfo
        )
        if (allowed == CallLifecycleState.DISCONNECTED) {
            entries.remove(callId)
        } else {
            entries[callId] = updated
        }
        return updated
    }

    @Synchronized
    fun markAiHandled(
        callId: String,
        aiHandled: Boolean,
        callingMode: JarvisCallingMode? = null
    ): CallRegistryEntry? {
        val current = entries[callId] ?: return null
        val updated = current.copy(
            isAiHandled = aiHandled,
            callingMode = callingMode ?: current.callingMode,
            lastUpdatedMs = System.currentTimeMillis()
        )
        entries[callId] = updated
        return updated
    }

    @Synchronized
    fun remove(callId: String): CallRegistryEntry? = entries.remove(callId)

    @Synchronized
    fun get(callId: String): CallRegistryEntry? = entries[callId]

    @Synchronized
    fun snapshotAll(): List<CallRegistryEntry> = entries.values.toList()

    @Synchronized
    fun hasAnyActiveEntries(): Boolean = entries.isNotEmpty()

    @Synchronized
    fun clearAll(): List<CallRegistryEntry> {
        val copy = entries.values.toList()
        entries.clear()
        return copy
    }

    /**
     * Cross-checks live Telecom call IDs reported by `InCallService.calls` against
     * tracked registry entries. Any tracked non-provisional call missing from `liveCallIds`
     * (or provisional call timed out without a live native call) is returned as orphaned
     * and removed atomically so teardown runs once and clears ghost UI cards cleanly.
     */
    @Synchronized
    fun reconcileAgainstLiveCallIds(
        liveCallIds: Set<String>,
        nowMs: Long = System.currentTimeMillis()
    ): List<CallRegistryEntry> {
        if (entries.isEmpty()) return emptyList()
        val orphaned = mutableListOf<CallRegistryEntry>()
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val (_, entry) = iterator.next()
            val isStaleProvisional = entry.isProvisional &&
                liveCallIds.isEmpty() &&
                (nowMs - entry.createdAtMs) >= PROVISIONAL_STALE_TIMEOUT_MS
            val isMissingFromSystem = !entry.isProvisional && !liveCallIds.contains(entry.callId)
            val isTerminal = entry.state == CallLifecycleState.DISCONNECTED

            if (isMissingFromSystem || isStaleProvisional || isTerminal) {
                orphaned.add(
                    entry.copy(
                        state = CallLifecycleState.DISCONNECTED,
                        lastUpdatedMs = nowMs
                    )
                )
                iterator.remove()
            }
        }
        return orphaned
    }

    fun enforceTransition(
        current: CallLifecycleState,
        target: CallLifecycleState
    ): CallLifecycleState {
        if (current == target) return current
        return when (current) {
            CallLifecycleState.IDLE -> target
            CallLifecycleState.INCOMING_RINGING -> when (target) {
                CallLifecycleState.ACTIVE,
                CallLifecycleState.HOLDING,
                CallLifecycleState.DISCONNECTING,
                CallLifecycleState.DISCONNECTED -> target
                else -> current
            }
            CallLifecycleState.DIALING_OUTGOING -> when (target) {
                CallLifecycleState.ACTIVE,
                CallLifecycleState.HOLDING,
                CallLifecycleState.DISCONNECTING,
                CallLifecycleState.DISCONNECTED -> target
                else -> current
            }
            CallLifecycleState.ACTIVE -> when (target) {
                CallLifecycleState.HOLDING,
                CallLifecycleState.DISCONNECTING,
                CallLifecycleState.DISCONNECTED -> target
                else -> current
            }
            CallLifecycleState.HOLDING -> when (target) {
                CallLifecycleState.ACTIVE,
                CallLifecycleState.DISCONNECTING,
                CallLifecycleState.DISCONNECTED -> target
                else -> current
            }
            CallLifecycleState.DISCONNECTING -> when (target) {
                CallLifecycleState.DISCONNECTED -> CallLifecycleState.DISCONNECTED
                else -> CallLifecycleState.DISCONNECTING
            }
            CallLifecycleState.DISCONNECTED -> CallLifecycleState.DISCONNECTED
        }
    }

    fun extractDisconnectInfo(call: Call): CallDisconnectInfo {
        val dc = try {
            call.details?.disconnectCause
        } catch (_: Exception) {
            null
        } ?: return CallDisconnectInfo()
        return CallDisconnectInfo(
            code = dc.code,
            label = dc.label?.toString()?.trim().orEmpty(),
            reason = dc.reason?.toString()?.trim().orEmpty()
        )
    }
}
