package com.smartxpro.bridge

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import java.util.ArrayDeque

@SuppressLint("MissingPermission")
class SmartXProBleService : Service() {

    private lateinit var prefs: BridgePrefs
    private val mainHandler = Handler(Looper.getMainLooper())
    private var bluetoothGatt: BluetoothGatt? = null
    private var scanning = false
    private var userStopped = false

    private val gattQueue = ArrayDeque<() -> Boolean>()
    private var gattBusy = false

    private val stateListener: () -> Unit = { updateNotification() }

    private val bluetoothAdapter: BluetoothAdapter?
        get() = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private val scanTimeoutRunnable = Runnable {
        if (scanning && bluetoothGatt == null) {
            stopScan()
            BridgeState.connectionState = BridgeState.ConnectionState.DISCONNECTED
            BridgeState.lastEventText = "SMART_Xpro não encontrado (verifique se está ligado e livre)"
            BridgeState.notifyChanged()
            updateNotification()
        }
    }

    private val reconnectRunnable = Runnable {
        if (!userStopped && bluetoothGatt == null) {
            startScanOrReconnect()
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = BridgePrefs(this)
        createNotificationChannel()
        BridgeState.addListener(stateListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                userStopped = false
                startForegroundCompat(buildNotification())
                startScanOrReconnect()
            }
            ACTION_STOP -> {
                userStopped = true
                cleanupConnection()
                BridgeState.connectionState = BridgeState.ConnectionState.DISCONNECTED
                BridgeState.batteryPercent = null
                BridgeState.notifyChanged()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_BRIDGE -> {
                prefs.bridgeEnabled = !prefs.bridgeEnabled
                BridgeState.lastEventText = if (prefs.bridgeEnabled) "Ponte ativada" else "Ponte pausada"
                BridgeState.notifyChanged()
                updateNotification()
            }
            ACTION_TOGGLE_WHEEL_MODE -> {
                prefs.wheelMode = if (prefs.wheelMode == WheelMode.FOCUS) WheelMode.ZOOM else WheelMode.FOCUS
                BridgeState.lastEventText = "Rodinha: ${prefs.wheelMode.label}"
                BridgeState.notifyChanged()
                updateNotification()
            }
            ACTION_TOGGLE_INVERT -> {
                prefs.invertWheel = !prefs.invertWheel
                BridgeState.lastEventText = if (prefs.invertWheel) "Direção invertida" else "Direção normal"
                BridgeState.notifyChanged()
                updateNotification()
            }
            ACTION_REFRESH_NOTIFICATION -> {
                updateNotification()
            }
            else -> {
                startForegroundCompat(buildNotification())
                if (bluetoothGatt == null && !scanning && !userStopped) {
                    startScanOrReconnect()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        BridgeState.removeListener(stateListener)
        mainHandler.removeCallbacksAndMessages(null)
        cleanupConnection()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startScanOrReconnect() {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            BridgeState.connectionState = BridgeState.ConnectionState.ERROR
            BridgeState.lastEventText = "Ligue o Bluetooth do celular"
            BridgeState.notifyChanged()
            updateNotification()
            return
        }

        // First try bonded device matching SMART_Xpro
        val bondedMatch = runCatching {
            adapter.bondedDevices?.firstOrNull { dev ->
                dev.address == prefs.savedDeviceAddress || isSmartXProName(dev.name)
            }
        }.getOrNull()

        if (bondedMatch != null) {
            connectToDevice(bondedMatch)
            return
        }

        startScan(adapter)
    }

    private fun startScan(adapter: BluetoothAdapter) {
        if (scanning) return
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            BridgeState.connectionState = BridgeState.ConnectionState.ERROR
            BridgeState.lastEventText = "Scanner BLE indisponível"
            BridgeState.notifyChanged()
            updateNotification()
            return
        }

        scanning = true
        BridgeState.connectionState = BridgeState.ConnectionState.SCANNING
        BridgeState.notifyChanged()
        updateNotification()

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        runCatching {
            scanner.startScan(null, settings, scanCallback)
            mainHandler.removeCallbacks(scanTimeoutRunnable)
            mainHandler.postDelayed(scanTimeoutRunnable, 15_000L)
        }.onFailure {
            scanning = false
            BridgeState.connectionState = BridgeState.ConnectionState.ERROR
            BridgeState.lastEventText = "Erro ao escanear: ${it.message}"
            BridgeState.notifyChanged()
            updateNotification()
        }
    }

    private fun stopScan() {
        if (!scanning) return
        scanning = false
        mainHandler.removeCallbacks(scanTimeoutRunnable)
        runCatching {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val name = device.name ?: result.scanRecord?.deviceName
            if (isSmartXProName(name) || device.address == prefs.savedDeviceAddress) {
                stopScan()
                connectToDevice(device)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            BridgeState.connectionState = BridgeState.ConnectionState.ERROR
            BridgeState.lastEventText = "Falha no scan BLE (código $errorCode)"
            BridgeState.notifyChanged()
            updateNotification()
        }
    }

    private fun isSmartXProName(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val lower = name.lowercase()
        return lower.contains("smart_xpro") || lower.contains("smart x") || lower.startsWith("smart")
    }

    private fun connectToDevice(device: BluetoothDevice) {
        stopScan()
        cleanupGattOnly()
        BridgeState.connectionState = BridgeState.ConnectionState.CONNECTING
        BridgeState.deviceName = device.name ?: device.address
        prefs.savedDeviceAddress = device.address
        BridgeState.notifyChanged()
        updateNotification()

        bluetoothGatt = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun enqueueGattOp(op: () -> Boolean) {
        gattQueue.addLast(op)
        drainGattQueue()
    }

    private fun drainGattQueue() {
        if (gattBusy) return
        val next = gattQueue.pollFirst() ?: return
        gattBusy = true
        val ok = runCatching { next() }.getOrDefault(false)
        if (!ok) {
            gattBusy = false
            drainGattQueue()
        }
    }

    private fun finishGattOp() {
        gattBusy = false
        drainGattQueue()
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                gattQueue.clear()
                gattBusy = false
                mainHandler.removeCallbacks(reconnectRunnable)
                BridgeState.connectionState = BridgeState.ConnectionState.CONNECTED
                BridgeState.deviceName = gatt.device?.name ?: BridgeState.deviceName
                BridgeState.lastEventText = "Conectado! Descobrindo serviços..."
                BridgeState.notifyChanged()
                updateNotification()
                gatt.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                gattQueue.clear()
                gattBusy = false
                cleanupGattOnly()
                BridgeState.connectionState = BridgeState.ConnectionState.DISCONNECTED
                BridgeState.batteryPercent = null
                BridgeState.lastEventText = "Desconectado"
                BridgeState.notifyChanged()
                updateNotification()

                if (!userStopped) {
                    mainHandler.removeCallbacks(reconnectRunnable)
                    mainHandler.postDelayed(reconnectRunnable, 3_000L)
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                BridgeState.lastEventText = "Falha ao descobrir serviços ($status)"
                BridgeState.notifyChanged()
                return
            }

            // 1. Subscribe to control notifications on 0xFFE2
            val controlChar = gatt.getService(SmartXProProtocol.SERVICE_UUID)
                ?.getCharacteristic(SmartXProProtocol.NOTIFY_CHAR_UUID)
            if (controlChar != null) {
                enqueueGattOp { enableNotification(gatt, controlChar) }
                BridgeState.lastEventText = "Pronto! Aguardando comandos da rodinha..."
            } else {
                BridgeState.lastEventText = "Serviço 0xFFE0 / 0xFFE2 não encontrado"
            }

            // 2. Read & subscribe to standard Battery Level (0x180F / 0x2A19)
            val batteryChar = gatt.getService(SmartXProProtocol.BATTERY_SERVICE_UUID)
                ?.getCharacteristic(SmartXProProtocol.BATTERY_CHAR_UUID)
            if (batteryChar != null) {
                enqueueGattOp { gatt.readCharacteristic(batteryChar) }
                enqueueGattOp { enableNotification(gatt, batteryChar) }
            }

            BridgeState.notifyChanged()
            updateNotification()
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            finishGattOp()
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS && characteristic.uuid == SmartXProProtocol.BATTERY_CHAR_UUID) {
                @Suppress("DEPRECATION")
                handleBattery(characteristic.value)
            }
            finishGattOp()
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS && characteristic.uuid == SmartXProProtocol.BATTERY_CHAR_UUID) {
                handleBattery(value)
            }
            finishGattOp()
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                val value = characteristic.value ?: return
                handleCharacteristicData(characteristic.uuid, value)
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleCharacteristicData(characteristic.uuid, value)
        }
    }

    private fun enableNotification(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic): Boolean {
        val localOk = gatt.setCharacteristicNotification(characteristic, true)
        if (!localOk) return false
        val cccd = characteristic.getDescriptor(SmartXProProtocol.CCCD_UUID) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ==
                android.bluetooth.BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            gatt.writeDescriptor(cccd)
        }
    }

    private fun handleBattery(value: ByteArray?) {
        if (value == null || value.isEmpty()) return
        val pct = (value[0].toInt() and 0xFF).coerceIn(0, 100)
        BridgeState.batteryPercent = pct
        BridgeState.notifyChanged()
        updateNotification()
    }

    private fun handleCharacteristicData(uuid: java.util.UUID, data: ByteArray) {
        if (uuid == SmartXProProtocol.BATTERY_CHAR_UUID) {
            handleBattery(data)
            return
        }
        if (uuid != SmartXProProtocol.NOTIFY_CHAR_UUID) return

        val events = SmartXProProtocol.parse(data)
        val bridge = SamsungCameraBridgeService.instance

        for (event in events) {
            when (event) {
                is SmartXProProtocol.GimbalEvent.FocusStep -> {
                    val dirText = if (event.delta < 0) "Foco + (${event.delta})" else "Foco - (+${event.delta})"
                    BridgeState.lastEventText = dirText
                    bridge?.handleWheelInput(event.delta)
                }
                is SmartXProProtocol.GimbalEvent.ZoomState -> {
                    val txt = when {
                        event.value < 0 -> "Zoom + (${event.value})"
                        event.value > 0 -> "Zoom - (+${event.value})"
                        else -> "Zoom neutro (0)"
                    }
                    BridgeState.lastEventText = txt
                    bridge?.handleZoomSlider(event.value)
                }
                SmartXProProtocol.GimbalEvent.RecordClick -> {
                    BridgeState.lastEventText = "Botão Gravar / Foto"
                    bridge?.handleRecordClick()
                }
                is SmartXProProtocol.GimbalEvent.Unknown -> {
                    BridgeState.lastEventText = "Cmd 0x${"%02X".format(event.cmd)}/0x${"%02X".format(event.ctrl)}: ${event.value}"
                }
            }
        }
        if (events.isNotEmpty()) {
            BridgeState.notifyChanged()
        }
    }

    private fun cleanupGattOnly() {
        runCatching {
            bluetoothGatt?.disconnect()
            bluetoothGatt?.close()
        }
        bluetoothGatt = null
    }

    private fun cleanupConnection() {
        stopScan()
        mainHandler.removeCallbacks(reconnectRunnable)
        cleanupGattOnly()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Smart X Pro Ponte",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Controles rápidos do gimbal Smart X Pro para a câmera Samsung"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun actionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, SmartXProBleService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java)
        val openAppPending = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val batteryStr = BridgeState.batteryPercent?.let { " • ${it}%" } ?: ""
        val bridgeStr = if (prefs.bridgeEnabled) "Ponte ATIVA" else "Ponte PAUSADA"
        val invertStr = if (prefs.invertWheel) " (inv.)" else ""
        val a11yStr = if (BridgeState.accessibilityActive) "" else " • ⚠ Acessibilidade desligada"

        val title = "${BridgeState.connectionState.label}$batteryStr"
        val text = "$bridgeStr • Rodinha: ${prefs.wheelMode.label}$invertStr$a11yStr"

        val toggleLabel = if (prefs.bridgeEnabled) "Pausar" else "Ativar"
        val modeLabel = if (prefs.wheelMode == WheelMode.FOCUS) "→ Zoom" else "→ Foco"
        val invertLabel = if (prefs.invertWheel) "Normal" else "Inverter"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$text\nÚltimo: ${BridgeState.lastEventText}"))
            .setContentIntent(openAppPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(0, toggleLabel, actionPendingIntent(ACTION_TOGGLE_BRIDGE, 1))
            .addAction(0, modeLabel, actionPendingIntent(ACTION_TOGGLE_WHEEL_MODE, 2))
            .addAction(0, invertLabel, actionPendingIntent(ACTION_TOGGLE_INVERT, 3))
            .build()
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    companion object {
        const val CHANNEL_ID = "smartxpro_bridge_channel"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.smartxpro.bridge.ACTION_START"
        const val ACTION_STOP = "com.smartxpro.bridge.ACTION_STOP"
        const val ACTION_TOGGLE_BRIDGE = "com.smartxpro.bridge.ACTION_TOGGLE_BRIDGE"
        const val ACTION_TOGGLE_WHEEL_MODE = "com.smartxpro.bridge.ACTION_TOGGLE_WHEEL_MODE"
        const val ACTION_TOGGLE_INVERT = "com.smartxpro.bridge.ACTION_TOGGLE_INVERT"
        const val ACTION_REFRESH_NOTIFICATION = "com.smartxpro.bridge.ACTION_REFRESH_NOTIFICATION"

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, SmartXProBleService::class.java).apply { this.action = action }
            if (action == ACTION_START) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
