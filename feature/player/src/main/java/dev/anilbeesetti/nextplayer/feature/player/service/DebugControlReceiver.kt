package dev.anilbeesetti.nextplayer.feature.player.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.core.net.toUri
import dev.anilbeesetti.nextplayer.feature.player.BuildConfig

class DebugControlReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CTRL) return
        val isDebuggable = BuildConfig.DEBUG ||
            (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!isDebuggable) return

        val cmd = intent.getStringExtra(EXTRA_CMD)?.trim()?.lowercase() ?: return
        val command = BridgeCommand(
            cmd = cmd,
            ms = intent.longExtraOrNull(EXTRA_MS),
            deltaMs = intent.longExtraOrNull(EXTRA_DELTA_MS),
            dir = intent.intExtraOrNull(EXTRA_DIR),
            speed = intent.floatExtraOrNull(EXTRA_VAL) ?: intent.floatExtraOrNull(EXTRA_SPEED),
            on = intent.booleanExtraOrNull(EXTRA_ON),
            preset = intent.getStringExtra(EXTRA_PRESET),
            aMs = intent.longExtraOrNull(EXTRA_A_MS),
            bMs = intent.longExtraOrNull(EXTRA_B_MS),
            clear = intent.booleanExtraOrNull(EXTRA_CLEAR) == true,
            mb = intent.intExtraOrNull(EXTRA_MB),
            label = intent.getStringExtra(EXTRA_LABEL),
            uri = intent.getStringExtra(EXTRA_URI),
            posMs = intent.longExtraOrNull(EXTRA_POS_MS),
            displayId = intent.intExtraOrNull(EXTRA_DISPLAY_ID),
        )

        val liveHandler = BridgeCommandBus.handler
        if (liveHandler != null) {
            liveHandler(command)
            return
        }

        if (cmd == "open_uri" && !command.uri.isNullOrBlank()) {
            context.launchPlayerUriOnDisplay(
                uri = command.uri.toUri(),
                positionMs = command.posMs,
                displayId = command.displayId,
            )
        }
    }

    private fun Intent.longExtraOrNull(key: String): Long? {
        if (!hasExtra(key)) return null
        @Suppress("DEPRECATION")
        return when (val raw = extras?.get(key)) {
            is Number -> raw.toLong()
            is String -> raw.toLongOrNull()
            else -> null
        }
    }

    private fun Intent.intExtraOrNull(key: String): Int? {
        if (!hasExtra(key)) return null
        @Suppress("DEPRECATION")
        return when (val raw = extras?.get(key)) {
            is Number -> raw.toInt()
            is String -> raw.toIntOrNull()
            else -> null
        }
    }

    private fun Intent.floatExtraOrNull(key: String): Float? {
        if (!hasExtra(key)) return null
        @Suppress("DEPRECATION")
        return when (val raw = extras?.get(key)) {
            is Number -> raw.toFloat()
            is String -> raw.toFloatOrNull()
            else -> null
        }
    }

    private fun Intent.booleanExtraOrNull(key: String): Boolean? {
        if (!hasExtra(key)) return null
        @Suppress("DEPRECATION")
        return when (val raw = extras?.get(key)) {
            is Boolean -> raw

            is Number -> raw.toInt() != 0

            is String -> raw.equals(
                other = "true",
                ignoreCase = true,
            ) || raw == "1"

            else -> null
        }
    }

    companion object {
        const val ACTION_CTRL = "dev.anilbeesetti.nextplayer.ACTION_CTRL"
        const val EXTRA_CMD = "cmd"
        const val EXTRA_MS = "ms"
        const val EXTRA_DELTA_MS = "delta_ms"
        const val EXTRA_DIR = "dir"
        const val EXTRA_VAL = "val"
        const val EXTRA_SPEED = "speed"
        const val EXTRA_ON = "on"
        const val EXTRA_PRESET = "preset"
        const val EXTRA_A_MS = "a_ms"
        const val EXTRA_B_MS = "b_ms"
        const val EXTRA_CLEAR = "clear"
        const val EXTRA_MB = "mb"
        const val EXTRA_LABEL = "label"
        const val EXTRA_URI = "uri"
        const val EXTRA_POS_MS = "pos_ms"
        const val EXTRA_DISPLAY_ID = "display_id"
    }
}
