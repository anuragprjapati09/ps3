package com.ps3.dualshock.bluetooth

import android.bluetooth.BluetoothDevice
import com.ps3.dualshock.model.ControllerState

enum class TransportMode {
    SPP_BRIDGE,
    HID_GAMEPAD
}

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED
}

interface TransportListener {
    fun onConnectionStateChanged(state: ConnectionState, deviceName: String?, message: String?)
    fun onRumble(strongMotor: Int, weakMotor: Int)
}

interface ControllerTransport {
    val mode: TransportMode
    val connectionState: ConnectionState
    fun connect(device: BluetoothDevice)
    fun sendState(state: ControllerState)
    fun disconnect()
}
