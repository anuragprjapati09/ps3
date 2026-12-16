"""Binary SPP protocol encoder/decoder shared with the Android DualShock 3 app."""

from __future__ import annotations

from dataclasses import dataclass
from enum import IntFlag
import struct


SYNC_BYTES = b"\xaa\x55"
PACKET_SIZE = 17
_PACKET_STRUCT = struct.Struct("<2sIhhhhBB")  # 2 + 4 + 8 + 2 = 16 bytes (+1 checksum)


class Ps3Button(IntFlag):
    CROSS = 1 << 0
    CIRCLE = 1 << 1
    SQUARE = 1 << 2
    TRIANGLE = 1 << 3
    DPAD_UP = 1 << 4
    DPAD_DOWN = 1 << 5
    DPAD_LEFT = 1 << 6
    DPAD_RIGHT = 1 << 7
    L1 = 1 << 8
    L2 = 1 << 9
    R1 = 1 << 10
    R2 = 1 << 11
    L3 = 1 << 12
    R3 = 1 << 13
    START = 1 << 14
    SELECT = 1 << 15
    PS = 1 << 16


@dataclass(frozen=True)
class ControllerState:
    buttons_mask: int = 0
    left_x: float = 0.0
    left_y: float = 0.0
    right_x: float = 0.0
    right_y: float = 0.0
    l2_trigger: int = 0
    r2_trigger: int = 0

    def is_pressed(self, button: Ps3Button) -> bool:
        return bool(self.buttons_mask & int(button))

    def active_buttons(self) -> list[str]:
        return [btn.name for btn in Ps3Button if btn.name and (self.buttons_mask & int(btn))]

    def encode(self) -> bytes:
        lx_i = max(-32767, min(32767, round(self.left_x * 32767.0)))
        ly_i = max(-32767, min(32767, round(self.left_y * 32767.0)))
        rx_i = max(-32767, min(32767, round(self.right_x * 32767.0)))
        ry_i = max(-32767, min(32767, round(self.right_y * 32767.0)))
        payload = _PACKET_STRUCT.pack(
            SYNC_BYTES,
            self.buttons_mask & 0xFFFFFFFF,
            lx_i,
            ly_i,
            rx_i,
            ry_i,
            max(0, min(255, self.l2_trigger)),
            max(0, min(255, self.r2_trigger)),
        )
        checksum = 0
        for b in payload[2:16]:
            checksum ^= b
        return payload + bytes((checksum,))


class PacketStreamParser:
    """Incremental parser that resynchronizes on 0xAA 0x55 frames and verifies XOR checksums."""

    def __init__(self) -> None:
        self._buf = bytearray()

    def feed(self, chunk: bytes) -> list[ControllerState]:
        if chunk:
            self._buf.extend(chunk)
        frames: list[ControllerState] = []

        while len(self._buf) >= PACKET_SIZE:
            idx = self._buf.find(SYNC_BYTES)
            if idx == -1:
                # Keep last byte in case it's 0xAA before next 0x55
                if self._buf and self._buf[-1] == SYNC_BYTES[0]:
                    del self._buf[:-1]
                else:
                    self._buf.clear()
                break
            if idx > 0:
                del self._buf[:idx]
            if len(self._buf) < PACKET_SIZE:
                break

            candidate = bytes(self._buf[:PACKET_SIZE])
            expected_xor = 0
            for b in candidate[2:16]:
                expected_xor ^= b

            if expected_xor != candidate[16]:
                # False sync header; advance 1 byte and resync
                del self._buf[:1]
                continue

            del self._buf[:PACKET_SIZE]
            _, mask, lx_i, ly_i, rx_i, ry_i, l2, r2 = _PACKET_STRUCT.unpack(candidate[:16])
            frames.append(
                ControllerState(
                    buttons_mask=mask,
                    left_x=max(-1.0, min(1.0, lx_i / 32767.0)),
                    left_y=max(-1.0, min(1.0, ly_i / 32767.0)),
                    right_x=max(-1.0, min(1.0, rx_i / 32767.0)),
                    right_y=max(-1.0, min(1.0, ry_i / 32767.0)),
                    l2_trigger=l2,
                    r2_trigger=r2,
                )
            )

        return frames
