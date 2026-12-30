package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.bluetooth.HidConnectionState
import com.example.model.ConnectionTransport
import com.example.model.SettingsRepository
import com.example.ui.components.subtitle
import com.example.ui.components.title
import com.example.wifi.WifiHidManager
import com.example.wifi.WifiHostModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConnectionUxTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("hid_remote_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun settingsRepositoryPersistsLastTransportAndPreservesOnReset() {
        val repo = SettingsRepository(context)
        assertEquals(ConnectionTransport.BLUETOOTH, repo.settings.value.lastTransport)

        repo.setLastWifiHost("192.168.10.25", "legion")
        assertEquals("192.168.10.25", repo.settings.value.lastWifiHost)
        assertEquals("legion", repo.settings.value.lastWifiHostName)
        assertEquals(ConnectionTransport.WIFI, repo.settings.value.lastTransport)

        repo.resetToDefaults()
        assertEquals("192.168.10.25", repo.settings.value.lastWifiHost)
        assertEquals("legion", repo.settings.value.lastWifiHostName)
        assertEquals(ConnectionTransport.WIFI, repo.settings.value.lastTransport)

        repo.setLastConnectedDevice("3C:22:FB:10:4A:01")
        assertEquals("3C:22:FB:10:4A:01", repo.settings.value.lastConnectedDeviceAddress)
        assertEquals(ConnectionTransport.BLUETOOTH, repo.settings.value.lastTransport)

        // Verify persisted across fresh repository instance.
        val reloaded = SettingsRepository(context)
        assertEquals(ConnectionTransport.BLUETOOTH, reloaded.settings.value.lastTransport)
        assertEquals("3C:22:FB:10:4A:01", reloaded.settings.value.lastConnectedDeviceAddress)
    }

    @Test
    fun settingsRepositoryMigratesLegacyLastWifiHostToWifiTransport() {
        context.getSharedPreferences("hid_remote_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("last_wifi_host", "192.168.10.99")
            .putString("last_wifi_host_name", "office-pc")
            .remove("last_transport")
            .commit()

        val repo = SettingsRepository(context)
        assertEquals(ConnectionTransport.WIFI, repo.settings.value.lastTransport)
        assertEquals("192.168.10.99", repo.settings.value.lastWifiHost)
        assertEquals("office-pc", repo.settings.value.lastWifiHostName)
    }

    @Test
    fun statusBarLabelsAreConciseForConnectedConnectingAndIdleStates() {
        val wifiConnected = HidConnectionState.Connected(null, "legion", "192.168.10.25:53535", isWifi = true)
        assertEquals("legion", wifiConnected.title())
        assertEquals("Wi-Fi", wifiConnected.subtitle())

        val btConnected = HidConnectionState.Connected(null, "MacBook", "3C:22:FB:10:4A:01", isWifi = false)
        assertEquals("MacBook", btConnected.title())
        assertEquals("Bluetooth", btConnected.subtitle())

        val initialConnecting = HidConnectionState.Connecting("legion", "192.168.10.25:53535", attempt = 0, isWifi = true)
        assertEquals("legion", initialConnecting.title())
        assertEquals("Connecting…", initialConnecting.subtitle())

        val reconnecting = HidConnectionState.Connecting("legion", "192.168.10.25:53535", attempt = 1, isWifi = true)
        assertEquals("legion", reconnecting.title())
        assertEquals("Reconnecting…", reconnecting.subtitle())

        assertEquals("Not connected", HidConnectionState.ReadyToConnect.title())
        assertEquals("Tap to connect", HidConnectionState.ReadyToConnect.subtitle())

        assertEquals("Bluetooth is off", HidConnectionState.BluetoothOff.title())
        assertEquals("Tap to connect", HidConnectionState.BluetoothOff.subtitle())
    }

    @Test
    fun selectFallbackHostMatchesPreferredNameOrSoleReceiver() {
        val legion = WifiHostModel("legion", "192.168.10.25", 53535)
        val desk = WifiHostModel("OFFICE-PC", "192.168.10.42", 53535)

        assertNull(WifiHidManager.selectFallbackHost(emptyList(), "legion"))
        assertEquals(legion, WifiHidManager.selectFallbackHost(listOf(legion), null))
        assertEquals(legion, WifiHidManager.selectFallbackHost(listOf(legion), "RENAMED-PC"))
        assertEquals(desk, WifiHidManager.selectFallbackHost(listOf(legion, desk), "office-pc"))
        assertNull(WifiHidManager.selectFallbackHost(listOf(legion, desk), "UNKNOWN"))
        assertNull(WifiHidManager.selectFallbackHost(listOf(legion, desk), null))
    }

    @Test
    fun settingsRepositoryPersistsVolumeButtonsNavigateAndResetsToTrue() {
        val repo = SettingsRepository(context)
        assertTrue(repo.settings.value.volumeButtonsNavigate)

        repo.updateSettings(repo.settings.value.copy(volumeButtonsNavigate = false))
        assertFalse(repo.settings.value.volumeButtonsNavigate)

        val reloaded = SettingsRepository(context)
        assertFalse(reloaded.settings.value.volumeButtonsNavigate)

        reloaded.resetToDefaults()
        assertTrue(reloaded.settings.value.volumeButtonsNavigate)
    }
}
