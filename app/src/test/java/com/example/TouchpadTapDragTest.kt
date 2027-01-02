package com.example

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.example.ui.components.TouchpadView
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TouchpadTapDragTest {

    @get:Rule val composeTestRule = createComposeRule()

    private sealed interface PadEvent {
        data class Move(val dxDp: Float, val dyDp: Float) : PadEvent
        data class Tap(val fingers: Int, val count: Int) : PadEvent
        data class TapDrag(val active: Boolean) : PadEvent
    }

    private fun mountTouchpad(events: MutableList<PadEvent>): Float {
        composeTestRule.setContent {
            MyApplicationTheme {
                TouchpadView(
                    isConnected = true,
                    isDragLockActive = false,
                    isTapDragActive = false,
                    tapToClick = true,
                    tapToDrag = true,
                    scrollInertia = true,
                    onPointerDown = {},
                    onPointerMove = { dx, dy, _ -> events += PadEvent.Move(dx, dy) },
                    onScroll = { _, _ -> },
                    onTap = { fingers, count -> events += PadEvent.Tap(fingers, count) },
                    onTapDrag = { active -> events += PadEvent.TapDrag(active) },
                    onSwipe = {},
                    modifier = Modifier.size(300.dp)
                )
            }
        }
        return composeTestRule.density.density
    }

    @Test
    fun `double tap and drag activates drag before any move and preserves full distance`() {
        val events = mutableListOf<PadEvent>()
        val pxPerDp = mountTouchpad(events)
        val pad = composeTestRule.onNodeWithTag("touchpad_surface")
        val start = Offset(100f * pxPerDp, 100f * pxPerDp)
        val stepPx = 2f * pxPerDp

        composeTestRule.mainClock.autoAdvance = false
        pad.performTouchInput {
            // Tap 1
            down(start)
            advanceEventTime(30L)
            up()
            advanceEventTime(80L)
            // Tap 2 and drag right 24 dp in 2 dp steps
            down(start)
            repeat(12) { i ->
                advanceEventTime(16L)
                moveTo(start + Offset(stepPx * (i + 1), 0f))
            }
            advanceEventTime(16L)
            up()
        }
        composeTestRule.mainClock.advanceTimeBy(400L)

        val dragStartIdx = events.indexOf(PadEvent.TapDrag(true))
        val dragEndIdx = events.indexOf(PadEvent.TapDrag(false))
        assertTrue("Expected TapDrag(true), got $events", dragStartIdx >= 0)
        assertTrue("Expected TapDrag(false), got $events", dragEndIdx > dragStartIdx)

        val firstMoveIdx = events.indexOfFirst { it is PadEvent.Move }
        assertTrue("Expected move events during drag, got $events", firstMoveIdx >= 0)
        assertTrue(
            "TapDrag(true) ($dragStartIdx) must fire before first move ($firstMoveIdx): $events",
            dragStartIdx < firstMoveIdx
        )

        val dragDx = events.subList(dragStartIdx + 1, dragEndIdx)
            .filterIsInstance<PadEvent.Move>()
            .sumOf { it.dxDp.toDouble() }
        assertEquals("Full 24 dp drag distance must be preserved", 24.0, dragDx, 0.5)
        assertTrue("No stray tap events expected, got $events", events.none { it is PadEvent.Tap })
    }

    @Test
    fun `double tap with minor wobble emits double click without cursor drift`() {
        val events = mutableListOf<PadEvent>()
        val pxPerDp = mountTouchpad(events)
        val pad = composeTestRule.onNodeWithTag("touchpad_surface")
        val start = Offset(100f * pxPerDp, 100f * pxPerDp)

        composeTestRule.mainClock.autoAdvance = false
        pad.performTouchInput {
            down(start)
            advanceEventTime(20L)
            moveTo(start + Offset(2f * pxPerDp, 0f))
            advanceEventTime(20L)
            up()
            advanceEventTime(80L)
            down(start)
            advanceEventTime(20L)
            moveTo(start + Offset(3f * pxPerDp, 0f))
            advanceEventTime(20L)
            up()
        }
        composeTestRule.mainClock.advanceTimeBy(400L)

        assertEquals(listOf(PadEvent.Tap(1, 2)), events)
    }

    @Test
    fun `single tap with minor finger roll emits click without cursor drift`() {
        val events = mutableListOf<PadEvent>()
        val pxPerDp = mountTouchpad(events)
        val pad = composeTestRule.onNodeWithTag("touchpad_surface")
        val start = Offset(100f * pxPerDp, 100f * pxPerDp)

        pad.performTouchInput {
            down(start)
            advanceEventTime(25L)
            moveTo(start + Offset(2f * pxPerDp, 0f))
            advanceEventTime(25L)
            up()
        }
        composeTestRule.mainClock.advanceTimeBy(400L)

        assertEquals(listOf(PadEvent.Tap(1, 1)), events)
    }

    @Test
    fun `normal single finger move delivers full distance`() {
        val events = mutableListOf<PadEvent>()
        val pxPerDp = mountTouchpad(events)
        val pad = composeTestRule.onNodeWithTag("touchpad_surface")
        val start = Offset(100f * pxPerDp, 100f * pxPerDp)
        val stepPx = 3f * pxPerDp

        pad.performTouchInput {
            down(start)
            repeat(10) { i ->
                advanceEventTime(16L)
                moveTo(start + Offset(stepPx * (i + 1), 0f))
            }
            advanceEventTime(16L)
            up()
        }
        composeTestRule.mainClock.advanceTimeBy(100L)

        val totalDx = events.filterIsInstance<PadEvent.Move>().sumOf { it.dxDp.toDouble() }
        assertEquals("Full 30 dp move distance must be preserved", 30.0, totalDx, 0.5)
        assertTrue("No tap events expected on drag move, got $events", events.none { it is PadEvent.Tap })
    }

    @Test
    fun `drag lock grace allows lifting and continuing drag without releasing button`() {
        val events = mutableListOf<PadEvent>()
        val pxPerDp = mountTouchpad(events)
        val pad = composeTestRule.onNodeWithTag("touchpad_surface")
        val start = Offset(80f * pxPerDp, 100f * pxPerDp)
        val stepPx = 2f * pxPerDp

        composeTestRule.mainClock.autoAdvance = false
        pad.performTouchInput {
            // Tap 1
            down(start)
            advanceEventTime(30L)
            up()
            advanceEventTime(80L)
            // Tap 2 + drag 16 dp
            down(start)
            repeat(8) { i ->
                advanceEventTime(16L)
                moveTo(start + Offset(stepPx * (i + 1), 0f))
            }
            advanceEventTime(16L)
            up()
        }
        // Lift briefly within the 350 ms drag-lock grace window
        composeTestRule.mainClock.advanceTimeBy(150L)
        pad.performTouchInput {
            down(start)
            repeat(8) { i ->
                advanceEventTime(16L)
                moveTo(start + Offset(stepPx * (i + 1), 0f))
            }
            advanceEventTime(16L)
            up()
        }
        composeTestRule.mainClock.advanceTimeBy(450L)

        assertEquals(1, events.count { it == PadEvent.TapDrag(true) })
        assertEquals(1, events.count { it == PadEvent.TapDrag(false) })
        val totalDx = events.filterIsInstance<PadEvent.Move>().sumOf { it.dxDp.toDouble() }
        assertEquals("Full 32 dp continued drag distance must be preserved", 32.0, totalDx, 0.5)
    }

    @Test
    fun `tapping during drag lock grace releases drag immediately`() {
        val events = mutableListOf<PadEvent>()
        val pxPerDp = mountTouchpad(events)
        val pad = composeTestRule.onNodeWithTag("touchpad_surface")
        val start = Offset(80f * pxPerDp, 100f * pxPerDp)
        val stepPx = 2f * pxPerDp

        composeTestRule.mainClock.autoAdvance = false
        pad.performTouchInput {
            down(start)
            advanceEventTime(30L)
            up()
            advanceEventTime(80L)
            down(start)
            repeat(8) { i ->
                advanceEventTime(16L)
                moveTo(start + Offset(stepPx * (i + 1), 0f))
            }
            advanceEventTime(16L)
            up()
        }
        composeTestRule.mainClock.advanceTimeBy(100L)
        assertEquals("Drag should still be held during grace window", 0, events.count { it == PadEvent.TapDrag(false) })

        // Quick tap without moving drops the drag immediately
        pad.performTouchInput {
            down(start)
            advanceEventTime(30L)
            up()
        }
        composeTestRule.mainClock.advanceTimeBy(20L)
        assertEquals("Tap during grace must release drag immediately", 1, events.count { it == PadEvent.TapDrag(false) })
    }
}
