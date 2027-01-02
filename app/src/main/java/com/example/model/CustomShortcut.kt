package com.example.model

import com.example.hid.HidKeyCodes
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** User-defined keyboard shortcut stored in [UserSettings.customShortcuts]. */
data class CustomShortcut(
    val id: String,
    val label: String,
    val modifiers: Int,
    val keyCode: Byte,
    val pinned: Boolean = false
) {
    val isValid: Boolean
        get() = (modifiers and 0xFF) != 0 || keyCode != HidKeyCodes.NONE

    fun describe(hostOs: HostOs): String = hostOs.describeKeyCombo(modifiers and 0xFF, keyCode)

    companion object {
        const val MAX_COUNT = 30

        fun newId(): String = UUID.randomUUID().toString()

        fun encodeList(shortcuts: List<CustomShortcut>): String {
            val array = JSONArray()
            for (shortcut in shortcuts) {
                val obj = JSONObject()
                obj.put("id", shortcut.id)
                obj.put("label", shortcut.label)
                obj.put("modifiers", shortcut.modifiers and 0xFF)
                obj.put("keyCode", shortcut.keyCode.toInt() and 0xFF)
                obj.put("pinned", shortcut.pinned)
                array.put(obj)
            }
            return array.toString()
        }

        fun decodeList(json: String?): List<CustomShortcut> {
            if (json.isNullOrEmpty()) return emptyList()
            return try {
                val array = JSONArray(json)
                val result = ArrayList<CustomShortcut>(array.length())
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").ifBlank { newId() }
                    val label = obj.optString("label")
                    val modifiers = obj.optInt("modifiers", 0) and 0xFF
                    val keyCode = (obj.optInt("keyCode", 0) and 0xFF).toByte()
                    val pinned = obj.optBoolean("pinned", false)
                    val shortcut = CustomShortcut(id, label, modifiers, keyCode, pinned)
                    if (shortcut.isValid) result += shortcut
                }
                result
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}

data class ShortcutKeyOption(val keyCode: Byte, val label: String)

enum class ShortcutKeyCategory(val label: String, val columns: Int, val keys: List<ShortcutKeyOption>) {
    LETTERS(
        label = "A–Z",
        columns = 7,
        keys = (0..25).map { i ->
            ShortcutKeyOption((HidKeyCodes.KEY_A + i).toByte(), ('A' + i).toString())
        }
    ),
    NUMBERS(
        label = "0–9",
        columns = 5,
        keys = (1..9).map { i ->
            ShortcutKeyOption((HidKeyCodes.KEY_1 + i - 1).toByte(), i.toString())
        } + ShortcutKeyOption(HidKeyCodes.KEY_0, "0")
    ),
    FUNCTION(
        label = "Fn",
        columns = 6,
        keys = (1..12).map { i ->
            ShortcutKeyOption((HidKeyCodes.KEY_F1 + i - 1).toByte(), "F$i")
        }
    ),
    NAV(
        label = "Nav",
        columns = 5,
        keys = listOf(
            ShortcutKeyOption(HidKeyCodes.KEY_SPACE, "Space"),
            ShortcutKeyOption(HidKeyCodes.KEY_ENTER, "Enter"),
            ShortcutKeyOption(HidKeyCodes.KEY_TAB, "Tab"),
            ShortcutKeyOption(HidKeyCodes.KEY_ESCAPE, "Esc"),
            ShortcutKeyOption(HidKeyCodes.KEY_BACKSPACE, "Bksp"),
            ShortcutKeyOption(HidKeyCodes.KEY_DELETE, "Del"),
            ShortcutKeyOption(HidKeyCodes.KEY_INSERT, "Ins"),
            ShortcutKeyOption(HidKeyCodes.KEY_HOME, "Home"),
            ShortcutKeyOption(HidKeyCodes.KEY_END, "End"),
            ShortcutKeyOption(HidKeyCodes.KEY_PAGEUP, "PgUp"),
            ShortcutKeyOption(HidKeyCodes.KEY_PAGEDOWN, "PgDn"),
            ShortcutKeyOption(HidKeyCodes.KEY_LEFT, "←"),
            ShortcutKeyOption(HidKeyCodes.KEY_UP, "↑"),
            ShortcutKeyOption(HidKeyCodes.KEY_DOWN, "↓"),
            ShortcutKeyOption(HidKeyCodes.KEY_RIGHT, "→"),
            ShortcutKeyOption(HidKeyCodes.KEY_SYSRQ, "PrtSc"),
            ShortcutKeyOption(HidKeyCodes.KEY_PAUSE, "Pause"),
            ShortcutKeyOption(HidKeyCodes.KEY_APPLICATION, "Menu")
        )
    ),
    SYMBOLS(
        label = "Sym",
        columns = 6,
        keys = listOf(
            ShortcutKeyOption(HidKeyCodes.KEY_GRAVE, "`"),
            ShortcutKeyOption(HidKeyCodes.KEY_MINUS, "-"),
            ShortcutKeyOption(HidKeyCodes.KEY_EQUAL, "="),
            ShortcutKeyOption(HidKeyCodes.KEY_LEFTBRACE, "["),
            ShortcutKeyOption(HidKeyCodes.KEY_RIGHTBRACE, "]"),
            ShortcutKeyOption(HidKeyCodes.KEY_BACKSLASH, "\\"),
            ShortcutKeyOption(HidKeyCodes.KEY_SEMICOLON, ";"),
            ShortcutKeyOption(HidKeyCodes.KEY_APOSTROPHE, "'"),
            ShortcutKeyOption(HidKeyCodes.KEY_COMMA, ","),
            ShortcutKeyOption(HidKeyCodes.KEY_DOT, "."),
            ShortcutKeyOption(HidKeyCodes.KEY_SLASH, "/")
        )
    );

    companion object {
        fun categoryFor(keyCode: Byte): ShortcutKeyCategory =
            entries.firstOrNull { cat -> cat.keys.any { it.keyCode == keyCode } } ?: LETTERS
    }
}

data class ShortcutPreset(val label: String, val modifiers: Int, val keyCode: Byte)

private val CTRL_MOD = HidKeyCodes.MOD_LEFT_CTRL.toInt()
private val ALT_MOD = HidKeyCodes.MOD_LEFT_ALT.toInt()
private val GUI_MOD = HidKeyCodes.MOD_LEFT_GUI.toInt()

fun customShortcutPresets(hostOs: HostOs): List<ShortcutPreset> = when (hostOs) {
    HostOs.WINDOWS -> listOf(
        ShortcutPreset("Voice typing", GUI_MOD, HidKeyCodes.KEY_H),
        ShortcutPreset("Clipboard", GUI_MOD, HidKeyCodes.KEY_V),
        ShortcutPreset("Emoji", GUI_MOD, HidKeyCodes.KEY_DOT),
        ShortcutPreset("Run", GUI_MOD, HidKeyCodes.KEY_R),
        ShortcutPreset("Settings", GUI_MOD, HidKeyCodes.KEY_I)
    )
    HostOs.MAC -> listOf(
        ShortcutPreset("Emoji", CTRL_MOD or GUI_MOD, HidKeyCodes.KEY_SPACE),
        ShortcutPreset("Hide app", GUI_MOD, HidKeyCodes.KEY_H),
        ShortcutPreset("Force quit", ALT_MOD or GUI_MOD, HidKeyCodes.KEY_ESCAPE)
    )
    HostOs.LINUX -> listOf(
        ShortcutPreset("Terminal", CTRL_MOD or ALT_MOD, HidKeyCodes.KEY_T),
        ShortcutPreset("Run", ALT_MOD, HidKeyCodes.KEY_F2),
        ShortcutPreset("Activities", GUI_MOD, HidKeyCodes.NONE)
    )
    HostOs.ANDROID -> listOf(
        ShortcutPreset("Notifications", GUI_MOD, HidKeyCodes.KEY_N),
        ShortcutPreset("Assistant", GUI_MOD, HidKeyCodes.KEY_A)
    )
}
