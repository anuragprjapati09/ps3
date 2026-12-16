package com.ps3.dualshock

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.LayoutInflater
import android.widget.CheckBox
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.ps3.dualshock.bluetooth.ConnectionState
import com.ps3.dualshock.bluetooth.ControllerTransport
import com.ps3.dualshock.bluetooth.HidBluetoothTransport
import com.ps3.dualshock.bluetooth.SppBluetoothTransport
import com.ps3.dualshock.bluetooth.TransportListener
import com.ps3.dualshock.bluetooth.TransportMode
import com.ps3.dualshock.databinding.ActivityMainBinding
import com.ps3.dualshock.model.ControllerState
import com.ps3.dualshock.ui.DualShockControllerView

class MainActivity : AppCompatActivity(), TransportListener, SensorEventListener {

    private lateinit var binding: ActivityMainBinding
    private var bluetoothAdapter: BluetoothAdapter? = null
    private var transport: ControllerTransport? = null
    private var transportMode: TransportMode = TransportMode.SPP_BRIDGE

    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null
    private var gyroEnabled = false
    private var gyroSensitivity = 1.5f
    private var hapticsEnabled = true

    private var vibrator: Vibrator? = null
    private var lastHapticTimeMs = 0L

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.values.all { it }
        if (allGranted) {
            showBluetoothDevicePicker()
        } else {
            Toast.makeText(this, "Bluetooth permission is required to connect to laptop", Toast.LENGTH_LONG).show()
        }
    }

    private val enableBtLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (bluetoothAdapter?.isEnabled == true) {
            showBluetoothDevicePicker()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupImmersiveMode()
        initBluetooth()
        initVibrator()
        initSensors()
        setupUi()
        rebuildTransport()
    }

    private fun setupImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, binding.root)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun initBluetooth() {
        val manager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        bluetoothAdapter = manager?.adapter
    }

    private fun initVibrator() {
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun initSensors() {
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    }

    private fun setupUi() {
        binding.controllerView.listener = object : DualShockControllerView.Listener {
            override fun onStateChanged(state: ControllerState) {
                transport?.sendState(state)
            }

            override fun onHapticPulse() {
                if (hapticsEnabled) {
                    pulseHaptic(18L, 90)
                }
            }
        }

        binding.btnMode.setOnClickListener {
            if (transport?.connectionState != ConnectionState.DISCONNECTED) {
                transport?.disconnect()
            }
            if (transportMode == TransportMode.SPP_BRIDGE) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                    Toast.makeText(this, "BT HID Gamepad requires Android 9+ (use PC Bridge SPP)", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                transportMode = TransportMode.HID_GAMEPAD
                binding.btnMode.text = getString(R.string.mode_hid)
            } else {
                transportMode = TransportMode.SPP_BRIDGE
                binding.btnMode.text = getString(R.string.mode_spp)
            }
            rebuildTransport()
        }

        binding.btnGyro.setOnClickListener {
            toggleGyro()
        }

        binding.btnHud.setOnClickListener {
            val next = !binding.controllerView.showTelemetryHud
            binding.controllerView.showTelemetryHud = next
            binding.btnHud.text = getString(if (next) R.string.hud_on else R.string.hud_off)
        }

        binding.btnSettings.setOnClickListener {
            showSettingsDialog()
        }

        binding.btnConnect.setOnClickListener {
            if (transport?.connectionState == ConnectionState.CONNECTED ||
                transport?.connectionState == ConnectionState.CONNECTING
            ) {
                transport?.disconnect()
            } else {
                ensureBluetoothAndPickDevice()
            }
        }
    }

    private fun rebuildTransport() {
        transport?.disconnect()
        transport = if (transportMode == TransportMode.HID_GAMEPAD && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            HidBluetoothTransport(applicationContext, bluetoothAdapter, this)
        } else {
            SppBluetoothTransport(bluetoothAdapter, this)
        }
    }

    private fun toggleGyro() {
        if (accelerometer == null) {
            Toast.makeText(this, "Accelerometer unavailable on this device", Toast.LENGTH_SHORT).show()
            return
        }
        gyroEnabled = !gyroEnabled
        if (gyroEnabled) {
            sensorManager?.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
            binding.btnGyro.text = getString(R.string.gyro_on)
            binding.btnGyro.setTextColor(ContextCompat.getColor(this, R.color.ps_triangle_green))
        } else {
            sensorManager?.unregisterListener(this)
            binding.controllerView.gyroSteerX = 0f
            binding.btnGyro.text = getString(R.string.gyro_off)
            binding.btnGyro.setTextColor(ContextCompat.getColor(this, R.color.ps_text_muted))
        }
    }

    private fun ensureBluetoothAndPickDevice() {
        val adapter = bluetoothAdapter
        if (adapter == null) {
            Toast.makeText(this, "No Bluetooth adapter found on this phone", Toast.LENGTH_LONG).show()
            return
        }

        val missing = requiredBluetoothPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
            return
        }

        if (!adapter.isEnabled) {
            enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            return
        }

        showBluetoothDevicePicker()
    }

    private fun requiredBluetoothPermissions(): List<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN
            )
        } else {
            listOf(
                Manifest.permission.BLUETOOTH,
                Manifest.permission.BLUETOOTH_ADMIN,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun showBluetoothDevicePicker() {
        val paired: List<BluetoothDevice> = bluetoothAdapter?.bondedDevices?.toList().orEmpty()
        if (paired.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("No Paired Laptops Found")
                .setMessage("Pair your Android phone with your laptop in Bluetooth Settings first, then tap Connect.")
                .setPositiveButton("Open Bluetooth Settings") { _, _ ->
                    startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }

        val labels = paired.map { dev ->
            val name = dev.name ?: "Unknown Device"
            "$name (${dev.address})"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Select Laptop (${if (transportMode == TransportMode.SPP_BRIDGE) "PC Bridge SPP" else "BT HID"})")
            .setItems(labels) { _, which ->
                transport?.connect(paired[which])
            }
            .setNeutralButton("BT Settings") { _, _ ->
                startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showSettingsDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_settings, null)
        val tvDeadzone = view.findViewById<TextView>(R.id.tvDeadzoneLabel)
        val seekDeadzone = view.findViewById<SeekBar>(R.id.seekDeadzone)
        val tvGyro = view.findViewById<TextView>(R.id.tvGyroSensLabel)
        val seekGyro = view.findViewById<SeekBar>(R.id.seekGyroSens)
        val cbHaptics = view.findViewById<CheckBox>(R.id.cbHaptics)
        val cbInvertRightY = view.findViewById<CheckBox>(R.id.cbInvertRightY)

        val currentDzPct = (binding.controllerView.stickDeadzone * 100).toInt().coerceIn(0, 30)
        seekDeadzone.progress = currentDzPct
        tvDeadzone.text = "Analog Stick Deadzone: $currentDzPct%"

        val currentGyroProg = (gyroSensitivity * 10).toInt().coerceIn(5, 30)
        seekGyro.progress = currentGyroProg
        tvGyro.text = String.format(java.util.Locale.US, "Gyro Steering Sensitivity: %.1fx", gyroSensitivity)

        cbHaptics.isChecked = hapticsEnabled
        cbInvertRightY.isChecked = binding.controllerView.invertRightY

        seekDeadzone.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                tvDeadzone.text = "Analog Stick Deadzone: $progress%"
                binding.controllerView.stickDeadzone = progress / 100f
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })

        seekGyro.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val sens = progress.coerceAtLeast(5) / 10f
                gyroSensitivity = sens
                tvGyro.text = String.format(java.util.Locale.US, "Gyro Steering Sensitivity: %.1fx", sens)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })

        AlertDialog.Builder(this)
            .setTitle("Controller Tuning")
            .setView(view)
            .setPositiveButton("Done") { _, _ ->
                hapticsEnabled = cbHaptics.isChecked
                binding.controllerView.invertRightY = cbInvertRightY.isChecked
            }
            .show()
    }

    override fun onConnectionStateChanged(state: ConnectionState, deviceName: String?, message: String?) {
        runOnUiThread {
            val dotColor = when (state) {
                ConnectionState.CONNECTED -> 0xFF22C55E.toInt()
                ConnectionState.CONNECTING -> 0xFFF59E0B.toInt()
                ConnectionState.DISCONNECTED -> 0xFFEF4444.toInt()
            }
            (binding.statusDot.background as? GradientDrawable)?.setColor(dotColor)

            binding.tvStatus.text = when (state) {
                ConnectionState.CONNECTED -> "Connected: ${deviceName ?: "Laptop"} (${message ?: ""})"
                ConnectionState.CONNECTING -> message ?: getString(R.string.connecting)
                ConnectionState.DISCONNECTED -> message ?: getString(R.string.disconnected)
            }

            binding.btnConnect.text = when (state) {
                ConnectionState.DISCONNECTED -> getString(R.string.connect)
                ConnectionState.CONNECTING, ConnectionState.CONNECTED -> getString(R.string.disconnect)
            }
        }
    }

    override fun onRumble(strongMotor: Int, weakMotor: Int) {
        if (!hapticsEnabled) return
        val intensity = maxOf(strongMotor, weakMotor).coerceIn(0, 255)
        if (intensity > 20) {
            pulseHaptic(40L, intensity)
        }
    }

    private fun pulseHaptic(durationMs: Long, amplitude: Int) {
        val now = System.currentTimeMillis()
        if (now - lastHapticTimeMs < 28L) return
        lastHapticTimeMs = now

        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vib.vibrate(VibrationEffect.createOneShot(durationMs, amplitude.coerceIn(1, 255)))
        } else {
            @Suppress("DEPRECATION")
            vib.vibrate(durationMs)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!gyroEnabled || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        // In landscape orientation, event.values[1] reflects left/right steering tilt (~ -9.8..+9.8)
        val rawTilt = (event.values[1] / 6.0f) * gyroSensitivity
        binding.controllerView.gyroSteerX = rawTilt.coerceIn(-1f, 1f)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onDestroy() {
        super.onDestroy()
        sensorManager?.unregisterListener(this)
        transport?.disconnect()
    }
}
