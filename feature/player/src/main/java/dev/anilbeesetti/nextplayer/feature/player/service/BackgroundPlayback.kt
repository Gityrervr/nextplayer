package dev.anilbeesetti.nextplayer.feature.player.service

import android.app.ActivityOptions
import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Display
import androidx.media3.common.BundleListRetriever
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionResult
import dev.anilbeesetti.nextplayer.feature.player.PlayerActivity
import dev.anilbeesetti.nextplayer.feature.player.utils.PlayerApi
import kotlinx.coroutines.guava.await

internal const val ACTION_RETAIN_PLAYBACK_GRANTS =
    "dev.anilbeesetti.nextplayer.RETAIN_PLAYBACK_GRANTS"
internal const val EXTRA_VD_HANDOFF_DONE =
    "dev.anilbeesetti.nextplayer.EXTRA_VD_HANDOFF_DONE"

internal fun Context.findActiveVirtualDisplayId(): Int? {
    val displayManager = getSystemService(DisplayManager::class.java) ?: return null
    val externalDisplays = displayManager.displays.filter {
        it.displayId != Display.DEFAULT_DISPLAY
    }
    if (externalDisplays.isEmpty()) return null
    val scrcpyDisplay = externalDisplays.firstOrNull { display ->
        display.name.contains(
            other = "scrcpy",
            ignoreCase = true,
        )
    }
    val targetDisplay = scrcpyDisplay
        ?: externalDisplays.firstOrNull { it.state == Display.STATE_ON }
    return targetDisplay?.displayId
}

internal fun Context.launchPlayerUriOnDisplay(
    uri: Uri,
    positionMs: Long? = null,
    displayId: Int? = null,
) {
    val launchIntent = Intent(
        this,
        PlayerActivity::class.java,
    ).apply {
        action = Intent.ACTION_VIEW
        data = uri
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (displayId != null && displayId != Display.DEFAULT_DISPLAY) {
            addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        }
        putExtra(
            EXTRA_VD_HANDOFF_DONE,
            true,
        )
        if (positionMs != null && positionMs >= 0L) {
            putExtra(
                PlayerApi.API_POSITION,
                positionMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            )
        }
    }
    if (displayId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val options = ActivityOptions.makeBasic()
            .setLaunchDisplayId(displayId)
            .toBundle()
        startActivity(
            launchIntent,
            options,
        )
    } else {
        startActivity(launchIntent)
    }
}

/** Give the service its own read grants before the launch activity releases its grants. */
internal fun Context.retainPlaybackUriPermissions(launchIntent: Intent, items: List<MediaItem>) {
    if (launchIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION == 0) return
    val uris = items.flatMap { item ->
        item.localConfiguration?.let { configuration ->
            listOf(configuration.uri) + configuration.subtitleConfigurations.map { it.uri }
        }.orEmpty()
    }.filter { it.scheme == ContentResolver.SCHEME_CONTENT }.distinct()
    if (uris.isEmpty()) return
    val grants = ClipData.newRawUri(
        "Playback media",
        uris.first(),
    ).apply {
        uris.drop(1).forEach { addItem(ClipData.Item(it)) }
    }
    checkNotNull(
        startService(
            Intent(
                this,
                PlayerService::class.java,
            )
                .setAction(ACTION_RETAIN_PLAYBACK_GRANTS)
                .setData(uris.first())
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .apply { clipData = grants },
        ),
    ) { "Playback service is unavailable" }
}

/** Wait for the service to accept the queue before releasing the launch activity's controller. */
@UnstableApi
internal suspend fun MediaController.startBackgroundPlayback(
    items: List<MediaItem>,
    startIndex: Int,
    startPositionMs: Long,
    playbackSpeed: Float?,
): SessionResult = sendCustomCommand(
    CustomCommands.START_BACKGROUND_PLAYBACK.sessionCommand,
    Bundle().apply {
        putBinder(
            CustomCommands.BACKGROUND_MEDIA_ITEMS_KEY,
            BundleListRetriever(items.map { it.toBundleIncludeLocalConfiguration() }),
        )
        putInt(
            CustomCommands.BACKGROUND_START_INDEX_KEY,
            startIndex,
        )
        putLong(
            CustomCommands.BACKGROUND_START_POSITION_KEY,
            startPositionMs,
        )
        playbackSpeed?.let {
            putFloat(
                CustomCommands.PLAYBACK_SPEED_KEY,
                it,
            )
        }
    },
).await()
