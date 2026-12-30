package com.example

import android.view.KeyEvent
import com.example.input.VolumeButtonNavigator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeButtonNavigatorTest {

    @Test
    fun `volume up maps to back and volume down maps to forward`() {
        val events = mutableListOf<Pair<Boolean, Boolean>>()
        val navigator = VolumeButtonNavigator { forward, pressed -> events += forward to pressed }

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))

        assertEquals(
            listOf(false to true, false to false, true to true, true to false),
            events
        )
    }

    @Test
    fun `key repeats are consumed without duplicate presses`() {
        val events = mutableListOf<Pair<Boolean, Boolean>>()
        val navigator = VolumeButtonNavigator { forward, pressed -> events += forward to pressed }

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 1, enabled = true, connected = true))
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 2, enabled = true, connected = true))
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))

        assertEquals(listOf(false to true, false to false), events)
    }

    @Test
    fun `disabled or disconnected passes volume keys through without emitting`() {
        val events = mutableListOf<Pair<Boolean, Boolean>>()
        val navigator = VolumeButtonNavigator { forward, pressed -> events += forward to pressed }

        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, enabled = false, connected = true))
        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_UP, 0, enabled = false, connected = true))
        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = false))
        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_UP, 0, enabled = true, connected = false))

        assertTrue(events.isEmpty())
    }

    @Test
    fun `unrelated keys are ignored`() {
        val events = mutableListOf<Pair<Boolean, Boolean>>()
        val navigator = VolumeButtonNavigator { forward, pressed -> events += forward to pressed }

        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_MULTIPLE, 0, enabled = true, connected = true))

        assertTrue(events.isEmpty())
    }

    @Test
    fun `releaseAll releases held buttons once and prevents double release`() {
        val events = mutableListOf<Pair<Boolean, Boolean>>()
        val navigator = VolumeButtonNavigator { forward, pressed -> events += forward to pressed }

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))

        navigator.releaseAll()
        navigator.releaseAll()

        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))
        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))

        assertEquals(
            listOf(false to true, true to true, false to false, true to false),
            events
        )
    }

    @Test
    fun `simultaneous volume up and down are tracked independently`() {
        val events = mutableListOf<Pair<Boolean, Boolean>>()
        val navigator = VolumeButtonNavigator { forward, pressed -> events += forward to pressed }

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))
        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))

        assertEquals(
            listOf(false to true, true to true, false to false, true to false),
            events
        )
    }

    @Test
    fun `clearHeldStateOnly prevents stale releases after disconnect`() {
        val events = mutableListOf<Pair<Boolean, Boolean>>()
        val navigator = VolumeButtonNavigator { forward, pressed -> events += forward to pressed }

        assertTrue(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, enabled = true, connected = true))
        navigator.clearHeldStateOnly()

        assertFalse(navigator.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_UP, 0, enabled = true, connected = true))
        navigator.releaseAll()

        assertEquals(listOf(false to true), events)
    }
}
