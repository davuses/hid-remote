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
    }
}
