package com.ps3.dualshock.model

/**
 * Logical PS3 DualShock 3 button definitions and bitmask positions.
 */
enum class Ps3Button(
    val bit: Int,
    val symbol: String,
    val logicalName: String,
    val description: String
) {
    CROSS(0, "✕", "CROSS", "Cross button"),
    CIRCLE(1, "○", "CIRCLE", "Circle button"),
    SQUARE(2, "□", "SQUARE", "Square button"),
    TRIANGLE(3, "△", "TRIANGLE", "Triangle button"),
    DPAD_UP(4, "↑", "DPAD_UP", "Up direction"),
    DPAD_DOWN(5, "↓", "DPAD_DOWN", "Down direction"),
    DPAD_LEFT(6, "←", "DPAD_LEFT", "Left direction"),
    DPAD_RIGHT(7, "→", "DPAD_RIGHT", "Right direction"),
    L1(8, "L1", "L1", "Left shoulder"),
    L2(9, "L2", "L2", "Left trigger"),
    R1(10, "R1", "R1", "Right shoulder"),
    R2(11, "R2", "R2", "Right trigger"),
    L3(12, "L3", "L3", "Left stick press"),
    R3(13, "R3", "R3", "Right stick press"),
    START(14, "START", "START", "Pause"),
    SELECT(15, "SELECT", "SELECT", "Select"),
    PS(16, "PS", "PS", "PlayStation button");

    val mask: Int get() = 1 shl bit
}
