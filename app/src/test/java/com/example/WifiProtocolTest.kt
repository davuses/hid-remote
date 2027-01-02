package com.example

import com.example.hid.HidConstants
import com.example.wifi.WifiHidManager
import com.example.wifi.WifiProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiProtocolTest {

    @Test
    fun `hid report round trips with 16-bit sequence`() {
        val payload = byteArrayOf(0x09, 12, (-5).toByte(), 1, 0)
        val encoded = WifiProtocol.encodeHidReport(0xABCD, 1, payload)
        val decoded = WifiProtocol.decodeHidReport(encoded)
        assertNotNull(decoded)
        assertEquals(0xABCD, decoded!!.seq)
        assertEquals(1.toByte(), decoded.reportId)
        assertArrayEquals(payload, decoded.payload)
    }

    @Test
    fun `discover and discover reply round trip`() {
        val discover = WifiProtocol.encodeDiscover()
        assertTrue(WifiProtocol.hasValidHeader(discover, discover.size, WifiProtocol.TYPE_DISCOVER))
        assertEquals(WifiProtocol.HEADER_SIZE, discover.size)

        val reply = WifiProtocol.encodeDiscoverReply(53535, "LEGION-PC")
        val host = WifiProtocol.decodeDiscoverReply(reply, reply.size, "192.168.10.20")
        assertNotNull(host)
        assertEquals("LEGION-PC", host!!.name)
        assertEquals("192.168.10.20", host.host)
        assertEquals(53535, host.port)
    }

    @Test
    fun `ping and pong round trip including caps lock flag`() {
        val ping = WifiProtocol.encodePing(0x4321)
        assertTrue(WifiProtocol.hasValidHeader(ping, ping.size, WifiProtocol.TYPE_PING))
        assertEquals(6, ping.size)

        val pongOn = WifiProtocol.decodePong(WifiProtocol.encodePong(0x4321, capsLockOn = true))
        assertNotNull(pongOn)
        assertEquals(0x4321, pongOn!!.pingId)
        assertTrue(pongOn.capsLockOn)

        val pongOff = WifiProtocol.decodePong(WifiProtocol.encodePong(7, capsLockOn = false))
        assertNotNull(pongOff)
        assertEquals(7, pongOff!!.pingId)
        assertFalse(pongOff.capsLockOn)
    }

    @Test
    fun `invalid headers and truncated frames are rejected`() {
        assertNull(WifiProtocol.decodeHidReport(byteArrayOf(0x00, 0x52, 0x01, 0x01, 0, 0, 1)))
        assertNull(WifiProtocol.decodeHidReport(byteArrayOf(0x48, 0x52, 0x02, 0x01, 0, 0, 1)))
        assertNull(WifiProtocol.decodeHidReport(byteArrayOf(0x48, 0x52, 0x01, 0x01, 0, 0)))
        assertNull(WifiProtocol.decodeDiscoverReply(byteArrayOf(0x48, 0x52, 0x01, 0x03, 0, 0, 5, 65), senderHost = "1.2.3.4"))
        assertNull(WifiProtocol.decodePong(byteArrayOf(0x48, 0x52, 0x01, 0x05, 1, 2)))
        assertTrue(WifiProtocol.hasValidHeader(WifiProtocol.encodeBye(), WifiProtocol.HEADER_SIZE, WifiProtocol.TYPE_BYE))
    }

    @Test
    fun `discover reply falls back to sender host when name is blank`() {
        val reply = WifiProtocol.encodeDiscoverReply(53535, "   ")
        val host = WifiProtocol.decodeDiscoverReply(reply, reply.size, "192.168.10.20")
        assertNotNull(host)
        assertEquals("192.168.10.20", host!!.name)
    }

    @Test
    fun `parseHostPort handles ipv4, host port, ipv6, and invalid inputs`() {
        assertEquals("192.168.1.5" to 53535, WifiProtocol.parseHostPort("192.168.1.5"))
        assertEquals("192.168.1.5" to 5000, WifiProtocol.parseHostPort(" 192.168.1.5:5000 "))
        assertEquals("legion.local" to 53535, WifiProtocol.parseHostPort("legion.local"))
        assertEquals("::1" to 12345, WifiProtocol.parseHostPort("[::1]:12345"))
        assertEquals("::1" to 53535, WifiProtocol.parseHostPort("::1"))

        assertNull(WifiProtocol.parseHostPort(""))
        assertNull(WifiProtocol.parseHostPort("   "))
        assertNull(WifiProtocol.parseHostPort("192.168.1.5:0"))
        assertNull(WifiProtocol.parseHostPort("192.168.1.5:99999"))
        assertNull(WifiProtocol.parseHostPort("192.168.1.5:abc"))
        assertNull(WifiProtocol.parseHostPort("192.168.1.5 bad"))
        assertNull(WifiProtocol.parseHostPort("[::1"))
    }

    @Test
    fun `sequence counters are independent per report type and reset cleanly`() {
        val counters = WifiHidManager.SequenceCounters()

        for (expected in 0 until 40_000) {
            assertEquals(expected and 0xFFFF, counters.next(HidConstants.REPORT_ID_MOUSE))
        }
        assertEquals(0, counters.next(HidConstants.REPORT_ID_KEYBOARD))
        assertEquals(1, counters.next(HidConstants.REPORT_ID_KEYBOARD))
        assertEquals(0, counters.next(HidConstants.REPORT_ID_CONSUMER))
        assertEquals(1, counters.next(HidConstants.REPORT_ID_CONSUMER))

        counters.reset()
        assertEquals(0, counters.next(HidConstants.REPORT_ID_MOUSE))
        assertEquals(0, counters.next(HidConstants.REPORT_ID_KEYBOARD))
        assertEquals(0, counters.next(HidConstants.REPORT_ID_CONSUMER))
        assertEquals(0, counters.nextHiResScroll())
        assertEquals(0, counters.nextUnicodeText())
        assertEquals(0, counters.nextClipboard())

        assertEquals(1, counters.nextHiResScroll())
        assertEquals(1, counters.nextUnicodeText())
        assertEquals(1, counters.nextClipboard())
        assertEquals(1, counters.next(HidConstants.REPORT_ID_MOUSE))
    }

    @Test
    fun `pong capability flags round trip and default false for legacy flags`() {
        val modern = WifiProtocol.decodePong(
            WifiProtocol.encodePong(0x1111, capsLockOn = true, supportsHiResScroll = true, supportsExtendedText = true)
        )
        assertNotNull(modern)
        assertTrue(modern!!.capsLockOn)
        assertTrue(modern.supportsHiResScroll)
        assertTrue(modern.supportsExtendedText)

        val legacy = WifiProtocol.decodePong(WifiProtocol.encodePong(0x2222, capsLockOn = true))
        assertNotNull(legacy)
        assertTrue(legacy!!.capsLockOn)
        assertFalse(legacy.supportsHiResScroll)
        assertFalse(legacy.supportsExtendedText)
    }

    @Test
    fun `hi-res scroll encodes signed 16-bit deltas and clamps overflow`() {
        val decoded = WifiProtocol.decodeHiResScroll(WifiProtocol.encodeHiResScroll(0x1234, -45, 30))
        assertNotNull(decoded)
        assertEquals(0x1234, decoded!!.seq)
        assertEquals(-45, decoded.wheelDelta)
        assertEquals(30, decoded.panDelta)

        val clamped = WifiProtocol.decodeHiResScroll(WifiProtocol.encodeHiResScroll(9, -50_000, 50_000))
        assertNotNull(clamped)
        assertEquals(Short.MIN_VALUE.toInt(), clamped!!.wheelDelta)
        assertEquals(Short.MAX_VALUE.toInt(), clamped.panDelta)

        assertNull(WifiProtocol.decodeHiResScroll(byteArrayOf(0x48, 0x52, 0x01, 0x07, 0, 0, 0, 0)))
    }

    @Test
    fun `unicode text and clipboard round trip with CJK and emoji`() {
        val sample = "Hi 你好\n\b🚀"
        val uni = WifiProtocol.decodeUnicodeText(WifiProtocol.encodeUnicodeText(7, sample))
        assertNotNull(uni)
        assertEquals(7, uni!!.seq)
        assertEquals(sample, uni.text)

        val clipPaste = WifiProtocol.decodeClipboard(WifiProtocol.encodeClipboard(8, sample, autoPaste = true))
        assertNotNull(clipPaste)
        assertEquals(8, clipPaste!!.seq)
        assertTrue(clipPaste.autoPaste)
        assertEquals(sample, clipPaste.text)

        val clipOnly = WifiProtocol.decodeClipboard(WifiProtocol.encodeClipboard(9, "plain", autoPaste = false))
        assertNotNull(clipOnly)
        assertFalse(clipOnly!!.autoPaste)
        assertEquals("plain", clipOnly.text)

        assertNull(WifiProtocol.decodeUnicodeText(byteArrayOf(0x48, 0x52, 0x01, 0x08, 0, 0, 5, 0, 65)))
        assertNull(WifiProtocol.decodeClipboard(byteArrayOf(0x48, 0x52, 0x01, 0x09, 0, 0, 1, 5, 0, 65)))
    }

    @Test
    fun `chunkUtf8Text never splits surrogate pairs or multi-byte characters`() {
        val text = "A你好🚀B你好🚀C"
        val chunks = WifiProtocol.chunkUtf8Text(text, maxBytes = 6)
        assertTrue("Expected multiple chunks, got $chunks", chunks.size > 1)
        assertEquals(text, chunks.joinToString(""))
        for (chunk in chunks) {
            val bytes = chunk.toByteArray(Charsets.UTF_8)
            assertTrue("Chunk exceeded maxBytes: ${bytes.size}", bytes.size <= 6)
            assertFalse("Chunk must not end with high surrogate", Character.isHighSurrogate(chunk.last()))
            assertFalse("Chunk must not start with low surrogate", Character.isLowSurrogate(chunk.first()))
        }
    }
}
