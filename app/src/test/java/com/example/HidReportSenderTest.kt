package com.example

import android.os.Looper
import android.os.SystemClock
import com.example.hid.HidConstants
import com.example.hid.HidMouseButtons
import com.example.hid.HidReportSender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HidReportSenderTest {

    private data class RecordedReport(
        val timeMs: Long,
        val reportId: Byte,
        val buttons: Int,
        val dx: Int,
        val dy: Int
    )

    private class FakeTransport(
        private val onSend: ((Byte, ByteArray) -> Boolean)? = null
    ) : HidReportSender.Transport {
        val reports = mutableListOf<RecordedReport>()
        override fun isReady(): Boolean = true

        override fun send(reportId: Byte, data: ByteArray): Boolean {
            val accepted = onSend?.invoke(reportId, data) ?: true
            if (accepted) {
                val buttons = if (reportId == HidConstants.REPORT_ID_MOUSE) data[0].toInt() and 0x1F else 0
                val dx = if (reportId == HidConstants.REPORT_ID_MOUSE) data[1].toInt() else 0
                val dy = if (reportId == HidConstants.REPORT_ID_MOUSE) data[2].toInt() else 0
                reports += RecordedReport(SystemClock.uptimeMillis(), reportId, buttons, dx, dy)
            }
            return accepted
        }
    }

    private fun advance(ms: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    }

    @Test
    fun `strict pacing and re-entrant move never emit closer than MOTION_INTERVAL_MS`() {
        var sender: HidReportSender? = null
        var reentrantInjected = false
        val transport = FakeTransport { _, _ ->
            if (!reentrantInjected) {
                reentrantInjected = true
                sender?.move(5, 0)
            }
            true
        }
        sender = HidReportSender(transport, Looper.getMainLooper())

        var expectedDx = 5 // from the single re-entrant move
        repeat(10) {
            sender.move(3, 0)
            expectedDx += 3
            advance(2)
        }
        advance(60)
        sender.shutdown()

        assertTrue("Expected multiple reports, got ${transport.reports.size}", transport.reports.size >= 2)
        for (i in 1 until transport.reports.size) {
            val gap = transport.reports[i].timeMs - transport.reports[i - 1].timeMs
            assertTrue(
                "Reports ${i - 1} and $i emitted too close: ${gap}ms < ${HidReportSender.MOTION_INTERVAL_MS}ms",
                gap >= HidReportSender.MOTION_INTERVAL_MS
            )
        }
        assertEquals(expectedDx, transport.reports.sumOf { it.dx })
    }

    @Test
    fun `large motion splits into one packet per tick preserving exact total`() {
        val transport = FakeTransport()
        val sender = HidReportSender(transport, Looper.getMainLooper())

        sender.move(300, 150)
        advance(0)
        assertEquals(1, transport.reports.size)

        advance(HidReportSender.MOTION_INTERVAL_MS)
        assertEquals(2, transport.reports.size)

        advance(HidReportSender.MOTION_INTERVAL_MS)
        assertEquals(3, transport.reports.size)

        advance(HidReportSender.MOTION_INTERVAL_MS * 2)
        sender.shutdown()

        assertEquals(3, transport.reports.size)
        for (r in transport.reports) {
            assertTrue("dx out of bounds: ${r.dx}", abs(r.dx) <= 127)
            assertTrue("dy out of bounds: ${r.dy}", abs(r.dy) <= 127)
        }
        assertEquals(300, transport.reports.sumOf { it.dx })
        assertEquals(150, transport.reports.sumOf { it.dy })
    }

    @Test
    fun `rejected motion does not retry synchronously, backs off, and coalesces`() {
        var rejectNext = true
        var sendAttempts = 0
        val transport = FakeTransport { _, _ ->
            sendAttempts++
            if (rejectNext) {
                rejectNext = false
                false
            } else {
                true
            }
        }
        val sender = HidReportSender(transport, Looper.getMainLooper())

        sender.move(10, -4)
        advance(0)
        // Must attempt exactly once (no synchronous retry loop)
        assertEquals(1, sendAttempts)
        assertEquals(0, transport.reports.size)

        // Coalesce another move while waiting during backoff
        sender.move(6, 2)
        // Base interval must NOT yet fire because backoff widened the interval
        advance(HidReportSender.MOTION_INTERVAL_MS)
        assertEquals(1, sendAttempts)
        assertEquals(0, transport.reports.size)

        // Advancing through the backoff step delivers the coalesced delta
        advance(10)
        sender.shutdown()

        assertEquals(2, sendAttempts)
        assertEquals(1, transport.reports.size)
        assertEquals(16, transport.reports[0].dx)
        assertEquals(-2, transport.reports[0].dy)
    }

    @Test
    fun `custom transport motionIntervalMs paces at 4 ms for Wi-Fi mode`() {
        val reports = mutableListOf<Long>()
        val transport = object : HidReportSender.Transport {
            override val motionIntervalMs: Long = 4L
            override fun isReady(): Boolean = true
            override fun send(reportId: Byte, data: ByteArray): Boolean {
                reports += SystemClock.uptimeMillis()
                return true
            }
        }
        val sender = HidReportSender(transport, Looper.getMainLooper())

        repeat(6) {
            sender.move(2, 0)
            advance(1)
        }
        advance(20)
        sender.shutdown()

        assertTrue("Expected at least 3 reports, got ${reports.size}", reports.size >= 3)
        for (i in 1 until reports.size) {
            val gap = reports[i] - reports[i - 1]
            assertTrue("Reports emitted too close: ${gap}ms < 4ms", gap >= 4L)
        }
        assertTrue("Expected fast pacing (<= 6ms gaps), got $reports", (reports[1] - reports[0]) <= 6L)
    }

    @Test
    fun `pending motion flushes before click`() {
        val transport = FakeTransport()
        val sender = HidReportSender(transport, Looper.getMainLooper())

        // Establish a recent send time so subsequent motion waits in pending queue
        sender.move(1, 0)
        advance(0)
        assertEquals(1, transport.reports.size)

        sender.move(12, 5)
        sender.click(HidMouseButtons.LEFT.toInt())
        advance(0)
        advance(40)
        sender.shutdown()

        assertTrue("Expected at least 3 reports, got ${transport.reports.size}", transport.reports.size >= 3)
        val flushedMotionIndex = transport.reports.indexOfFirst { it.dx == 12 && it.dy == 5 }
        val firstClickIndex = transport.reports.indexOfFirst { it.buttons == HidMouseButtons.LEFT.toInt() }
        assertTrue("Flushed motion not found: ${transport.reports}", flushedMotionIndex >= 0)
        assertTrue("Click report not found: ${transport.reports}", firstClickIndex >= 0)
        assertTrue(
            "Expected motion ($flushedMotionIndex) before click ($firstClickIndex)",
            flushedMotionIndex < firstClickIndex
        )
    }

    @Test
    fun `motion immediately after setHeldButtons is sent with button held down`() {
        val transport = FakeTransport()
        val sender = HidReportSender(transport, Looper.getMainLooper())
        val left = HidMouseButtons.LEFT.toInt()

        sender.setHeldButtons(left)
        sender.move(15, 0)
        advance(0)
        advance(40)
        sender.shutdown()

        assertTrue("Expected at least 2 reports, got ${transport.reports}", transport.reports.size >= 2)
        val buttonDown = transport.reports[0]
        assertEquals(left, buttonDown.buttons)
        assertEquals(0, buttonDown.dx)

        val motion = transport.reports.firstOrNull { it.dx == 15 }
        assertTrue("Expected dx=15 motion report, got ${transport.reports}", motion != null)
        assertEquals("Motion after setHeldButtons must carry held button", left, motion!!.buttons)
    }

    @Test
    fun `motion before during and after setHeldButtons preserves strict causal ordering`() {
        val transport = FakeTransport()
        val sender = HidReportSender(transport, Looper.getMainLooper())
        val left = HidMouseButtons.LEFT.toInt()

        sender.move(1, 0)
        advance(0)

        sender.move(4, 0)
        sender.setHeldButtons(left)
        sender.move(15, 0)
        sender.setHeldButtons(0)
        sender.move(3, 0)
        advance(60)
        sender.shutdown()

        val preIdx = transport.reports.indexOfFirst { it.buttons == 0 && it.dx == 4 }
        val downIdx = transport.reports.indexOfFirst { it.buttons == left && it.dx == 0 }
        val dragIdx = transport.reports.indexOfFirst { it.buttons == left && it.dx == 15 }
        val upIdx = transport.reports.indexOfFirst { it.buttons == 0 && it.dx == 0 }
        val postIdx = transport.reports.indexOfFirst { it.buttons == 0 && it.dx == 3 }

        assertTrue("Missing expected report in ${transport.reports}", listOf(preIdx, downIdx, dragIdx, upIdx, postIdx).all { it >= 0 })
        assertTrue(
            "Ordering broken ($preIdx, $downIdx, $dragIdx, $upIdx, $postIdx) in ${transport.reports}",
            preIdx < downIdx && downIdx < dragIdx && dragIdx < upIdx && upIdx < postIdx
        )
    }
}
