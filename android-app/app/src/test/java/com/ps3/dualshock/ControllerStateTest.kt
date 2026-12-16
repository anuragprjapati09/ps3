package com.ps3.dualshock

import com.ps3.dualshock.model.ControllerState
import com.ps3.dualshock.model.Ps3Button
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerStateTest {

    @Test
    fun sppPacketEncodesSyncButtonsAxesTriggersAndChecksum() {
        val state = ControllerState(
            buttonsMask = Ps3Button.CROSS.mask or Ps3Button.R1.mask or Ps3Button.PS.mask,
            leftStickX = -1.0f,
            leftStickY = 0.0f,
            rightStickX = 1.0f,
            rightStickY = 0.5f,
            l2Trigger = 192,
            r2Trigger = 255
        )

        val packet = state.toSppPacket()
        assertEquals(ControllerState.SPP_PACKET_SIZE, packet.size)
        assertEquals(ControllerState.SYNC_BYTE_1, packet[0])
        assertEquals(ControllerState.SYNC_BYTE_2, packet[1])
        assertEquals(192, packet[14].toInt() and 0xFF)
        assertEquals(255, packet[15].toInt() and 0xFF)

        var xor = 0
        for (i in 2..15) {
            xor = xor xor (packet[i].toInt() and 0xFF)
        }
        assertEquals(xor, packet[16].toInt() and 0xFF)
    }

    @Test
    fun hidReportEncodesHatSwitchAndCenterAxes() {
        val state = ControllerState(
            buttonsMask = Ps3Button.DPAD_UP.mask or Ps3Button.DPAD_RIGHT.mask or Ps3Button.TRIANGLE.mask,
            l2Trigger = 64,
            r2Trigger = 128
        )
        val report = state.toHidReport()
        assertEquals(9, report.size)
        // Triangle is bit 3, L2 > 30 sets bit 6, R2 > 30 sets bit 7
        val buttons = (report[0].toInt() and 0xFF) or ((report[1].toInt() and 0xFF) shl 8)
        assertTrue((buttons and (1 shl 3)) != 0)
        assertEquals(1, report[2].toInt() and 0xFF) // Up + Right = NE = 1
        assertEquals(128, report[3].toInt() and 0xFF) // LX centered
        assertEquals(64, report[7].toInt() and 0xFF)
        assertEquals(128, report[8].toInt() and 0xFF)
    }

    @Test
    fun radialDeadzoneZerosSmallInput() {
        val (x, y) = ControllerState.applyRadialDeadzone(0.05f, -0.04f, 0.08f)
        assertEquals(0f, x, 0.0001f)
        assertEquals(0f, y, 0.0001f)
    }
}
