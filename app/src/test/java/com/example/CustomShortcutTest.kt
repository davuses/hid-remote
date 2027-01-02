package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.hid.HidKeyCodes
import com.example.model.CustomShortcut
import com.example.model.HostOs
import com.example.model.SettingsRepository
import com.example.model.describeKeyCombo
import com.example.ui.components.PinnedShortcutsBar
import com.example.ui.components.RemoteKeyboardSheet
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.ModifierState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CustomShortcutTest {

    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun `encodeList and decodeList round-trip shortcuts and skip corrupt entries`() {
        val winH = CustomShortcut("id-1", "Voice typing", HidKeyCodes.MOD_LEFT_GUI.toInt(), HidKeyCodes.KEY_H)
        val ctrlShiftV = CustomShortcut(
            "id-2",
            "Paste plain",
            HidKeyCodes.MOD_LEFT_CTRL.toInt() or HidKeyCodes.MOD_LEFT_SHIFT.toInt(),
            HidKeyCodes.KEY_V
        )
        val winOnly = CustomShortcut("id-3", "Start", HidKeyCodes.MOD_LEFT_GUI.toInt(), HidKeyCodes.NONE)

        val encoded = CustomShortcut.encodeList(listOf(winH, ctrlShiftV, winOnly))
        assertEquals(listOf(winH, ctrlShiftV, winOnly), CustomShortcut.decodeList(encoded))
        assertEquals(emptyList<CustomShortcut>(), CustomShortcut.decodeList("not-json"))
        assertEquals(emptyList<CustomShortcut>(), CustomShortcut.decodeList(null))
        assertEquals(
            emptyList<CustomShortcut>(),
            CustomShortcut.decodeList("""[{"id":"bad","label":"Empty","modifiers":0,"keyCode":0}]""")
        )
    }

    @Test
    fun `describeKeyCombo formats modifiers and keys per host OS`() {
        val gui = HidKeyCodes.MOD_LEFT_GUI.toInt()
        assertEquals("Win + H", HostOs.WINDOWS.describeKeyCombo(gui, HidKeyCodes.KEY_H))
        assertEquals("⌘ H", HostOs.MAC.describeKeyCombo(gui, HidKeyCodes.KEY_H))
        assertEquals("Super + H", HostOs.LINUX.describeKeyCombo(gui, HidKeyCodes.KEY_H))
        assertEquals("Meta + H", HostOs.ANDROID.describeKeyCombo(gui, HidKeyCodes.KEY_H))
        assertEquals("Win + .", HostOs.WINDOWS.describeKeyCombo(gui, HidKeyCodes.KEY_DOT))
        assertEquals("Bksp", HostOs.WINDOWS.describeKeyCombo(0, HidKeyCodes.KEY_BACKSPACE))
        assertEquals("Del", HostOs.WINDOWS.describeKeyCombo(0, HidKeyCodes.KEY_DELETE))
        assertEquals("Win", HostOs.WINDOWS.describeKeyCombo(gui, HidKeyCodes.NONE))
    }

    @Test
    fun `SettingsRepository persists customShortcuts across reload and resetToDefaults`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("hid_remote_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val shortcut = CustomShortcut("s-1", "Voice typing", HidKeyCodes.MOD_LEFT_GUI.toInt(), HidKeyCodes.KEY_H)
        val repo = SettingsRepository(context)
        repo.updateSettings(repo.settings.value.copy(customShortcuts = listOf(shortcut), mouseSensitivity = 2.5f))

        val reloaded = SettingsRepository(context)
        assertEquals(listOf(shortcut), reloaded.settings.value.customShortcuts)

        reloaded.resetToDefaults()
        assertEquals(listOf(shortcut), reloaded.settings.value.customShortcuts)
        assertEquals(listOf(shortcut), SettingsRepository(context).settings.value.customShortcuts)
    }

    @Test
    fun `Shortcuts tab editor saves Win + H custom shortcut`() {
        var saved: CustomShortcut? = null
        composeTestRule.setContent {
            MyApplicationTheme {
                RemoteKeyboardSheet(
                    modifierState = ModifierState(),
                    capsLockOn = false,
                    hostOs = HostOs.WINDOWS,
                    onToggleModifier = {},
                    onLockModifier = {},
                    onClearModifiers = {},
                    onSendKey = { _, _ -> },
                    onSendConsumerKey = {},
                    onShortcut = {},
                    onSendText = { _, _ -> },
                    onStreamText = { _, _ -> },
                    onTypeClipboard = {},
                    onExpand = {},
                    onClose = {},
                    onSaveCustomShortcut = { saved = it }
                )
            }
        }

        composeTestRule.onNodeWithText("Shortcuts").performClick()
        composeTestRule.onNodeWithTag("add_custom_shortcut_button").performClick()
        composeTestRule.onNodeWithTag("mod_gui").performScrollTo().performClick()
        composeTestRule.onNodeWithText("H").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("shortcut_label_field").performScrollTo().performTextInput("Voice")
        composeTestRule.onNodeWithText("Win + H").assertExists()
        composeTestRule.onNodeWithTag("save_custom_shortcut_button").performScrollTo().assertIsEnabled().performClick()

        assertTrue("Expected shortcut to be saved", saved != null)
        assertEquals("Voice", saved!!.label)
        assertEquals(HidKeyCodes.MOD_LEFT_GUI.toInt(), saved!!.modifiers)
        assertEquals(HidKeyCodes.KEY_H, saved!!.keyCode)
        assertTrue("New shortcuts default to pinned", saved!!.pinned)
    }

    @Test
    fun `pinned flag round trips and defaults false for legacy json`() {
        val pinnedShortcut = CustomShortcut("p-1", "Voice", HidKeyCodes.MOD_LEFT_GUI.toInt(), HidKeyCodes.KEY_H, pinned = true)
        val encoded = CustomShortcut.encodeList(listOf(pinnedShortcut))
        assertEquals(listOf(pinnedShortcut), CustomShortcut.decodeList(encoded))

        val legacyDecoded = CustomShortcut.decodeList(
            """[{"id":"old-1","label":"Voice","modifiers":8,"keyCode":11}]"""
        )
        assertEquals(1, legacyDecoded.size)
        assertEquals(false, legacyDecoded[0].pinned)
    }

    @Test
    fun `unpinning toggle in editor saves shortcut with pinned false`() {
        var saved: CustomShortcut? = null
        composeTestRule.setContent {
            MyApplicationTheme {
                RemoteKeyboardSheet(
                    modifierState = ModifierState(),
                    capsLockOn = false,
                    hostOs = HostOs.WINDOWS,
                    onToggleModifier = {},
                    onLockModifier = {},
                    onClearModifiers = {},
                    onSendKey = { _, _ -> },
                    onSendConsumerKey = {},
                    onShortcut = {},
                    onSendText = { _, _ -> },
                    onStreamText = { _, _ -> },
                    onTypeClipboard = {},
                    onExpand = {},
                    onClose = {},
                    onSaveCustomShortcut = { saved = it }
                )
            }
        }

        composeTestRule.onNodeWithText("Shortcuts").performClick()
        composeTestRule.onNodeWithTag("add_custom_shortcut_button").performClick()
        composeTestRule.onNodeWithTag("pin_shortcut_switch").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("mod_gui").performScrollTo().performClick()
        composeTestRule.onNodeWithText("H").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("save_custom_shortcut_button").performScrollTo().assertIsEnabled().performClick()

        assertTrue("Expected shortcut to be saved", saved != null)
        assertEquals(false, saved!!.pinned)
    }

    @Test
    fun `PinnedShortcutsBar triggers shortcut on one tap`() {
        val shortcut = CustomShortcut("pin-1", "Voice", HidKeyCodes.MOD_LEFT_GUI.toInt(), HidKeyCodes.KEY_H, pinned = true)
        var triggered: CustomShortcut? = null
        composeTestRule.setContent {
            MyApplicationTheme {
                PinnedShortcutsBar(
                    shortcuts = listOf(shortcut),
                    hostOs = HostOs.WINDOWS,
                    onTrigger = { triggered = it }
                )
            }
        }

        composeTestRule.onNodeWithTag("pinned_shortcut_pin-1").performClick()
        assertEquals(shortcut, triggered)
    }

    @Test
    fun `tapping saved custom shortcut tile triggers callback`() {
        val shortcut = CustomShortcut("voice-1", "Voice typing", HidKeyCodes.MOD_LEFT_GUI.toInt(), HidKeyCodes.KEY_H)
        var triggered: CustomShortcut? = null
        composeTestRule.setContent {
            MyApplicationTheme {
                RemoteKeyboardSheet(
                    modifierState = ModifierState(),
                    capsLockOn = false,
                    hostOs = HostOs.WINDOWS,
                    onToggleModifier = {},
                    onLockModifier = {},
                    onClearModifiers = {},
                    onSendKey = { _, _ -> },
                    onSendConsumerKey = {},
                    onShortcut = {},
                    onSendText = { _, _ -> },
                    onStreamText = { _, _ -> },
                    onTypeClipboard = {},
                    onExpand = {},
                    onClose = {},
                    customShortcuts = listOf(shortcut),
                    onCustomShortcut = { triggered = it }
                )
            }
        }

        composeTestRule.onNodeWithText("Shortcuts").performClick()
        composeTestRule.onNodeWithTag("custom_shortcut_voice-1").performClick()

        assertEquals(shortcut, triggered)
    }
}
