package com.example.input

import android.view.KeyEvent

/**
 * Maps hardware volume buttons while the app is open and connected:
 * - Short press (< [longPressTimeoutMs]): Volume Up → Left Arrow, Volume Down → Right Arrow.
 * - Long press (≥ [longPressTimeoutMs]): Volume Up → Mouse Back, Volume Down → Mouse Forward.
 *
 * Pure state holder with injectable timer callbacks so it can be deterministically unit-tested.
 */
class VolumeButtonNavigator(
    private val onShortPress: (forward: Boolean) -> Unit,
    private val onLongPressSideButton: (forward: Boolean, pressed: Boolean) -> Unit,
    private val scheduleLongPress: (delayMs: Long, action: () -> Unit) -> Any?,
    private val cancelScheduled: (token: Any?) -> Unit,
    private val longPressTimeoutMs: Long = DEFAULT_LONG_PRESS_TIMEOUT_MS
) {
    private enum class Phase { IDLE, PENDING_LONG_PRESS, LONG_PRESS_HELD }

    private class ButtonState(
        var phase: Phase = Phase.IDLE,
        var scheduledToken: Any? = null,
        var generation: Long = 0L
    )

    private val upState = ButtonState()
    private val downState = ButtonState()

    fun onKeyEvent(
        keyCode: Int,
        action: Int,
        repeatCount: Int,
        enabled: Boolean,
        connected: Boolean,
        canceled: Boolean = false
    ): Boolean {
        val forward = when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> false
            KeyEvent.KEYCODE_VOLUME_DOWN -> true
            else -> return false
        }

        val state = stateFor(forward)
        return when (action) {
            KeyEvent.ACTION_DOWN -> {
                if (!enabled || !connected) {
                    if (state.phase == Phase.PENDING_LONG_PRESS) {
                        cancelTimer(state)
                        state.generation++
                        state.phase = Phase.IDLE
                    }
                    return false
                }
                if (state.phase == Phase.IDLE && repeatCount == 0) {
                    state.phase = Phase.PENDING_LONG_PRESS
                    val gen = ++state.generation
                    state.scheduledToken = scheduleLongPress(longPressTimeoutMs) {
                        onLongPressTimer(forward, gen)
                    }
                }
                true
            }
            KeyEvent.ACTION_UP -> {
                when (state.phase) {
                    Phase.IDLE -> false
                    Phase.PENDING_LONG_PRESS -> {
                        cancelTimer(state)
                        state.generation++
                        state.phase = Phase.IDLE
                        if (!canceled && enabled && connected) {
                            onShortPress(forward)
                        }
                        true
                    }
                    Phase.LONG_PRESS_HELD -> {
                        state.generation++
                        state.phase = Phase.IDLE
                        onLongPressSideButton(forward, false)
                        true
                    }
                }
            }
            else -> false
        }
    }

    private fun onLongPressTimer(forward: Boolean, expectedGeneration: Long) {
        val state = stateFor(forward)
        if (state.phase != Phase.PENDING_LONG_PRESS || state.generation != expectedGeneration) return
        state.scheduledToken = null
        state.phase = Phase.LONG_PRESS_HELD
        onLongPressSideButton(forward, true)
    }

    fun releaseAll() {
        releaseButton(forward = false, upState)
        releaseButton(forward = true, downState)
    }

    fun clearHeldStateOnly() {
        clearButton(upState)
        clearButton(downState)
    }

    private fun releaseButton(forward: Boolean, state: ButtonState) {
        cancelTimer(state)
        state.generation++
        val wasHeld = state.phase == Phase.LONG_PRESS_HELD
        state.phase = Phase.IDLE
        if (wasHeld) {
            onLongPressSideButton(forward, false)
        }
    }

    private fun clearButton(state: ButtonState) {
        cancelTimer(state)
        state.generation++
        state.phase = Phase.IDLE
    }

    private fun cancelTimer(state: ButtonState) {
        val token = state.scheduledToken ?: return
        state.scheduledToken = null
        cancelScheduled(token)
    }

    private fun stateFor(forward: Boolean): ButtonState = if (forward) downState else upState

    companion object {
        const val DEFAULT_LONG_PRESS_TIMEOUT_MS = 350L
    }
}
