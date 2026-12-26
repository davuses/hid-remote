package com.example.wifi

import java.nio.charset.StandardCharsets

data class WifiHostModel(
    val name: String,
    val host: String,
    val port: Int = WifiProtocol.DEFAULT_PORT
)

data class PongResult(
    val pingId: Int,
    val capsLockOn: Boolean
)

data class DecodedReport(
    val seq: Int,
    val reportId: Byte,
    val payload: ByteArray
)

/**
 * Compact binary UDP protocol for low-latency LAN HID transport.
 *
 * All packets start with the 4-byte header: `[0x48 ('H'), 0x52 ('R'), 0x01 (version), type]`.
 */
object WifiProtocol {
    const val MAGIC_0: Byte = 0x48 // 'H'
    const val MAGIC_1: Byte = 0x52 // 'R'
    const val VERSION: Byte = 0x01

    const val TYPE_HID_REPORT: Byte = 0x01
    const val TYPE_DISCOVER: Byte = 0x02
    const val TYPE_DISCOVER_REPLY: Byte = 0x03
    const val TYPE_PING: Byte = 0x04
    const val TYPE_PONG: Byte = 0x05
    const val TYPE_BYE: Byte = 0x06

    const val FLAG_CAPS_LOCK: Int = 0x01
    const val HEADER_SIZE: Int = 4
    const val DEFAULT_PORT: Int = 53535
    private const val MAX_NAME_BYTES: Int = 255

    fun encodeHidReport(seq: Int, reportId: Byte, payload: ByteArray): ByteArray {
        val out = ByteArray(HEADER_SIZE + 3 + payload.size)
        writeHeader(out, TYPE_HID_REPORT)
        out[4] = (seq and 0xFF).toByte()
        out[5] = ((seq ushr 8) and 0xFF).toByte()
        out[6] = reportId
        payload.copyInto(out, destinationOffset = 7)
        return out
    }

    fun decodeHidReport(data: ByteArray, length: Int = data.size): DecodedReport? {
        if (!hasValidHeader(data, length, TYPE_HID_REPORT) || length < 7) return null
        val seq = (data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8)
        val reportId = data[6]
        val payload = data.copyOfRange(7, length)
        return DecodedReport(seq, reportId, payload)
    }

    fun encodeDiscover(): ByteArray = ByteArray(HEADER_SIZE).also { writeHeader(it, TYPE_DISCOVER) }

    fun encodeDiscoverReply(port: Int, name: String): ByteArray {
        val nameBytes = name.toByteArray(StandardCharsets.UTF_8).let {
            if (it.size > MAX_NAME_BYTES) it.copyOf(MAX_NAME_BYTES) else it
        }
        val out = ByteArray(HEADER_SIZE + 3 + nameBytes.size)
        writeHeader(out, TYPE_DISCOVER_REPLY)
        out[4] = (port and 0xFF).toByte()
        out[5] = ((port ushr 8) and 0xFF).toByte()
        out[6] = nameBytes.size.toByte()
        nameBytes.copyInto(out, destinationOffset = 7)
        return out
    }

    fun decodeDiscoverReply(
        data: ByteArray,
        length: Int = data.size,
        senderHost: String
    ): WifiHostModel? {
        if (!hasValidHeader(data, length, TYPE_DISCOVER_REPLY) || length < 7) return null
        val port = (data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8)
        if (port !in 1..65535) return null
        val nameLen = data[6].toInt() and 0xFF
        if (length < 7 + nameLen) return null
        val rawName = String(data, 7, nameLen, StandardCharsets.UTF_8).trim()
        val host = senderHost.trim()
        if (host.isEmpty()) return null
        return WifiHostModel(name = rawName.ifEmpty { host }, host = host, port = port)
    }

    fun encodePing(pingId: Int): ByteArray {
        val out = ByteArray(HEADER_SIZE + 2)
        writeHeader(out, TYPE_PING)
        out[4] = (pingId and 0xFF).toByte()
        out[5] = ((pingId ushr 8) and 0xFF).toByte()
        return out
    }

    fun encodePong(pingId: Int, capsLockOn: Boolean): ByteArray {
        val out = ByteArray(HEADER_SIZE + 3)
        writeHeader(out, TYPE_PONG)
        out[4] = (pingId and 0xFF).toByte()
        out[5] = ((pingId ushr 8) and 0xFF).toByte()
        out[6] = (if (capsLockOn) FLAG_CAPS_LOCK else 0).toByte()
        return out
    }

    fun decodePong(data: ByteArray, length: Int = data.size): PongResult? {
        if (!hasValidHeader(data, length, TYPE_PONG) || length < 7) return null
        val pingId = (data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8)
        val capsLockOn = (data[6].toInt() and FLAG_CAPS_LOCK) != 0
        return PongResult(pingId, capsLockOn)
    }

    fun encodeBye(): ByteArray = ByteArray(HEADER_SIZE).also { writeHeader(it, TYPE_BYE) }

    fun hasValidHeader(data: ByteArray, length: Int, expectedType: Byte): Boolean =
        length >= HEADER_SIZE &&
            data.size >= length &&
            data[0] == MAGIC_0 &&
            data[1] == MAGIC_1 &&
            data[2] == VERSION &&
            data[3] == expectedType

    /**
     * Parses `host`, `host:port`, or `[ipv6]:port` into `(host, port)`.
     * Returns null when the input is blank, contains whitespace, or specifies an invalid port.
     */
    fun parseHostPort(input: String, defaultPort: Int = DEFAULT_PORT): Pair<String, Int>? {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
        if (defaultPort !in 1..65535) return null

        val host: String
        val port: Int
        if (trimmed.startsWith("[")) {
            val closeIdx = trimmed.indexOf(']')
            if (closeIdx <= 1) return null
            host = trimmed.substring(1, closeIdx)
            val rest = trimmed.substring(closeIdx + 1)
            port = if (rest.isEmpty()) {
                defaultPort
            } else if (rest.startsWith(":")) {
                rest.substring(1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            } else {
                return null
            }
        } else {
            val firstColon = trimmed.indexOf(':')
            val lastColon = trimmed.lastIndexOf(':')
            if (firstColon >= 0 && firstColon == lastColon) {
                host = trimmed.substring(0, firstColon).trim()
                val portStr = trimmed.substring(firstColon + 1).trim()
                port = portStr.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            } else if (firstColon < 0) {
                host = trimmed
                port = defaultPort
            } else {
                // Bare IPv6 address without brackets
                host = trimmed
                port = defaultPort
            }
        }
        if (host.isEmpty()) return null
        return host to port
    }

    private fun writeHeader(buf: ByteArray, type: Byte) {
        buf[0] = MAGIC_0
        buf[1] = MAGIC_1
        buf[2] = VERSION
        buf[3] = type
    }
}
