package com.rupam.jarvis.phone

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import com.rupam.jarvis.phone.data.PhoneDataRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

enum class BridgeConnectionStatus(val label: String) {
    CONNECTED("Connected"),
    RECONNECTING("Reconnecting"),
    DISCONNECTED("Disconnected")
}

data class BufferedBridgeEvent(
    val idempotencyKey: String,
    val eventType: String,
    val callId: String,
    val state: String,
    val phoneNumber: String,
    val callerName: String = "",
    val isAiHandled: Boolean = false,
    val disconnectCode: Int = 0,
    val disconnectReason: String = "",
    val durationSec: Int = 0,
    val filePath: String = "",
    val durationMs: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class BridgeClientTelemetry(
    val status: BridgeConnectionStatus = BridgeConnectionStatus.DISCONNECTED,
    val discoveredAssistantPackage: String? = null,
    val isAssistantInstalled: Boolean = false,
    val lastPingLatencyMs: Long? = null,
    val queuedEventCount: Int = 0,
    val reconnectAttempt: Int = 0,
    val lastSuccessfulSyncMs: Long? = null
)

/**
 * Bidirectional Resilient IPC Manager & Idempotent Ring-Buffer Queue for `com.jarvis.assistant`.
 * - Buffers missed call/recording/takeover events while JARVIS AI Assistant is unbound
 *   so no state transition is lost across restarts, and deduplicates via idempotencyKey.
 * - Maintains exponential backoff auto-reconnection & discovery pings cleanly without
 *   blocking the main thread or crashing when standalone.
 */
object JarvisBridgeClient {
    private const val TAG = "JarvisBridgeClient"
    private const val RING_BUFFER_CAPACITY = 32
    private const val MAX_EVENT_AGE_MS = 5 * 60 * 1000L

    val KNOWN_ASSISTANT_PACKAGES = listOf(
        "com.jarvis.assistant",
        "com.rupam.jarvis.assistant",
        "com.rupam.jarvis",
        "com.rupam.khan.jarvis",
        "com.rupam.khan"
    )

    private val ASSISTANT_BRIDGE_ACTIONS = listOf(
        "com.jarvis.assistant.bridge.ACTION_JARVIS_ASSISTANT_BRIDGE",
        "com.rupam.jarvis.bridge.ACTION_AI_BRIDGE",
        "com.rupam.jarvis.bridge.ACTION_AI_EVENT"
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ringBuffer = ArrayDeque<BufferedBridgeEvent>(RING_BUFFER_CAPACITY)
    private val seenIdempotencyKeys = LinkedHashMap<String, Long>()
    private val lock = Any()

    private val _telemetry = MutableStateFlow(BridgeClientTelemetry())
    val telemetry: StateFlow<BridgeClientTelemetry> = _telemetry.asStateFlow()

    private var reconnectJob: Job? = null
    private var outgoingBinder: IBinder? = null
    private var boundTargetPackage: String? = null
    private var pingStartedElapsedMs: Long = 0L

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            outgoingBinder = service
            boundTargetPackage = name?.packageName
            updateTelemetry {
                it.copy(
                    status = BridgeConnectionStatus.CONNECTED,
                    discoveredAssistantPackage = name?.packageName ?: it.discoveredAssistantPackage,
                    reconnectAttempt = 0,
                    lastSuccessfulSyncMs = System.currentTimeMillis()
                )
            }
            JarvisBridgeService.appendLog(
                "OUTBOUND",
                "Outbound bridge bound to ${name?.packageName ?: "assistant"}"
            )
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            outgoingBinder = null
            val hasInbound = JarvisBridgeService.isBridgeConnected.value
            updateTelemetry {
                it.copy(
                    status = if (hasInbound) BridgeConnectionStatus.CONNECTED else BridgeConnectionStatus.RECONNECTING
                )
            }
        }
    }

    fun initializeAndScheduleReconnect(context: Context) {
        val appContext = context.applicationContext
        val installedPkg = discoverInstalledAssistantPackage(appContext)
        updateTelemetry {
            it.copy(
                discoveredAssistantPackage = installedPkg,
                isAssistantInstalled = installedPkg != null
            )
        }

        if (reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            var attempt = 0
            while (isActive) {
                val inboundConnected = JarvisBridgeService.isBridgeConnected.value
                val pkg = discoverInstalledAssistantPackage(appContext)
                if (inboundConnected || outgoingBinder?.isBinderAlive == true) {
                    attempt = 0
                    updateTelemetry {
                        it.copy(
                            status = BridgeConnectionStatus.CONNECTED,
                            discoveredAssistantPackage = JarvisBridgeService.connectedClientPackage.value ?: pkg,
                            isAssistantInstalled = pkg != null || inboundConnected,
                            reconnectAttempt = 0
                        )
                    }
                    delay(15_000L)
                    continue
                }

                if (pkg == null) {
                    updateTelemetry {
                        it.copy(
                            status = BridgeConnectionStatus.DISCONNECTED,
                            discoveredAssistantPackage = null,
                            isAssistantInstalled = false,
                            reconnectAttempt = 0
                        )
                    }
                    delay(15_000L)
                    continue
                }

                attempt = (attempt + 1).coerceAtMost(5)
                val backoffMs = (1_000L shl (attempt - 1)).coerceAtMost(15_000L)
                updateTelemetry {
                    it.copy(
                        status = BridgeConnectionStatus.RECONNECTING,
                        discoveredAssistantPackage = pkg,
                        isAssistantInstalled = true,
                        reconnectAttempt = attempt
                    )
                }

                tryBindAssistantBridge(appContext, pkg)
                JarvisBridgeService.broadcastDiscoveryPing(appContext)
                delay(backoffMs)
            }
        }
    }

    fun discoverInstalledAssistantPackage(context: Context): String? {
        val trusted = PhoneDataRepository.getInstance(context).settings.value.trustedPackageId.trim()
        val candidates = buildList {
            if (trusted.isNotBlank()) add(trusted)
            addAll(KNOWN_ASSISTANT_PACKAGES)
        }.distinct()
        val pm = context.packageManager
        for (pkg in candidates) {
            try {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                return pkg
            } catch (_: NoSuchMethodError) {
                @Suppress("DEPRECATION")
                try {
                    pm.getPackageInfo(pkg, 0)
                    return pkg
                } catch (_: Exception) {}
            } catch (_: Exception) {}
        }
        return null
    }

    private fun tryBindAssistantBridge(context: Context, assistantPackage: String) {
        if (outgoingBinder?.isBinderAlive == true && boundTargetPackage == assistantPackage) return
        val pm = context.packageManager
        for (action in ASSISTANT_BRIDGE_ACTIONS) {
            try {
                val probe = Intent(action).setPackage(assistantPackage)
                val resolved = pm.resolveService(probe, 0)
                if (resolved?.serviceInfo?.exported == true) {
                    context.bindService(probe, serviceConnection, Context.BIND_AUTO_CREATE)
                    return
                }
            } catch (e: Exception) {
                Log.d(TAG, "Bind probe skipped for $assistantPackage/$action: ${e.message}")
            }
        }
    }

    fun enqueueEvent(event: BufferedBridgeEvent) {
        val now = System.currentTimeMillis()
        synchronized(lock) {
            if (seenIdempotencyKeys.containsKey(event.idempotencyKey)) return
            seenIdempotencyKeys[event.idempotencyKey] = now
            // Trim stale deduplication keys
            if (seenIdempotencyKeys.size > RING_BUFFER_CAPACITY * 4) {
                val firstKey = seenIdempotencyKeys.keys.firstOrNull()
                if (firstKey != null) seenIdempotencyKeys.remove(firstKey)
            }
            while (ringBuffer.size >= RING_BUFFER_CAPACITY) {
                ringBuffer.removeFirstOrNull()
            }
            ringBuffer.addLast(event)
            updateQueuedCountLocked()
        }
    }

    fun drainBufferedEvents(nowMs: Long = System.currentTimeMillis()): List<BufferedBridgeEvent> {
        synchronized(lock) {
            val drained = mutableListOf<BufferedBridgeEvent>()
            while (ringBuffer.isNotEmpty()) {
                val ev = ringBuffer.removeFirst()
                if ((nowMs - ev.createdAtMs) <= MAX_EVENT_AGE_MS) {
                    drained.add(ev)
                }
            }
            updateQueuedCountLocked()
            return drained
        }
    }

    fun peekQueuedCount(): Int = synchronized(lock) { ringBuffer.size }

    fun clearQueueForTest() {
        synchronized(lock) {
            ringBuffer.clear()
            seenIdempotencyKeys.clear()
            updateQueuedCountLocked()
        }
    }

    fun measurePingLatency(context: Context): Long? {
        val start = SystemClock.elapsedRealtime()
        pingStartedElapsedMs = start
        val measured = JarvisBridgeService.measureBoundClientPingLatencyMs()
        if (measured != null) {
            updateTelemetry {
                it.copy(
                    status = BridgeConnectionStatus.CONNECTED,
                    lastPingLatencyMs = measured,
                    lastSuccessfulSyncMs = System.currentTimeMillis()
                )
            }
            return measured
        }
        // Broadcast async discovery/ping so compatible assistant builds respond via PONG_BRIDGE
        JarvisBridgeService.broadcastDiscoveryPing(context)
        return null
    }

    fun onPongReceived(context: Context, senderPackage: String?, pingSeqTimestamp: Long) {
        val latency = if (pingStartedElapsedMs > 0L) {
            (SystemClock.elapsedRealtime() - pingStartedElapsedMs).coerceIn(1L, 10_000L)
        } else if (pingSeqTimestamp > 0L) {
            (System.currentTimeMillis() - pingSeqTimestamp).coerceIn(1L, 10_000L)
        } else {
            1L
        }
        val pkg = senderPackage?.takeIf { it.isNotBlank() } ?: discoverInstalledAssistantPackage(context)
        updateTelemetry {
            it.copy(
                status = BridgeConnectionStatus.CONNECTED,
                discoveredAssistantPackage = pkg ?: it.discoveredAssistantPackage,
                isAssistantInstalled = true,
                lastPingLatencyMs = latency,
                reconnectAttempt = 0,
                lastSuccessfulSyncMs = System.currentTimeMillis()
            )
        }
    }

    fun onInboundClientConnected(context: Context, pkg: String?) {
        val resolvedPkg = pkg ?: discoverInstalledAssistantPackage(context)
        updateTelemetry {
            it.copy(
                status = BridgeConnectionStatus.CONNECTED,
                discoveredAssistantPackage = resolvedPkg,
                isAssistantInstalled = true,
                reconnectAttempt = 0,
                lastSuccessfulSyncMs = System.currentTimeMillis()
            )
        }
    }

    fun onInboundClientDisconnected(context: Context) {
        val pkg = discoverInstalledAssistantPackage(context)
        val hasOutbound = outgoingBinder?.isBinderAlive == true
        updateTelemetry {
            it.copy(
                status = when {
                    hasOutbound -> BridgeConnectionStatus.CONNECTED
                    pkg != null -> BridgeConnectionStatus.RECONNECTING
                    else -> BridgeConnectionStatus.DISCONNECTED
                },
                discoveredAssistantPackage = pkg,
                isAssistantInstalled = pkg != null
            )
        }
    }

    fun buildRingBufferSummaryJson(): String {
        val count = peekQueuedCount()
        val snap = _telemetry.value
        return JSONObject().apply {
            put("status", snap.status.name)
            put("assistantPackage", snap.discoveredAssistantPackage ?: "")
            put("pingLatencyMs", snap.lastPingLatencyMs ?: -1L)
            put("queuedEvents", count)
        }.toString()
    }

    private fun updateQueuedCountLocked() {
        val count = ringBuffer.size
        _telemetry.value = _telemetry.value.copy(queuedEventCount = count)
    }

    private inline fun updateTelemetry(transform: (BridgeClientTelemetry) -> BridgeClientTelemetry) {
        _telemetry.value = transform(_telemetry.value)
    }
}
