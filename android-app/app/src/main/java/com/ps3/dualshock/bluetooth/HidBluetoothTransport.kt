package com.ps3.dualshock.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import com.ps3.dualshock.model.ControllerState
import java.util.concurrent.Executors

/**
 * Native Bluetooth HID Gamepad profile (Android 9+ / API 28+).
 * Allows pairing directly with laptops/PCs/Android TV without extra laptop software.
 */
@RequiresApi(Build.VERSION_CODES.P)
class HidBluetoothTransport(
    private val context: Context,
    private val adapter: BluetoothAdapter?,
    private val listener: TransportListener
) : ControllerTransport {

    override val mode: TransportMode = TransportMode.HID_GAMEPAD

    @Volatile
    override var connectionState: ConnectionState = ConnectionState.DISCONNECTED
        private set

    private val executor = Executors.newSingleThreadExecutor()
    private var hidDevice: BluetoothHidDevice? = null
    private var targetDevice: BluetoothDevice? = null
    private var connectedHost: BluetoothDevice? = null
    private var appRegistered = false

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        @SuppressLint("MissingPermission")
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            appRegistered = registered
            if (registered) {
                val target = targetDevice
                if (target != null) {
                    hidDevice?.connect(target)
                }
            } else {
                connectionState = ConnectionState.DISCONNECTED
                listener.onConnectionStateChanged(ConnectionState.DISCONNECTED, null, "HID unregistered")
            }
        }

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
            val name = device?.name ?: device?.address
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connectedHost = device
                    connectionState = ConnectionState.CONNECTED
                    listener.onConnectionStateChanged(
                        ConnectionState.CONNECTED,
                        name,
                        "Connected as BT HID Gamepad"
                    )
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    connectionState = ConnectionState.CONNECTING
                    listener.onConnectionStateChanged(
                        ConnectionState.CONNECTING,
                        name,
                        "Connecting HID to $name…"
                    )
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    connectedHost = null
                    connectionState = ConnectionState.DISCONNECTED
                    listener.onConnectionStateChanged(
                        ConnectionState.DISCONNECTED,
                        name,
                        "HID Disconnected"
                    )
                }
            }
        }
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        @SuppressLint("MissingPermission")
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
            if (profile == BluetoothProfile.HID_DEVICE && proxy is BluetoothHidDevice) {
                hidDevice = proxy
                val sdp = BluetoothHidDeviceAppSdpSettings(
                    "PS3 DualShock 3",
                    "Wireless Android DualShock 3 Gamepad",
                    "PS3Controller",
                    BluetoothHidDevice.SUBCLASS2_GAMEPAD,
                    HidDescriptor.GAMEPAD_DESCRIPTOR
                )
                proxy.registerApp(sdp, null, null, executor, hidCallback)
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                hidDevice = null
                connectedHost = null
                appRegistered = false
                connectionState = ConnectionState.DISCONNECTED
                listener.onConnectionStateChanged(ConnectionState.DISCONNECTED, null, "HID service lost")
            }
        }
    }

    @SuppressLint("MissingPermission")
    override fun connect(device: BluetoothDevice) {
        if (adapter == null) {
            listener.onConnectionStateChanged(ConnectionState.DISCONNECTED, null, "Bluetooth unavailable")
            return
        }
        targetDevice = device
        connectionState = ConnectionState.CONNECTING
        val name = device.name ?: device.address
        listener.onConnectionStateChanged(ConnectionState.CONNECTING, name, "Registering HID Gamepad…")

        val activeHid = hidDevice
        if (activeHid != null && appRegistered) {
            activeHid.connect(device)
        } else {
            adapter.getProfileProxy(context, profileListener, BluetoothProfile.HID_DEVICE)
        }
    }

    @SuppressLint("MissingPermission")
    override fun sendState(state: ControllerState) {
        val hid = hidDevice ?: return
        val host = connectedHost ?: return
        hid.sendReport(host, HidDescriptor.REPORT_ID, state.toHidReport())
    }

    @SuppressLint("MissingPermission")
    override fun disconnect() {
        val host = connectedHost
        val hid = hidDevice
        if (host != null && hid != null) {
            hid.disconnect(host)
        }
        if (hid != null && appRegistered) {
            hid.unregisterApp()
            appRegistered = false
        }
        if (hid != null) {
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid)
        }
        hidDevice = null
        connectedHost = null
        targetDevice = null
        connectionState = ConnectionState.DISCONNECTED
        listener.onConnectionStateChanged(ConnectionState.DISCONNECTED, null, "Disconnected")
    }
}
