package dev.anilbeesetti.nextplayer.feature.player.extensions

import android.app.Activity
import android.content.res.Resources
import android.os.Build
import android.provider.Settings
import android.view.Display
import android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
import android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat.Type
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Must call this function after any configuration done to activity to keep system bars behaviour
 */
fun Activity.swipeToShowStatusBars() {
    WindowCompat.getInsetsController(
        window,
        window.decorView,
    ).systemBarsBehavior =
        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
}

/**
 * Toggles system bars visibility
 * @param showBars true to show system bars, false to hide
 * @param types [Type.InsetsType] system bars to toggle default is all system bars
 */
fun Activity.toggleSystemBars(showBars: Boolean, @Type.InsetsType types: Int = Type.systemBars()) {
    WindowCompat.getInsetsController(
        window,
        window.decorView,
    ).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (showBars) show(types) else hide(types)
    }
}

val Activity.currentDisplayId: Int
    get() = safeDisplay()?.displayId ?: Display.DEFAULT_DISPLAY

val Activity.isOnVirtualDisplay: Boolean
    get() = currentDisplayId != Display.DEFAULT_DISPLAY

val Activity.currentBrightness: Float
    get() = when (val brightness = window.attributes.screenBrightness) {
        in BRIGHTNESS_OVERRIDE_OFF..BRIGHTNESS_OVERRIDE_FULL -> brightness.coerceIn(
            minimumValue = BRIGHTNESS_OVERRIDE_OFF,
            maximumValue = BRIGHTNESS_OVERRIDE_FULL,
        )

        else -> {
            if (isOnVirtualDisplay) {
                BRIGHTNESS_OVERRIDE_FULL
            } else {
                readDisplayBrightnessInfo() ?: readFallbackSystemBrightness()
            }
        }
    }

val Activity.brightnessPercentage: Int
    get() = (currentBrightness / BRIGHTNESS_OVERRIDE_FULL * 100)
        .toInt()
        .coerceIn(
            minimumValue = 0,
            maximumValue = 100,
        )

private fun Activity.safeDisplay(): Display? = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        display
    } else {
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay
    }
}.getOrNull()

private fun Activity.readDisplayBrightnessInfo(): Float? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val activeDisplay = safeDisplay() ?: return null
    return runCatching {
        val info = Display::class.java.getMethod("getBrightnessInfo").invoke(activeDisplay)
            ?: return@runCatching null
        val brightness = info.javaClass.getField("brightness").getFloat(info)
        if (!brightness.isNaN() && brightness > 0f && brightness <= BRIGHTNESS_OVERRIDE_FULL) {
            brightness
        } else {
            null
        }
    }.getOrNull()
}

private fun Activity.readFallbackSystemBrightness(): Float {
    val raw = Settings.System.getFloat(
        contentResolver,
        Settings.System.SCREEN_BRIGHTNESS,
        -1f,
    )
    if (raw < 0f) return 0.5f

    val maxSystemBrightness = runCatching {
        val resId = Resources.getSystem().getIdentifier(
            "config_screenBrightnessSettingMaximum",
            "integer",
            "android",
        )
        if (resId != 0) Resources.getSystem().getInteger(resId) else 255
    }.getOrDefault(255).coerceAtLeast(255)

    val effectiveMax = when {
        raw <= maxSystemBrightness -> maxSystemBrightness.toFloat()
        raw <= 1023f -> 1023f
        raw <= 4095f -> 4095f
        raw <= 8191f -> 8191f
        raw <= 16383f -> 16383f
        else -> raw
    }
    return (raw / effectiveMax).coerceIn(
        minimumValue = BRIGHTNESS_OVERRIDE_OFF,
        maximumValue = BRIGHTNESS_OVERRIDE_FULL,
    )
}
