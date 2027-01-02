package com.example.wifi

import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.example.bluetooth.HidConnectionState
import com.example.hid.HidConstants
import com.example.hid.HidReportSender
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Low-latency (~250 Hz) UDP HID client talking to `HidRemoteReceiver.exe` on the local LAN.
 *
 * Uses its own [HidReportSender] configured for a 4 ms motion interval, completely bypassing
 * Bluetooth Classic radio scheduling and A2DP/HFP audio contention.
 */
class WifiHidManager {

    companion object {
        private const val TAG = "WifiHidManager"
        const val WIFI_MOTION_INTERVAL_MS = 4L
        private const val DSCP_EF_TRAFFIC_CLASS = 0xB8
        private const val SCAN_TIMEOUT_MS = 1_100L
        private const val SCAN_SECOND_BROADCAST_MS = 350L
        private const val CONNECT_PING_ATTEMPTS = 3
        private const val CONNECT_PING_TIMEOUT_MS = 400
        private const val KEEPALIVE_INTERVAL_MS = 2_000L
        private const val KEEPALIVE_TIMEOUT_MS = 6_000L

        internal fun selectFallbackHost(hosts: List<WifiHostModel>, preferredName: String?): WifiHostModel? {
            if (hosts.isEmpty()) return null
            val targetName = preferredName?.trim()?.takeIf { it.isNotEmpty() }
            if (targetName != null) {
                hosts.firstOrNull { it.name.equals(targetName, ignoreCase = true) }?.let { return it }
            }
            return if (hosts.size == 1) hosts[0] else null
        }
    }

    internal class SequenceCounters {
        private val mouse = AtomicInteger(0)
        private val keyboard = AtomicInteger(0)
        private val consumer = AtomicInteger(0)
        private val hiResScroll = AtomicInteger(0)
        private val unicodeText = AtomicInteger(0)
        private val clipboard = AtomicInteger(0)

        fun next(reportId: Byte): Int {
            val counter = when (reportId) {
                HidConstants.REPORT_ID_MOUSE -> mouse
                HidConstants.REPORT_ID_KEYBOARD -> keyboard
                HidConstants.REPORT_ID_CONSUMER -> consumer
                else -> mouse
            }
            return counter.getAndIncrement() and 0xFFFF
        }

        fun nextHiResScroll(): Int = hiResScroll.getAndIncrement() and 0xFFFF

        fun nextUnicodeText(): Int = unicodeText.getAndIncrement() and 0xFFFF

        fun nextClipboard(): Int = clipboard.getAndIncrement() and 0xFFFF

        fun reset() {
            mouse.set(0)
            keyboard.set(0)
            consumer.set(0)
            hiResScroll.set(0)
            unicodeText.set(0)
            clipboard.set(0)
        }
    }

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val scanExecutor = Executors.newSingleThreadExecutor()
    private val rxExecutor = Executors.newSingleThreadExecutor()
    private val extThread = HandlerThread("wifi-ext-tx", Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
    private val extHandler = Handler(extThread.looper)

    @Volatile private var socket: DatagramSocket? = null
    @Volatile private var targetAddress: InetAddress? = null
    @Volatile private var targetPort: Int = WifiProtocol.DEFAULT_PORT
    @Volatile private var lastPongAtMs: Long = 0L
    @Volatile private var sessionToken: Int = 0
    @Volatile private var remoteHiResScroll: Boolean = false
    @Volatile private var remoteExtendedText: Boolean = false
    private val hiResLock = Any()
    private var pendingHiResWheel = 0
    private var pendingHiResPan = 0
    private var hiResFlushScheduled = false
    @Volatile private var lastHiResSendAtMs = -WIFI_MOTION_INTERVAL_MS
    private val hiResFlushRunnable = Runnable { flushHiResScroll() }
    private val sequences = SequenceCounters()
    private val pingId = AtomicInteger(1)
    private val scanning = AtomicBoolean(false)
    private val cleaningUp = AtomicBoolean(false)
    private val scanCallbacks = mutableListOf<(List<WifiHostModel>) -> Unit>()

    private val _connectionState = MutableStateFlow<HidConnectionState>(HidConnectionState.ReadyToConnect)
    val connectionState: StateFlow<HidConnectionState> = _connectionState.asStateFlow()

    private val _discoveredHosts = MutableStateFlow<List<WifiHostModel>>(emptyList())
    val discoveredHosts: StateFlow<List<WifiHostModel>> = _discoveredHosts.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _capsLockOn = MutableStateFlow(false)
    val capsLockOn: StateFlow<Boolean> = _capsLockOn.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    val isConnected: Boolean
        get() = _connectionState.value is HidConnectionState.Connected

    val isActive: Boolean
        get() = _connectionState.value is HidConnectionState.Connected ||
            _connectionState.value is HidConnectionState.Connecting

    val supportsHiResScroll: Boolean
        get() = isConnected && remoteHiResScroll

    val supportsExtendedText: Boolean
        get() = isConnected && remoteExtendedText

    val sender = HidReportSender(object : HidReportSender.Transport {
        override val motionIntervalMs: Long = WIFI_MOTION_INTERVAL_MS

        override fun isReady(): Boolean = socket != null && targetAddress != null

        override fun send(reportId: Byte, data: ByteArray): Boolean {
            val s = socket ?: return false
            val addr = targetAddress ?: return false
            return try {
                val frame = WifiProtocol.encodeHidReport(sequences.next(reportId), reportId, data)
                s.send(DatagramPacket(frame, frame.size, addr, targetPort))
                true
            } catch (e: Exception) {
                Log.v(TAG, "UDP send failed: ${e.message}")
                false
            }
        }
    })

    fun sendHiResScroll(wheelDelta: Int, panDelta: Int) {
        if (wheelDelta == 0 && panDelta == 0) return
        if (!supportsHiResScroll) return
        synchronized(hiResLock) {
            pendingHiResWheel += wheelDelta
            pendingHiResPan += panDelta
            if (hiResFlushScheduled) return
            hiResFlushScheduled = true
        }
        val wait = WIFI_MOTION_INTERVAL_MS - (SystemClock.uptimeMillis() - lastHiResSendAtMs)
        if (wait > 0) extHandler.postDelayed(hiResFlushRunnable, wait) else extHandler.post(hiResFlushRunnable)
    }

    private fun flushHiResScroll() {
        val wheel: Int
        val pan: Int
        synchronized(hiResLock) {
            wheel = pendingHiResWheel
            pan = pendingHiResPan
            pendingHiResWheel = 0
            pendingHiResPan = 0
            hiResFlushScheduled = false
        }
        if (wheel == 0 && pan == 0) return
        val s = socket ?: return
        val addr = targetAddress ?: return
        try {
            val frame = WifiProtocol.encodeHiResScroll(sequences.nextHiResScroll(), wheel, pan)
            s.send(DatagramPacket(frame, frame.size, addr, targetPort))
            lastHiResSendAtMs = SystemClock.uptimeMillis()
        } catch (e: Exception) {
            Log.v(TAG, "UDP hi-res scroll send failed: ${e.message}")
        }
    }

    fun sendUnicodeText(text: String, onComplete: (() -> Unit)? = null) {
        if (!supportsExtendedText || text.isEmpty()) {
            onComplete?.invoke()
            return
        }
        val chunks = WifiProtocol.chunkUtf8Text(text, WifiProtocol.MAX_UNICODE_CHUNK_BYTES)
        extHandler.post {
            try {
                for (i in chunks.indices) {
                    val s = socket ?: break
                    val addr = targetAddress ?: break
                    val frame = WifiProtocol.encodeUnicodeText(sequences.nextUnicodeText(), chunks[i])
                    s.send(DatagramPacket(frame, frame.size, addr, targetPort))
                    if (i + 1 < chunks.size) {
                        Thread.sleep(10L)
                    }
                }
            } catch (e: Exception) {
                Log.v(TAG, "UDP unicode send failed: ${e.message}")
            } finally {
                onComplete?.invoke()
            }
        }
    }

    fun sendClipboard(text: String, autoPaste: Boolean = true): Boolean {
        if (!supportsExtendedText) return false
        val utf8Size = text.toByteArray(Charsets.UTF_8).size
        if (utf8Size > WifiProtocol.MAX_CLIPBOARD_BYTES) {
            sendUnicodeText(text)
            return true
        }
        extHandler.post {
            val s = socket ?: return@post
            val addr = targetAddress ?: return@post
            try {
                val frame = WifiProtocol.encodeClipboard(sequences.nextClipboard(), text, autoPaste)
                s.send(DatagramPacket(frame, frame.size, addr, targetPort))
            } catch (e: Exception) {
                Log.v(TAG, "UDP clipboard send failed: ${e.message}")
            }
        }
        return true
    }

    private fun clearPendingHiResScroll() {
        synchronized(hiResLock) {
            pendingHiResWheel = 0
            pendingHiResPan = 0
            hiResFlushScheduled = false
        }
        extHandler.removeCallbacks(hiResFlushRunnable)
    }

    fun scanHosts(onComplete: ((List<WifiHostModel>) -> Unit)? = null) {
        if (cleaningUp.get()) return
        if (onComplete != null) {
            synchronized(scanCallbacks) { scanCallbacks.add(onComplete) }
        }
        if (!scanning.compareAndSet(false, true)) return
        _isScanning.value = true
        scanExecutor.execute {
            var results: List<WifiHostModel> = emptyList()
            try {
                results = discoverOnce()
            } finally {
                scanning.set(false)
                _isScanning.value = false
                val callbacks = synchronized(scanCallbacks) {
                    val copy = scanCallbacks.toList()
                    scanCallbacks.clear()
                    copy
                }
                for (cb in callbacks) {
                    try {
                        cb(results)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun discoverOnce(): List<WifiHostModel> {
        var scanSocket: DatagramSocket? = null
        val found = LinkedHashMap<String, WifiHostModel>()
        try {
            scanSocket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 150
            }
            val targets = collectBroadcastAddresses()
            val probe = WifiProtocol.encodeDiscover()
            val sendProbe = {
                for (addr in targets) {
                    try {
                        scanSocket.send(DatagramPacket(probe, probe.size, addr, WifiProtocol.DEFAULT_PORT))
                    } catch (_: Exception) {
                    }
                }
            }

            val buf = ByteArray(512)
            val start = System.currentTimeMillis()
            var sentSecond = false
            sendProbe()

            while (!cleaningUp.get()) {
                val elapsed = System.currentTimeMillis() - start
                if (elapsed >= SCAN_TIMEOUT_MS) break
                if (!sentSecond && elapsed >= SCAN_SECOND_BROADCAST_MS) {
                    sentSecond = true
                    sendProbe()
                }
                try {
                    val packet = DatagramPacket(buf, buf.size)
                    scanSocket.receive(packet)
                    val senderIp = packet.address?.hostAddress ?: continue
                    val host = WifiProtocol.decodeDiscoverReply(buf, packet.length, senderIp) ?: continue
                    found["${host.host}:${host.port}"] = host
                    _discoveredHosts.value = found.values.sortedBy { it.name.lowercase() }
                } catch (_: SocketTimeoutException) {
                }
            }
            val sorted = found.values.sortedBy { it.name.lowercase() }
            _discoveredHosts.value = sorted
            return sorted
        } catch (e: Exception) {
            Log.w(TAG, "Wi-Fi scan failed", e)
            return found.values.sortedBy { it.name.lowercase() }
        } finally {
            try {
                scanSocket?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun openAndHandshake(resolved: InetAddress, port: Int, token: Int): Pair<DatagramSocket, PongResult>? {
        val newSocket = DatagramSocket().apply {
            try {
                trafficClass = DSCP_EF_TRAFFIC_CLASS
            } catch (_: Exception) {
            }
            soTimeout = CONNECT_PING_TIMEOUT_MS
        }
        try {
            val byeBytes = WifiProtocol.encodeBye()
            try {
                newSocket.send(DatagramPacket(byeBytes, byeBytes.size, resolved, port))
            } catch (_: Exception) {
            }
            val buf = ByteArray(128)
            for (attempt in 0 until CONNECT_PING_ATTEMPTS) {
                if (token != sessionToken || cleaningUp.get()) {
                    newSocket.close()
                    return null
                }
                val id = pingId.getAndIncrement() and 0xFFFF
                val pingBytes = WifiProtocol.encodePing(id)
                newSocket.send(DatagramPacket(pingBytes, pingBytes.size, resolved, port))

                val deadline = System.currentTimeMillis() + CONNECT_PING_TIMEOUT_MS
                while (System.currentTimeMillis() < deadline && token == sessionToken && !cleaningUp.get()) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        newSocket.receive(packet)
                        val pong = WifiProtocol.decodePong(buf, packet.length) ?: continue
                        if (pong.pingId == id) {
                            return newSocket to pong
                        }
                    } catch (_: SocketTimeoutException) {
                        break
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Wi-Fi handshake failed for ${resolved.hostAddress}:$port", e)
        }
        try {
            newSocket.close()
        } catch (_: Exception) {
        }
        return null
    }

    fun connect(
        host: String,
        port: Int = WifiProtocol.DEFAULT_PORT,
        displayName: String? = null,
        isAutoReconnect: Boolean = false
    ) {
        if (cleaningUp.get()) return
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) {
            _events.tryEmit("Enter a valid IP address or hostname")
            return
        }
        val label = displayName?.takeIf { it.isNotBlank() } ?: cleanHost
        val token = synchronized(this) {
            closeSessionLocked(sendBye = false)
            ++sessionToken
        }
        _connectionState.value = HidConnectionState.Connecting(
            deviceName = label,
            address = "$cleanHost:$port",
            attempt = if (isAutoReconnect) 1 else 0,
            isWifi = true
        )

        ioExecutor.execute {
            var activeSocket: DatagramSocket? = null
            var targetLabel = label
            var targetHost = cleanHost
            var targetPort = port
            var targetAddr: InetAddress? = null
            var matchedPong: PongResult? = null
            var lastError: String? = null

            try {
                val resolved = InetAddress.getByName(cleanHost)
                val handshake = openAndHandshake(resolved, port, token)
                if (handshake != null) {
                    activeSocket = handshake.first
                    matchedPong = handshake.second
                    targetAddr = resolved
                }
            } catch (e: Exception) {
                Log.w(TAG, "Wi-Fi connect failed for $cleanHost:$port", e)
                lastError = e.message ?: "unknown error"
            }

            if (token != sessionToken || cleaningUp.get()) {
                try {
                    activeSocket?.close()
                } catch (_: Exception) {
                }
                return@execute
            }

            // DHCP fallback: if auto-reconnect to the saved IP failed, scan the LAN and reconnect
            // to the matching PC name (or the sole discovered receiver).
            if (matchedPong == null && isAutoReconnect) {
                val discovered = discoverOnce()
                if (token != sessionToken || cleaningUp.get()) return@execute
                val fallback = selectFallbackHost(discovered, displayName)
                if (fallback != null && !(fallback.host == cleanHost && fallback.port == port)) {
                    try {
                        val fallbackAddr = InetAddress.getByName(fallback.host)
                        val handshake = openAndHandshake(fallbackAddr, fallback.port, token)
                        if (handshake != null) {
                            activeSocket = handshake.first
                            matchedPong = handshake.second
                            targetAddr = fallbackAddr
                            targetHost = fallback.host
                            targetPort = fallback.port
                            targetLabel = fallback.name
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Wi-Fi DHCP fallback failed for ${fallback.host}:${fallback.port}", e)
                    }
                }
            }

            if (token != sessionToken || cleaningUp.get()) {
                try {
                    activeSocket?.close()
                } catch (_: Exception) {
                }
                return@execute
            }

            val connectedSocket = activeSocket
            val connectedAddr = targetAddr
            if (matchedPong == null || connectedSocket == null || connectedAddr == null) {
                try {
                    connectedSocket?.close()
                } catch (_: Exception) {
                }
                _connectionState.value = HidConnectionState.ReadyToConnect
                if (!isAutoReconnect) {
                    _events.tryEmit(
                        if (lastError != null) {
                            "Couldn't connect to $cleanHost:$port: $lastError"
                        } else {
                            "Couldn't reach $cleanHost:$port. Check HidRemoteReceiver and Windows Firewall."
                        }
                    )
                }
                return@execute
            }

            try {
                connectedSocket.soTimeout = 500
                synchronized(this) {
                    if (token != sessionToken || cleaningUp.get()) {
                        connectedSocket.close()
                        return@execute
                    }
                    socket = connectedSocket
                    targetAddress = connectedAddr
                    this.targetPort = targetPort
                    sequences.reset()
                    remoteHiResScroll = matchedPong.supportsHiResScroll
                    remoteExtendedText = matchedPong.supportsExtendedText
                    lastPongAtMs = System.currentTimeMillis()
                }
                _capsLockOn.value = matchedPong.capsLockOn
                _connectionState.value = HidConnectionState.Connected(
                    device = null,
                    deviceName = targetLabel,
                    address = "$targetHost:$targetPort",
                    isWifi = true
                )
                sender.releaseAll()
                startLoops(token, connectedSocket, connectedAddr, targetPort)
            } catch (e: Exception) {
                Log.w(TAG, "Wi-Fi finalize failed for $targetHost:$targetPort", e)
                try {
                    connectedSocket.close()
                } catch (_: Exception) {
                }
                if (token == sessionToken) {
                    _connectionState.value = HidConnectionState.ReadyToConnect
                    if (!isAutoReconnect) {
                        _events.tryEmit("Couldn't connect to $targetHost:$targetPort: ${e.message ?: "unknown error"}")
                    }
                }
            }
        }
    }

    private fun startLoops(token: Int, activeSocket: DatagramSocket, addr: InetAddress, port: Int) {
        // RX loop: receives PONG frames for Caps Lock sync and liveness tracking.
        rxExecutor.execute {
            val buf = ByteArray(128)
            while (token == sessionToken && !activeSocket.isClosed && !cleaningUp.get()) {
                try {
                    val packet = DatagramPacket(buf, buf.size)
                    activeSocket.receive(packet)
                    val pong = WifiProtocol.decodePong(buf, packet.length) ?: continue
                    lastPongAtMs = System.currentTimeMillis()
                    remoteHiResScroll = pong.supportsHiResScroll
                    remoteExtendedText = pong.supportsExtendedText
                    _capsLockOn.value = pong.capsLockOn
                } catch (_: SocketTimeoutException) {
                } catch (_: Exception) {
                    break
                }
            }
        }

        // Keepalive TX loop: pings every 2 s and drops the session after 6 s of silence.
        ioExecutor.execute {
            while (token == sessionToken && !activeSocket.isClosed && !cleaningUp.get()) {
                try {
                    Thread.sleep(KEEPALIVE_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    break
                }
                if (token != sessionToken || activeSocket.isClosed || cleaningUp.get()) break
                if (System.currentTimeMillis() - lastPongAtMs > KEEPALIVE_TIMEOUT_MS) {
                    Log.w(TAG, "Wi-Fi keepalive timed out")
                    handleLostConnection(token)
                    return@execute
                }
                try {
                    val ping = WifiProtocol.encodePing(pingId.getAndIncrement() and 0xFFFF)
                    activeSocket.send(DatagramPacket(ping, ping.size, addr, port))
                } catch (_: Exception) {
                    handleLostConnection(token)
                    return@execute
                }
            }
        }
    }

    private fun handleLostConnection(token: Int) {
        val dropped = synchronized(this) {
            if (token != sessionToken) return
            sessionToken++
            closeSessionLocked(sendBye = false)
            true
        }
        if (dropped) {
            sender.releaseAll()
            _capsLockOn.value = false
            _connectionState.value = HidConnectionState.ReadyToConnect
            _events.tryEmit("Lost Wi-Fi connection to receiver")
        }
    }

    fun disconnect() {
        val wasActive = isActive
        if (wasActive) sender.releaseAll()
        synchronized(this) {
            sessionToken++
            closeSessionLocked(sendBye = wasActive)
        }
        _capsLockOn.value = false
        _connectionState.value = HidConnectionState.ReadyToConnect
    }

    private fun closeSessionLocked(sendBye: Boolean) {
        val s = socket
        val addr = targetAddress
        val port = targetPort
        socket = null
        targetAddress = null
        remoteHiResScroll = false
        remoteExtendedText = false
        clearPendingHiResScroll()
        if (sendBye && s != null && addr != null && !s.isClosed) {
            val bye = WifiProtocol.encodeBye()
            ioExecutor.execute {
                try {
                    repeat(2) {
                        s.send(DatagramPacket(bye, bye.size, addr, port))
                    }
                } catch (_: Exception) {
                } finally {
                    try {
                        s.close()
                    } catch (_: Exception) {
                    }
                }
            }
        } else if (s != null) {
            try {
                s.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun collectBroadcastAddresses(): List<InetAddress> {
        val out = LinkedHashSet<InetAddress>()
        try {
            out += InetAddress.getByName("255.255.255.255")
        } catch (_: Exception) {
        }
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                for (ifAddr in iface.interfaceAddresses) {
                    val bcast = ifAddr.broadcast
                    if (bcast is Inet4Address) out += bcast
                }
            }
        } catch (_: Exception) {
        }
        return out.toList()
    }

    fun cleanup() {
        if (!cleaningUp.compareAndSet(false, true)) return
        disconnect()
        sender.shutdown()
        extHandler.removeCallbacksAndMessages(null)
        extThread.quitSafely()
        ioExecutor.shutdownNow()
        scanExecutor.shutdownNow()
        rxExecutor.shutdownNow()
    }
}
