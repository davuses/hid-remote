package com.example.wifi

import java.nio.charset.StandardCharsets

data class WifiHostModel(
    val name: String,
    val host: String,
    val port: Int = WifiProtocol.DEFAULT_PORT
)

data class PongResult(
    val pingId: Int,
    val capsLockOn: Boolean,
    val supportsHiResScroll: Boolean = false,
    val supportsExtendedText: Boolean = false
)

data class DecodedReport(
    val seq: Int,
    val reportId: Byte,
    val payload: ByteArray
)

data class DecodedHiResScroll(
    val seq: Int,
    val wheelDelta: Int,
    val panDelta: Int
)

data class DecodedUnicodeText(
    val seq: Int,
    val text: String
)

data class DecodedClipboard(
    val seq: Int,
    val autoPaste: Boolean,
    val text: String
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
    const val TYPE_HIRES_SCROLL: Byte = 0x07
    const val TYPE_UNICODE_TEXT: Byte = 0x08
    const val TYPE_CLIPBOARD: Byte = 0x09

    const val FLAG_CAPS_LOCK: Int = 0x01
    const val FLAG_HIRES_SCROLL: Int = 0x02
    const val FLAG_EXTENDED_TEXT: Int = 0x04
    const val FLAG_CLIPBOARD_PASTE: Int = 0x01
    const val HEADER_SIZE: Int = 4
    const val DEFAULT_PORT: Int = 53535
    const val MAX_UNICODE_CHUNK_BYTES: Int = 1024
    const val MAX_CLIPBOARD_BYTES: Int = 1300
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

    fun encodePong(
        pingId: Int,
        capsLockOn: Boolean,
        supportsHiResScroll: Boolean = false,
        supportsExtendedText: Boolean = false
    ): ByteArray {
        val out = ByteArray(HEADER_SIZE + 3)
        writeHeader(out, TYPE_PONG)
        out[4] = (pingId and 0xFF).toByte()
        out[5] = ((pingId ushr 8) and 0xFF).toByte()
        var flags = 0
        if (capsLockOn) flags = flags or FLAG_CAPS_LOCK
        if (supportsHiResScroll) flags = flags or FLAG_HIRES_SCROLL
        if (supportsExtendedText) flags = flags or FLAG_EXTENDED_TEXT
        out[6] = flags.toByte()
        return out
    }

    fun decodePong(data: ByteArray, length: Int = data.size): PongResult? {
        if (!hasValidHeader(data, length, TYPE_PONG) || length < 7) return null
        val pingId = (data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8)
        val flags = data[6].toInt() and 0xFF
        return PongResult(
            pingId = pingId,
            capsLockOn = (flags and FLAG_CAPS_LOCK) != 0,
            supportsHiResScroll = (flags and FLAG_HIRES_SCROLL) != 0,
            supportsExtendedText = (flags and FLAG_EXTENDED_TEXT) != 0
        )
    }

    fun encodeHiResScroll(seq: Int, wheelDelta: Int, panDelta: Int): ByteArray {
        val w = wheelDelta.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        val p = panDelta.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        val out = ByteArray(HEADER_SIZE + 6)
        writeHeader(out, TYPE_HIRES_SCROLL)
        out[4] = (seq and 0xFF).toByte()
        out[5] = ((seq ushr 8) and 0xFF).toByte()
        out[6] = (w and 0xFF).toByte()
        out[7] = ((w ushr 8) and 0xFF).toByte()
        out[8] = (p and 0xFF).toByte()
        out[9] = ((p ushr 8) and 0xFF).toByte()
        return out
    }

    fun decodeHiResScroll(data: ByteArray, length: Int = data.size): DecodedHiResScroll? {
        if (!hasValidHeader(data, length, TYPE_HIRES_SCROLL) || length < 10) return null
        val seq = (data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8)
        val wheel = ((data[6].toInt() and 0xFF) or ((data[7].toInt() and 0xFF) shl 8)).toShort().toInt()
        val pan = ((data[8].toInt() and 0xFF) or ((data[9].toInt() and 0xFF) shl 8)).toShort().toInt()
        return DecodedHiResScroll(seq, wheel, pan)
    }

    fun encodeUnicodeText(seq: Int, text: String): ByteArray {
        val raw = text.toByteArray(StandardCharsets.UTF_8)
        val bytes = if (raw.size > MAX_UNICODE_CHUNK_BYTES) {
            chunkUtf8Text(text, MAX_UNICODE_CHUNK_BYTES).firstOrNull()?.toByteArray(StandardCharsets.UTF_8) ?: ByteArray(0)
        } else {
            raw
        }
        val out = ByteArray(HEADER_SIZE + 4 + bytes.size)
        writeHeader(out, TYPE_UNICODE_TEXT)
        out[4] = (seq and 0xFF).toByte()
        out[5] = ((seq ushr 8) and 0xFF).toByte()
        out[6] = (bytes.size and 0xFF).toByte()
        out[7] = ((bytes.size ushr 8) and 0xFF).toByte()
        bytes.copyInto(out, destinationOffset = 8)
        return out
    }

    fun decodeUnicodeText(data: ByteArray, length: Int = data.size): DecodedUnicodeText? {
        if (!hasValidHeader(data, length, TYPE_UNICODE_TEXT) || length < 8) return null
        val seq = (data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8)
        val byteLen = (data[6].toInt() and 0xFF) or ((data[7].toInt() and 0xFF) shl 8)
        if (length < 8 + byteLen) return null
        val text = String(data, 8, byteLen, StandardCharsets.UTF_8)
        return DecodedUnicodeText(seq, text)
    }

    fun encodeClipboard(seq: Int, text: String, autoPaste: Boolean): ByteArray {
        val raw = text.toByteArray(StandardCharsets.UTF_8)
        val bytes = if (raw.size > MAX_CLIPBOARD_BYTES) {
            chunkUtf8Text(text, MAX_CLIPBOARD_BYTES).firstOrNull()?.toByteArray(StandardCharsets.UTF_8) ?: ByteArray(0)
        } else {
            raw
        }
        val out = ByteArray(HEADER_SIZE + 5 + bytes.size)
        writeHeader(out, TYPE_CLIPBOARD)
        out[4] = (seq and 0xFF).toByte()
        out[5] = ((seq ushr 8) and 0xFF).toByte()
        out[6] = (if (autoPaste) FLAG_CLIPBOARD_PASTE else 0).toByte()
        out[7] = (bytes.size and 0xFF).toByte()
        out[8] = ((bytes.size ushr 8) and 0xFF).toByte()
        bytes.copyInto(out, destinationOffset = 9)
        return out
    }

    fun decodeClipboard(data: ByteArray, length: Int = data.size): DecodedClipboard? {
        if (!hasValidHeader(data, length, TYPE_CLIPBOARD) || length < 9) return null
        val seq = (data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8)
        val flags = data[6].toInt() and 0xFF
        val byteLen = (data[7].toInt() and 0xFF) or ((data[8].toInt() and 0xFF) shl 8)
        if (length < 9 + byteLen) return null
        val text = String(data, 9, byteLen, StandardCharsets.UTF_8)
        return DecodedClipboard(seq, (flags and FLAG_CLIPBOARD_PASTE) != 0, text)
    }

    /**
     * Splits [text] on Unicode code-point boundaries so every chunk's UTF-8 encoding fits within
     * [maxBytes] without ever cutting a surrogate pair or multi-byte UTF-8 sequence.
     */
    fun chunkUtf8Text(text: String, maxBytes: Int = MAX_UNICODE_CHUNK_BYTES): List<String> {
        if (text.isEmpty() || maxBytes <= 0) return emptyList()
        val chunks = mutableListOf<String>()
        val sb = StringBuilder()
        var currentBytes = 0
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            val charCount = Character.charCount(cp)
            val cpBytes = when {
                cp <= 0x7F -> 1
                cp <= 0x7FF -> 2
                cp <= 0xFFFF -> 3
                else -> 4
            }
            if (currentBytes + cpBytes > maxBytes && sb.isNotEmpty()) {
                chunks += sb.toString()
                sb.setLength(0)
                currentBytes = 0
            }
            sb.append(text, i, i + charCount)
            currentBytes += cpBytes
            i += charCount
        }
        if (sb.isNotEmpty()) chunks += sb.toString()
        return chunks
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
