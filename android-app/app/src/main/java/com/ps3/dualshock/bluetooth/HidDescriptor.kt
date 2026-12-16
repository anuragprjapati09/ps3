package com.ps3.dualshock.bluetooth

/**
 * Standard USB/Bluetooth HID Gamepad Descriptor matching [com.ps3.dualshock.model.ControllerState.toHidReport].
 * Layout for Report ID 1 (9 payload bytes):
 * - Bytes 0..1: 16 Buttons (1 bit each)
 * - Byte 2:     4-bit Hat Switch (D-Pad 0..7, null=8) + 4-bit constant padding
 * - Byte 3:     Left Stick X (0..255)
 * - Byte 4:     Left Stick Y (0..255)
 * - Byte 5:     Right Stick X (0..255)
 * - Byte 6:     Right Stick Y (0..255)
 * - Byte 7:     L2 Analog Trigger / Rx (0..255)
 * - Byte 8:     R2 Analog Trigger / Ry (0..255)
 */
object HidDescriptor {
    const val REPORT_ID: Int = 1

    val GAMEPAD_DESCRIPTOR = byteArrayOf(
        0x05.toByte(), 0x01.toByte(),       // Usage Page (Generic Desktop)
        0x09.toByte(), 0x05.toByte(),       // Usage (Game Pad)
        0xA1.toByte(), 0x01.toByte(),       // Collection (Application)
        0x85.toByte(), REPORT_ID.toByte(),  //   Report ID (1)

        // 16 Buttons
        0x05.toByte(), 0x09.toByte(),       //   Usage Page (Button)
        0x19.toByte(), 0x01.toByte(),       //   Usage Minimum (Button 1)
        0x29.toByte(), 0x10.toByte(),       //   Usage Maximum (Button 16)
        0x15.toByte(), 0x00.toByte(),       //   Logical Minimum (0)
        0x25.toByte(), 0x01.toByte(),       //   Logical Maximum (1)
        0x75.toByte(), 0x01.toByte(),       //   Report Size (1)
        0x95.toByte(), 0x10.toByte(),       //   Report Count (16)
        0x81.toByte(), 0x02.toByte(),       //   Input (Data, Var, Abs)

        // 4-bit Hat Switch + 4-bit padding
        0x05.toByte(), 0x01.toByte(),       //   Usage Page (Generic Desktop)
        0x09.toByte(), 0x39.toByte(),       //   Usage (Hat switch)
        0x15.toByte(), 0x00.toByte(),       //   Logical Minimum (0)
        0x25.toByte(), 0x07.toByte(),       //   Logical Maximum (7)
        0x35.toByte(), 0x00.toByte(),       //   Physical Minimum (0)
        0x46.toByte(), 0x3B.toByte(), 0x01.toByte(), // Physical Maximum (315)
        0x65.toByte(), 0x14.toByte(),       //   Unit (Eng Rot: Angular Pos)
        0x75.toByte(), 0x04.toByte(),       //   Report Size (4)
        0x95.toByte(), 0x01.toByte(),       //   Report Count (1)
        0x81.toByte(), 0x42.toByte(),       //   Input (Data, Var, Abs, Null)
        0x75.toByte(), 0x04.toByte(),       //   Report Size (4)
        0x95.toByte(), 0x01.toByte(),       //   Report Count (1)
        0x81.toByte(), 0x03.toByte(),       //   Input (Const, Var, Abs)

        // 6 Analog Axes (LX, LY, RX, RY, L2, R2) in 0..255
        0x05.toByte(), 0x01.toByte(),       //   Usage Page (Generic Desktop)
        0x09.toByte(), 0x30.toByte(),       //   Usage (X)  - Left Stick X
        0x09.toByte(), 0x31.toByte(),       //   Usage (Y)  - Left Stick Y
        0x09.toByte(), 0x32.toByte(),       //   Usage (Z)  - Right Stick X
        0x09.toByte(), 0x35.toByte(),       //   Usage (Rz) - Right Stick Y
        0x09.toByte(), 0x33.toByte(),       //   Usage (Rx) - L2 Trigger
        0x09.toByte(), 0x34.toByte(),       //   Usage (Ry) - R2 Trigger
        0x15.toByte(), 0x00.toByte(),       //   Logical Minimum (0)
        0x26.toByte(), 0xFF.toByte(), 0x00.toByte(), // Logical Maximum (255)
        0x75.toByte(), 0x08.toByte(),       //   Report Size (8)
        0x95.toByte(), 0x06.toByte(),       //   Report Count (6)
        0x81.toByte(), 0x02.toByte(),       //   Input (Data, Var, Abs)

        0xC0.toByte()                       // End Collection
    )
}
