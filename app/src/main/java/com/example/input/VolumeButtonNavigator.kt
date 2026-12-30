package com.example.input

import android.view.KeyEvent

/**
 * Maps hardware volume buttons to mouse side buttons (Back/Forward) while the app is open
 * and connected. Pure state holder so it can be unit-tested without an Activity.
 */
class VolumeButtonNavigator(
    private val onSideButton: (forward: Boolean, pressed: Boolean) -> Unit
) {
    private var backHeld = false
    private var forwardHeld = false

    fun onKeyEvent(
        keyCode: Int,
        action: Int,
        repeatCount: Int,
        enabled: Boolean,
        connected: Boolean
    ): Boolean {
        val forward = when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> false
            KeyEvent.KEYCODE_VOLUME_DOWN -> true
            else -> return false
        }

        val isHeld = if (forward) forwardHeld else backHeld
        return when (action) {
            KeyEvent.ACTION_DOWN -> {
                if (!enabled || !connected) return false
                if (repeatCount == 0 && !isHeld) {
                    setHeld(forward, true)
                    onSideButton(forward, true)
                }
                true
            }
            KeyEvent.ACTION_UP -> {
                if (isHeld) {
                    setHeld(forward, false)
                    onSideButton(forward, false)
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }

    fun releaseAll() {
        if (backHeld) {
            backHeld = false
            onSideButton(false, false)
        }
        if (forwardHeld) {
            forwardHeld = false
            onSideButton(true, false)
        }
    }

    fun clearHeldStateOnly() {
        backHeld = false
        forwardHeld = false
    }

    private fun setHeld(forward: Boolean, held: Boolean) {
        if (forward) {
            forwardHeld = held
        } else {
            backHeld = held
        }
    }
}
