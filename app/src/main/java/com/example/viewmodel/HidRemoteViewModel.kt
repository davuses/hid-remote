package com.example.viewmodel

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Display
import android.view.Surface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.bluetooth.BluetoothDeviceModel
import com.example.bluetooth.BluetoothHidManager
import com.example.bluetooth.HidConnectionState
import com.example.hid.CharToHidMapper
import com.example.hid.HidKeyCodes
import com.example.hid.HidMouseButtons
import com.example.hid.HidReportSender
import com.example.input.GyroPointer
import com.example.input.PointerAccelerator
import com.example.input.ScrollAccumulator
import com.example.input.TextDiff
import com.example.input.VolumeButtonNavigator
import com.example.model.ConnectionTransport
import com.example.model.CustomShortcut
import com.example.model.HostCommand
import com.example.model.SettingsRepository
import com.example.model.ShortcutAction
import com.example.model.UserSettings
import com.example.model.commandFor
import com.example.wifi.WifiHidManager
import com.example.wifi.WifiHostModel
import com.example.wifi.WifiProtocol
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Top-level destinations. [depth] drives the direction of the transition between them. */
enum class AppScreen(val depth: Int) {
    REMOTE(0), DEVICES(1), SETTINGS(1), MEDIA(1), KEYBOARD(1), HELP(2)
}

/** Direction of a three-finger swipe, in finger-motion terms. */
enum class SwipeDirection { UP, DOWN, LEFT, RIGHT }

/** Sticky modifier state: one-shot modifiers clear after the next key or click; locked ones stay. */
data class ModifierState(val oneShot: Int = 0, val locked: Int = 0) {
    val active: Int get() = oneShot or locked
}

class HidRemoteViewModel(application: Application) : AndroidViewModel(application) {

    private val hidManager = BluetoothHidManager(application)
    private val wifiManager = WifiHidManager()
    private val activeSender: HidReportSender
        get() = if (wifiManager.isConnected) wifiManager.sender else hidManager.sender
    private val settingsRepository = SettingsRepository(application)
    private val vibrator = application.getSystemService(Vibrator::class.java)
    private val sensorManager = application.getSystemService(SensorManager::class.java)
    private val displayManager = application.getSystemService(DisplayManager::class.java)
    private val gyroscope: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val gravitySensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private val accelerometer: Sensor? =
        if (gravitySensor == null) sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) else null

    val connectionState: StateFlow<HidConnectionState> =
        combine(hidManager.connectionState, wifiManager.connectionState) { bt, wifi ->
            if (wifi is HidConnectionState.Connected || wifi is HidConnectionState.Connecting) wifi else bt
        }.stateIn(viewModelScope, SharingStarted.Eagerly, hidManager.connectionState.value)
    val pairedDevices: StateFlow<List<BluetoothDeviceModel>> = hidManager.pairedDevices
    val wifiHosts: StateFlow<List<WifiHostModel>> = wifiManager.discoveredHosts
    val isWifiScanning: StateFlow<Boolean> = wifiManager.isScanning
    val settings: StateFlow<UserSettings> = settingsRepository.settings
    val capsLockOn: StateFlow<Boolean> =
        combine(hidManager.capsLockOn, wifiManager.capsLockOn, wifiManager.connectionState) { bt, wifi, wifiState ->
            if (wifiState is HidConnectionState.Connected) wifi else bt
        }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val localMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = merge(hidManager.events, wifiManager.events, localMessages)
        .shareIn(viewModelScope, SharingStarted.Eagerly)

    private val backStack = ArrayDeque<AppScreen>()
    private val _screen = MutableStateFlow(AppScreen.REMOTE)
    val screen: StateFlow<AppScreen> = _screen.asStateFlow()

    private val _isKeyboardOpen = MutableStateFlow(false)
    val isKeyboardOpen: StateFlow<Boolean> = _isKeyboardOpen.asStateFlow()

    private val _isDragLockActive = MutableStateFlow(false)
    val isDragLockActive: StateFlow<Boolean> = _isDragLockActive.asStateFlow()

    private val _isTapDragActive = MutableStateFlow(false)
    val isTapDragActive: StateFlow<Boolean> = _isTapDragActive.asStateFlow()

    private val _modifiers = MutableStateFlow(ModifierState())
    val modifiers: StateFlow<ModifierState> = _modifiers.asStateFlow()

    /** True when the phone has a gyroscope, so the air mouse can be offered at all. */
    val isAirMouseAvailable: Boolean = gyroscope != null

    private val _isAirMouseActive = MutableStateFlow(false)
    val isAirMouseActive: StateFlow<Boolean> = _isAirMouseActive.asStateFlow()

    private val _isLandscapeMouseMode = MutableStateFlow(false)
    val isLandscapeMouseMode: StateFlow<Boolean> = _isLandscapeMouseMode.asStateFlow()

    private val _isBackGestureLocked = MutableStateFlow(false)
    val isBackGestureLocked: StateFlow<Boolean> = _isBackGestureLocked.asStateFlow()

    // Pointer pipeline (touch events arrive on the main thread; air mouse runs on sensorThread)
    private val accelerator = PointerAccelerator()
    private val verticalScroll = ScrollAccumulator()
    private val horizontalScroll = ScrollAccumulator()
    private val hiResVerticalScroll = ScrollAccumulator(dpPerTick = SCROLL_DP_PER_TICK / HIRES_WHEEL_UNITS_PER_TICK)
    private val hiResHorizontalScroll = ScrollAccumulator(dpPerTick = SCROLL_DP_PER_TICK / HIRES_WHEEL_UNITS_PER_TICK)
    private val gyroPointer = GyroPointer()
    private var gravX = 0f
    private var gravY = 0f
    private var gravZ = 9.81f
    private var hasGravity = false
    @Volatile private var displayRotation: Int = Surface.ROTATION_0
    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) updateDisplayRotation()
        }
    }
    private val gyroListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_GRAVITY -> {
                    gravX = event.values[0]
                    gravY = event.values[1]
                    gravZ = event.values[2]
                    hasGravity = true
                }
                Sensor.TYPE_ACCELEROMETER -> {
                    if (!hasGravity) {
                        gravX = event.values[0]
                        gravY = event.values[1]
                        gravZ = event.values[2]
                        hasGravity = true
                    } else {
                        val alpha = 0.8f
                        gravX = alpha * gravX + (1f - alpha) * event.values[0]
                        gravY = alpha * gravY + (1f - alpha) * event.values[1]
                        gravZ = alpha * gravZ + (1f - alpha) * event.values[2]
                    }
                }
                Sensor.TYPE_GYROSCOPE -> {
                    val out = gyroPointer.process(
                        gx = event.values[0],
                        gy = event.values[1],
                        gz = event.values[2],
                        gravX = gravX,
                        gravY = gravY,
                        gravZ = gravZ,
                        timestampNs = event.timestamp,
                        displayRotation = displayRotation
                    )
                    if (out.dx != 0 || out.dy != 0) activeSender.move(out.dx, out.dy)
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val volumeNavigator = VolumeButtonNavigator(
        onShortPress = { forward ->
            sendKey(
                HidKeyCodes.MOD_NONE,
                if (forward) HidKeyCodes.KEY_RIGHT else HidKeyCodes.KEY_LEFT
            )
        },
        onLongPressSideButton = { forward, pressed ->
            onSideButton(forward, pressed)
        },
        scheduleLongPress = { delayMs, action ->
            val runnable = Runnable { action() }
            mainHandler.postDelayed(runnable, delayMs)
            runnable
        },
        cancelScheduled = { token ->
            (token as? Runnable)?.let { mainHandler.removeCallbacks(it) }
        }
    )
    private var physicalButtons = 0
    private var backgroundJob: Job? = null
    private var userDisconnectedWifi = false

    init {
        hidManager.initialize()

        viewModelScope.launch {
            settings.collect { s ->
                accelerator.sensitivity = s.mouseSensitivity
                accelerator.acceleration = s.accelerationCurve
                gyroPointer.sensitivity = s.airMouseSensitivity
                val dpPerTick = SCROLL_DP_PER_TICK / s.scrollSensitivity.coerceAtLeast(0.1f)
                verticalScroll.dpPerTick = dpPerTick
                horizontalScroll.dpPerTick = dpPerTick
                hiResVerticalScroll.dpPerTick = dpPerTick / HIRES_WHEEL_UNITS_PER_TICK
                hiResHorizontalScroll.dpPerTick = dpPerTick / HIRES_WHEEL_UNITS_PER_TICK
                if (!s.volumeButtonsNavigate) volumeNavigator.releaseAll()
            }
        }

        viewModelScope.launch {
            combine(
                settings
                    .map {
                        if (it.autoReconnect && it.lastTransport == ConnectionTransport.BLUETOOTH) {
                            it.lastConnectedDeviceAddress
                        } else {
                            null
                        }
                    }
                    .distinctUntilChanged(),
                wifiManager.connectionState
                    .map { it is HidConnectionState.Connected || it is HidConnectionState.Connecting }
                    .distinctUntilChanged()
            ) { btTarget, wifiActive ->
                if (wifiActive) null else btTarget
            }.collect { hidManager.setReconnectTarget(it) }
        }

        viewModelScope.launch {
            connectionState.collect { state ->
                if (state is HidConnectionState.Connected) {
                    if (state.isWifi) {
                        val parsed = WifiProtocol.parseHostPort(state.address)
                        val savedHost = when {
                            parsed == null -> state.address
                            parsed.second == WifiProtocol.DEFAULT_PORT -> parsed.first
                            else -> "${parsed.first}:${parsed.second}"
                        }
                        settingsRepository.setLastWifiHost(savedHost, state.deviceName)
                    } else {
                        settingsRepository.setLastConnectedDevice(state.address)
                    }
                } else {
                    // Host is gone: every held input is implicitly released.
                    volumeNavigator.clearHeldStateOnly()
                    physicalButtons = 0
                    _isDragLockActive.value = false
                    _isTapDragActive.value = false
                    _modifiers.value = ModifierState()
                    setAirMouse(false)
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Touchpad
    // ------------------------------------------------------------------

    fun onPointerDown() {
        accelerator.reset()
        verticalScroll.reset()
        horizontalScroll.reset()
        hiResVerticalScroll.reset()
        hiResHorizontalScroll.reset()
        notifyAirMouseClickImpulse()
    }

    fun onPointerMove(dxDp: Float, dyDp: Float, eventTimeMs: Long) {
        val out = accelerator.process(dxDp, dyDp, eventTimeMs)
        activeSender.move(out.dx, out.dy)
    }

    /** Two-finger scroll deltas in dp, in finger-motion direction. */
    fun onScroll(dxDp: Float, dyDp: Float) {
        val natural = if (settings.value.naturalScroll) 1f else -1f
        if (wifiManager.supportsHiResScroll) {
            val wheel = hiResVerticalScroll.add(dyDp * natural)
            val pan = hiResHorizontalScroll.add(-dxDp * natural)
            wifiManager.sendHiResScroll(wheel, pan)
            return
        }
        // Natural: content follows the finger. HID wheel+ scrolls up, AC Pan+ scrolls right.
        val wheel = verticalScroll.add(dyDp * natural)
        val pan = horizontalScroll.add(-dxDp * natural)
        activeSender.scroll(wheel, pan)
    }

    /** The bar's scroll wheel behaves like a physical wheel: roll down to scroll down. */
    fun onWheelScroll(dyDp: Float) {
        if (wifiManager.supportsHiResScroll) {
            wifiManager.sendHiResScroll(hiResVerticalScroll.add(-dyDp), 0)
            return
        }
        activeSender.scroll(verticalScroll.add(-dyDp), 0)
    }

    fun onTap(fingers: Int, count: Int = 1) {
        val mask = when (fingers) {
            1 -> HidMouseButtons.LEFT
            2 -> HidMouseButtons.RIGHT
            else -> HidMouseButtons.MIDDLE
        }
        haptic(Haptic.CLICK)
        activeSender.click(mask.toInt(), count)
        consumeOneShotModifiers()
    }

    fun setTapDrag(active: Boolean) {
        if (_isTapDragActive.value == active) return
        _isTapDragActive.value = active
        if (active) haptic(Haptic.CLICK)
        pushHeldButtons()
        if (!active) consumeOneShotModifiers()
    }

    fun onSwipe(direction: SwipeDirection) {
        val action = when (direction) {
            SwipeDirection.UP -> ShortcutAction.TASK_VIEW
            SwipeDirection.DOWN -> ShortcutAction.SHOW_DESKTOP
            SwipeDirection.LEFT -> ShortcutAction.DESKTOP_RIGHT
            SwipeDirection.RIGHT -> ShortcutAction.DESKTOP_LEFT
        }
        performShortcut(action)
    }

    // ------------------------------------------------------------------
    // Air mouse (gyroscope pointer)
    // ------------------------------------------------------------------

    fun toggleAirMouse() {
        if (!_isAirMouseActive.value && connectionState.value !is HidConnectionState.Connected) {
            localMessages.tryEmit("Connect to a host first")
            return
        }
        setAirMouse(!_isAirMouseActive.value)
        if (_isAirMouseActive.value) {
            localMessages.tryEmit("Air mouse on: point the top of the phone at the screen. Tap the pad to click.")
        }
    }

    private fun setAirMouse(active: Boolean) {
        val gyro = gyroscope ?: return
        if (_isAirMouseActive.value == active) return
        _isAirMouseActive.value = active
        gyroPointer.reset()
        if (active) {
            hasGravity = false
            updateDisplayRotation()
            val thread = HandlerThread("air-mouse", Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
            val handler = Handler(thread.looper)
            sensorThread = thread
            sensorHandler = handler
            displayManager?.registerDisplayListener(displayListener, handler)
            haptic(Haptic.HEAVY)
            sensorManager?.registerListener(gyroListener, gyro, AIR_MOUSE_SAMPLING_PERIOD_US, handler)
            val orientationSensor = gravitySensor ?: accelerometer
            if (orientationSensor != null) {
                sensorManager?.registerListener(gyroListener, orientationSensor, GRAVITY_SAMPLING_PERIOD_US, handler)
            }
        } else {
            sensorManager?.unregisterListener(gyroListener)
            displayManager?.unregisterDisplayListener(displayListener)
            sensorHandler?.removeCallbacksAndMessages(null)
            sensorThread?.quitSafely()
            sensorHandler = null
            sensorThread = null
        }
    }

    private fun updateDisplayRotation() {
        displayRotation = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
    }

    private fun notifyAirMouseClickImpulse() {
        if (_isAirMouseActive.value) {
            gyroPointer.notifyClickImpulse(SystemClock.elapsedRealtimeNanos())
        }
    }

    fun toggleLandscapeMouseMode() {
        _isLandscapeMouseMode.value = !_isLandscapeMouseMode.value
        haptic(Haptic.TICK)
    }

    fun toggleBackGestureLock() {
        val locked = !_isBackGestureLocked.value
        _isBackGestureLocked.value = locked
        haptic(if (locked) Haptic.HEAVY else Haptic.TICK)
        localMessages.tryEmit(
            if (locked) "Back gestures locked" else "Back gestures unlocked"
        )
    }

    // ------------------------------------------------------------------
    // Physical mouse buttons bar
    // ------------------------------------------------------------------

    /** [leftSlot] is the on-screen position; left-handed mode swaps what each slot presses. */
    fun onBarButton(leftSlot: Boolean, pressed: Boolean) {
        val primary = leftSlot != settings.value.leftHandedMode
        val mask = (if (primary) HidMouseButtons.LEFT else HidMouseButtons.RIGHT).toInt()
        setPhysical(mask, pressed)
    }


    fun onSideButton(forward: Boolean, pressed: Boolean) {
        val mask = (if (forward) HidMouseButtons.FORWARD else HidMouseButtons.BACK).toInt()
        setPhysical(mask, pressed)
    }

    fun onHardwareKeyEvent(keyCode: Int, action: Int, repeatCount: Int, canceled: Boolean = false): Boolean =
        volumeNavigator.onKeyEvent(
            keyCode = keyCode,
            action = action,
            repeatCount = repeatCount,
            enabled = settings.value.volumeButtonsNavigate,
            connected = connectionState.value is HidConnectionState.Connected,
            canceled = canceled
        )

    fun releaseVolumeButtons() {
        volumeNavigator.releaseAll()
    }

    fun onMiddleClick() {
        notifyAirMouseClickImpulse()
        haptic(Haptic.CLICK)
        activeSender.click(HidMouseButtons.MIDDLE.toInt())
    }

    private fun setPhysical(mask: Int, pressed: Boolean) {
        physicalButtons = if (pressed) physicalButtons or mask else physicalButtons and mask.inv()
        if (pressed) {
            notifyAirMouseClickImpulse()
            haptic(Haptic.CLICK)
        }
        pushHeldButtons()
        if (!pressed) consumeOneShotModifiers()
    }

    fun toggleDragLock() {
        notifyAirMouseClickImpulse()
        _isDragLockActive.value = !_isDragLockActive.value
        haptic(Haptic.HEAVY)
        pushHeldButtons()
    }

    private fun pushHeldButtons() {
        var mask = physicalButtons
        if (_isDragLockActive.value || _isTapDragActive.value) mask = mask or HidMouseButtons.LEFT.toInt()
        activeSender.setHeldButtons(mask)
    }

    // ------------------------------------------------------------------
    // Keyboard
    // ------------------------------------------------------------------

    fun sendKey(modifier: Byte, keyCode: Byte) {
        haptic(Haptic.TICK)
        activeSender.tapKey(modifier.toInt(), keyCode)
        consumeOneShotModifiers()
    }

    fun sendConsumerKey(usage: Int) {
        haptic(Haptic.TICK)
        activeSender.tapConsumer(usage)
    }

    /** Tap: off → one-shot → off. Long-press: lock (or unlock). */
    fun toggleModifier(modifier: Byte) {
        val bit = modifier.toInt() and 0xFF
        val m = _modifiers.value
        _modifiers.value = when {
            m.locked and bit != 0 -> m.copy(locked = m.locked and bit.inv())
            m.oneShot and bit != 0 -> m.copy(oneShot = m.oneShot and bit.inv())
            else -> m.copy(oneShot = m.oneShot or bit)
        }
        haptic(Haptic.TICK)
        activeSender.setStickyModifiers(_modifiers.value.active)
    }

    fun lockModifier(modifier: Byte) {
        val bit = modifier.toInt() and 0xFF
        val m = _modifiers.value
        _modifiers.value = if (m.locked and bit != 0) {
            m.copy(locked = m.locked and bit.inv(), oneShot = m.oneShot and bit.inv())
        } else {
            m.copy(locked = m.locked or bit, oneShot = m.oneShot and bit.inv())
        }
        haptic(Haptic.HEAVY)
        activeSender.setStickyModifiers(_modifiers.value.active)
    }

    fun clearModifiers() {
        _modifiers.value = ModifierState()
        activeSender.setStickyModifiers(0)
    }

    private fun consumeOneShotModifiers() {
        val m = _modifiers.value
        if (m.oneShot == 0) return
        _modifiers.value = m.copy(oneShot = 0)
        activeSender.setStickyModifiers(m.locked)
    }

    fun sendText(text: String, onComplete: (() -> Unit)? = null) {
        if (wifiManager.supportsExtendedText) {
            if (text.isEmpty()) {
                onComplete?.invoke()
                return
            }
            wifiManager.sendUnicodeText(text) {
                onComplete?.let { done -> viewModelScope.launch { done() } }
            }
            return
        }
        val events = text.mapNotNull { CharToHidMapper.mapChar(it) }
        if (events.isEmpty()) {
            onComplete?.invoke()
            return
        }
        activeSender.typeKeys(events) {
            onComplete?.let { done -> viewModelScope.launch { done() } }
        }
    }

    /** Mirrors a live text field onto the host, including IME corrections and deletions. */
    fun streamTextChange(old: String, new: String) {
        val keystrokes = TextDiff.keystrokes(old, new)
        if (keystrokes.isNotEmpty()) sendText(keystrokes)
    }

    /** Types the phone's clipboard text on the host (instant paste over Wi-Fi when supported). */
    fun typeClipboard(text: String?) {
        if (text.isNullOrEmpty()) {
            localMessages.tryEmit("The phone's clipboard is empty")
            return
        }
        if (connectionState.value !is HidConnectionState.Connected) {
            localMessages.tryEmit("Connect to a host first")
            return
        }
        if (wifiManager.supportsExtendedText) {
            val utf8Size = text.toByteArray(Charsets.UTF_8).size
            if (utf8Size <= WifiProtocol.MAX_CLIPBOARD_BYTES) {
                wifiManager.sendClipboard(text, autoPaste = true)
                localMessages.tryEmit("Pasted clipboard (${text.length} chars)")
            } else {
                wifiManager.sendUnicodeText(text)
                localMessages.tryEmit("Typing ${text.length} characters")
            }
            return
        }
        val typable = text.count { CharToHidMapper.mapChar(it) != null }
        sendText(text)
        val skipped = text.length - typable
        localMessages.tryEmit(
            if (skipped > 0) "Typing $typable characters ($skipped unsupported skipped)" else "Typing $typable characters"
        )
    }

    /** Types a saved snippet on the host. */
    fun typeSnippet(text: String) {
        if (connectionState.value !is HidConnectionState.Connected) {
            localMessages.tryEmit("Connect to a host first")
            return
        }
        sendText(text)
    }

    fun saveSnippet(text: String) {
        val snippet = text.trim()
        if (snippet.isEmpty()) return
        val current = settings.value.snippets
        if (snippet in current) {
            localMessages.tryEmit("Already saved")
            return
        }
        updateSettings { it.copy(snippets = (listOf(snippet) + current).take(MAX_SNIPPETS)) }
        localMessages.tryEmit("Snippet saved")
    }

    fun deleteSnippet(text: String) {
        updateSettings { s -> s.copy(snippets = s.snippets.filterNot { it == text }) }
        localMessages.tryEmit("Snippet removed")
    }

    fun performCustomShortcut(shortcut: CustomShortcut) {
        if (!shortcut.isValid) return
        haptic(Haptic.CLICK)
        activeSender.tapKey(shortcut.modifiers, shortcut.keyCode)
    }

    fun saveCustomShortcut(shortcut: CustomShortcut) {
        if (!shortcut.isValid) return
        val resolvedLabel = shortcut.label.trim().ifEmpty { shortcut.describe(settings.value.hostOs) }
        val normalized = shortcut.copy(label = resolvedLabel, modifiers = shortcut.modifiers and 0xFF)
        val current = settings.value.customShortcuts
        if (current.any { it.id == normalized.id }) {
            updateSettings { s ->
                s.copy(customShortcuts = s.customShortcuts.map { if (it.id == normalized.id) normalized else it })
            }
            localMessages.tryEmit("Shortcut updated")
        } else {
            if (current.size >= CustomShortcut.MAX_COUNT) {
                localMessages.tryEmit("Maximum ${CustomShortcut.MAX_COUNT} custom shortcuts reached")
                return
            }
            updateSettings { s -> s.copy(customShortcuts = s.customShortcuts + normalized) }
            localMessages.tryEmit("Shortcut saved")
        }
    }

    fun deleteCustomShortcut(id: String) {
        updateSettings { s -> s.copy(customShortcuts = s.customShortcuts.filterNot { it.id == id }) }
        localMessages.tryEmit("Shortcut removed")
    }

    fun completeOnboarding() {
        updateSettings { it.copy(onboardingDone = true) }
    }

    fun performShortcut(action: ShortcutAction) {
        val os = settings.value.hostOs
        when (val command = os.commandFor(action)) {
            is HostCommand.Key -> {
                haptic(Haptic.CLICK)
                activeSender.tapKey(command.modifiers, command.keyCode)
            }
            is HostCommand.Consumer -> {
                haptic(Haptic.CLICK)
                activeSender.tapConsumer(command.usage)
            }
            null -> localMessages.tryEmit("Not available on ${os.label}")
        }
    }

    // ------------------------------------------------------------------
    // Dialogs & connection
    // ------------------------------------------------------------------

    fun navigate(to: AppScreen) {
        if (_screen.value == to) return
        if (to == AppScreen.REMOTE) {
            backStack.clear()
        } else {
            backStack.addLast(_screen.value)
        }
        if (to == AppScreen.DEVICES) {
            hidManager.refreshPairedDevices()
        }
        _screen.value = to
    }

    /** Returns false when already on the root screen (the system should handle Back). */
    fun navigateBack(): Boolean {
        if (_screen.value == AppScreen.REMOTE) return false
        _screen.value = backStack.removeLastOrNull() ?: AppScreen.REMOTE
        return true
    }

    fun refreshDevices() {
        hidManager.refreshPairedDevices()
    }

    fun scanWifiHosts(autoConnectSingle: Boolean = false) {
        wifiManager.scanHosts { hosts ->
            if (!autoConnectSingle || hosts.size != 1) return@scanHosts
            viewModelScope.launch {
                if (_screen.value != AppScreen.DEVICES) return@launch
                if (userDisconnectedWifi || wifiManager.isActive) return@launch
                val btState = hidManager.connectionState.value
                if (btState is HidConnectionState.Connected || btState is HidConnectionState.Connecting) return@launch
                val target = hosts[0]
                connectWifi(target.host, target.port, target.name)
            }
        }
    }

    fun connectWifi(hostInput: String, port: Int = WifiProtocol.DEFAULT_PORT, name: String? = null) {
        val parsed = WifiProtocol.parseHostPort(hostInput, port)
        if (parsed == null) {
            localMessages.tryEmit("Enter a valid IP address (e.g. 192.168.1.10)")
            return
        }
        val (host, resolvedPort) = parsed
        userDisconnectedWifi = false
        hidManager.setReconnectTarget(null)
        if (hidManager.connectionState.value is HidConnectionState.Connected ||
            hidManager.connectionState.value is HidConnectionState.Connecting
        ) {
            hidManager.disconnect()
        }
        if (_screen.value == AppScreen.DEVICES) navigateBack()
        wifiManager.connect(host, resolvedPort, name, isAutoReconnect = false)
    }

    fun toggleKeyboard() {
        _isKeyboardOpen.value = !_isKeyboardOpen.value
    }

    fun setKeyboardOpen(open: Boolean) {
        _isKeyboardOpen.value = open
    }

    fun connectDevice(device: BluetoothDevice) {
        userDisconnectedWifi = false
        if (wifiManager.isActive) wifiManager.disconnect()
        if (settings.value.autoReconnect) {
            hidManager.setReconnectTarget(device.address)
        }
        if (_screen.value == AppScreen.DEVICES) navigateBack()
        hidManager.connect(device)
    }

    fun disconnect() {
        if (wifiManager.isActive) {
            userDisconnectedWifi = true
            wifiManager.disconnect()
        } else {
            hidManager.disconnect()
        }
    }

    fun retryInitialization() {
        hidManager.initialize()
    }

    fun discoverableIntent(): Intent = hidManager.discoverableIntent()

    fun updateSettings(transform: (UserSettings) -> UserSettings) {
        settingsRepository.updateSettings(transform(settings.value))
    }

    fun showMessage(message: String) {
        localMessages.tryEmit(message)
    }

    fun resetSettings() {
        settingsRepository.resetToDefaults()
        localMessages.tryEmit("Settings restored to defaults")
    }

    fun onAppForegrounded() {
        backgroundJob?.cancel()
        backgroundJob = null
        hidManager.initialize()
        maybeAutoReconnectWifi()
    }

    private fun maybeAutoReconnectWifi() {
        val s = settings.value
        if (!s.autoReconnect || s.lastTransport != ConnectionTransport.WIFI || userDisconnectedWifi) return
        if (wifiManager.isActive) return
        val btState = hidManager.connectionState.value
        if (btState is HidConnectionState.Connected || btState is HidConnectionState.Connecting) return
        val savedHost = s.lastWifiHost?.takeIf { it.isNotBlank() } ?: return
        val parsed = WifiProtocol.parseHostPort(savedHost) ?: return
        wifiManager.connect(parsed.first, parsed.second, s.lastWifiHostName, isAutoReconnect = true)
    }

    /**
     * Leaving the app must never leave a key or button stuck down on the host. After a grace
     * period (so a quick app switch or a trip to Bluetooth settings doesn't drop anything) the
     * HID registration is released: no background work, and the phone's own Bluetooth keyboards,
     * mice and controllers work normally again. Opening the app reconnects automatically.
     */
    fun onAppBackgrounded() {
        volumeNavigator.clearHeldStateOnly()
        physicalButtons = 0
        _isDragLockActive.value = false
        _isTapDragActive.value = false
        _modifiers.value = ModifierState()
        setAirMouse(false)
        wifiManager.sender.releaseAll()
        hidManager.sender.releaseAll()

        backgroundJob?.cancel()
        val connected = connectionState.value is HidConnectionState.Connected
        if (connected && settings.value.stayConnectedInBackground) return
        backgroundJob = viewModelScope.launch {
            delay(BACKGROUND_GRACE_MS)
            wifiManager.disconnect()
            hidManager.suspend()
        }
    }

    // ------------------------------------------------------------------

    private enum class Haptic { TICK, CLICK, HEAVY }

    private fun haptic(kind: Haptic) {
        if (!settings.value.hapticFeedback) return
        val v = vibrator ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                v.vibrate(
                    VibrationEffect.createPredefined(
                        when (kind) {
                            Haptic.TICK -> VibrationEffect.EFFECT_TICK
                            Haptic.CLICK -> VibrationEffect.EFFECT_CLICK
                            Haptic.HEAVY -> VibrationEffect.EFFECT_HEAVY_CLICK
                        }
                    )
                )
            } else {
                val ms = when (kind) {
                    Haptic.TICK -> 8L
                    Haptic.CLICK -> 15L
                    Haptic.HEAVY -> 30L
                }
                v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Exception) {
        }
    }

    override fun onCleared() {
        super.onCleared()
        volumeNavigator.clearHeldStateOnly()
        setAirMouse(false)
        wifiManager.cleanup()
        hidManager.cleanup()
    }

    companion object {
        /** Finger travel (dp) per wheel notch at scroll sensitivity 1.0. */
        const val SCROLL_DP_PER_TICK = 14f

        /** Raw Windows WHEEL_DELTA units per standard wheel notch. */
        const val HIRES_WHEEL_UNITS_PER_TICK = 120f

        /** How long the host stays connected after the app leaves the screen. */
        const val BACKGROUND_GRACE_MS = 60_000L

        /** Air mouse sensor sampling rates: 200 Hz gyro, 100 Hz gravity/accelerometer fallback. */
        private const val AIR_MOUSE_SAMPLING_PERIOD_US = 5_000
        private const val GRAVITY_SAMPLING_PERIOD_US = 10_000

        const val MAX_SNIPPETS = 30
    }
}
