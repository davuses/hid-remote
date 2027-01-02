package com.example

import android.view.KeyEvent
import com.example.input.VolumeButtonNavigator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeButtonNavigatorTest {

    private class FakeScheduler {
        private class Task(val triggerAtMs: Long, val action: () -> Unit)

        private var nowMs = 0L
        private val tasks = mutableListOf<Task>()
        val scheduledActions = mutableListOf<() -> Unit>()

        val pendingCount: Int get() = tasks.size

        fun schedule(delayMs: Long, action: () -> Unit): Any {
            scheduledActions += action
            return Task(nowMs + delayMs, action).also { tasks += it }
        }

        fun cancel(token: Any?) {
            if (token != null) tasks.removeAll { it === token }
        }

        fun advanceBy(ms: Long) {
            nowMs += ms
            while (true) {
                val next = tasks.filter { it.triggerAtMs <= nowMs }.minByOrNull { it.triggerAtMs } ?: break
                tasks.remove(next)
                next.action()
            }
        }
    }

    private sealed class NavEvent {
        data class Short(val forward: Boolean) : NavEvent()
        data class Side(val forward: Boolean, val pressed: Boolean) : NavEvent()
    }

    private fun createNavigator(
        scheduler: FakeScheduler,
        events: MutableList<NavEvent>
    ) = VolumeButtonNavigator(
        onShortPress = { forward -> events += NavEvent.Short(forward) },
        onLongPressSideButton = { forward, pressed -> events += NavEvent.Side(forward, pressed) },
        scheduleLongPress = { delayMs, action -> scheduler.schedule(delayMs, action) },
        cancelScheduled = { token -> scheduler.cancel(token) }
    )

    @Test
    fun `short press maps volume up to left and volume down to right`() {
        val scheduler = FakeScheduler()
        val events = mutableListOf<NavEvent>()
        val navigator = createNavigator(scheduler, events)

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        assertEquals(1, scheduler.pendingCount)
        scheduler.advanceBy(VolumeButtonNavigator.DEFAULT_LONG_PRESS_TIMEOUT_MS - 1)
        assertTrue(events.isEmpty())
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))
        assertEquals(0, scheduler.pendingCount)

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        assertEquals(1, scheduler.pendingCount)
        scheduler.advanceBy(100)
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))
        assertEquals(0, scheduler.pendingCount)

        assertEquals(
            listOf(NavEvent.Short(false), NavEvent.Short(true)),
            events
        )
    }

    @Test
    fun `long press maps volume up to back and volume down to forward`() {
        val scheduler = FakeScheduler()
        val events = mutableListOf<NavEvent>()
        val navigator = createNavigator(scheduler, events)

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        scheduler.advanceBy(VolumeButtonNavigator.DEFAULT_LONG_PRESS_TIMEOUT_MS)
        assertEquals(listOf(NavEvent.Side(false, true)), events)
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        scheduler.advanceBy(VolumeButtonNavigator.DEFAULT_LONG_PRESS_TIMEOUT_MS)
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))

        assertEquals(
            listOf(
                NavEvent.Side(false, true),
                NavEvent.Side(false, false),
                NavEvent.Side(true, true),
                NavEvent.Side(true, false)
            ),
            events
        )
    }

    @Test
    fun `key repeats are consumed without duplicate presses or timer reset`() {
        val scheduler = FakeScheduler()
        val events = mutableListOf<NavEvent>()
        val navigator = createNavigator(scheduler, events)

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        scheduler.advanceBy(200)
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 1, enabled = true, connected = true))
        assertEquals(1, scheduler.pendingCount)
        scheduler.advanceBy(150)
        assertEquals(listOf(NavEvent.Side(false, true)), events)

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 2, enabled = true, connected = true))
        assertEquals(0, scheduler.pendingCount)
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))

        assertEquals(
            listOf(NavEvent.Side(false, true), NavEvent.Side(false, false)),
            events
        )
    }

    @Test
    fun `disabled or disconnected passes volume keys through without scheduling or emitting`() {
        val scheduler = FakeScheduler()
        val events = mutableListOf<NavEvent>()
        val navigator = createNavigator(scheduler, events)

        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, enabled = false, connected = true))
        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_UP, 0, enabled = false, connected = true))
        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = false))
        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_UP, 0, enabled = true, connected = false))

        assertEquals(0, scheduler.pendingCount)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `unrelated keys and unsupported actions are ignored`() {
        val scheduler = FakeScheduler()
        val events = mutableListOf<NavEvent>()
        val navigator = createNavigator(scheduler, events)

        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_MULTIPLE, 0, enabled = true, connected = true))

        assertEquals(0, scheduler.pendingCount)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `canceled action up skips short press but still releases long press`() {
        val scheduler = FakeScheduler()
        val events = mutableListOf<NavEvent>()
        val navigator = createNavigator(scheduler, events)

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_UP, 0, enabled = true, connected = true, canceled = true))
        assertEquals(0, scheduler.pendingCount)
        assertTrue(events.isEmpty())

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        scheduler.advanceBy(VolumeButtonNavigator.DEFAULT_LONG_PRESS_TIMEOUT_MS)
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_UP, 0, enabled = true, connected = true, canceled = true))

        assertEquals(
            listOf(NavEvent.Side(true, true), NavEvent.Side(true, false)),
            events
        )
    }

    @Test
    fun `releaseAll cancels pending press and releases long held buttons once`() {
        val scheduler = FakeScheduler()
        val events = mutableListOf<NavEvent>()
        val navigator = createNavigator(scheduler, events)

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        scheduler.advanceBy(VolumeButtonNavigator.DEFAULT_LONG_PRESS_TIMEOUT_MS)
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        assertEquals(1, scheduler.pendingCount)

        navigator.releaseAll()
        navigator.releaseAll()

        assertEquals(0, scheduler.pendingCount)
        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))
        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))

        assertEquals(
            listOf(NavEvent.Side(false, true), NavEvent.Side(false, false)),
            events
        )
    }

    @Test
    fun `clearHeldStateOnly cancels timers and prevents stale releases after disconnect`() {
        val scheduler = FakeScheduler()
        val events = mutableListOf<NavEvent>()
        val navigator = createNavigator(scheduler, events)

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        scheduler.advanceBy(VolumeButtonNavigator.DEFAULT_LONG_PRESS_TIMEOUT_MS)
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        assertEquals(1, scheduler.pendingCount)

        navigator.clearHeldStateOnly()

        assertEquals(0, scheduler.pendingCount)
        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))
        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))
        navigator.releaseAll()

        assertEquals(listOf(NavEvent.Side(false, true)), events)
    }

    @Test
    fun `simultaneous volume up long press and volume down short press are tracked independently`() {
        val scheduler = FakeScheduler()
        val events = mutableListOf<NavEvent>()
        val navigator = createNavigator(scheduler, events)

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        scheduler.advanceBy(200)
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        scheduler.advanceBy(150)
        assertEquals(listOf(NavEvent.Side(false, true)), events)
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))

        assertEquals(
            listOf(
                NavEvent.Side(false, true),
                NavEvent.Short(true),
                NavEvent.Side(false, false)
            ),
            events
        )
    }

    @Test
    fun `stale timer callback from earlier generation is ignored`() {
        val scheduler = FakeScheduler()
        val events = mutableListOf<NavEvent>()
        val navigator = createNavigator(scheduler, events)

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        val firstTimer = scheduler.scheduledActions[0]
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        // Simulate stale callback firing out of order while a new press is pending.
        firstTimer()
        assertEquals(listOf(NavEvent.Short(false)), events)

        scheduler.advanceBy(VolumeButtonNavigator.DEFAULT_LONG_PRESS_TIMEOUT_MS)
        assertEquals(listOf(NavEvent.Short(false), NavEvent.Side(false, true)), events)
    }
}
