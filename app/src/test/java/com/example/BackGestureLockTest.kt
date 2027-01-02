package com.example

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.ui.components.TouchpadView
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.AppScreen
import com.example.viewmodel.HidRemoteViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackGestureLockTest {

    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun `computeBackExclusionRect spans full width and clamps to max band height`() {
        val tall = computeBackExclusionRect(widthPx = 1080f, heightPx = 2400f, maxBandHeightPx = 600f)
        assertEquals(0f, tall.left, 0.01f)
        assertEquals(1080f, tall.right, 0.01f)
        assertEquals(600f, tall.height, 0.01f)
        assertEquals((2400f - 600f) * 0.45f, tall.top, 0.01f)
        assertEquals(tall.top + 600f, tall.bottom, 0.01f)

        val short = computeBackExclusionRect(widthPx = 800f, heightPx = 400f, maxBandHeightPx = 600f)
        assertEquals(0f, short.left, 0.01f)
        assertEquals(800f, short.right, 0.01f)
        assertEquals(0f, short.top, 0.01f)
        assertEquals(400f, short.bottom, 0.01f)
    }

    @Test
    fun `touchpad displays BACK LOCK pill only when locked`() {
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
                    onPointerMove = { _, _, _ -> },
                    onScroll = { _, _ -> },
                    onTap = { _, _ -> },
                    onTapDrag = {},
                    onSwipe = {},
                    isBackGestureLocked = true,
                    modifier = Modifier.size(300.dp)
                )
            }
        }
        composeTestRule.onNodeWithText("BACK LOCK").assertIsDisplayed()
    }

    @Test
    fun `touchpad hides BACK LOCK pill when unlocked`() {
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
                    onPointerMove = { _, _, _ -> },
                    onScroll = { _, _ -> },
                    onTap = { _, _ -> },
                    onTapDrag = {},
                    onSwipe = {},
                    isBackGestureLocked = false,
                    modifier = Modifier.size(300.dp)
                )
            }
        }
        assertTrue(composeTestRule.onAllNodesWithText("BACK LOCK").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `back handler consumes back press when locked and navigates when unlocked`() {
        var backLocked = true
        var navCalls = 0
        var dispatcher: androidx.activity.OnBackPressedDispatcher? = null

        composeTestRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            val screen = AppScreen.SETTINGS
            BackHandler(enabled = screen != AppScreen.REMOTE || backLocked) {
                if (!backLocked) {
                    navCalls++
                }
            }
        }

        composeTestRule.runOnIdle { dispatcher?.onBackPressed() }
        assertEquals(0, navCalls)

        backLocked = false
        composeTestRule.runOnIdle { dispatcher?.onBackPressed() }
        assertEquals(1, navCalls)
    }

    @Test
    fun `viewModel toggleBackGestureLock toggles state and persists across background`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = HidRemoteViewModel(app)

        assertFalse(vm.isBackGestureLocked.value)

        vm.toggleBackGestureLock()
        assertTrue(vm.isBackGestureLocked.value)

        vm.onAppBackgrounded()
        assertTrue(vm.isBackGestureLocked.value)

        vm.toggleBackGestureLock()
        assertFalse(vm.isBackGestureLocked.value)
    }
}
