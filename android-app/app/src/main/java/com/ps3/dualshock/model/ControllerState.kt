package com.ps3.dualshock.model

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Full DualShock 3 controller snapshot:
 * - 17 digital button states in [buttonsMask]
 * - Dual analog sticks normalized to [-1.0, +1.0] (0.0 = center)
 * - Pressure-sensitive triggers L2/R2 in [0, 255]
 */
data class ControllerState(
    val buttonsMask: Int = 0,
    val leftStickX: Float = 0f,
    val leftStickY: Float = 0f,
    val rightStickX: Float = 0f,
    val rightStickY: Float = 0f,
    val l2Trigger: Int = 0,
    val r2Trigger: Int = 0
) {
    fun isPressed(button: Ps3Button): Boolean = (buttonsMask and button.mask) != 0

    fun activeButtonNames(): List<String> =
        Ps3Button.entries.filter { isPressed(it) }.map { it.logicalName }

    /**
     * Encodes the state into a fixed 17-byte binary frame for Bluetooth SPP:
     * [0]    = 0xAA sync
     * [1]    = 0x55 sync
     * [2..5] = buttonsMask (uint32 LE)
     * [6..7] = leftStickX  (int16 LE, -32767..32767)
     * [8..9] = leftStickY  (int16 LE, -32767..32767)
     * [10..11] = rightStickX (int16 LE, -32767..32767)
     * [12..13] = rightStickY (int16 LE, -32767..32767)
     * [14]   = l2Trigger (uint8, 0..255)
     * [15]   = r2Trigger (uint8, 0..255)
     * [16]   = XOR checksum of bytes [2..15]
     */
    fun toSppPacket(): ByteArray {
        val packet = ByteArray(SPP_PACKET_SIZE)
        packet[0] = SYNC_BYTE_1
        packet[1] = SYNC_BYTE_2

        packet[2] = (buttonsMask and 0xFF).toByte()
        packet[3] = ((buttonsMask ushr 8) and 0xFF).toByte()
        packet[4] = ((buttonsMask ushr 16) and 0xFF).toByte()
        packet[5] = ((buttonsMask ushr 24) and 0xFF).toByte()

        writeInt16LE(packet, 6, floatToInt16(leftStickX))
        writeInt16LE(packet, 8, floatToInt16(leftStickY))
        writeInt16LE(packet, 10, floatToInt16(rightStickX))
        writeInt16LE(packet, 12, floatToInt16(rightStickY))

        packet[14] = l2Trigger.coerceIn(0, 255).toByte()
        packet[15] = r2Trigger.coerceIn(0, 255).toByte()

        var xor = 0
        for (i in 2..15) {
            xor = xor xor (packet[i].toInt() and 0xFF)
        }
        packet[16] = xor.toByte()
        return packet
    }

    /**
     * Encodes the state into a 9-byte HID Input Report matching [com.ps3.dualshock.bluetooth.HidDescriptor].
     * Report ID (1) is passed separately to BluetoothHidDevice.sendReport().
     */
    fun toHidReport(): ByteArray {
        val report = ByteArray(9)

        // 13 non-D-pad buttons mapped into bits 0..12 of uint16
        var hidButtons = 0
        if (isPressed(Ps3Button.CROSS)) hidButtons = hidButtons or (1 shl 0)
        if (isPressed(Ps3Button.CIRCLE)) hidButtons = hidButtons or (1 shl 1)
        if (isPressed(Ps3Button.SQUARE)) hidButtons = hidButtons or (1 shl 2)
        if (isPressed(Ps3Button.TRIANGLE)) hidButtons = hidButtons or (1 shl 3)
        if (isPressed(Ps3Button.L1)) hidButtons = hidButtons or (1 shl 4)
        if (isPressed(Ps3Button.R1)) hidButtons = hidButtons or (1 shl 5)
        if (isPressed(Ps3Button.L2) || l2Trigger > 30) hidButtons = hidButtons or (1 shl 6)
        if (isPressed(Ps3Button.R2) || r2Trigger > 30) hidButtons = hidButtons or (1 shl 7)
        if (isPressed(Ps3Button.SELECT)) hidButtons = hidButtons or (1 shl 8)
        if (isPressed(Ps3Button.START)) hidButtons = hidButtons or (1 shl 9)
        if (isPressed(Ps3Button.L3)) hidButtons = hidButtons or (1 shl 10)
        if (isPressed(Ps3Button.R3)) hidButtons = hidButtons or (1 shl 11)
        if (isPressed(Ps3Button.PS)) hidButtons = hidButtons or (1 shl 12)

        report[0] = (hidButtons and 0xFF).toByte()
        report[1] = ((hidButtons ushr 8) and 0xFF).toByte()

        // Hat switch (0..7 clockwise starting North, 8 = centered)
        report[2] = computeHatSwitch().toByte()

        // Axes mapped from [-1.0, +1.0] to [0, 255] with 128 center
        report[3] = floatToUint8Axis(leftStickX).toByte()
        report[4] = floatToUint8Axis(leftStickY).toByte()
        report[5] = floatToUint8Axis(rightStickX).toByte()
        report[6] = floatToUint8Axis(rightStickY).toByte()

        // Analog triggers L2, R2 [0..255]
        report[7] = l2Trigger.coerceIn(0, 255).toByte()
        report[8] = r2Trigger.coerceIn(0, 255).toByte()

        return report
    }

    private fun computeHatSwitch(): Int {
        val up = isPressed(Ps3Button.DPAD_UP)
        val down = isPressed(Ps3Button.DPAD_DOWN)
        val left = isPressed(Ps3Button.DPAD_LEFT)
        val right = isPressed(Ps3Button.DPAD_RIGHT)
        return when {
            up && right -> 1
            right && down -> 3
            down && left -> 5
            left && up -> 7
            up -> 0
            right -> 2
            down -> 4
            left -> 6
            else -> 8
        }
    }

    companion object {
        const val SPP_PACKET_SIZE = 17
        const val SYNC_BYTE_1: Byte = 0xAA.toByte()
        const val SYNC_BYTE_2: Byte = 0x55.toByte()

        fun applyRadialDeadzone(x: Float, y: Float, deadzone: Float): Pair<Float, Float> {
            val mag = hypot(x, y)
            if (mag <= deadzone || mag == 0f) return 0f to 0f
            val clampedMag = ((mag - deadzone) / (1f - deadzone)).coerceIn(0f, 1f)
            val scale = clampedMag / mag
            return (x * scale).coerceIn(-1f, 1f) to (y * scale).coerceIn(-1f, 1f)
        }

        fun floatToInt16(value: Float): Int =
            (value.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32767, 32767)

        fun floatToUint8Axis(value: Float): Int {
            val clamped = value.coerceIn(-1f, 1f)
            if (abs(clamped) < 0.005f) return 128
            return ((clamped + 1f) * 127.5f).roundToInt().coerceIn(0, 255)
        }

        private fun writeInt16LE(buf: ByteArray, offset: Int, value: Int) {
            buf[offset] = (value and 0xFF).toByte()
            buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        }
    }
}
