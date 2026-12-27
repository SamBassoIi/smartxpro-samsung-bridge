package com.smartxpro.bridge

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.smartxpro.bridge.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: BridgePrefs
    private var updatingUi = false

    private val stateListener: () -> Unit = { renderState() }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.values.all { it }
        if (allGranted) {
            SmartXProBleService.sendAction(this, SmartXProBleService.ACTION_START)
        } else {
            Toast.makeText(
                this,
                "Conceda as permissões de Bluetooth e Notificações para conectar ao SMART_Xpro.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = BridgePrefs(this)

        setupListeners()
        renderControlsFromPrefs()
        renderState()
    }

    override fun onStart() {
        super.onStart()
        BridgeState.addListener(stateListener)
        renderControlsFromPrefs()
        renderState()
    }

    override fun onStop() {
        BridgeState.removeListener(stateListener)
        super.onStop()
    }

    private fun setupListeners() {
        binding.btnConnect.setOnClickListener { ensurePermissionsAndConnect() }
        binding.btnDisconnect.setOnClickListener {
            SmartXProBleService.sendAction(this, SmartXProBleService.ACTION_STOP)
        }
        binding.btnAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        binding.btnOpenCamera.setOnClickListener {
            val launch = packageManager.getLaunchIntentForPackage(SamsungCameraBridgeService.SAMSUNG_CAMERA_PACKAGE)
            if (launch != null) {
                startActivity(launch)
            } else {
                Toast.makeText(this, "Câmera Samsung não encontrada.", Toast.LENGTH_SHORT).show()
            }
        }

        binding.swBridgeEnabled.setOnCheckedChangeListener { _, checked ->
            if (updatingUi) return@setOnCheckedChangeListener
            prefs.bridgeEnabled = checked
            SmartXProBleService.sendAction(this, SmartXProBleService.ACTION_REFRESH_NOTIFICATION)
        }

        binding.swOnlySamsung.setOnCheckedChangeListener { _, checked ->
            if (updatingUi) return@setOnCheckedChangeListener
            prefs.onlySamsungCamera = checked
        }

        binding.swInvertWheel.setOnCheckedChangeListener { _, checked ->
            if (updatingUi) return@setOnCheckedChangeListener
            prefs.invertWheel = checked
            SmartXProBleService.sendAction(this, SmartXProBleService.ACTION_REFRESH_NOTIFICATION)
        }

        binding.rgWheelMode.setOnCheckedChangeListener { _, checkedId ->
            if (updatingUi) return@setOnCheckedChangeListener
            prefs.wheelMode = if (checkedId == R.id.rbZoom) WheelMode.ZOOM else WheelMode.FOCUS
            SmartXProBleService.sendAction(this, SmartXProBleService.ACTION_REFRESH_NOTIFICATION)
        }

        binding.sliderSensitivity.addOnChangeListener { _, value, fromUser ->
            val v = value.toInt()
            binding.tvSensitivity.text = "Sensibilidade: $v"
            if (fromUser) prefs.sensitivity = v
        }

        binding.btnCenterFocus.setOnClickListener {
            BridgeState.focusPosition = 0.5f
            BridgeState.notifyChanged()
        }

        binding.sliderFocusPortraitY.addOnChangeListener { _, value, fromUser ->
            val pct = value.toInt()
            binding.tvFocusPortraitY.text = "Retrato — altura da barra de foco (Y): $pct%"
            if (fromUser) {
                val c = prefs.focusPortrait
                val ny = pct / 100f
                prefs.focusPortrait = c.copy(y1 = ny, y2 = ny)
            }
        }

        binding.sliderFocusLandscapeX.addOnChangeListener { _, value, fromUser ->
            val pct = value.toInt()
            binding.tvFocusLandscapeX.text = "Paisagem — posição horizontal da barra (X): $pct%"
            if (fromUser) {
                val c = prefs.focusLandscape
                val nx = pct / 100f
                prefs.focusLandscape = c.copy(x1 = nx, x2 = nx)
            }
        }

        binding.sliderShutterPortraitY.addOnChangeListener { _, value, fromUser ->
            val pct = value.toInt()
            binding.tvShutterPortraitY.text = "Retrato — altura do botão gravar (Y): $pct%"
            if (fromUser) {
                prefs.shutterPortrait = prefs.shutterPortrait.copy(y = pct / 100f)
            }
        }

        binding.btnResetCoords.setOnClickListener {
            prefs.resetCoordinatesToA55Defaults()
            renderControlsFromPrefs()
            Toast.makeText(this, "Coordenadas restauradas para o padrão Galaxy A55.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun ensurePermissionsAndConnect() {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            needed += Manifest.permission.BLUETOOTH_SCAN
            needed += Manifest.permission.BLUETOOTH_CONNECT
        } else {
            needed += Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }

        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isEmpty()) {
            SmartXProBleService.sendAction(this, SmartXProBleService.ACTION_START)
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun renderControlsFromPrefs() {
        updatingUi = true
        binding.swBridgeEnabled.isChecked = prefs.bridgeEnabled
        binding.swOnlySamsung.isChecked = prefs.onlySamsungCamera
        binding.swInvertWheel.isChecked = prefs.invertWheel
        binding.rbFocus.isChecked = prefs.wheelMode == WheelMode.FOCUS
        binding.rbZoom.isChecked = prefs.wheelMode == WheelMode.ZOOM
        binding.sliderSensitivity.value = prefs.sensitivity.toFloat()
        binding.tvSensitivity.text = "Sensibilidade: ${prefs.sensitivity}"

        val fpY = (prefs.focusPortrait.y1 * 100).toInt().coerceIn(10, 95)
        binding.sliderFocusPortraitY.value = fpY.toFloat()
        binding.tvFocusPortraitY.text = "Retrato — altura da barra de foco (Y): $fpY%"

        val flX = (prefs.focusLandscape.x1 * 100).toInt().coerceIn(10, 95)
        binding.sliderFocusLandscapeX.value = flX.toFloat()
        binding.tvFocusLandscapeX.text = "Paisagem — posição horizontal da barra (X): $flX%"

        val spY = (prefs.shutterPortrait.y * 100).toInt().coerceIn(60, 96)
        binding.sliderShutterPortraitY.value = spY.toFloat()
        binding.tvShutterPortraitY.text = "Retrato — altura do botão gravar (Y): $spY%"
        updatingUi = false
    }

    private fun renderState() {
        binding.tvConnection.text = "BLE: ${BridgeState.connectionState.label} (${BridgeState.deviceName})"
        binding.tvBattery.text = "Bateria: ${BridgeState.batteryPercent?.let { "$it%" } ?: "—"}"
        binding.tvAccessibility.text = "Acessibilidade: ${if (BridgeState.accessibilityActive) "Ativa" else "Desligada (ative para controlar a câmera)"}"
        binding.tvLastEvent.text = "Último evento: ${BridgeState.lastEventText}"

        val focusPct = (BridgeState.focusPosition * 100).toInt()
        val zoomPct = (BridgeState.zoomPosition * 100).toInt()
        binding.tvVirtualPos.text = "Posição virtual — Foco: $focusPct% | Zoom: $zoomPct%"

        // Sync toggles if changed from notification actions
        updatingUi = true
        binding.swBridgeEnabled.isChecked = prefs.bridgeEnabled
        binding.swInvertWheel.isChecked = prefs.invertWheel
        binding.rbFocus.isChecked = prefs.wheelMode == WheelMode.FOCUS
        binding.rbZoom.isChecked = prefs.wheelMode == WheelMode.ZOOM
        updatingUi = false
    }
}
