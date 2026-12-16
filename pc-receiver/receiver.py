"""PS3 DualShock 3 Bluetooth SPP Receiver for Windows laptops."""

from __future__ import annotations

import argparse
import socket
import sys
import threading
import time
from typing import Callable

from backends import BaseBackend, KeyboardMouseBackend, create_backend
from protocol import ControllerState, PacketStreamParser
from sdp_advertiser import SdpServiceRegistration


StatusCallback = Callable[[str, str | None], None]
StateCallback = Callable[[ControllerState, float], None]


class BluetoothReceiverServer:
    """Listens on Bluetooth RFCOMM (SPP) and forwards decoded PS3 controller state to a backend."""

    def __init__(
        self,
        backend_mode: str = "auto",
        channel: int = 0,
        on_status: StatusCallback | None = None,
        on_state: StateCallback | None = None,
    ) -> None:
        self.backend_mode = backend_mode
        self.channel = channel
        self.on_status = on_status
        self.on_state = on_state

        self._stop_event = threading.Event()
        self._server_sock: socket.socket | None = None
        self._client_sock: socket.socket | None = None
        self._sdp: SdpServiceRegistration | None = None
        self._backend: BaseBackend | None = None
        self._thread: threading.Thread | None = None
        self._latest_state = ControllerState()
        self._state_lock = threading.Lock()
        self._client_connected = False

    @property
    def active_backend_name(self) -> str:
        return self._backend.name if self._backend else self.backend_mode

    def start(self) -> None:
        if self._thread and self._thread.is_alive():
            return
        self._stop_event.clear()
        self._thread = threading.Thread(target=self._run, name="ps3-bt-server", daemon=True)
        self._thread.start()

    def stop(self) -> None:
        self._stop_event.set()
        self._close_client()
        if self._server_sock is not None:
            try:
                self._server_sock.close()
            except OSError:
                pass
            self._server_sock = None
        if self._sdp is not None:
            self._sdp.unregister()
            self._sdp = None
        if self._backend is not None:
            self._backend.close()
            self._backend = None
        self._notify_status("stopped", "Server stopped")

    def switch_backend(self, mode: str) -> str:
        self.backend_mode = mode
        with self._state_lock:
            if self._backend is not None:
                self._backend.close()
            self._backend = create_backend(mode, on_rumble=self._send_rumble)
            self._backend.apply_state(self._latest_state)
            return self._backend.name

    def _notify_status(self, status: str, detail: str | None = None) -> None:
        if self.on_status:
            self.on_status(status, detail)

    def _send_rumble(self, large_motor: int, small_motor: int) -> None:
        sock = self._client_sock
        if sock is None:
            return
        try:
            sock.sendall(bytes((0xBB, large_motor & 0xFF, small_motor & 0xFF)))
        except OSError:
            pass

    def _close_client(self) -> None:
        self._client_connected = False
        if self._client_sock is not None:
            try:
                self._client_sock.close()
            except OSError:
                pass
            self._client_sock = None

    def _bind_rfcomm_socket(self) -> tuple[socket.socket, int]:
        if not hasattr(socket, "AF_BLUETOOTH"):
            raise RuntimeError("This Python build does not support AF_BLUETOOTH")

        sock = socket.socket(socket.AF_BLUETOOTH, socket.SOCK_STREAM, socket.BTPROTO_RFCOMM)
        try:
            sock.bind((socket.BDADDR_ANY, self.channel))
        except OSError:
            if self.channel != 0:
                raise
            # Try explicit RFCOMM channels if port 0 fails on specific adapters
            bound = False
            for ch in range(1, 7):
                try:
                    sock.bind((socket.BDADDR_ANY, ch))
                    bound = True
                    break
                except OSError:
                    continue
            if not bound:
                sock.close()
                raise

        sock.listen(1)
        sock.settimeout(1.0)
        assigned_port = int(sock.getsockname()[1])
        return sock, assigned_port

    def _run(self) -> None:
        try:
            self._backend = create_backend(self.backend_mode, on_rumble=self._send_rumble)
        except Exception as exc:
            self._notify_status("error", f"Backend init failed: {exc}")
            return

        try:
            server_sock, port = self._bind_rfcomm_socket()
            self._server_sock = server_sock
        except Exception as exc:
            self._notify_status("error", f"Bluetooth RFCOMM bind failed: {exc}")
            return

        self._sdp = SdpServiceRegistration(port)
        sdp_ok = self._sdp.register()
        sdp_note = "SDP registered" if sdp_ok else "fallback channel mode"
        self._notify_status(
            "listening",
            f"Listening on RFCOMM ch {port} ({sdp_note}) | Backend: {self._backend.name}",
        )

        # Background tick for smooth mouse camera motion when holding right stick in keyboard mode
        mouse_thread = threading.Thread(target=self._keyboard_mouse_tick, daemon=True)
        mouse_thread.start()

        while not self._stop_event.is_set():
            try:
                client_sock, addr = server_sock.accept()
            except TimeoutError:
                continue
            except OSError:
                break

            self._handle_client(client_sock, addr)

        self.stop()

    def _keyboard_mouse_tick(self) -> None:
        while not self._stop_event.is_set():
            time.sleep(1.0 / 60.0)
            if not self._client_connected:
                continue
            with self._state_lock:
                if isinstance(self._backend, KeyboardMouseBackend):
                    if abs(self._latest_state.right_x) > 0.05 or abs(self._latest_state.right_y) > 0.05:
                        self._backend.apply_state(self._latest_state)

    def _handle_client(self, client_sock: socket.socket, addr: object) -> None:
        self._client_sock = client_sock
        self._client_connected = True
        client_sock.settimeout(2.0)
        parser = PacketStreamParser()
        packet_count = 0
        rate_window_start = time.monotonic()
        hz = 0.0

        self._notify_status("connected", f"Phone connected: {addr}")

        try:
            while not self._stop_event.is_set():
                try:
                    data = client_sock.recv(1024)
                except TimeoutError:
                    continue
                if not data:
                    break

                states = parser.feed(data)
                for st in states:
                    packet_count += 1
                    with self._state_lock:
                        self._latest_state = st
                        if self._backend is not None:
                            self._backend.apply_state(st)

                    now = time.monotonic()
                    elapsed = now - rate_window_start
                    if elapsed >= 0.5:
                        hz = packet_count / elapsed
                        packet_count = 0
                        rate_window_start = now

                    if self.on_state:
                        self.on_state(st, hz)
        except OSError:
            pass
        finally:
            self._close_client()
            with self._state_lock:
                self._latest_state = ControllerState()
                if self._backend is not None:
                    self._backend.reset()
            if not self._stop_event.is_set():
                self._notify_status("listening", "Phone disconnected. Waiting for reconnect…")


def run_cli() -> int:
    parser = argparse.ArgumentParser(description="PS3 DualShock 3 Bluetooth PC Receiver")
    parser.add_argument(
        "--mode",
        choices=["auto", "xbox360", "ds4", "keyboard", "monitor"],
        default="auto",
        help="Virtual controller backend (default: auto = Xbox 360 or Keyboard+Mouse fallback)",
    )
    parser.add_argument("--channel", type=int, default=0, help="RFCOMM channel (0 = auto)")
    args = parser.parse_args()

    last_print = 0.0

    def on_status(status: str, detail: str | None) -> None:
        print(f"\n[{status.upper()}] {detail or ''}", flush=True)

    def on_state(st: ControllerState, hz: float) -> None:
        nonlocal last_print
        now = time.monotonic()
        if now - last_print < 0.08:
            return
        last_print = now
        btns = "+".join(st.active_buttons()) or "IDLE"
        line = (
            f"\r[{hz:5.1f} Hz] BTN:{btns:<24} "
            f"L({st.left_x:+.2f},{st.left_y:+.2f}) "
            f"R({st.right_x:+.2f},{st.right_y:+.2f}) "
            f"L2:{st.l2_trigger:03d} R2:{st.r2_trigger:03d}   "
        )
        sys.stdout.write(line)
        sys.stdout.flush()

    server = BluetoothReceiverServer(
        backend_mode=args.mode,
        channel=args.channel,
        on_status=on_status,
        on_state=on_state,
    )
    print("Starting PS3 DualShock 3 Bluetooth Receiver… (Ctrl+C to quit)")
    server.start()
    try:
        while True:
            time.sleep(0.5)
    except KeyboardInterrupt:
        print("\nShutting down…")
        server.stop()
    return 0


if __name__ == "__main__":
    raise SystemExit(run_cli())
