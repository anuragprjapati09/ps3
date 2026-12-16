"""Virtual controller output backends for Windows (Xbox 360, DualShock 4, Keyboard+Mouse, Monitor)."""

from __future__ import annotations

import ctypes
from ctypes import wintypes
import sys
from typing import Callable

from protocol import ControllerState, Ps3Button


RumbleCallback = Callable[[int, int], None]


class BaseBackend:
    name: str = "base"

    def apply_state(self, state: ControllerState) -> None:
        raise NotImplementedError

    def reset(self) -> None:
        self.apply_state(ControllerState())

    def close(self) -> None:
        self.reset()


class MonitorBackend(BaseBackend):
    """No-op backend used for telemetry inspection or non-Windows testing."""

    name = "monitor"

    def __init__(self) -> None:
        self.last_state = ControllerState()

    def apply_state(self, state: ControllerState) -> None:
        self.last_state = state


class Xbox360Backend(BaseBackend):
    """Emulates a native XInput Xbox 360 controller via ViGEmBus (vgamepad)."""

    name = "xbox360"

    def __init__(self, on_rumble: RumbleCallback | None = None) -> None:
        import vgamepad as vg

        self._vg = vg
        self._pad = vg.VX360Gamepad()
        self._on_rumble = on_rumble
        if on_rumble is not None:
            def _cb(_client, _target, large_motor, small_motor, _led, _user):
                on_rumble(int(large_motor), int(small_motor))

            self._rumble_cb = _cb
            self._pad.register_notification(callback_function=_cb)

        self._button_map = [
            (Ps3Button.CROSS, vg.XUSB_BUTTON.XUSB_GAMEPAD_A),
            (Ps3Button.CIRCLE, vg.XUSB_BUTTON.XUSB_GAMEPAD_B),
            (Ps3Button.SQUARE, vg.XUSB_BUTTON.XUSB_GAMEPAD_X),
            (Ps3Button.TRIANGLE, vg.XUSB_BUTTON.XUSB_GAMEPAD_Y),
            (Ps3Button.DPAD_UP, vg.XUSB_BUTTON.XUSB_GAMEPAD_DPAD_UP),
            (Ps3Button.DPAD_DOWN, vg.XUSB_BUTTON.XUSB_GAMEPAD_DPAD_DOWN),
            (Ps3Button.DPAD_LEFT, vg.XUSB_BUTTON.XUSB_GAMEPAD_DPAD_LEFT),
            (Ps3Button.DPAD_RIGHT, vg.XUSB_BUTTON.XUSB_GAMEPAD_DPAD_RIGHT),
            (Ps3Button.L1, vg.XUSB_BUTTON.XUSB_GAMEPAD_LEFT_SHOULDER),
            (Ps3Button.R1, vg.XUSB_BUTTON.XUSB_GAMEPAD_RIGHT_SHOULDER),
            (Ps3Button.L3, vg.XUSB_BUTTON.XUSB_GAMEPAD_LEFT_THUMB),
            (Ps3Button.R3, vg.XUSB_BUTTON.XUSB_GAMEPAD_RIGHT_THUMB),
            (Ps3Button.START, vg.XUSB_BUTTON.XUSB_GAMEPAD_START),
            (Ps3Button.SELECT, vg.XUSB_BUTTON.XUSB_GAMEPAD_BACK),
            (Ps3Button.PS, vg.XUSB_BUTTON.XUSB_GAMEPAD_GUIDE),
        ]

    def apply_state(self, state: ControllerState) -> None:
        for ps3_btn, xusb_btn in self._button_map:
            if state.is_pressed(ps3_btn):
                self._pad.press_button(button=xusb_btn)
            else:
                self._pad.release_button(button=xusb_btn)

        # In Android screen coords, Up is -1.0; in XInput, Up is +1.0
        self._pad.left_joystick_float(x_value_float=state.left_x, y_value_float=-state.left_y)
        self._pad.right_joystick_float(x_value_float=state.right_x, y_value_float=-state.right_y)
        self._pad.left_trigger(value=state.l2_trigger)
        self._pad.right_trigger(value=state.r2_trigger)
        self._pad.update()


class DualShock4Backend(BaseBackend):
    """Emulates a native PlayStation DualShock 4 controller via ViGEmBus (vgamepad)."""

    name = "ds4"

    def __init__(self, on_rumble: RumbleCallback | None = None) -> None:
        import vgamepad as vg

        self._vg = vg
        self._pad = vg.VDS4Gamepad()
        if on_rumble is not None:
            def _cb(_client, _target, large_motor, small_motor, _led, _user):
                on_rumble(int(large_motor), int(small_motor))

            self._rumble_cb = _cb
            self._pad.register_notification(callback_function=_cb)

        self._button_map = [
            (Ps3Button.CROSS, vg.DS4_BUTTONS.DS4_BUTTON_CROSS),
            (Ps3Button.CIRCLE, vg.DS4_BUTTONS.DS4_BUTTON_CIRCLE),
            (Ps3Button.SQUARE, vg.DS4_BUTTONS.DS4_BUTTON_SQUARE),
            (Ps3Button.TRIANGLE, vg.DS4_BUTTONS.DS4_BUTTON_TRIANGLE),
            (Ps3Button.L1, vg.DS4_BUTTONS.DS4_BUTTON_SHOULDER_LEFT),
            (Ps3Button.R1, vg.DS4_BUTTONS.DS4_BUTTON_SHOULDER_RIGHT),
            (Ps3Button.L3, vg.DS4_BUTTONS.DS4_BUTTON_THUMB_LEFT),
            (Ps3Button.R3, vg.DS4_BUTTONS.DS4_BUTTON_THUMB_RIGHT),
            (Ps3Button.START, vg.DS4_BUTTONS.DS4_BUTTON_OPTIONS),
            (Ps3Button.SELECT, vg.DS4_BUTTONS.DS4_BUTTON_SHARE),
        ]

    def apply_state(self, state: ControllerState) -> None:
        for ps3_btn, ds4_btn in self._button_map:
            if state.is_pressed(ps3_btn):
                self._pad.press_button(button=ds4_btn)
            else:
                self._pad.release_button(button=ds4_btn)

        if state.is_pressed(Ps3Button.PS):
            self._pad.press_special_button(special_button=self._vg.DS4_SPECIAL_BUTTONS.DS4_SPECIAL_BUTTON_PS)
        else:
            self._pad.release_special_button(special_button=self._vg.DS4_SPECIAL_BUTTONS.DS4_SPECIAL_BUTTON_PS)

        up = state.is_pressed(Ps3Button.DPAD_UP)
        down = state.is_pressed(Ps3Button.DPAD_DOWN)
        left = state.is_pressed(Ps3Button.DPAD_LEFT)
        right = state.is_pressed(Ps3Button.DPAD_RIGHT)
        dpad = self._vg.DS4_DPAD_DIRECTIONS
        if up and right:
            direction = dpad.DS4_BUTTON_DPAD_NORTHEAST
        elif right and down:
            direction = dpad.DS4_BUTTON_DPAD_SOUTHEAST
        elif down and left:
            direction = dpad.DS4_BUTTON_DPAD_SOUTHWEST
        elif left and up:
            direction = dpad.DS4_BUTTON_DPAD_NORTHWEST
        elif up:
            direction = dpad.DS4_BUTTON_DPAD_NORTH
        elif right:
            direction = dpad.DS4_BUTTON_DPAD_EAST
        elif down:
            direction = dpad.DS4_BUTTON_DPAD_SOUTH
        elif left:
            direction = dpad.DS4_BUTTON_DPAD_WEST
        else:
            direction = dpad.DS4_BUTTON_DPAD_NONE
        self._pad.directional_pad(direction=direction)

        # DS4 float y_value_float matches DirectInput/SDL conventions (+1.0 = down on vgamepad DS4)
        self._pad.left_joystick_float(x_value_float=state.left_x, y_value_float=state.left_y)
        self._pad.right_joystick_float(x_value_float=state.right_x, y_value_float=state.right_y)
        self._pad.left_trigger(value=state.l2_trigger)
        self._pad.right_trigger(value=state.r2_trigger)
        self._pad.update()


# Windows SendInput structures for driverless Keyboard + Mouse fallback mode
INPUT_MOUSE = 0
INPUT_KEYBOARD = 1
KEYEVENTF_KEYUP = 0x0002
KEYEVENTF_SCANCODE = 0x0008
MOUSEEVENTF_MOVE = 0x0001
MOUSEEVENTF_LEFTDOWN = 0x0002
MOUSEEVENTF_LEFTUP = 0x0004
MOUSEEVENTF_RIGHTDOWN = 0x0008
MOUSEEVENTF_RIGHTUP = 0x0010


class _MOUSEINPUT(ctypes.Structure):
    _fields_ = [
        ("dx", wintypes.LONG),
        ("dy", wintypes.LONG),
        ("mouseData", wintypes.DWORD),
        ("dwFlags", wintypes.DWORD),
        ("time", wintypes.DWORD),
        ("dwExtraInfo", ctypes.c_size_t),
    ]


class _KEYBDINPUT(ctypes.Structure):
    _fields_ = [
        ("wVk", wintypes.WORD),
        ("wScan", wintypes.WORD),
        ("dwFlags", wintypes.DWORD),
        ("time", wintypes.DWORD),
        ("dwExtraInfo", ctypes.c_size_t),
    ]


class _INPUT_UNION(ctypes.Union):
    _fields_ = [("mi", _MOUSEINPUT), ("ki", _KEYBDINPUT)]


class _INPUT(ctypes.Structure):
    _fields_ = [("type", wintypes.DWORD), ("union", _INPUT_UNION)]


class KeyboardMouseBackend(BaseBackend):
    """Driverless Windows SendInput fallback mapping PS3 controls to Keyboard + Mouse."""

    name = "keyboard"

    # Hardware scan codes work reliably inside DirectX games
    _SCAN_W = 0x11
    _SCAN_A = 0x1E
    _SCAN_S = 0x1F
    _SCAN_D = 0x20
    _SCAN_SPACE = 0x39
    _SCAN_LCTRL = 0x1D
    _SCAN_R = 0x13
    _SCAN_E = 0x12
    _SCAN_Q = 0x10
    _SCAN_TAB = 0x0F
    _SCAN_ESC = 0x01
    _SCAN_M = 0x32
    _SCAN_LSHIFT = 0x2A
    _SCAN_C = 0x2E
    _SCAN_UP = 0x48
    _SCAN_DOWN = 0x50
    _SCAN_LEFT = 0x4B
    _SCAN_RIGHT = 0x4D

    def __init__(self, mouse_speed: float = 18.0) -> None:
        if sys.platform != "win32":
            raise RuntimeError("KeyboardMouseBackend requires Windows")
        self._user32 = ctypes.WinDLL("user32", use_last_error=True)
        self._mouse_speed = mouse_speed
        self._pressed_scans: set[int] = set()
        self._left_mouse_down = False
        self._right_mouse_down = False

        self._btn_scans = [
            (Ps3Button.CROSS, self._SCAN_SPACE),
            (Ps3Button.CIRCLE, self._SCAN_C),
            (Ps3Button.SQUARE, self._SCAN_R),
            (Ps3Button.TRIANGLE, self._SCAN_E),
            (Ps3Button.L1, self._SCAN_Q),
            (Ps3Button.R1, self._SCAN_TAB),
            (Ps3Button.L3, self._SCAN_LSHIFT),
            (Ps3Button.R3, self._SCAN_LCTRL),
            (Ps3Button.START, self._SCAN_ESC),
            (Ps3Button.SELECT, self._SCAN_M),
            (Ps3Button.DPAD_UP, self._SCAN_UP),
            (Ps3Button.DPAD_DOWN, self._SCAN_DOWN),
            (Ps3Button.DPAD_LEFT, self._SCAN_LEFT),
            (Ps3Button.DPAD_RIGHT, self._SCAN_RIGHT),
        ]

    def apply_state(self, state: ControllerState) -> None:
        desired_scans: set[int] = set()
        for btn, scan in self._btn_scans:
            if state.is_pressed(btn):
                desired_scans.add(scan)

        # Left stick -> WASD
        if state.left_y < -0.35:
            desired_scans.add(self._SCAN_W)
        elif state.left_y > 0.35:
            desired_scans.add(self._SCAN_S)
        if state.left_x < -0.35:
            desired_scans.add(self._SCAN_A)
        elif state.left_x > 0.35:
            desired_scans.add(self._SCAN_D)

        for scan in desired_scans - self._pressed_scans:
            self._send_key(scan, down=True)
        for scan in self._pressed_scans - desired_scans:
            self._send_key(scan, down=False)
        self._pressed_scans = desired_scans

        # Triggers -> Mouse buttons (R2 = Left Click / Shoot / Gas, L2 = Right Click / Aim)
        want_r_click = state.l2_trigger >= 100
        want_l_click = state.r2_trigger >= 100
        if want_l_click != self._left_mouse_down:
            self._send_mouse(MOUSEEVENTF_LEFTDOWN if want_l_click else MOUSEEVENTF_LEFTUP)
            self._left_mouse_down = want_l_click
        if want_r_click != self._right_mouse_down:
            self._send_mouse(MOUSEEVENTF_RIGHTDOWN if want_r_click else MOUSEEVENTF_RIGHTUP)
            self._right_mouse_down = want_r_click

        # Right stick -> Mouse look delta
        dx = int(round(state.right_x * self._mouse_speed))
        dy = int(round(state.right_y * self._mouse_speed))
        if dx != 0 or dy != 0:
            self._send_mouse(MOUSEEVENTF_MOVE, dx=dx, dy=dy)

    def _send_key(self, scan_code: int, down: bool) -> None:
        flags = KEYEVENTF_SCANCODE | (0 if down else KEYEVENTF_KEYUP)
        inp = _INPUT(
            type=INPUT_KEYBOARD,
            union=_INPUT_UNION(ki=_KEYBDINPUT(wVk=0, wScan=scan_code, dwFlags=flags, time=0, dwExtraInfo=0)),
        )
        self._user32.SendInput(1, ctypes.byref(inp), ctypes.sizeof(_INPUT))

    def _send_mouse(self, flags: int, dx: int = 0, dy: int = 0) -> None:
        inp = _INPUT(
            type=INPUT_MOUSE,
            union=_INPUT_UNION(mi=_MOUSEINPUT(dx=dx, dy=dy, mouseData=0, dwFlags=flags, time=0, dwExtraInfo=0)),
        )
        self._user32.SendInput(1, ctypes.byref(inp), ctypes.sizeof(_INPUT))


def create_backend(mode: str, on_rumble: RumbleCallback | None = None) -> BaseBackend:
    mode = mode.lower()
    if mode == "monitor":
        return MonitorBackend()
    if mode == "keyboard":
        return KeyboardMouseBackend()
    if mode == "ds4":
        return DualShock4Backend(on_rumble=on_rumble)
    if mode == "xbox360":
        return Xbox360Backend(on_rumble=on_rumble)
    if mode == "auto":
        try:
            return Xbox360Backend(on_rumble=on_rumble)
        except Exception:
            return KeyboardMouseBackend()
    raise ValueError(f"Unknown backend mode: {mode}")
