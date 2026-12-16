package com.ps3.dualshock.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import com.ps3.dualshock.model.ControllerState
import java.io.IOException
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Connects over Bluetooth Classic RFCOMM (SPP) to the PS3 PC Receiver running on the laptop.
 * Uses latest-state conflation so analog stick motion never suffers from queue backlog.
 */
class SppBluetoothTransport(
    private val adapter: BluetoothAdapter?,
    private val listener: TransportListener
) : ControllerTransport {

    override val mode: TransportMode = TransportMode.SPP_BRIDGE

    @Volatile
    override var connectionState: ConnectionState = ConnectionState.DISCONNECTED
        private set

    private val running = AtomicBoolean(false)
    private val latestState = AtomicReference(ControllerState())
    private val stateLock = ReentrantLock()
    private val stateChanged = stateLock.newCondition()

    private var socket: BluetoothSocket? = null
    private var workerThread: Thread? = null
    private var readerThread: Thread? = null

    @SuppressLint("MissingPermission")
    override fun connect(device: BluetoothDevice) {
        disconnect()
        connectionState = ConnectionState.CONNECTING
        val deviceName = device.name ?: device.address
        listener.onConnectionStateChanged(ConnectionState.CONNECTING, deviceName, "Connecting to $deviceName…")

        running.set(true)
        workerThread = Thread({
            var activeSocket: BluetoothSocket? = null
            try {
                adapter?.cancelDiscovery()
                activeSocket = openRfcommSocket(device)
                socket = activeSocket
                connectionState = ConnectionState.CONNECTED
                listener.onConnectionStateChanged(
                    ConnectionState.CONNECTED,
                    deviceName,
                    "Connected via PC Bridge"
                )

                startRumbleReader(activeSocket, deviceName)
                runWriterLoop(activeSocket.outputStream)
            } catch (e: IOException) {
                if (running.get()) {
                    listener.onConnectionStateChanged(
                        ConnectionState.DISCONNECTED,
                        deviceName,
                        "SPP failed: ${e.message ?: "Check PC Receiver is running"}"
                    )
                }
            } finally {
                running.set(false)
                closeQuietly(activeSocket)
                socket = null
                connectionState = ConnectionState.DISCONNECTED
                listener.onConnectionStateChanged(ConnectionState.DISCONNECTED, null, null)
            }
        }, "ps3-spp-writer").apply {
            isDaemon = true
            start()
        }
    }

    override fun sendState(state: ControllerState) {
        latestState.set(state)
        stateLock.withLock {
            stateChanged.signalAll()
        }
    }

    override fun disconnect() {
        running.set(false)
        stateLock.withLock {
            stateChanged.signalAll()
        }
        closeQuietly(socket)
        socket = null
        workerThread = null
        readerThread = null
        if (connectionState != ConnectionState.DISCONNECTED) {
            connectionState = ConnectionState.DISCONNECTED
            listener.onConnectionStateChanged(ConnectionState.DISCONNECTED, null, "Disconnected")
        }
    }

    @Throws(IOException::class)
    private fun runWriterLoop(out: OutputStream) {
        var lastSentState: ControllerState? = null
        var lastSendTimeMs = 0L

        while (running.get()) {
            val current = latestState.get()
            val now = System.currentTimeMillis()
            val changed = current != lastSentState
            val keepaliveDue = (now - lastSendTimeMs) >= KEEPALIVE_MS

            if (changed || keepaliveDue) {
                out.write(current.toSppPacket())
                out.flush()
                lastSentState = current
                lastSendTimeMs = now
            }

            stateLock.withLock {
                if (running.get() && latestState.get() == lastSentState) {
                    stateChanged.await(KEEPALIVE_MS, TimeUnit.MILLISECONDS)
                }
            }
        }
    }

    private fun startRumbleReader(sock: BluetoothSocket, deviceName: String) {
        readerThread = Thread({
            try {
                val input = sock.inputStream
                while (running.get()) {
                    val b0 = input.read()
                    if (b0 == -1) break
                    if (b0 == 0xBB) {
                        val b1 = input.read()
                        val b2 = input.read()
                        if (b1 != -1 && b2 != -1) {
                            listener.onRumble(b1 and 0xFF, b2 and 0xFF)
                        }
                    }
                }
            } catch (_: IOException) {
                if (running.get()) {
                    listener.onConnectionStateChanged(
                        ConnectionState.DISCONNECTED,
                        deviceName,
                        "Connection closed by PC"
                    )
                    running.set(false)
                    stateLock.withLock { stateChanged.signalAll() }
                }
            }
        }, "ps3-spp-reader").apply {
            isDaemon = true
            start()
        }
    }

    @SuppressLint("MissingPermission")
    @Throws(IOException::class)
    private fun openRfcommSocket(device: BluetoothDevice): BluetoothSocket {
        // Primary: standard SDP lookup using SPP UUID
        try {
            val sdpSocket = device.createRfcommSocketToServiceRecord(SPP_UUID)
            sdpSocket.connect()
            return sdpSocket
        } catch (primaryEx: IOException) {
            // Fallback: try common RFCOMM channels directly when Windows SDP isn't visible
            for (channel in 1..6) {
                try {
                    val method = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                    val fallbackSocket = method.invoke(device, channel) as BluetoothSocket
                    fallbackSocket.connect()
                    return fallbackSocket
                } catch (_: Exception) {
                    // Try next channel
                }
            }
            throw primaryEx
        }
    }

    private fun closeQuietly(sock: BluetoothSocket?) {
        try {
            sock?.close()
        } catch (_: IOException) {
        }
    }

    companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private const val KEEPALIVE_MS = 100L
    }
}
