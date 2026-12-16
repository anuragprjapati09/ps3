# PS3 DualShock 3 — Android Bluetooth Controller & PC Receiver

Turn your Android phone into a full **PlayStation DualShock 3 (PS3)** wireless Bluetooth controller for your Windows laptop so you can play **any PC game** (GTA V, FIFA/FC, Forza, Elden Ring, Tekken, RPCS3/PCSX2, FPS games, etc.).

---

## Features

### 1. Android App (`android-app/`)
- **Full DualShock 3 Multi-Touch Layout** (6+ simultaneous fingers in landscape):
  - **Face Buttons**: `CROSS` (`✕`), `CIRCLE` (`○`), `SQUARE` (`□`), `TRIANGLE` (`△`)
  - **8-Way D-Pad**: `DPAD_UP`, `DPAD_DOWN`, `DPAD_LEFT`, `DPAD_RIGHT` (with diagonal thumb slide)
  - **Shoulders & Stick Clicks**: `L1`, `R1`, `L3`, `R3`
  - **Pressure-Sensitive Triggers (`0–255`)**: Smooth vertical pressure slider on `L2` and `R2` (`0` = not pressed -> `64` -> `128` -> `192` -> `255` = fully pressed)
  - **Dual Analog Sticks (`-1.0` to `+1.0`)**: Left Stick (`LX/LY`) & Right Stick (`RX/RY`) with configurable radial deadzone
  - **System Buttons**: `SELECT`, `PS` (PlayStation Home), `START`
- **Two Bluetooth Modes**:
  1. **PC Bridge (SPP)** *(Recommended for Windows)* — Connects over Bluetooth Classic RFCOMM to `pc-receiver` so every PC game sees a native **Xbox 360** or **DualShock 4** controller (plus Rumble feedback!).
  2. **BT HID Gamepad** *(Android 9+)* — Registers the phone directly as a standard Bluetooth HID Gamepad (`BluetoothHidDevice`).
- **Extras**: Gyro/Tilt steering for racing games, Live Programming Telemetry HUD (`BTN`, `LX/LY`, `RX/RY`, `L2/R2`), and Haptic feedback.

### 2. Windows Laptop Receiver (`pc-receiver/`)
- Native Python 3 Windows Bluetooth RFCOMM server (`socket.AF_BLUETOOTH`) with automatic Windows SDP service registration (`WSASetServiceW`).
- **3 Virtual Controller Modes**:
  - **`xbox360`** *(via ViGEmBus / `vgamepad`)* — Best compatibility with 99% of PC games & Steam.
  - **`ds4`** *(via ViGEmBus / `vgamepad`)* — Emulates a PlayStation DualShock 4.
  - **`keyboard`** *(Zero drivers needed!)* — Maps sticks to `WASD` + Mouse Look, triggers to Left/Right Click, and buttons to `Space`, `C`, `R`, `E`, `Q`, `Tab`, Arrows, `Esc`.
- Includes both a **Desktop GUI** (`gui.py` / `run_gui.bat`) and a **CLI** (`receiver.py` / `run_cli.bat`).

---

## Programming-Level Button & Wire Mapping

| Button | Logical Name | SPP Bit | Function |
|---|---|---|---|
| `✕` | `CROSS` | `0` | Cross button |
| `○` | `CIRCLE` | `1` | Circle button |
| `□` | `SQUARE` | `2` | Square button |
| `△` | `TRIANGLE` | `3` | Triangle button |
| `↑` | `DPAD_UP` | `4` | Up direction |
| `↓` | `DPAD_DOWN` | `5` | Down direction |
| `←` | `DPAD_LEFT` | `6` | Left direction |
| `→` | `DPAD_RIGHT` | `7` | Right direction |
| `L1` | `L1` | `8` | Left shoulder |
| `L2` | `L2` | `9` | Left trigger (`0–255` analog) |
| `R1` | `R1` | `10` | Right shoulder |
| `R2` | `R2` | `11` | Right trigger (`0–255` analog) |
| `L3` | `L3` | `12` | Left stick press |
| `R3` | `R3` | `13` | Right stick press |
| `START` | `START` | `14` | Pause |
| `SELECT` | `SELECT` | `15` | Select |
| `PS` | `PS` | `16` | PlayStation button |

- **Analog Sticks**: Normalized `-1.0` to `+1.0` (`0.0` center), encoded as `int16` (`-32767..32767`) in the 17-byte SPP frame.
- **Triggers (`L2` / `R2`)**: `0` to `255` (`uint8`).
- **SPP Binary Frame (17 bytes)**: `[0xAA, 0x55, buttons_uint32_le(4B), lx_i16(2B), ly_i16(2B), rx_i16(2B), ry_i16(2B), l2_u8(1B), r2_u8(1B), xor_checksum(1B)]`.

---

## Quick Start Guide

### Step 1: Get & Install the Android App (`.apk`)
- **Option A (GitHub Actions)**: Open the **Actions** tab of this repository -> latest **Build PS3 DualShock APK & Test Receiver** run -> download **`PS3-DualShock-3-Controller-APK`** -> extract `app-debug.apk` and install it on your Android phone.
- **Option B (Android Studio)**: Open the `android-app/` folder in Android Studio and click **Run** or **Build -> Build APK(s)**.

### Step 2: Pair Phone & Laptop via Bluetooth
1. On your Windows laptop, open **Settings -> Bluetooth & devices -> Add device -> Bluetooth** and pair your Android phone.

### Step 3: Start the PC Receiver on Your Laptop
1. *(Optional, for Xbox 360 / DualShock 4 virtual gamepad)* Install [ViGEmBus Driver](https://github.com/nefarius/ViGEmBus/releases) and run:
   ```powershell
   pip install -r pc-receiver/requirements.txt
   ```
   *(If you skip ViGEmBus, `auto` mode automatically uses **Keyboard + Mouse** mode so it still works immediately!)*
2. Double-click `pc-receiver/run_gui.bat` (or run `python pc-receiver/gui.py`), then click **Start Receiver**.

### Step 4: Connect & Play!
1. Open **PS3 DualShock 3** on your Android phone.
2. Keep mode on **PC Bridge (SPP)** (or switch to **BT HID Gamepad** if you want direct HID without the PC app).
3. Tap **Connect**, choose your laptop from the paired list, and play any game!
