package com.smartxpro.bridge

import android.content.Context
import android.content.SharedPreferences

enum class WheelMode(val label: String) {
    FOCUS("Foco"),
    ZOOM("Zoom")
}

data class SliderCoords(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float
)

data class PointCoords(
    val x: Float,
    val y: Float
)

class BridgePrefs(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("smartxpro_bridge_prefs", Context.MODE_PRIVATE)

    var bridgeEnabled: Boolean
        get() = prefs.getBoolean(KEY_BRIDGE_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_BRIDGE_ENABLED, value).apply()

    var onlySamsungCamera: Boolean
        get() = prefs.getBoolean(KEY_ONLY_SAMSUNG_CAMERA, true)
        set(value) = prefs.edit().putBoolean(KEY_ONLY_SAMSUNG_CAMERA, value).apply()

    var wheelMode: WheelMode
        get() = runCatching {
            WheelMode.valueOf(prefs.getString(KEY_WHEEL_MODE, WheelMode.FOCUS.name)!!)
        }.getOrDefault(WheelMode.FOCUS)
        set(value) = prefs.edit().putString(KEY_WHEEL_MODE, value.name).apply()

    var invertWheel: Boolean
        get() = prefs.getBoolean(KEY_INVERT_WHEEL, false)
        set(value) = prefs.edit().putBoolean(KEY_INVERT_WHEEL, value).apply()

    var sensitivity: Int
        get() = prefs.getInt(KEY_SENSITIVITY, 5).coerceIn(1, 10)
        set(value) = prefs.edit().putInt(KEY_SENSITIVITY, value.coerceIn(1, 10)).apply()

    var savedDeviceAddress: String?
        get() = prefs.getString(KEY_SAVED_ADDRESS, null)
        set(value) = prefs.edit().putString(KEY_SAVED_ADDRESS, value).apply()

    var focusPortrait: SliderCoords
        get() = SliderCoords(
            x1 = prefs.getFloat(KEY_FP_X1, 0.14f),
            y1 = prefs.getFloat(KEY_FP_Y1, 0.72f),
            x2 = prefs.getFloat(KEY_FP_X2, 0.86f),
            y2 = prefs.getFloat(KEY_FP_Y2, 0.72f)
        )
        set(v) = prefs.edit()
            .putFloat(KEY_FP_X1, v.x1.coerceIn(0f, 1f))
            .putFloat(KEY_FP_Y1, v.y1.coerceIn(0f, 1f))
            .putFloat(KEY_FP_X2, v.x2.coerceIn(0f, 1f))
            .putFloat(KEY_FP_Y2, v.y2.coerceIn(0f, 1f))
            .apply()

    var focusLandscape: SliderCoords
        get() = SliderCoords(
            x1 = prefs.getFloat(KEY_FL_X1, 0.72f),
            y1 = prefs.getFloat(KEY_FL_Y1, 0.82f),
            x2 = prefs.getFloat(KEY_FL_X2, 0.72f),
            y2 = prefs.getFloat(KEY_FL_Y2, 0.18f)
        )
        set(v) = prefs.edit()
            .putFloat(KEY_FL_X1, v.x1.coerceIn(0f, 1f))
            .putFloat(KEY_FL_Y1, v.y1.coerceIn(0f, 1f))
            .putFloat(KEY_FL_X2, v.x2.coerceIn(0f, 1f))
            .putFloat(KEY_FL_Y2, v.y2.coerceIn(0f, 1f))
            .apply()

    var zoomPortrait: SliderCoords
        get() = SliderCoords(
            x1 = prefs.getFloat(KEY_ZP_X1, 0.16f),
            y1 = prefs.getFloat(KEY_ZP_Y1, 0.67f),
            x2 = prefs.getFloat(KEY_ZP_X2, 0.84f),
            y2 = prefs.getFloat(KEY_ZP_Y2, 0.67f)
        )
        set(v) = prefs.edit()
            .putFloat(KEY_ZP_X1, v.x1.coerceIn(0f, 1f))
            .putFloat(KEY_ZP_Y1, v.y1.coerceIn(0f, 1f))
            .putFloat(KEY_ZP_X2, v.x2.coerceIn(0f, 1f))
            .putFloat(KEY_ZP_Y2, v.y2.coerceIn(0f, 1f))
            .apply()

    var zoomLandscape: SliderCoords
        get() = SliderCoords(
            x1 = prefs.getFloat(KEY_ZL_X1, 0.67f),
            y1 = prefs.getFloat(KEY_ZL_Y1, 0.80f),
            x2 = prefs.getFloat(KEY_ZL_X2, 0.67f),
            y2 = prefs.getFloat(KEY_ZL_Y2, 0.20f)
        )
        set(v) = prefs.edit()
            .putFloat(KEY_ZL_X1, v.x1.coerceIn(0f, 1f))
            .putFloat(KEY_ZL_Y1, v.y1.coerceIn(0f, 1f))
            .putFloat(KEY_ZL_X2, v.x2.coerceIn(0f, 1f))
            .putFloat(KEY_ZL_Y2, v.y2.coerceIn(0f, 1f))
            .apply()

    var shutterPortrait: PointCoords
        get() = PointCoords(
            x = prefs.getFloat(KEY_SP_X, 0.50f),
            y = prefs.getFloat(KEY_SP_Y, 0.86f)
        )
        set(v) = prefs.edit()
            .putFloat(KEY_SP_X, v.x.coerceIn(0f, 1f))
            .putFloat(KEY_SP_Y, v.y.coerceIn(0f, 1f))
            .apply()

    var shutterLandscape: PointCoords
        get() = PointCoords(
            x = prefs.getFloat(KEY_SL_X, 0.88f),
            y = prefs.getFloat(KEY_SL_Y, 0.50f)
        )
        set(v) = prefs.edit()
            .putFloat(KEY_SL_X, v.x.coerceIn(0f, 1f))
            .putFloat(KEY_SL_Y, v.y.coerceIn(0f, 1f))
            .apply()

    fun resetCoordinatesToA55Defaults() {
        focusPortrait = SliderCoords(0.14f, 0.72f, 0.86f, 0.72f)
        focusLandscape = SliderCoords(0.72f, 0.82f, 0.72f, 0.18f)
        zoomPortrait = SliderCoords(0.16f, 0.67f, 0.84f, 0.67f)
        zoomLandscape = SliderCoords(0.67f, 0.80f, 0.67f, 0.20f)
        shutterPortrait = PointCoords(0.50f, 0.86f)
        shutterLandscape = PointCoords(0.88f, 0.50f)
    }

    companion object {
        private const val KEY_BRIDGE_ENABLED = "bridge_enabled"
        private const val KEY_ONLY_SAMSUNG_CAMERA = "only_samsung_camera"
        private const val KEY_WHEEL_MODE = "wheel_mode"
        private const val KEY_INVERT_WHEEL = "invert_wheel"
        private const val KEY_SENSITIVITY = "sensitivity"
        private const val KEY_SAVED_ADDRESS = "saved_address"

        private const val KEY_FP_X1 = "fp_x1"
        private const val KEY_FP_Y1 = "fp_y1"
        private const val KEY_FP_X2 = "fp_x2"
        private const val KEY_FP_Y2 = "fp_y2"

        private const val KEY_FL_X1 = "fl_x1"
        private const val KEY_FL_Y1 = "fl_y1"
        private const val KEY_FL_X2 = "fl_x2"
        private const val KEY_FL_Y2 = "fl_y2"

        private const val KEY_ZP_X1 = "zp_x1"
        private const val KEY_ZP_Y1 = "zp_y1"
        private const val KEY_ZP_X2 = "zp_x2"
        private const val KEY_ZP_Y2 = "zp_y2"

        private const val KEY_ZL_X1 = "zl_x1"
        private const val KEY_ZL_Y1 = "zl_y1"
        private const val KEY_ZL_X2 = "zl_x2"
        private const val KEY_ZL_Y2 = "zl_y2"

        private const val KEY_SP_X = "sp_x"
        private const val KEY_SP_Y = "sp_y"

        private const val KEY_SL_X = "sl_x"
        private const val KEY_SL_Y = "sl_y"
    }
}
