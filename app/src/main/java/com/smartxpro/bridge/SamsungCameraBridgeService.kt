package com.smartxpro.bridge

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.res.Configuration
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

class SamsungCameraBridgeService : AccessibilityService() {

    private lateinit var prefs: BridgePrefs
    private val handler = Handler(Looper.getMainLooper())

    private var activeZoomDir: Int = 0
    private var lastGestureAt: Long = 0L
    private var pendingFocusDelta: Int = 0
    private var focusFlushScheduled = false

    private val zoomLoopRunnable = object : Runnable {
        override fun run() {
            if (activeZoomDir == 0 || !canDispatch()) return
            stepZoom(activeZoomDir)
            handler.postDelayed(this, ZOOM_INTERVAL_MS)
        }
    }

    private val focusFlushRunnable = Runnable {
        focusFlushScheduled = false
        val delta = pendingFocusDelta
        pendingFocusDelta = 0
        if (delta == 0 || !canDispatch()) return@Runnable
        dispatchFocusDelta(delta)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = BridgePrefs(this)
        instance = this
        BridgeState.accessibilityActive = true
        BridgeState.notifyChanged()
        SmartXProBleService.sendAction(this, SmartXProBleService.ACTION_REFRESH_NOTIFICATION)
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        BridgeState.accessibilityActive = false
        activeZoomDir = 0
        handler.removeCallbacksAndMessages(null)
        BridgeState.notifyChanged()
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString() ?: return
            BridgeState.activePackage = pkg
        }
    }

    override fun onInterrupt() {
        activeZoomDir = 0
        handler.removeCallbacksAndMessages(null)
    }

    private fun canDispatch(): Boolean {
        if (!prefs.bridgeEnabled) return false
        if (!prefs.onlySamsungCamera) return true
        return BridgeState.activePackage == SAMSUNG_CAMERA_PACKAGE
    }

    fun handleWheelInput(rawDelta: Int) {
        if (!canDispatch()) return
        val direction = if (prefs.invertWheel) -rawDelta else rawDelta
        if (prefs.wheelMode == WheelMode.FOCUS) {
            pendingFocusDelta += direction
            if (!focusFlushScheduled) {
                focusFlushScheduled = true
                handler.postDelayed(focusFlushRunnable, FOCUS_COALESCE_MS)
            }
        } else {
            // Wheel repurposed as stepped zoom
            handler.post { stepZoom(if (direction < 0) -1 else 1) }
        }
    }

    fun handleZoomSlider(rawValue: Int) {
        if (rawValue == 0) {
            activeZoomDir = 0
            handler.removeCallbacks(zoomLoopRunnable)
            return
        }
        if (!canDispatch()) return
        val dir = if (prefs.invertWheel) -rawValue else rawValue
        val sign = if (dir < 0) -1 else 1
        if (activeZoomDir != sign) {
            activeZoomDir = sign
            handler.removeCallbacks(zoomLoopRunnable)
            handler.post(zoomLoopRunnable)
        }
    }

    fun handleRecordClick() {
        if (!canDispatch()) return
        handler.post {
            val (w, h) = screenSize()
            val pt = if (isLandscape()) prefs.shutterLandscape else prefs.shutterPortrait
            dispatchTap(pt.x * w, pt.y * h)
        }
    }

    private fun dispatchFocusDelta(delta: Int) {
        val (w, h) = screenSize()
        val coords = if (isLandscape()) prefs.focusLandscape else prefs.focusPortrait

        val oldPos = BridgeState.focusPosition.coerceIn(0f, 1f)
        // Smart X Pro sends -3 for focus+ (right/up) and +3 for focus- (left/down)
        val stepScale = (prefs.sensitivity * 0.008f)
        val newPos = (oldPos + (-delta) * stepScale).coerceIn(0f, 1f)
        if (newPos == oldPos) return

        val startX = lerp(coords.x1, coords.x2, oldPos) * w
        val startY = lerp(coords.y1, coords.y2, oldPos) * h
        val endX = lerp(coords.x1, coords.x2, newPos) * w
        val endY = lerp(coords.y1, coords.y2, newPos) * h

        BridgeState.focusPosition = newPos
        BridgeState.notifyChanged()
        dispatchSwipe(startX, startY, endX, endY, 45L)
    }

    private fun stepZoom(sign: Int) {
        val (w, h) = screenSize()
        val coords = if (isLandscape()) prefs.zoomLandscape else prefs.zoomPortrait

        val oldPos = BridgeState.zoomPosition.coerceIn(0f, 1f)
        val stepScale = (prefs.sensitivity * 0.012f)
        // sign < 0 means push up (zoom in)
        val newPos = (oldPos + (-sign) * stepScale).coerceIn(0f, 1f)
        if (newPos == oldPos) return

        val startX = lerp(coords.x1, coords.x2, oldPos) * w
        val startY = lerp(coords.y1, coords.y2, oldPos) * h
        val endX = lerp(coords.x1, coords.x2, newPos) * w
        val endY = lerp(coords.y1, coords.y2, newPos) * h

        BridgeState.zoomPosition = newPos
        BridgeState.notifyChanged()
        dispatchSwipe(startX, startY, endX, endY, 55L)
    }

    private fun dispatchTap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 45L))
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun dispatchSwipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long) {
        val now = System.currentTimeMillis()
        if (now - lastGestureAt < 25L) return
        lastGestureAt = now

        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs))
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun isLandscape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun screenSize(): Pair<Float, Float> {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width().toFloat() to bounds.height().toFloat()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels.toFloat() to dm.heightPixels.toFloat()
        }
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    companion object {
        const val SAMSUNG_CAMERA_PACKAGE = "com.sec.android.app.camera"
        private const val FOCUS_COALESCE_MS = 32L
        private const val ZOOM_INTERVAL_MS = 75L

        @Volatile
        var instance: SamsungCameraBridgeService? = null
    }
}
