package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material.icons.rounded.WebAsset
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hid.CharToHidMapper
import com.example.hid.HidConsumerKeys
import com.example.hid.HidKeyCodes
import com.example.model.CustomShortcut
import com.example.model.HostOs
import com.example.model.ShortcutAction
import com.example.model.ShortcutKeyCategory
import com.example.model.altKeyLabel
import com.example.model.commandFor
import com.example.model.customShortcutPresets
import com.example.model.describe
import com.example.model.describeKeyCombo
import com.example.model.superKeyLabel
import com.example.ui.theme.AppTheme
import com.example.viewmodel.ModifierState

private val KEY_GAP = 6.dp
private const val SHIFT = 0x02

/**
 * Compact keyboard panel shown under (portrait) or beside (landscape) the touchpad.
 * Every tab has the same height, so switching tabs is a pure cross-fade with no layout jump.
 */
@Composable
fun RemoteKeyboardSheet(
    modifierState: ModifierState,
    capsLockOn: Boolean,
    hostOs: HostOs,
    onToggleModifier: (Byte) -> Unit,
    onLockModifier: (Byte) -> Unit,
    onClearModifiers: () -> Unit,
    onSendKey: (modifier: Byte, keyCode: Byte) -> Unit,
    onSendConsumerKey: (Int) -> Unit,
    onShortcut: (ShortcutAction) -> Unit,
    onSendText: (String, () -> Unit) -> Unit,
    onStreamText: (old: String, new: String) -> Unit,
    onTypeClipboard: () -> Unit,
    onExpand: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    keyHeight: Dp = 46.dp,
    snippets: List<String> = emptyList(),
    onTypeSnippet: (String) -> Unit = {},
    onSaveSnippet: (String) -> Unit = {},
    onDeleteSnippet: (String) -> Unit = {},
    customShortcuts: List<CustomShortcut> = emptyList(),
    onCustomShortcut: (CustomShortcut) -> Unit = {},
    onSaveCustomShortcut: (CustomShortcut) -> Unit = {},
    onDeleteCustomShortcut: (String) -> Unit = {}
) {
    val colors = AppTheme.colors
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    val contentHeight = keyHeight * 5 + KEY_GAP * 4

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(colors.surface)
            .border(1.dp, colors.outline, RoundedCornerShape(28.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .testTag("keyboard_panel")
    ) {
        // Header: sticky modifiers, caps state, expand and close
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ModifierChip("CTRL", HidKeyCodes.MOD_LEFT_CTRL, modifierState, onToggleModifier, onLockModifier)
                ModifierChip("SHIFT", HidKeyCodes.MOD_LEFT_SHIFT, modifierState, onToggleModifier, onLockModifier)
                ModifierChip(hostOs.altKeyLabel, HidKeyCodes.MOD_LEFT_ALT, modifierState, onToggleModifier, onLockModifier)
                ModifierChip(hostOs.superKeyLabel, HidKeyCodes.MOD_LEFT_GUI, modifierState, onToggleModifier, onLockModifier)
                AnimatedVisibility(
                    visible = modifierState.active != 0,
                    enter = fadeIn() + scaleIn(initialScale = 0.6f),
                    exit = fadeOut() + scaleOut(targetScale = 0.6f)
                ) {
                    IconAction(Icons.Rounded.Close, "Clear modifiers", onClearModifiers, size = 32.dp, tint = colors.warning)
                }
            }
            AnimatedVisibility(visible = capsLockOn, enter = fadeIn(), exit = fadeOut()) {
                TagLabel("CAPS", colors.success, Modifier.padding(horizontal = 6.dp))
            }
            IconAction(Icons.Rounded.OpenInFull, "Full keyboard", onExpand, size = 36.dp)
            Spacer(Modifier.width(6.dp))
            IconAction(
                Icons.Rounded.Close,
                "Close keyboard",
                onClose,
                size = 36.dp,
                modifier = Modifier.testTag("close_keyboard_button")
            )
        }

        Spacer(Modifier.height(10.dp))
        SegmentedControl(
            options = listOf("Keys", "Fn", "Shortcuts", "Type"),
            selectedIndex = selectedTab,
            onSelect = { selectedTab = it },
            height = 36.dp
        )
        Spacer(Modifier.height(10.dp))

        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = { fadeIn(tween(200, delayMillis = 40)) togetherWith fadeOut(tween(120)) },
            label = "keyboard_tab"
        ) { tab ->
            Box(Modifier.fillMaxWidth().height(contentHeight)) {
                when (tab) {
                    0 -> KeysTab(modifierState, capsLockOn, onToggleModifier, onLockModifier, onSendKey, keyHeight)
                    1 -> FnTab(onSendKey, keyHeight)
                    2 -> ShortcutsTab(
                        hostOs = hostOs,
                        onSendConsumerKey = onSendConsumerKey,
                        onShortcut = onShortcut,
                        keyHeight = keyHeight,
                        customShortcuts = customShortcuts,
                        onCustomShortcut = onCustomShortcut,
                        onSaveCustomShortcut = onSaveCustomShortcut,
                        onDeleteCustomShortcut = onDeleteCustomShortcut
                    )
                    else -> DirectTypeTab(
                        onSendText, onStreamText, onTypeClipboard,
                        snippets, onTypeSnippet, onSaveSnippet, onDeleteSnippet
                    )
                }
            }
        }
    }
}

@Composable
private fun ModifierChip(
    label: String,
    bit: Byte,
    state: ModifierState,
    onToggle: (Byte) -> Unit,
    onLock: (Byte) -> Unit
) {
    val mask = bit.toInt() and 0xFF
    val style = when {
        state.locked and mask != 0 -> KeyStyle.LOCKED
        state.oneShot and mask != 0 -> KeyStyle.ONE_SHOT
        else -> KeyStyle.NORMAL
    }
    KeyButton(
        modifier = Modifier.height(32.dp).width(if (label.length > 4) 60.dp else 50.dp),
        style = style,
        cornerRadius = 50.dp,
        description = "$label modifier",
        onLongPress = { onLock(bit) },
        onPress = { onToggle(bit) }
    ) { color ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (style == KeyStyle.LOCKED) {
                Icon(Icons.Rounded.Lock, null, tint = color, modifier = Modifier.size(10.dp))
                Spacer(Modifier.width(2.dp))
            }
            Text(label, color = color, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun KeyRow(height: Dp, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(height),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        content = content
    )
}

private fun sendChar(c: Char, onSendKey: (Byte, Byte) -> Unit) {
    val event = CharToHidMapper.mapChar(c) ?: return
    onSendKey(event.modifier, event.keyCode)
}

@Composable
private fun KeysTab(
    modifierState: ModifierState,
    capsLockOn: Boolean,
    onToggleModifier: (Byte) -> Unit,
    onLockModifier: (Byte) -> Unit,
    onSendKey: (Byte, Byte) -> Unit,
    keyHeight: Dp
) {
    var symbols by rememberSaveable { mutableStateOf(false) }
    val shiftActive = modifierState.active and SHIFT != 0
    val upper = shiftActive != capsLockOn
    val font = if (keyHeight < 40.dp) 13.sp else 16.sp
    val shiftStyle = when {
        modifierState.locked and SHIFT != 0 -> KeyStyle.LOCKED
        modifierState.oneShot and SHIFT != 0 -> KeyStyle.ONE_SHOT
        else -> KeyStyle.ACTION
    }

    Column(verticalArrangement = Arrangement.spacedBy(KEY_GAP)) {
        if (!symbols) {
            KeyRow(keyHeight) {
                val shifted = "!@#$%^&*()"
                "1234567890".forEachIndexed { i, c ->
                    // Shift + digit types the symbol on the host, so show it.
                    TextKey(if (shiftActive) shifted[i].toString() else c.toString(), Modifier.weight(1f), fontSize = font) {
                        sendChar(c, onSendKey)
                    }
                }
            }
            KeyRow(keyHeight) {
                "qwertyuiop".forEach { c -> LetterKey(c, upper, font, onSendKey) }
            }
            KeyRow(keyHeight) {
                Spacer(Modifier.weight(0.5f))
                "asdfghjkl".forEach { c -> LetterKey(c, upper, font, onSendKey) }
                Spacer(Modifier.weight(0.5f))
            }
            KeyRow(keyHeight) {
                IconKey(
                    Icons.Rounded.KeyboardArrowUp, "Shift", Modifier.weight(1.5f), style = shiftStyle,
                    onLongPress = { onLockModifier(HidKeyCodes.MOD_LEFT_SHIFT) }
                ) { onToggleModifier(HidKeyCodes.MOD_LEFT_SHIFT) }
                "zxcvbnm".forEach { c -> LetterKey(c, upper, font, onSendKey) }
                IconKey(Icons.AutoMirrored.Rounded.Backspace, "Backspace", Modifier.weight(1.5f), repeatable = true) {
                    onSendKey(0, HidKeyCodes.KEY_BACKSPACE)
                }
            }
        } else {
            KeyRow(keyHeight) { "!@#$%^&*()".forEach { c -> TextKey(c.toString(), Modifier.weight(1f), fontSize = font) { sendChar(c, onSendKey) } } }
            KeyRow(keyHeight) { "`~-_=+[]{}".forEach { c -> TextKey(c.toString(), Modifier.weight(1f), fontSize = font) { sendChar(c, onSendKey) } } }
            KeyRow(keyHeight) { "\\|;:'\",.<>".forEach { c -> TextKey(c.toString(), Modifier.weight(1f), fontSize = font) { sendChar(c, onSendKey) } } }
            KeyRow(keyHeight) {
                TextKey("Tab", Modifier.weight(1.5f), style = KeyStyle.ACTION, fontSize = font * 0.85f) { onSendKey(0, HidKeyCodes.KEY_TAB) }
                TextKey("/", Modifier.weight(1f), fontSize = font) { sendChar('/', onSendKey) }
                TextKey("?", Modifier.weight(1f), fontSize = font) { sendChar('?', onSendKey) }
                TextKey("Home", Modifier.weight(1.2f), style = KeyStyle.ACTION, fontSize = font * 0.75f) { onSendKey(0, HidKeyCodes.KEY_HOME) }
                TextKey("End", Modifier.weight(1.2f), style = KeyStyle.ACTION, fontSize = font * 0.75f) { onSendKey(0, HidKeyCodes.KEY_END) }
                TextKey("Del", Modifier.weight(1.2f), style = KeyStyle.ACTION, fontSize = font * 0.75f, repeatable = true) { onSendKey(0, HidKeyCodes.KEY_DELETE) }
                IconKey(Icons.AutoMirrored.Rounded.Backspace, "Backspace", Modifier.weight(1.5f), repeatable = true) {
                    onSendKey(0, HidKeyCodes.KEY_BACKSPACE)
                }
            }
        }
        KeyRow(keyHeight) {
            TextKey(if (symbols) "ABC" else "?123", Modifier.weight(1.4f), style = KeyStyle.ACTION, fontSize = font * 0.8f) { symbols = !symbols }
            TextKey("Esc", Modifier.weight(1.1f), style = KeyStyle.ACTION, fontSize = font * 0.8f) { onSendKey(0, HidKeyCodes.KEY_ESCAPE) }
            TextKey("space", Modifier.weight(3.2f), fontSize = font * 0.8f, repeatable = true) { onSendKey(0, HidKeyCodes.KEY_SPACE) }
            IconKey(Icons.AutoMirrored.Rounded.ArrowBack, "Left", Modifier.weight(1f), iconSize = 17.dp, repeatable = true) { onSendKey(0, HidKeyCodes.KEY_LEFT) }
            IconKey(Icons.Rounded.ArrowUpward, "Up", Modifier.weight(1f), iconSize = 17.dp, repeatable = true) { onSendKey(0, HidKeyCodes.KEY_UP) }
            IconKey(Icons.Rounded.ArrowDownward, "Down", Modifier.weight(1f), iconSize = 17.dp, repeatable = true) { onSendKey(0, HidKeyCodes.KEY_DOWN) }
            IconKey(Icons.AutoMirrored.Rounded.ArrowForward, "Right", Modifier.weight(1f), iconSize = 17.dp, repeatable = true) { onSendKey(0, HidKeyCodes.KEY_RIGHT) }
            IconKey(Icons.AutoMirrored.Rounded.KeyboardReturn, "Enter", Modifier.weight(1.6f), style = KeyStyle.ACCENT) { onSendKey(0, HidKeyCodes.KEY_ENTER) }
        }
    }
}

@Composable
private fun RowScope.LetterKey(c: Char, upper: Boolean, font: androidx.compose.ui.unit.TextUnit, onSendKey: (Byte, Byte) -> Unit) {
    // Always send the plain key; the host applies Shift/Caps itself, exactly like hardware.
    TextKey(if (upper) c.uppercaseChar().toString() else c.toString(), Modifier.weight(1f), fontSize = font) {
        sendChar(c, onSendKey)
    }
}

@Composable
private fun FnTab(onSendKey: (Byte, Byte) -> Unit, keyHeight: Dp) {
    val font = if (keyHeight < 40.dp) 12.sp else 14.sp
    fun key(code: Byte): () -> Unit = { onSendKey(0, code) }
    Column(verticalArrangement = Arrangement.spacedBy(KEY_GAP)) {
        KeyRow(keyHeight) {
            listOf(HidKeyCodes.KEY_F1, HidKeyCodes.KEY_F2, HidKeyCodes.KEY_F3, HidKeyCodes.KEY_F4, HidKeyCodes.KEY_F5, HidKeyCodes.KEY_F6)
                .forEachIndexed { i, code -> TextKey("F${i + 1}", Modifier.weight(1f), style = KeyStyle.ACTION, fontSize = font, onPress = key(code)) }
        }
        KeyRow(keyHeight) {
            listOf(HidKeyCodes.KEY_F7, HidKeyCodes.KEY_F8, HidKeyCodes.KEY_F9, HidKeyCodes.KEY_F10, HidKeyCodes.KEY_F11, HidKeyCodes.KEY_F12)
                .forEachIndexed { i, code -> TextKey("F${i + 7}", Modifier.weight(1f), style = KeyStyle.ACTION, fontSize = font, onPress = key(code)) }
        }
        KeyRow(keyHeight) {
            TextKey("Ins", Modifier.weight(1f), fontSize = font, onPress = key(HidKeyCodes.KEY_INSERT))
            TextKey("Home", Modifier.weight(1f), fontSize = font, onPress = key(HidKeyCodes.KEY_HOME))
            TextKey("PgUp", Modifier.weight(1f), fontSize = font, repeatable = true, onPress = key(HidKeyCodes.KEY_PAGEUP))
            TextKey("Del", Modifier.weight(1f), fontSize = font, repeatable = true, onPress = key(HidKeyCodes.KEY_DELETE))
            TextKey("End", Modifier.weight(1f), fontSize = font, onPress = key(HidKeyCodes.KEY_END))
            TextKey("PgDn", Modifier.weight(1f), fontSize = font, repeatable = true, onPress = key(HidKeyCodes.KEY_PAGEDOWN))
        }
        KeyRow(keyHeight) {
            TextKey("Esc", Modifier.weight(1f), style = KeyStyle.ACTION, fontSize = font, onPress = key(HidKeyCodes.KEY_ESCAPE))
            TextKey("Tab", Modifier.weight(1f), style = KeyStyle.ACTION, fontSize = font, onPress = key(HidKeyCodes.KEY_TAB))
            TextKey("Caps", Modifier.weight(1f), style = KeyStyle.ACTION, fontSize = font, onPress = key(HidKeyCodes.KEY_CAPSLOCK))
            TextKey("PrtSc", Modifier.weight(1f), style = KeyStyle.ACTION, fontSize = font, onPress = key(HidKeyCodes.KEY_SYSRQ))
            TextKey("ScrLk", Modifier.weight(1f), style = KeyStyle.ACTION, fontSize = font, onPress = key(HidKeyCodes.KEY_SCROLLLOCK))
            TextKey("Pause", Modifier.weight(1f), style = KeyStyle.ACTION, fontSize = font, onPress = key(HidKeyCodes.KEY_PAUSE))
        }
        KeyRow(keyHeight) {
            TextKey("Menu", Modifier.weight(1f), style = KeyStyle.ACTION, fontSize = font, onPress = key(HidKeyCodes.KEY_APPLICATION))
            IconKey(Icons.AutoMirrored.Rounded.ArrowBack, "Left", Modifier.weight(1f), repeatable = true, onPress = key(HidKeyCodes.KEY_LEFT))
            IconKey(Icons.Rounded.ArrowUpward, "Up", Modifier.weight(1f), repeatable = true, onPress = key(HidKeyCodes.KEY_UP))
            IconKey(Icons.Rounded.ArrowDownward, "Down", Modifier.weight(1f), repeatable = true, onPress = key(HidKeyCodes.KEY_DOWN))
            IconKey(Icons.AutoMirrored.Rounded.ArrowForward, "Right", Modifier.weight(1f), repeatable = true, onPress = key(HidKeyCodes.KEY_RIGHT))
            IconKey(Icons.AutoMirrored.Rounded.KeyboardReturn, "Enter", Modifier.weight(1f), style = KeyStyle.ACCENT, onPress = key(HidKeyCodes.KEY_ENTER))
        }
    }
}

/** Icon for each shortcut tile. */
private fun ShortcutAction.icon(): ImageVector = when (this) {
    ShortcutAction.COPY -> Icons.Rounded.ContentCopy
    ShortcutAction.PASTE -> Icons.Rounded.ContentPaste
    ShortcutAction.CUT -> Icons.Rounded.ContentCut
    ShortcutAction.UNDO -> Icons.AutoMirrored.Rounded.Undo
    ShortcutAction.REDO -> Icons.AutoMirrored.Rounded.Redo
    ShortcutAction.SELECT_ALL -> Icons.Rounded.SelectAll
    ShortcutAction.FIND, ShortcutAction.SEARCH -> Icons.Rounded.Search
    ShortcutAction.SAVE -> Icons.Rounded.Save
    ShortcutAction.NEW_TAB -> Icons.Rounded.Add
    ShortcutAction.CLOSE_TAB -> Icons.Rounded.Close
    ShortcutAction.REOPEN_TAB -> Icons.Rounded.Tab
    ShortcutAction.REFRESH -> Icons.Rounded.Refresh
    ShortcutAction.ZOOM_IN -> Icons.Rounded.ZoomIn
    ShortcutAction.ZOOM_OUT -> Icons.Rounded.ZoomOut
    ShortcutAction.SWITCH_APP -> Icons.Rounded.SwapHoriz
    ShortcutAction.SHOW_DESKTOP -> Icons.Rounded.DesktopWindows
    ShortcutAction.CLOSE_WINDOW -> Icons.Rounded.WebAsset
    ShortcutAction.LOCK_SCREEN -> Icons.Rounded.Lock
    ShortcutAction.SCREENSHOT -> Icons.Rounded.Screenshot
    ShortcutAction.TASK_MANAGER -> Icons.Rounded.Dashboard
    ShortcutAction.FILE_EXPLORER -> Icons.Rounded.Folder
    else -> Icons.Rounded.GridView
}

private val TILE_ACTIONS = listOf(
    ShortcutAction.COPY, ShortcutAction.PASTE, ShortcutAction.CUT, ShortcutAction.UNDO,
    ShortcutAction.REDO, ShortcutAction.SELECT_ALL, ShortcutAction.FIND, ShortcutAction.SAVE,
    ShortcutAction.SWITCH_APP, ShortcutAction.SHOW_DESKTOP, ShortcutAction.TASK_VIEW, ShortcutAction.SEARCH,
    ShortcutAction.NEW_TAB, ShortcutAction.CLOSE_TAB, ShortcutAction.REOPEN_TAB, ShortcutAction.REFRESH,
    ShortcutAction.ZOOM_IN, ShortcutAction.ZOOM_OUT, ShortcutAction.SCREENSHOT, ShortcutAction.FILE_EXPLORER,
    ShortcutAction.TASK_MANAGER, ShortcutAction.CLOSE_WINDOW, ShortcutAction.LOCK_SCREEN
)

/** Compact horizontal strip of pinned custom shortcuts for 1-tap access on the remote screen. */
@Composable
fun PinnedShortcutsBar(
    shortcuts: List<CustomShortcut>,
    hostOs: HostOs,
    onTrigger: (CustomShortcut) -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (shortcuts.isEmpty()) return
    val colors = AppTheme.colors
    val height = if (compact) 32.dp else 36.dp
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("pinned_shortcuts_bar"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        shortcuts.forEach { shortcut ->
            val combo = shortcut.describe(hostOs)
            Row(
                modifier = Modifier
                    .height(height)
                    .clip(RoundedCornerShape(50))
                    .background(colors.surfaceHigh)
                    .border(1.dp, colors.accent.copy(alpha = 0.4f), RoundedCornerShape(50))
                    .bounceClick { onTrigger(shortcut) }
                    .padding(horizontal = if (compact) 10.dp else 12.dp)
                    .testTag("pinned_shortcut_${shortcut.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Rounded.Bolt, contentDescription = null, tint = colors.accent, modifier = Modifier.size(14.dp))
                Text(
                    shortcut.label,
                    color = colors.text,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (combo != shortcut.label) {
                    Text(
                        combo,
                        color = colors.textMuted,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShortcutsTab(
    hostOs: HostOs,
    onSendConsumerKey: (Int) -> Unit,
    onShortcut: (ShortcutAction) -> Unit,
    keyHeight: Dp,
    customShortcuts: List<CustomShortcut>,
    onCustomShortcut: (CustomShortcut) -> Unit,
    onSaveCustomShortcut: (CustomShortcut) -> Unit,
    onDeleteCustomShortcut: (String) -> Unit
) {
    val colors = AppTheme.colors
    var editingShortcut by remember { mutableStateOf<CustomShortcut?>(null) }
    var showEditor by remember { mutableStateOf(false) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = (maxWidth / 96.dp).toInt().coerceIn(3, 8)
        val actions = TILE_ACTIONS.filter { hostOs.commandFor(it) != null }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(KEY_GAP)
        ) {
            KeyRow(keyHeight) {
                IconKey(Icons.AutoMirrored.Rounded.VolumeOff, "Mute", Modifier.weight(1f)) { onSendConsumerKey(HidConsumerKeys.MUTE) }
                IconKey(Icons.AutoMirrored.Rounded.VolumeDown, "Volume down", Modifier.weight(1f), repeatable = true) { onSendConsumerKey(HidConsumerKeys.VOLUME_DOWN) }
                IconKey(Icons.AutoMirrored.Rounded.VolumeUp, "Volume up", Modifier.weight(1f), repeatable = true) { onSendConsumerKey(HidConsumerKeys.VOLUME_UP) }
                IconKey(Icons.Rounded.SkipPrevious, "Previous track", Modifier.weight(1f)) { onSendConsumerKey(HidConsumerKeys.PREV_TRACK) }
                IconKey(Icons.Rounded.PlayArrow, "Play or pause", Modifier.weight(1f), style = KeyStyle.ACCENT) { onSendConsumerKey(HidConsumerKeys.PLAY_PAUSE) }
                IconKey(Icons.Rounded.SkipNext, "Next track", Modifier.weight(1f)) { onSendConsumerKey(HidConsumerKeys.NEXT_TRACK) }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 2.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Bolt, contentDescription = null, tint = colors.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f)) {
                    Text("Custom", color = colors.text, style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (customShortcuts.isEmpty()) "Add combos like Win + H"
                        else "Tap to run · long-press to edit",
                        color = colors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent.copy(alpha = 0.5f), RoundedCornerShape(50))
                        .bounceClick {
                            editingShortcut = null
                            showEditor = true
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("add_custom_shortcut_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = colors.accent, modifier = Modifier.size(15.dp))
                    Text("Add", color = colors.accent, style = MaterialTheme.typography.labelMedium)
                }
            }

            if (customShortcuts.isNotEmpty()) {
                customShortcuts.chunked(columns).forEach { rowShortcuts ->
                    Row(horizontalArrangement = Arrangement.spacedBy(KEY_GAP)) {
                        rowShortcuts.forEach { shortcut ->
                            ShortcutTile(
                                label = shortcut.label,
                                combo = shortcut.describe(hostOs),
                                icon = Icons.Rounded.Bolt,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("custom_shortcut_${shortcut.id}"),
                                accentBorder = true,
                                pinned = shortcut.pinned,
                                onLongClick = {
                                    editingShortcut = shortcut
                                    showEditor = true
                                },
                                onClick = { onCustomShortcut(shortcut) }
                            )
                        }
                        repeat(columns - rowShortcuts.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                Text(
                    "Built-in",
                    color = colors.textMuted,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                )
            }

            actions.chunked(columns).forEach { rowActions ->
                Row(horizontalArrangement = Arrangement.spacedBy(KEY_GAP)) {
                    rowActions.forEach { action ->
                        ShortcutTile(
                            label = action.label,
                            combo = hostOs.describe(action),
                            icon = action.icon(),
                            modifier = Modifier.weight(1f),
                            onClick = { onShortcut(action) }
                        )
                    }
                    repeat(columns - rowActions.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Text(
                "Combos shown for ${hostOs.label}. Change the host system in Settings.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
                modifier = Modifier.padding(4.dp)
            )
        }
    }

    if (showEditor) {
        CustomShortcutEditorDialog(
            hostOs = hostOs,
            initial = editingShortcut,
            onDismiss = { showEditor = false },
            onSave = { shortcut ->
                onSaveCustomShortcut(shortcut)
                showEditor = false
            },
            onDelete = editingShortcut?.let { existing ->
                {
                    onDeleteCustomShortcut(existing.id)
                    showEditor = false
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShortcutTile(
    label: String,
    combo: String,
    icon: ImageVector,
    modifier: Modifier,
    accentBorder: Boolean = false,
    pinned: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val colors = AppTheme.colors
    val borderColor = if (accentBorder) colors.accent.copy(alpha = 0.4f) else colors.outline
    val clickModifier = if (onLongClick != null) {
        Modifier.combinedClickable(
            role = Role.Button,
            onLongClick = onLongClick,
            onClick = onClick
        )
    } else {
        Modifier.bounceClick(onClick = onClick)
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surfaceHigh)
            .border(1.dp, borderColor, RoundedCornerShape(16.dp))
            .then(clickModifier)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(icon, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
            if (pinned) {
                Icon(Icons.Rounded.PushPin, contentDescription = "Pinned", tint = colors.accent, modifier = Modifier.size(11.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = colors.text, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(combo, color = colors.textMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun CustomShortcutEditorDialog(
    hostOs: HostOs,
    initial: CustomShortcut?,
    onDismiss: () -> Unit,
    onSave: (CustomShortcut) -> Unit,
    onDelete: (() -> Unit)?
) {
    val colors = AppTheme.colors
    var label by remember(initial?.id) { mutableStateOf(initial?.label.orEmpty()) }
    var modifiers by remember(initial?.id) { mutableIntStateOf(initial?.modifiers ?: 0) }
    var keyCode by remember(initial?.id) { mutableStateOf(initial?.keyCode ?: HidKeyCodes.NONE) }
    var pinned by remember(initial?.id) { mutableStateOf(initial?.pinned ?: true) }
    var selectedCategory by remember(initial?.id) {
        mutableStateOf(
            if (initial != null && initial.keyCode != HidKeyCodes.NONE) {
                ShortcutKeyCategory.categoryFor(initial.keyCode)
            } else {
                ShortcutKeyCategory.LETTERS
            }
        )
    }

    val isValid = (modifiers and 0xFF) != 0 || keyCode != HidKeyCodes.NONE
    val preview = if (isValid) hostOs.describeKeyCombo(modifiers, keyCode) else "Choose a modifier or key"

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        AppCard(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (initial == null) "New shortcut" else "Edit shortcut",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.text,
                        modifier = Modifier.weight(1f)
                    )
                    IconAction(Icons.Rounded.Close, "Close", onDismiss, size = 34.dp)
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isValid) colors.accentSoft else colors.surfaceHigh)
                        .border(1.dp, if (isValid) colors.accent.copy(alpha = 0.5f) else colors.outline, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("shortcut_preview"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        preview,
                        color = if (isValid) colors.accent else colors.textMuted,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (initial == null) {
                    val presets = remember(hostOs) { customShortcutPresets(hostOs) }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Quick presets", color = colors.textMuted, style = MaterialTheme.typography.labelSmall)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            presets.forEach { preset ->
                                val presetCombo = hostOs.describeKeyCombo(preset.modifiers, preset.keyCode)
                                Text(
                                    "${preset.label} · $presetCombo",
                                    color = colors.textSecondary,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(colors.surfaceHigh)
                                        .border(1.dp, colors.outline, RoundedCornerShape(50))
                                        .bounceClick {
                                            label = preset.label
                                            modifiers = preset.modifiers
                                            keyCode = preset.keyCode
                                            if (preset.keyCode != HidKeyCodes.NONE) {
                                                selectedCategory = ShortcutKeyCategory.categoryFor(preset.keyCode)
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    placeholder = { Text("Name (optional, e.g. Voice typing)", color = colors.textMuted) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("shortcut_label_field"),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surfaceHigh,
                        unfocusedContainerColor = colors.surfaceHigh,
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.outline,
                        focusedTextColor = colors.text,
                        unfocusedTextColor = colors.text,
                        cursorColor = colors.accent
                    )
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Pin to touchpad", color = colors.text, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Show above mouse buttons for 1-tap access",
                            color = colors.textMuted,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = pinned,
                        onCheckedChange = { pinned = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.onAccent,
                            checkedTrackColor = colors.accent,
                            uncheckedThumbColor = colors.textMuted,
                            uncheckedTrackColor = colors.surfaceHigh,
                            uncheckedBorderColor = colors.outlineStrong
                        ),
                        modifier = Modifier.testTag("pin_shortcut_switch")
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Modifiers", color = colors.textMuted, style = MaterialTheme.typography.labelSmall)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val modDefs = listOf(
                            Triple("Ctrl", HidKeyCodes.MOD_LEFT_CTRL.toInt(), "mod_ctrl"),
                            Triple("Shift", HidKeyCodes.MOD_LEFT_SHIFT.toInt(), "mod_shift"),
                            Triple(hostOs.altKeyLabel.lowercase().replaceFirstChar { it.uppercase() }, HidKeyCodes.MOD_LEFT_ALT.toInt(), "mod_alt"),
                            Triple(hostOs.superKeyLabel.lowercase().replaceFirstChar { it.uppercase() }, HidKeyCodes.MOD_LEFT_GUI.toInt(), "mod_gui")
                        )
                        modDefs.forEach { (modLabel, bit, tag) ->
                            val selected = (modifiers and bit) != 0
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) colors.accent else colors.surfaceHigh)
                                    .border(1.dp, if (selected) colors.accent else colors.outline, RoundedCornerShape(12.dp))
                                    .bounceClick { modifiers = modifiers xor bit }
                                    .testTag(tag),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    modLabel,
                                    color = if (selected) colors.onAccent else colors.textSecondary,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Key", color = colors.textMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                        val noneSelected = keyCode == HidKeyCodes.NONE
                        Text(
                            "None",
                            color = if (noneSelected) colors.onAccent else colors.textSecondary,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (noneSelected) colors.accent else colors.surfaceHigh)
                                .border(1.dp, if (noneSelected) colors.accent else colors.outline, RoundedCornerShape(50))
                                .bounceClick { keyCode = HidKeyCodes.NONE }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }

                    SegmentedControl(
                        options = ShortcutKeyCategory.entries.map { it.label },
                        selectedIndex = ShortcutKeyCategory.entries.indexOf(selectedCategory),
                        onSelect = { idx -> selectedCategory = ShortcutKeyCategory.entries[idx] },
                        height = 34.dp
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        selectedCategory.keys.chunked(selectedCategory.columns).forEach { rowKeys ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                rowKeys.forEach { option ->
                                    val selected = keyCode == option.keyCode
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (selected) colors.accent else colors.surfaceHigh)
                                            .border(1.dp, if (selected) colors.accent else colors.outline, RoundedCornerShape(10.dp))
                                            .bounceClick { keyCode = option.keyCode },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            option.label,
                                            color = if (selected) colors.onAccent else colors.text,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                repeat(selectedCategory.columns - rowKeys.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onDelete != null) {
                        IconAction(
                            icon = Icons.Rounded.Delete,
                            contentDescription = "Delete shortcut",
                            onClick = onDelete,
                            tint = colors.danger,
                            size = 48.dp,
                            modifier = Modifier.testTag("delete_custom_shortcut_button")
                        )
                    }
                    PrimaryButton(
                        text = "Cancel",
                        onClick = onDismiss,
                        tonal = true,
                        modifier = Modifier.weight(1f)
                    )
                    PrimaryButton(
                        text = "Save",
                        enabled = isValid,
                        onClick = {
                            onSave(
                                CustomShortcut(
                                    id = initial?.id ?: CustomShortcut.newId(),
                                    label = label,
                                    modifiers = modifiers and 0xFF,
                                    keyCode = keyCode,
                                    pinned = pinned
                                )
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_custom_shortcut_button")
                    )
                }
            }
        }
    }
}

@Composable
private fun DirectTypeTab(
    onSendText: (String, () -> Unit) -> Unit,
    onStreamText: (old: String, new: String) -> Unit,
    onTypeClipboard: () -> Unit,
    snippets: List<String>,
    onTypeSnippet: (String) -> Unit,
    onSaveSnippet: (String) -> Unit,
    onDeleteSnippet: (String) -> Unit
) {
    val colors = AppTheme.colors
    var textInput by rememberSaveable { mutableStateOf("") }
    var isSending by rememberSaveable { mutableStateOf(false) }
    var liveTyping by rememberSaveable { mutableStateOf(false) }

    fun sendBatch() {
        if (textInput.isEmpty() || isSending) return
        isSending = true
        onSendText(textInput) {
            textInput = ""
            isSending = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Live typing", color = colors.text, style = MaterialTheme.typography.titleSmall)
                Text(
                    if (liveTyping) "Every change, including autocorrect and voice, appears on the host instantly."
                    else "Compose here, then send in one go. Works with voice typing.",
                    color = colors.textMuted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Switch(
                checked = liveTyping,
                onCheckedChange = {
                    liveTyping = it
                    textInput = ""
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = colors.onAccent,
                    checkedTrackColor = colors.accent,
                    uncheckedThumbColor = colors.textMuted,
                    uncheckedTrackColor = colors.surfaceHigh,
                    uncheckedBorderColor = colors.outlineStrong
                ),
                modifier = Modifier.testTag("live_typing_switch")
            )
        }

        OutlinedTextField(
            value = textInput,
            onValueChange = { newVal ->
                if (liveTyping) onStreamText(textInput, newVal)
                textInput = newVal
            },
            placeholder = {
                Text(
                    if (liveTyping) "Start typing. It appears on the host." else "Type or dictate text…",
                    color = colors.textMuted
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .testTag("text_input_field"),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceHigh,
                unfocusedContainerColor = colors.surfaceHigh,
                focusedBorderColor = colors.accent,
                unfocusedBorderColor = colors.outline,
                focusedTextColor = colors.text,
                unfocusedTextColor = colors.text,
                cursorColor = colors.accent
            ),
            shape = RoundedCornerShape(16.dp),
            maxLines = 3,
            keyboardOptions = KeyboardOptions(imeAction = if (liveTyping) ImeAction.Done else ImeAction.Send),
            keyboardActions = KeyboardActions(
                onSend = { sendBatch() },
                onDone = {
                    // Enter in live mode goes to the host and starts a fresh line locally.
                    onStreamText("", "\n")
                    textInput = ""
                }
            )
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!liveTyping) {
                PrimaryButton(
                    text = if (isSending) "Sending…" else "Send",
                    icon = Icons.AutoMirrored.Rounded.Send,
                    onClick = { sendBatch() },
                    enabled = textInput.isNotEmpty() && !isSending,
                    modifier = Modifier.weight(1f).testTag("send_text_button")
                )
            }
            PrimaryButton(
                text = "Type clipboard",
                icon = Icons.Rounded.ContentPaste,
                onClick = onTypeClipboard,
                tonal = true,
                modifier = Modifier.weight(1f)
            )
            AnimatedVisibility(visible = textInput.isNotBlank() && !liveTyping, enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
                IconAction(Icons.Rounded.BookmarkAdd, "Save as snippet", { onSaveSnippet(textInput) })
            }
            AnimatedVisibility(visible = textInput.isNotEmpty(), enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
                // Clears the local field only; nothing is deleted on the host.
                IconAction(Icons.Rounded.Close, "Clear field", { textInput = "" })
            }
        }

        SnippetsSection(snippets, onTypeSnippet, onDeleteSnippet)
    }
}

/** Saved phrases: tap to type on the host, long-press to delete. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun SnippetsSection(
    snippets: List<String>,
    onTypeSnippet: (String) -> Unit,
    onDeleteSnippet: (String) -> Unit
) {
    val colors = AppTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    ) {
        Icon(Icons.Rounded.Bookmarks, null, tint = colors.accent, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text("Snippets", color = colors.text, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.width(8.dp))
        Text(
            if (snippets.isEmpty()) "Type something above and tap the bookmark to save it"
            else "Tap to type · long-press to delete",
            color = colors.textMuted,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
    if (snippets.isNotEmpty()) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.testTag("snippets_row")
        ) {
            snippets.forEach { snippet ->
                Text(
                    snippet.replace('\n', '⏎'),
                    color = colors.text,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .widthIn(max = 220.dp)
                        .clip(RoundedCornerShape(50))
                        .background(colors.surfaceHigh)
                        .border(1.dp, colors.outline, RoundedCornerShape(50))
                        .combinedClickable(
                            role = Role.Button,
                            onLongClick = { onDeleteSnippet(snippet) },
                            onClick = { onTypeSnippet(snippet) }
                        )
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}
