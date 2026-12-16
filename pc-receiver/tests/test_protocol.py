"""Unit tests for PS3 SPP binary protocol and Monitor backend."""

from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from backends import MonitorBackend  # noqa: E402
from protocol import ControllerState, PacketStreamParser, Ps3Button  # noqa: E402


class ProtocolTests(unittest.TestCase):
    def test_roundtrip_single_and_fragmented_packets(self) -> None:
        state = ControllerState(
            buttons_mask=int(Ps3Button.CROSS | Ps3Button.L1 | Ps3Button.DPAD_UP | Ps3Button.PS),
            left_x=-0.75,
            left_y=0.5,
            right_x=1.0,
            right_y=-1.0,
            l2_trigger=64,
            r2_trigger=255,
        )
        raw = state.encode()
        self.assertEqual(len(raw), 17)

        parser = PacketStreamParser()
        # Feed leading garbage + split frame across two chunks
        noisy = b"\x00\xaa\x11" + raw[:7]
        self.assertEqual(parser.feed(noisy), [])
        decoded = parser.feed(raw[7:])
        self.assertEqual(len(decoded), 1)
        got = decoded[0]
        self.assertTrue(got.is_pressed(Ps3Button.CROSS))
        self.assertTrue(got.is_pressed(Ps3Button.L1))
        self.assertTrue(got.is_pressed(Ps3Button.DPAD_UP))
        self.assertTrue(got.is_pressed(Ps3Button.PS))
        self.assertFalse(got.is_pressed(Ps3Button.CIRCLE))
        self.assertAlmostEqual(got.left_x, -0.75, places=3)
        self.assertAlmostEqual(got.left_y, 0.5, places=3)
        self.assertAlmostEqual(got.right_x, 1.0, places=3)
        self.assertAlmostEqual(got.right_y, -1.0, places=3)
        self.assertEqual(got.l2_trigger, 64)
        self.assertEqual(got.r2_trigger, 255)

    def test_bad_checksum_is_rejected(self) -> None:
        raw = bytearray(ControllerState(buttons_mask=int(Ps3Button.TRIANGLE)).encode())
        raw[-1] ^= 0xFF
        parser = PacketStreamParser()
        self.assertEqual(parser.feed(bytes(raw)), [])

    def test_monitor_backend_tracks_latest_state(self) -> None:
        backend = MonitorBackend()
        st = ControllerState(buttons_mask=int(Ps3Button.START), r2_trigger=192)
        backend.apply_state(st)
        self.assertEqual(backend.last_state, st)
        backend.reset()
        self.assertEqual(backend.last_state, ControllerState())


if __name__ == "__main__":
    unittest.main()
