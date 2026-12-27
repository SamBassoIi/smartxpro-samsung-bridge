package com.smartxpro.bridge

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

object BridgeState {
    enum class ConnectionState(val label: String) {
        DISCONNECTED("Desconectado"),
        SCANNING("Procurando SMART_Xpro..."),
        CONNECTING("Conectando..."),
        CONNECTED("Conectado"),
        ERROR("Erro")
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    @Volatile var connectionState: ConnectionState = ConnectionState.DISCONNECTED
    @Volatile var deviceName: String = "—"
    @Volatile var batteryPercent: Int? = null
    @Volatile var lastEventText: String = "Nenhum comando ainda"
    @Volatile var accessibilityActive: Boolean = false
    @Volatile var activePackage: String = ""
    @Volatile var focusPosition: Float = 0.5f
    @Volatile var zoomPosition: Float = 0.2f

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun notifyChanged() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            listeners.forEach { it() }
        } else {
            mainHandler.post { listeners.forEach { it() } }
        }
    }
}
