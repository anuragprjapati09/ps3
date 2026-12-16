"""Desktop GUI for PS3 DualShock 3 Bluetooth PC Receiver."""

from __future__ import annotations

import tkinter as tk
from tkinter import ttk

from protocol import ControllerState
from receiver import BluetoothReceiverServer


class ReceiverApp:
    def __init__(self, root: tk.Tk) -> None:
        self.root = root
        self.root.title("PS3 DualShock 3 — Bluetooth PC Receiver")
        self.root.geometry("560x390")
        self.root.configure(bg="#0B0E14")
        self.root.resizable(False, False)

        self.server: BluetoothReceiverServer | None = None
        self.mode_var = tk.StringVar(value="auto")
        self.status_var = tk.StringVar(value="Idle — click Start Receiver")
        self.buttons_var = tk.StringVar(value="IDLE")
        self.lstick_var = tk.StringVar(value="LX: +0.00   LY: +0.00")
        self.rstick_var = tk.StringVar(value="RX: +0.00   RY: +0.00")
        self.triggers_var = tk.StringVar(value="L2: 000 / 255    R2: 000 / 255")
        self.rate_var = tk.StringVar(value="0.0 Hz")

        self._build_ui()
        self.root.protocol("WM_DELETE_WINDOW", self._on_close)

    def _build_ui(self) -> None:
        bg = "#0B0E14"
        card = "#141A26"
        fg = "#F1F5F9"
        cyan = "#22D3EE"
        muted = "#94A3B8"

        header = tk.Label(
            self.root,
            text="PS3 DUALSHOCK 3  •  BLUETOOTH RECEIVER",
            bg=bg,
            fg=cyan,
            font=("Segoe UI", 13, "bold"),
        )
        header.pack(pady=(14, 6))

        status_frame = tk.Frame(self.root, bg=card, bd=1, relief="solid")
        status_frame.pack(fill="x", padx=18, pady=6)
        tk.Label(status_frame, textvariable=self.status_var, bg=card, fg=fg, font=("Segoe UI", 10)).pack(
            padx=12, pady=10, anchor="w"
        )

        ctrl_frame = tk.Frame(self.root, bg=bg)
        ctrl_frame.pack(fill="x", padx=18, pady=6)

        tk.Label(ctrl_frame, text="PC Controller Mode:", bg=bg, fg=muted, font=("Segoe UI", 10)).pack(side="left")
        mode_combo = ttk.Combobox(
            ctrl_frame,
            textvariable=self.mode_var,
            values=["auto", "xbox360", "ds4", "keyboard", "monitor"],
            state="readonly",
            width=14,
        )
        mode_combo.pack(side="left", padx=(8, 12))
        mode_combo.bind("<<ComboboxSelected>>", self._on_mode_change)

        self.btn_toggle = tk.Button(
            ctrl_frame,
            text="Start Receiver",
            command=self._toggle_server,
            bg="#2563EB",
            fg="#FFFFFF",
            activebackground="#1D4ED8",
            activeforeground="#FFFFFF",
            relief="flat",
            font=("Segoe UI", 10, "bold"),
            padx=16,
            pady=5,
        )
        self.btn_toggle.pack(side="right")

        tele = tk.Frame(self.root, bg=card, bd=1, relief="solid")
        tele.pack(fill="both", expand=True, padx=18, pady=(8, 12))

        tk.Label(tele, text="LIVE TELEMETRY", bg=card, fg=muted, font=("Consolas", 9, "bold")).pack(
            anchor="w", padx=12, pady=(10, 4)
        )
        tk.Label(tele, textvariable=self.buttons_var, bg=card, fg="#38BDF8", font=("Consolas", 11, "bold")).pack(
            anchor="w", padx=12, pady=3
        )
        tk.Label(tele, textvariable=self.lstick_var, bg=card, fg=fg, font=("Consolas", 10)).pack(
            anchor="w", padx=12, pady=3
        )
        tk.Label(tele, textvariable=self.rstick_var, bg=card, fg=fg, font=("Consolas", 10)).pack(
            anchor="w", padx=12, pady=3
        )
        tk.Label(tele, textvariable=self.triggers_var, bg=card, fg="#2EE6A6", font=("Consolas", 10)).pack(
            anchor="w", padx=12, pady=3
        )
        tk.Label(tele, textvariable=self.rate_var, bg=card, fg=muted, font=("Consolas", 9)).pack(
            anchor="e", padx=12, pady=(6, 10)
        )

        hint = tk.Label(
            self.root,
            text="Tip: Pair phone & laptop in Windows Bluetooth Settings first, then tap Connect in app.",
            bg=bg,
            fg=muted,
            font=("Segoe UI", 8),
        )
        hint.pack(pady=(0, 10))

    def _toggle_server(self) -> None:
        if self.server is None:
            self.server = BluetoothReceiverServer(
                backend_mode=self.mode_var.get(),
                on_status=lambda s, d: self.root.after(0, self._update_status, s, d),
                on_state=lambda st, hz: self.root.after(0, self._update_state, st, hz),
            )
            self.server.start()
            self.btn_toggle.config(text="Stop Receiver", bg="#DC2626", activebackground="#B91C1C")
        else:
            self.server.stop()
            self.server = None
            self.btn_toggle.config(text="Start Receiver", bg="#2563EB", activebackground="#1D4ED8")

    def _on_mode_change(self, _event: object) -> None:
        if self.server is not None:
            try:
                active = self.server.switch_backend(self.mode_var.get())
                self.status_var.set(f"Switched backend to: {active}")
            except Exception as exc:
                self.status_var.set(f"Backend error: {exc}")

    def _update_status(self, status: str, detail: str | None) -> None:
        self.status_var.set(f"[{status.upper()}] {detail or ''}")

    def _update_state(self, st: ControllerState, hz: float) -> None:
        btns = " + ".join(st.active_buttons()) or "IDLE"
        self.buttons_var.set(f"BUTTONS: {btns}")
        self.lstick_var.set(f"LEFT  STICK : LX={st.left_x:+.2f}   LY={st.left_y:+.2f}")
        self.rstick_var.set(f"RIGHT STICK : RX={st.right_x:+.2f}   RY={st.right_y:+.2f}")
        self.triggers_var.set(f"TRIGGERS    : L2={st.l2_trigger:03d}/255   R2={st.r2_trigger:03d}/255")
        self.rate_var.set(f"Packet Rate: {hz:.1f} Hz")

    def _on_close(self) -> None:
        if self.server is not None:
            self.server.stop()
        self.root.destroy()


def main() -> None:
    root = tk.Tk()
    ReceiverApp(root)
    root.mainloop()


if __name__ == "__main__":
    main()
