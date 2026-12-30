package dev.anilbeesetti.nextplayer.feature.player.service

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Display
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.BundleListRetriever
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Player.DISCONTINUITY_REASON_AUTO_TRANSITION
import androidx.media3.common.Player.DISCONTINUITY_REASON_REMOVE
import androidx.media3.common.Player.DISCONTINUITY_REASON_SEEK
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.metadata.Chapter
import androidx.media3.session.CommandButton
import androidx.media3.session.CommandButton.ICON_UNDEFINED
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import androidx.media3.session.SizeLimitedBitmapLoader
import coil3.ImageLoader
import coil3.request.ImageRequest
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import dev.anilbeesetti.nextplayer.core.common.Logger
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.common.extensions.getFilenameFromUri
import dev.anilbeesetti.nextplayer.core.common.extensions.getLocalSubtitles
import dev.anilbeesetti.nextplayer.core.common.extensions.getPath
import dev.anilbeesetti.nextplayer.core.data.repository.LectureBookmarkRepository
import dev.anilbeesetti.nextplayer.core.data.repository.MediaRepository
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.media.network.NetworkUri
import dev.anilbeesetti.nextplayer.core.media.network.datasource.NextDataSourceFactory
import dev.anilbeesetti.nextplayer.core.model.LoopMode
import dev.anilbeesetti.nextplayer.core.model.PlayerPreferences
import dev.anilbeesetti.nextplayer.core.model.Resume
import dev.anilbeesetti.nextplayer.core.ui.R as coreUiR
import dev.anilbeesetti.nextplayer.feature.player.BuildConfig
import dev.anilbeesetti.nextplayer.feature.player.PlayerActivity
import dev.anilbeesetti.nextplayer.feature.player.R
import dev.anilbeesetti.nextplayer.feature.player.extensions.addAdditionalSubtitleConfiguration
import dev.anilbeesetti.nextplayer.feature.player.extensions.audioDecoderMode
import dev.anilbeesetti.nextplayer.feature.player.extensions.audioTrackIndex
import dev.anilbeesetti.nextplayer.feature.player.extensions.copy
import dev.anilbeesetti.nextplayer.feature.player.extensions.externalAudio
import dev.anilbeesetti.nextplayer.feature.player.extensions.externalAudioIndex
import dev.anilbeesetti.nextplayer.feature.player.extensions.getManuallySelectedTrackIndex
import dev.anilbeesetti.nextplayer.feature.player.extensions.positionMs
import dev.anilbeesetti.nextplayer.feature.player.extensions.setExtras
import dev.anilbeesetti.nextplayer.feature.player.extensions.setIsScrubbingModeEnabled
import dev.anilbeesetti.nextplayer.feature.player.extensions.subtitleDelayMilliseconds
import dev.anilbeesetti.nextplayer.feature.player.extensions.subtitleSpeed
import dev.anilbeesetti.nextplayer.feature.player.extensions.subtitleTrackIndex
import dev.anilbeesetti.nextplayer.feature.player.extensions.switchTrack
import dev.anilbeesetti.nextplayer.feature.player.extensions.uriToSubtitleConfiguration
import dev.anilbeesetti.nextplayer.feature.player.extensions.videoDecoderMode
import dev.anilbeesetti.nextplayer.feature.player.extensions.videoZoom
import dev.anilbeesetti.nextplayer.feature.player.extensions.withExternalAudio
import dev.anilbeesetti.nextplayer.feature.player.model.DecoderTrackType
import dev.anilbeesetti.nextplayer.feature.player.utils.hasApiPosition
import dev.anilbeesetti.nextplayer.feature.player.utils.isExplicitPlaylistItem
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderManager
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderMode
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import io.github.anilbeesetti.nextlib.media3ext.renderer.subtitleDelayMilliseconds
import io.github.anilbeesetti.nextlib.media3ext.renderer.subtitleSpeed
import io.github.anilbeesetti.nextlib.mediainfo.MediaInfoBuilder
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToLong
import kotlin.math.sign
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import org.koin.android.ext.android.getKoin
import org.koin.android.ext.android.inject
import org.koin.core.qualifier.named

@OptIn(UnstableApi::class)
class PlayerService : MediaSessionService() {

    private val serviceScope: CoroutineScope = CoroutineScope(
        context =
            Dispatchers.Main + SupervisorJob(),
    )
    private val applicationScope: CoroutineScope by inject(named(DiQualifiers.APPLICATION_SCOPE))
    private var mediaSession: MediaSession? = null
    private var artworkLoadJob: Job? = null

    private val preferencesRepository: PreferencesRepository by inject()

    private val dataSourceFactory: NextDataSourceFactory by inject()

    private val mediaRepository: MediaRepository by inject()

    private val imageLoader: ImageLoader by inject()

    private val playerPreferences: PlayerPreferences
        get() = preferencesRepository.playerPreferences.value

    private val customCommands = CustomCommands.asSessionCommands()

    private var isMediaItemReady = false
    private var playbackRequestGeneration = 0L
    private var pendingMediaItemsRequest:
        ListenableFuture<MediaSession.MediaItemsWithStartPosition>? = null
    private var pendingAudioSelection: Pair<String, Uri>? = null

    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var currentVolumeGain: Int = 0

    private lateinit var decoderManager: DecoderManager
    private lateinit var silenceSkipController: SilenceSkipController
    private lateinit var abRepeatController: AbRepeatController
    private lateinit var trackSelector: DefaultTrackSelector
    private val decoderRecoveryManager = DecoderRecoveryManager()

    private val lectureBookmarkRepository: LectureBookmarkRepository?
        get() = runCatching { getKoin().getOrNull<LectureBookmarkRepository>() }.getOrNull()

    private var loopbackBridgeServer: LoopbackBridgeServer? = null
    private var bridgeTickJob: Job? = null
    private var silenceObserverJob: Job? = null
    private var floatingControlsObserverJob: Job? = null
    private val turboPreSpeedByClient = ConcurrentHashMap<String, Float>()

    @Volatile
    private var currentDisplayId: Int = Display.DEFAULT_DISPLAY

    @Volatile
    private var currentCueText: String? = null

    private val decoderAnalyticsListener = object : AnalyticsListener {
        override fun onEvents(player: Player, events: AnalyticsListener.Events) {
            publishDecoderState()
        }

        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            Logger.logInfo(
                tag = DECODER_LOG_TAG,
                message = "Video decoder initialized with requested=${decoderManager.videoMode} " +
                    "as ${decoderManager.activeVideoMode}: $decoderName",
            )
            decoderRecoveryManager.onDecoderInitialized(DecoderTrackType.VIDEO)
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            Logger.logInfo(
                tag = DECODER_LOG_TAG,
                message = "Audio decoder initialized with requested=${decoderManager.audioMode} " +
                    "as ${decoderManager.activeAudioMode}: $decoderName",
            )
            decoderRecoveryManager.onDecoderInitialized(DecoderTrackType.AUDIO)
        }

        override fun onTracksChanged(eventTime: AnalyticsListener.EventTime, tracks: Tracks) {
            val videoTracks = tracks.groups
                .filter { it.type == C.TRACK_TYPE_VIDEO }
                .joinToString { group ->
                    val mimeType = group.mediaTrackGroup.getFormat(0).sampleMimeType
                    "$mimeType(supported=${group.isSupported(true)}, selected=${group.isSelected})"
                }
            Logger.logInfo(
                tag = DECODER_LOG_TAG,
                message = "Video tracks: ${videoTracks.ifEmpty { "none" }}, " +
                    "unmapped=${trackSelector.unmappedTrackCount(C.TRACK_TYPE_VIDEO)}",
            )
        }

        override fun onRenderedFirstFrame(
            eventTime: AnalyticsListener.EventTime,
            output: Any,
            renderTimeMs: Long,
        ) {
            Logger.logInfo(
                tag = DECODER_LOG_TAG,
                message = "Rendered first frame with video=${decoderManager.activeVideoMode}",
            )
        }

        override fun onPlayerError(
            eventTime: AnalyticsListener.EventTime,
            error: PlaybackException,
        ) {
            Logger.logError(
                tag = DECODER_LOG_TAG,
                message = "Player error with requestedVideo=${decoderManager.videoMode}, " +
                    "activeVideo=${decoderManager.activeVideoMode}, " +
                    "requestedAudio=${decoderManager.audioMode}, " +
                    "activeAudio=${decoderManager.activeAudioMode}: ${error.message}",
            )
        }
    }

    private val playbackStateListener = object : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            val player = mediaSession?.player as? ExoPlayer ?: return
            // Autoplay controls the implicit folder queue; explicitly chosen playlists play in full.
            player.pauseAtEndOfMediaItems = !playerPreferences.autoplay &&
                player.currentMediaItem?.isExplicitPlaylistItem != true
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            super.onMediaItemTransition(
                mediaItem,
                reason,
            )
            currentCueText = null
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
            restoreDecoderChoices(mediaItem = mediaItem)
            isMediaItemReady = false
            loadArtworkForCurrentMediaItem()
            mediaItem?.mediaMetadata?.let { metadata ->
                mediaSession?.player?.run {
                    playerSpecificSubtitleDelayMilliseconds =
                        metadata.subtitleDelayMilliseconds ?: 0L
                    playerSpecificSubtitleSpeed = metadata.subtitleSpeed ?: 1f
                }

                metadata.positionMs?.takeIf {
                    mediaItem.hasApiPosition ||
                        playerPreferences.resume == Resume.YES
                }?.let {
                    mediaSession?.player?.seekTo(it)
                }
            }
            broadcastBridgeEvent(event = "media")
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            super.onPositionDiscontinuity(
                oldPosition,
                newPosition,
                reason,
            )
            if (reason == DISCONTINUITY_REASON_SEEK) {
                broadcastBridgeEvent(event = "seek")
            }
            val oldMediaItem = oldPosition.mediaItem ?: return

            when (reason) {
                DISCONTINUITY_REASON_SEEK,
                DISCONTINUITY_REASON_AUTO_TRANSITION,
                -> {
                    if (newPosition.mediaItem == null || oldMediaItem == newPosition.mediaItem) {
                        return
                    }

                    val updatedPosition =
                        oldPosition.positionMs.takeIf { reason == DISCONTINUITY_REASON_SEEK }
                            ?: C.TIME_UNSET
                    mediaSession?.player?.replaceMediaItem(
                        oldPosition.mediaItemIndex,
                        oldMediaItem.copy(positionMs = updatedPosition),
                    )
                    serviceScope.launch {
                        mediaRepository.updateMediumPosition(
                            uri = oldMediaItem.mediaId,
                            position = updatedPosition,
                        )
                    }
                }

                DISCONTINUITY_REASON_REMOVE -> {
                    serviceScope.launch {
                        val durationMs = oldMediaItem.mediaMetadata.durationMs
                        val isAtEnd =
                            durationMs != null && oldPosition.positionMs >= durationMs - 1000
                        mediaRepository.updateMediumPosition(
                            uri = oldMediaItem.mediaId,
                            position = if (isAtEnd) C.TIME_UNSET else oldPosition.positionMs,
                        )
                    }
                }

                else -> return
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            super.onTracksChanged(tracks)
            serviceScope.launch {
                mediaSession?.player?.currentTracks?.let(block = ::handleUnsupportedTracks)
            }
            if (!isMediaItemReady && tracks.groups.isNotEmpty()) {
                isMediaItemReady = true

                val player = mediaSession?.player ?: return
                val pending = pendingAudioSelection
                pendingAudioSelection = null
                if (pending != null && pending.first == player.currentMediaItem?.mediaId) {
                    val audioIndex =
                        player.currentMediaItem?.mediaMetadata?.externalAudio.orEmpty().indexOf(
                            pending.second,
                        )
                    val trackIndex = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                        .indexOfFirst { it.mediaTrackGroup.externalAudioIndex == audioIndex }
                    if (audioIndex >= 0 && trackIndex >= 0) {
                        player.switchTrack(
                            C.TRACK_TYPE_AUDIO,
                            trackIndex = trackIndex,
                        )
                    }
                }
                if (!playerPreferences.rememberSelections) return
                mediaSession?.player?.mediaMetadata?.audioTrackIndex?.takeIf {
                    pending == null
                }?.let {
                    mediaSession?.player?.switchTrack(
                        C.TRACK_TYPE_AUDIO,
                        trackIndex = it,
                    )
                }
                mediaSession?.player?.mediaMetadata?.subtitleTrackIndex?.let {
                    mediaSession?.player?.switchTrack(
                        C.TRACK_TYPE_TEXT,
                        trackIndex = it,
                    )
                }
            }
        }

        override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
            super.onTrackSelectionParametersChanged(parameters)
            val player = mediaSession?.player ?: return
            val currentMediaItem = player.currentMediaItem ?: return

            val audioTrackIndex = player.getManuallySelectedTrackIndex(C.TRACK_TYPE_AUDIO)
            val subtitleTrackIndex = player.getManuallySelectedTrackIndex(C.TRACK_TYPE_TEXT)

            if (audioTrackIndex != null) {
                serviceScope.launch {
                    mediaRepository.updateMediumAudioTrack(
                        uri = currentMediaItem.mediaId,
                        audioTrackIndex = audioTrackIndex,
                    )
                }
            }

            if (subtitleTrackIndex != null) {
                serviceScope.launch {
                    mediaRepository.updateMediumSubtitleTrack(
                        uri = currentMediaItem.mediaId,
                        subtitleTrackIndex = subtitleTrackIndex,
                    )
                }
            }

            player.replaceMediaItem(
                player.currentMediaItemIndex,
                currentMediaItem.copy(
                    audioTrackIndex = audioTrackIndex,
                    subtitleTrackIndex = subtitleTrackIndex,
                ),
            )
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            super.onPlaybackStateChanged(playbackState)

            val player = mediaSession?.player
            val shouldResetTrackSelectionParameters = playbackState == Player.STATE_ENDED ||
                (
                    playbackState == Player.STATE_IDLE &&
                        player?.mediaItemCount == 0
                    )
            if (shouldResetTrackSelectionParameters) {
                mediaSession?.player?.trackSelectionParameters = TrackSelectionParameters.DEFAULT
            }
            if (playbackState == Player.STATE_ENDED) {
                updateBridgeTickLoop(isPlaying = false)
                broadcastBridgeEvent(event = "ended")
            }
        }

        override fun onCues(cueGroup: CueGroup) {
            currentCueText = cueGroup.cues
                .mapNotNull { it.text?.toString()?.trim()?.takeIf { value -> value.isNotEmpty() } }
                .joinToString(separator = "\n")
                .takeIf { it.isNotEmpty() }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            broadcastBridgeEvent(event = "state")
        }

        override fun onPlayerError(error: PlaybackException) {
            if (!error.isDecoderFailure) {
                decoderRecoveryManager.onNonDecoderError()
                return
            }

            val trackType = error.decoderTrackType() ?: run {
                decoderRecoveryManager.onNonDecoderError()
                return
            }
            handleDecoderFailure(trackType = trackType)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            super.onPlayWhenReadyChanged(
                playWhenReady,
                reason,
            )

            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                if (mediaSession?.player?.repeatMode != Player.REPEAT_MODE_OFF) {
                    mediaSession?.player?.seekTo(0)
                    mediaSession?.player?.play()
                    return
                }
                mediaSession?.run {
                    player.clearMediaItems()
                    player.stop()
                }
                stopSelf()
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            // Consecutive items can reuse the renderer without another first-frame callback.
            if (player.playbackState != Player.STATE_READY ||
                !events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                )
            ) {
                return
            }
            val currentMediaItem = player.currentMediaItem ?: return
            val duration = player.duration.validDurationOrNull()
            // Update the media metadata duration so that it will be used later in position discontinuity handling
            player.replaceMediaItem(
                player.currentMediaItemIndex,
                currentMediaItem.copy(durationMs = duration ?: 0),
            )

            serviceScope.launch {
                mediaRepository.updateMediumLastPlayedTime(
                    uri = currentMediaItem.mediaId,
                    lastPlayedTime = System.currentTimeMillis(),
                    duration = duration,
                )
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            super.onIsPlayingChanged(isPlaying)
            if (isPlaying) {
                (mediaSession?.player as? ExoPlayer)?.setSeekParameters(SeekParameters.DEFAULT)
            }
            updateBridgeTickLoop(isPlaying = isPlaying)
            broadcastBridgeEvent(event = if (isPlaying) "play" else "pause")
            mediaSession?.run {
                serviceScope.launch {
                    mediaRepository.updateMediumPosition(
                        uri = player.currentMediaItem?.mediaId ?: return@launch,
                        position = player.currentPosition,
                    )
                }
            }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            super.onRepeatModeChanged(repeatMode)
            serviceScope.launch {
                preferencesRepository.updatePlayerPreferences {
                    it.copy(
                        loopMode = when (repeatMode) {
                            Player.REPEAT_MODE_OFF -> LoopMode.OFF
                            Player.REPEAT_MODE_ONE -> LoopMode.ONE
                            Player.REPEAT_MODE_ALL -> LoopMode.ALL
                            else -> LoopMode.OFF
                        },
                    )
                }
            }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            super.onAudioSessionIdChanged(audioSessionId)
            if (!playerPreferences.enableVolumeBoost) return
            if (audioSessionId == C.AUDIO_SESSION_ID_UNSET) return
            try {
                loudnessEnhancer?.release()
                loudnessEnhancer = LoudnessEnhancer(audioSessionId)
                if (currentVolumeGain > 0) {
                    setEnhancerTargetGain(gain = currentVolumeGain)
                }
            } catch (e: Exception) {
                e.printStackTrace()
                loudnessEnhancer = null
            }
        }
    }

    private fun setEnhancerTargetGain(gain: Int) {
        val enhancer = loudnessEnhancer ?: return

        try {
            enhancer.setTargetGain(gain)
            enhancer.enabled = gain > 0
            currentVolumeGain = enhancer.targetGain.toInt()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private val mediaSessionCallback = object : MediaSession.Callback {
        override fun onConnectAsync(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.ConnectionResult> = Futures.immediateFuture(
            MediaSession.ConnectionResult.accept(
                MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                    .buildUpon()
                    .addSessionCommands(customCommands)
                    .build(),
                MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS,
            ),
        )

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            cancelPendingMediaItems()
            playbackRequestGeneration++
            val request = serviceScope.future {
                val updatedMediaItems = withContext(Dispatchers.Default) {
                    updatedMediaItemsWithMetadata(mediaItems = mediaItems)
                }
                MediaSession.MediaItemsWithStartPosition(
                    updatedMediaItems,
                    startIndex,
                    startPositionMs,
                )
            }
            pendingMediaItemsRequest = request
            request.addListener(
                {
                    if (pendingMediaItemsRequest === request) pendingMediaItemsRequest = null
                },
                MoreExecutors.directExecutor(),
            )
            return request
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = serviceScope.future(Dispatchers.Default) {
            val updatedMediaItems = updatedMediaItemsWithMetadata(mediaItems = mediaItems)
            return@future updatedMediaItems.toMutableList()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> = serviceScope.future {
            val command = CustomCommands.fromSessionCommand(sessionCommand = customCommand)
                ?: return@future SessionResult(SessionError.ERROR_BAD_VALUE)

            when (command) {
                CustomCommands.ADD_SUBTITLE_TRACK -> {
                    val subtitleUri = args.getString(CustomCommands.SUBTITLE_TRACK_URI_KEY)?.toUri()
                        ?: return@future SessionResult(SessionError.ERROR_BAD_VALUE)

                    val newSubConfiguration = uriToSubtitleConfiguration(
                        uri = subtitleUri,
                        subtitleEncoding = playerPreferences.subtitleTextEncoding,
                    )
                    mediaSession?.player?.let { player ->
                        val currentMediaItem = player.currentMediaItem ?: return@let
                        val textTracks = player.currentTracks.groups.filter {
                            it.type == C.TRACK_TYPE_TEXT && it.isSupported
                        }

                        mediaRepository.updateMediumPosition(
                            uri = currentMediaItem.mediaId,
                            position = player.currentPosition,
                        )
                        mediaRepository.updateMediumSubtitleTrack(
                            uri = currentMediaItem.mediaId,
                            subtitleTrackIndex = textTracks.size,
                        )
                        mediaRepository.addExternalSubtitleToMedium(
                            uri = currentMediaItem.mediaId,
                            subtitleUri = subtitleUri,
                        )
                        player.addAdditionalSubtitleConfiguration(subtitle = newSubConfiguration)
                    }
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.ADD_AUDIO_TRACK -> {
                    val uri = args.getString(CustomCommands.AUDIO_TRACK_URI_KEY)?.toUri()
                        ?.takeIf {
                            it.scheme == ContentResolver.SCHEME_CONTENT ||
                                it.scheme == ContentResolver.SCHEME_FILE
                        }
                        ?: return@future SessionResult(SessionError.ERROR_BAD_VALUE)
                    val player = session.player
                    val mediaItem = player.currentMediaItem
                        ?: return@future SessionResult(SessionError.ERROR_INVALID_STATE)
                    val hasAudio = withContext(Dispatchers.IO) {
                        runCatching {
                            contentResolver.openFileDescriptor(
                                uri,
                                "r",
                            )?.use { descriptor ->
                                MediaInfoBuilder().from(
                                    descriptor = descriptor,
                                ).build()?.let { info ->
                                    try {
                                        info.audioStreams.isNotEmpty()
                                    } finally {
                                        info.release()
                                    }
                                }
                            } == true
                        }.getOrDefault(defaultValue = false)
                    }
                    if (!hasAudio) return@future SessionResult(SessionError.ERROR_BAD_VALUE)
                    if (player.currentMediaItem?.mediaId != mediaItem.mediaId) {
                        return@future SessionResult(SessionError.ERROR_INVALID_STATE)
                    }
                    mediaRepository.addExternalAudioToMedium(
                        mediaItem.mediaId,
                        audioUri = uri,
                    )
                    val currentItem =
                        player.currentMediaItem?.takeIf { it.mediaId == mediaItem.mediaId }
                            ?: return@future SessionResult(SessionError.ERROR_INVALID_STATE)
                    val audio = (currentItem.mediaMetadata.externalAudio + uri).distinct()
                    pendingAudioSelection = currentItem.mediaId to uri
                    val updatedItem = currentItem.withExternalAudio(
                        uris = audio,
                    ).copy(positionMs = player.currentPosition)
                    val index = player.currentMediaItemIndex
                    player.addMediaItem(
                        index + 1,
                        updatedItem,
                    )
                    player.seekTo(
                        index + 1,
                        player.currentPosition,
                    )
                    player.removeMediaItem(index)
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.SET_SKIP_SILENCE_ENABLED -> {
                    val enabled = args.getBoolean(CustomCommands.SKIP_SILENCE_ENABLED_KEY)
                    setSkipSilenceState(enabled = enabled)
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.GET_SKIP_SILENCE_ENABLED -> {
                    val enabled = if (::silenceSkipController.isInitialized) {
                        silenceSkipController.isSkipSilenceEnabled
                    } else {
                        mediaSession?.player?.playerSpecificSkipSilenceEnabled ?: false
                    }
                    return@future SessionResult(
                        SessionResult.RESULT_SUCCESS,
                        Bundle().apply {
                            putBoolean(
                                CustomCommands.SKIP_SILENCE_ENABLED_KEY,
                                enabled,
                            )
                        },
                    )
                }

                CustomCommands.SET_IS_SCRUBBING_MODE_ENABLED -> {
                    val enabled = args.getBoolean(CustomCommands.IS_SCRUBBING_MODE_ENABLED_KEY)
                    mediaSession?.player?.setIsScrubbingModeEnabled(enabled = enabled)
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.IS_LOUDNESS_GAIN_SUPPORTED -> {
                    val isSupported = loudnessEnhancer != null
                    return@future SessionResult(
                        SessionResult.RESULT_SUCCESS,
                        Bundle().apply {
                            putBoolean(
                                CustomCommands.IS_LOUDNESS_GAIN_SUPPORTED_KEY,
                                isSupported,
                            )
                        },
                    )
                }

                CustomCommands.SET_LOUDNESS_GAIN -> {
                    val gain = args.getInt(
                        CustomCommands.LOUDNESS_GAIN_KEY,
                        0,
                    )
                    setEnhancerTargetGain(gain = gain)
                    broadcastBridgeEvent(event = "state")
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.GET_LOUDNESS_GAIN -> {
                    return@future SessionResult(
                        SessionResult.RESULT_SUCCESS,
                        Bundle().apply {
                            putInt(
                                CustomCommands.LOUDNESS_GAIN_KEY,
                                currentVolumeGain,
                            )
                        },
                    )
                }

                CustomCommands.SET_VIDEO_DECODER_MODE -> {
                    val mode = args.decoderMode(CustomCommands.VIDEO_DECODER_MODE_KEY)
                        ?: return@future SessionResult(SessionResult.RESULT_ERROR_BAD_VALUE)
                    val player = mediaSession?.player as? ExoPlayer
                        ?: return@future SessionResult(SessionResult.RESULT_ERROR_INVALID_STATE)
                    decoderRecoveryManager.onUserSelection(
                        DecoderTrackType.VIDEO,
                        mode = mode,
                    )
                    selectDecoder(
                        DecoderTrackType.VIDEO,
                        mode = mode,
                    )
                    serviceScope.launch {
                        handleUnsupportedTrack(
                            player.currentTracks,
                            DecoderTrackType.VIDEO,
                        )
                    }
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.SET_AUDIO_DECODER_MODE -> {
                    val mode = args.decoderMode(CustomCommands.AUDIO_DECODER_MODE_KEY)
                        ?: return@future SessionResult(SessionResult.RESULT_ERROR_BAD_VALUE)
                    val player = mediaSession?.player as? ExoPlayer
                        ?: return@future SessionResult(SessionResult.RESULT_ERROR_INVALID_STATE)
                    decoderRecoveryManager.onUserSelection(
                        DecoderTrackType.AUDIO,
                        mode = mode,
                    )
                    selectDecoder(
                        DecoderTrackType.AUDIO,
                        mode = mode,
                    )
                    serviceScope.launch {
                        handleUnsupportedTrack(
                            player.currentTracks,
                            DecoderTrackType.AUDIO,
                        )
                    }
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.TRY_DECODER_FALLBACK -> {
                    val retry = decoderRecoveryManager.confirmFallback()
                        ?: return@future SessionResult(SessionResult.RESULT_ERROR_INVALID_STATE)
                    if (!retryDecoderWith(retry = retry)) {
                        decoderRecoveryManager.onNonDecoderError()
                        return@future SessionResult(SessionResult.RESULT_ERROR_INVALID_STATE)
                    }
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.GET_SUBTITLE_DELAY -> {
                    val subtitleDelay =
                        mediaSession?.player?.playerSpecificSubtitleDelayMilliseconds ?: 0
                    return@future SessionResult(
                        SessionResult.RESULT_SUCCESS,
                        Bundle().apply {
                            putLong(
                                CustomCommands.SUBTITLE_DELAY_KEY,
                                subtitleDelay,
                            )
                        },
                    )
                }

                CustomCommands.SET_SUBTITLE_DELAY -> {
                    val subtitleDelay = args.getLong(CustomCommands.SUBTITLE_DELAY_KEY)
                    mediaSession?.player?.playerSpecificSubtitleDelayMilliseconds = subtitleDelay
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.GET_SUBTITLE_SPEED -> {
                    val subtitleSpeed = mediaSession?.player?.playerSpecificSubtitleSpeed ?: 0f
                    return@future SessionResult(
                        SessionResult.RESULT_SUCCESS,
                        Bundle().apply {
                            putFloat(
                                CustomCommands.SUBTITLE_SPEED_KEY,
                                subtitleSpeed,
                            )
                        },
                    )
                }

                CustomCommands.SET_SUBTITLE_SPEED -> {
                    val subtitleSpeed = args.getFloat(CustomCommands.SUBTITLE_SPEED_KEY)
                    mediaSession?.player?.playerSpecificSubtitleSpeed = subtitleSpeed
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.START_BACKGROUND_PLAYBACK -> {
                    return@future startBackgroundPlayback(
                        session,
                        args,
                    )
                }

                CustomCommands.STOP_PLAYER_SESSION -> {
                    savePositionAndStopSession()
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.SET_AB_REPEAT -> {
                    val clear = args.getBoolean(
                        CustomCommands.AB_CLEAR_KEY,
                        false,
                    )
                    val aMs = if (args.containsKey(CustomCommands.AB_A_MS_KEY)) {
                        args.getLong(CustomCommands.AB_A_MS_KEY)
                    } else {
                        null
                    }
                    val bMs = if (args.containsKey(CustomCommands.AB_B_MS_KEY)) {
                        args.getLong(CustomCommands.AB_B_MS_KEY)
                    } else {
                        null
                    }
                    if (::abRepeatController.isInitialized) {
                        abRepeatController.setAb(
                            aMs = aMs,
                            bMs = bMs,
                            clear = clear,
                        )
                    }
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.STEP_FRAME -> {
                    val dir = args.getInt(
                        CustomCommands.FRAME_STEP_DIR_KEY,
                        1,
                    )
                    stepFrame(dir = dir)
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.APPLY_SKIP_SILENCE_PRESET -> {
                    val rawPreset = args.getString(CustomCommands.SKIP_SILENCE_PRESET_KEY)
                    val preset = SkipSilencePreset.fromWireName(rawPreset)
                        ?: return@future SessionResult(SessionError.ERROR_BAD_VALUE)
                    applySkipSilencePreset(
                        preset = preset,
                        enable = true,
                    )
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.REPORT_DISPLAY_ID -> {
                    currentDisplayId = args.getInt(
                        CustomCommands.DISPLAY_ID_KEY,
                        Display.DEFAULT_DISPLAY,
                    )
                    broadcastBridgeEvent(event = "state")
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }
            }
        }
    }

    private suspend fun startBackgroundPlayback(
        session: MediaSession,
        args: Bundle,
    ): SessionResult {
        val requestGeneration = ++playbackRequestGeneration
        val items = try {
            val binder = args.getBinder(CustomCommands.BACKGROUND_MEDIA_ITEMS_KEY)
                ?: return SessionResult(SessionError.ERROR_BAD_VALUE)
            withContext(Dispatchers.Default) {
                BundleListRetriever.getList(binder).map { MediaItem.fromBundle(it) }
            }
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            return SessionResult(SessionError.ERROR_BAD_VALUE)
        }
        val index = args.getInt(
            CustomCommands.BACKGROUND_START_INDEX_KEY,
            0,
        )
        val position = args.getLong(
            CustomCommands.BACKGROUND_START_POSITION_KEY,
            C.TIME_UNSET,
        )

        @Suppress("DEPRECATION")
        val speed = (args.get(CustomCommands.PLAYBACK_SPEED_KEY) as? Number)?.toFloat()
        if (items.isEmpty() || index !in items.indices ||
            items.any { it.localConfiguration?.uri == null } ||
            (position < 0 && position != C.TIME_UNSET) ||
            (
                args.containsKey(CustomCommands.PLAYBACK_SPEED_KEY) &&
                    (speed == null || !speed.isFinite() || speed <= 0)
                )
        ) {
            return SessionResult(SessionError.ERROR_BAD_VALUE)
        }
        if (requestGeneration != playbackRequestGeneration || mediaSession !== session) {
            return SessionResult(SessionError.ERROR_INVALID_STATE)
        }
        cancelPendingMediaItems()
        val generation = ++playbackRequestGeneration
        val updatedItems = withContext(Dispatchers.Default) {
            updatedMediaItemsWithMetadata(items)
        }
        if (generation != playbackRequestGeneration || mediaSession !== session) {
            return SessionResult(SessionError.ERROR_INVALID_STATE)
        }
        return session.player.run {
            setMediaItems(
                updatedItems,
                index,
                position,
            )
            speed?.let(::setPlaybackSpeed)
            prepare()
            play()
            SessionResult(
                SessionResult.RESULT_SUCCESS,
                Bundle().apply {
                    putString(
                        CustomCommands.BACKGROUND_MEDIA_URI_KEY,
                        currentMediaItem?.localConfiguration?.uri?.toString(),
                    )
                    putLong(
                        CustomCommands.BACKGROUND_POSITION_KEY,
                        currentPosition,
                    )
                    putLong(
                        CustomCommands.BACKGROUND_DURATION_KEY,
                        duration,
                    )
                },
            )
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_RETAIN_PLAYBACK_GRANTS) {
            // A stop may arrive between the handoff acknowledgement and grant delivery.
            if (mediaSession?.player?.currentMediaItem == null) stopSelf(startId)
            // Keep the grant-bearing start record until stop so Android can revoke its grants.
            return START_REDELIVER_INTENT
        }
        return super.onStartCommand(
            intent,
            flags,
            startId,
        )
    }

    override fun onCreate() {
        super.onCreate()
        decoderManager = DecoderManager()
        silenceSkipController = SilenceSkipController(
            context = applicationContext,
            scope = serviceScope,
            preferencesProvider = { playerPreferences },
        )
        val renderersFactory = object : NextRenderersFactory(applicationContext) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(SilenceAnalysisAudioProcessor()))
                .build()
        }.setDecoderManager(decoderManager = decoderManager)

        trackSelector = DefaultTrackSelector(applicationContext).apply {
            setParameters(
                buildUponParameters()
                    .setTunnelingEnabled(playerPreferences.enableTunneledPlayback)
                    .setPreferredAudioLanguage(playerPreferences.preferredAudioLanguage)
                    .setPreferredTextLanguage(playerPreferences.preferredSubtitleLanguage),
            )
        }

        val player = ExoPlayer.Builder(applicationContext)
            .setRenderersFactory(renderersFactory)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(
                ExternalAudioMediaSourceFactory(
                    ApiMediaSourceFactory(
                        applicationContext,
                        dataSourceFactory,
                    ),
                ),
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                playerPreferences.requireAudioFocus,
            )
            .setHandleAudioBecomingNoisy(playerPreferences.pauseOnHeadsetDisconnect)
            .build()
            .also {
                it.setPlaybackSpeed(playerPreferences.defaultPlaybackSpeed)
                it.addListener(playbackStateListener)
                it.pauseAtEndOfMediaItems = !playerPreferences.autoplay
                it.repeatMode = when (playerPreferences.loopMode) {
                    LoopMode.OFF -> Player.REPEAT_MODE_OFF
                    LoopMode.ONE -> Player.REPEAT_MODE_ONE
                    LoopMode.ALL -> Player.REPEAT_MODE_ALL
                }
            }

        decoderManager.attach(player = player)
        silenceSkipController.attach(exoPlayer = player)
        abRepeatController = AbRepeatController(
            onStateChanged = { abState ->
                publishAbState(abState)
                broadcastBridgeEvent(event = "ab")
            },
        ).also { it.attach(exoPlayer = player) }
        player.addAnalyticsListener(decoderAnalyticsListener)

        val isDebuggable = BuildConfig.DEBUG ||
            (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (isDebuggable && Build.FINGERPRINT != "robolectric") {
            silenceObserverJob = serviceScope.launch {
                SilenceVisualizerBus.status
                    .map { it.isInSilence }
                    .distinctUntilChanged()
                    .collect {
                        broadcastBridgeEvent(event = "silence")
                    }
            }
            floatingControlsObserverJob = serviceScope.launch {
                preferencesRepository.playerPreferences
                    .map { it.showFloatingControls }
                    .distinctUntilChanged()
                    .collect {
                        broadcastBridgeEvent(event = "state")
                    }
            }
            BridgeCommandBus.handler = { command ->
                serviceScope.launch(Dispatchers.Main) {
                    executeBridgeCommand(command)
                }
            }
            loopbackBridgeServer = LoopbackBridgeServer(
                scope = serviceScope,
                onRpc = ::handleBridgeRpc,
                onClientConnected = {
                    withContext(Dispatchers.Main) { captureBridgeSnapshot() }
                },
                onClientDisconnected = ::handleBridgeClientDisconnected,
            ).also { it.start() }
        }

        try {
            mediaSession = MediaSession.Builder(
                this,
                player,
            ).apply {
                // Some Android 15 ROMs recycle shared artwork when resizing it above 500px.
                setBitmapLoader(
                    SizeLimitedBitmapLoader(
                        DataSourceBitmapLoader.Builder(this@PlayerService)
                            .setMaximumOutputDimension(MAX_SESSION_ARTWORK_SIZE * 2 - 1)
                            .build(),
                        MAX_SESSION_ARTWORK_SIZE,
                        false,
                    ),
                )
                setSessionActivity(
                    PendingIntent.getActivity(
                        this@PlayerService,
                        0,
                        Intent(
                            this@PlayerService,
                            PlayerActivity::class.java,
                        ),
                        PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
                setCallback(mediaSessionCallback)
                setCustomLayout(
                    listOf(
                        CommandButton.Builder(ICON_UNDEFINED)
                            .setCustomIconResId(coreUiR.drawable.ic_close)
                            .setDisplayName(getString(coreUiR.string.stop_player_session))
                            .setSessionCommand(CustomCommands.STOP_PLAYER_SESSION.sessionCommand)
                            .setEnabled(true)
                            .build(),
                    ),
                )
            }.build()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player ?: return
        if (!player.playWhenReady || player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            serviceScope.launch { savePositionAndStopSession() }
        }
    }

    private suspend fun savePositionAndStopSession() {
        cancelPendingMediaItems()
        val generation = ++playbackRequestGeneration
        mediaSession?.run {
            val mediaItem = player.currentMediaItem
            val position = player.currentPosition
            player.clearMediaItems()
            player.stop()
            mediaItem?.let {
                mediaRepository.updateMediumPosition(
                    uri = mediaItem.mediaId,
                    position = position,
                )
            }
        }
        if (generation == playbackRequestGeneration) stopSelf()
    }

    private fun cancelPendingMediaItems() {
        // Cancelling drains Media3's queued commands, which may submit another queue.
        while (true) {
            val request = pendingMediaItemsRequest ?: return
            pendingMediaItemsRequest = null
            request.cancel(false)
        }
    }

    override fun onDestroy() {
        cancelPendingMediaItems()
        BridgeCommandBus.handler = null
        bridgeTickJob?.cancel()
        bridgeTickJob = null
        silenceObserverJob?.cancel()
        silenceObserverJob = null
        floatingControlsObserverJob?.cancel()
        floatingControlsObserverJob = null
        turboPreSpeedByClient.clear()
        loopbackBridgeServer?.stop()
        loopbackBridgeServer = null
        if (::abRepeatController.isInitialized) {
            abRepeatController.detach()
        }
        super.onDestroy()
        artworkLoadJob?.cancel()
        loudnessEnhancer?.release()
        loudnessEnhancer = null
        mediaSession?.run {
            player.clearMediaItems()
            player.stop()
            player.removeListener(playbackStateListener)
            if (::silenceSkipController.isInitialized) {
                silenceSkipController.detach()
            }
            decoderManager.detach()
            player.release()
            release()
            mediaSession = null
        }
        // Queue release before a new service can open another connection.
        applicationScope.launch(start = CoroutineStart.UNDISPATCHED) { dataSourceFactory.release() }
        serviceScope.cancel()
    }

    private fun Long.validDurationOrNull(): Long? = takeIf { it != C.TIME_UNSET && it >= 0 }

    private suspend fun updatedMediaItemsWithMetadata(
        mediaItems: List<MediaItem>,
    ): List<MediaItem> = supervisorScope {
        mediaItems.map { mediaItem ->
            async {
                val uri = mediaItem.mediaId.toUri()
                val isNetwork = mediaItem.isNetworkMediaItem()

                val video = if (isNetwork) {
                    null
                } else {
                    mediaRepository.getVideoByUri(
                        uri = mediaItem.mediaId,
                    )
                }
                val videoState = mediaRepository.getVideoState(uri = mediaItem.mediaId)

                val externalSubs = videoState?.externalSubs ?: emptyList()
                val savedAudio = videoState?.externalAudio.orEmpty()
                val externalAudio = withContext(Dispatchers.IO) {
                    savedAudio.filter { uri ->
                        runCatching {
                            contentResolver.openAssetFileDescriptor(
                                uri,
                                "r",
                            )?.use { true } == true
                        }
                            .getOrDefault(defaultValue = false)
                    }
                }
                val localSubs = if (!isNetwork) {
                    (videoState?.path ?: getPath(uri = uri))?.let {
                        File(it).getLocalSubtitles(
                            context = this@PlayerService,
                            excludeSubsList = externalSubs,
                        )
                    } ?: emptyList()
                } else {
                    emptyList()
                }

                val existingSubConfigurations =
                    mediaItem.localConfiguration?.subtitleConfigurations ?: emptyList()
                val subConfigurations = (localSubs + externalSubs).map { subtitleUri ->
                    uriToSubtitleConfiguration(
                        uri = subtitleUri,
                        subtitleEncoding = playerPreferences.subtitleTextEncoding,
                    )
                }

                // Local items get a placeholder now and their real artwork in the background;
                // network items have no thumbnail to extract, so keep any supplied artwork.
                val artworkUri = if (isNetwork) {
                    mediaItem.mediaMetadata.artworkUri ?: getDefaultArtworkUri()
                } else {
                    getDefaultArtworkUri()
                }

                val title =
                    mediaItem.mediaMetadata.title ?: video?.nameWithExtension
                        ?: getFilenameFromUri(uri = uri)
                val positionMs = mediaItem.mediaMetadata.positionMs ?: videoState?.position
                val videoScale = mediaItem.mediaMetadata.videoZoom ?: videoState?.videoScale
                val audioTrackIndex =
                    mediaItem.mediaMetadata.audioTrackIndex ?: videoState?.audioTrackIndex
                val subtitleTrackIndex =
                    mediaItem.mediaMetadata.subtitleTrackIndex ?: videoState?.subtitleTrackIndex
                val subtitleDelay =
                    mediaItem.mediaMetadata.subtitleDelayMilliseconds
                        ?: videoState?.subtitleDelayMilliseconds
                val subtitleSpeed =
                    mediaItem.mediaMetadata.subtitleSpeed ?: videoState?.subtitleSpeed

                mediaItem.buildUpon().apply {
                    setSubtitleConfigurations(existingSubConfigurations + subConfigurations)
                    setMediaMetadata(
                        MediaMetadata.Builder().apply {
                            setTitle(title)
                            setArtworkUri(artworkUri)
                            setExtras(
                                positionMs = positionMs,
                                videoScale = videoScale,
                                audioTrackIndex = audioTrackIndex.takeIf {
                                    externalAudio == savedAudio
                                },
                                subtitleTrackIndex = subtitleTrackIndex,
                                subtitleDelayMilliseconds = subtitleDelay,
                                subtitleSpeed = subtitleSpeed,
                                videoDecoderMode = mediaItem.mediaMetadata.videoDecoderMode,
                                audioDecoderMode = mediaItem.mediaMetadata.audioDecoderMode,
                            )
                        }.build(),
                    )
                }.build().withExternalAudio(uris = externalAudio)
            }
        }.awaitAll()
    }

    private fun publishDecoderState() {
        val session = mediaSession ?: return
        val recoveryState = decoderRecoveryManager.state
        session.sessionExtras = Bundle(session.sessionExtras).apply {
            putString(
                CustomCommands.VIDEO_DECODER_MODE_KEY,
                decoderManager.activeVideoMode?.name,
            )
            putString(
                CustomCommands.AUDIO_DECODER_MODE_KEY,
                decoderManager.activeAudioMode?.name,
            )
            putString(
                CustomCommands.DECODER_RECOVERY_STATUS_KEY,
                recoveryState.status.name,
            )
            putString(
                CustomCommands.DECODER_RECOVERY_TRACK_TYPE_KEY,
                recoveryState.trackType?.name,
            )
            putString(
                CustomCommands.UNSUPPORTED_DECODER_MODE_KEY,
                recoveryState.unsupportedMode?.name,
            )
        }
    }

    private fun retryDecoderWith(retry: DecoderRetry): Boolean {
        val player = mediaSession?.player as? ExoPlayer ?: return false
        val shouldPrepare = player.playerError != null
        selectDecoder(
            retry.trackType,
            retry.mode,
        )
        if (shouldPrepare && player.mediaItemCount > 0) {
            player.prepare()
        }
        return true
    }

    private fun handleUnsupportedTracks(tracks: Tracks) {
        handleUnsupportedTrack(
            tracks = tracks,
            DecoderTrackType.VIDEO,
        )
        handleUnsupportedTrack(
            tracks = tracks,
            DecoderTrackType.AUDIO,
        )
    }

    private fun handleUnsupportedTrack(tracks: Tracks, trackType: DecoderTrackType) {
        val mediaTrackType = trackType.mediaTrackType
        val groups = tracks.groups.filter { it.type == mediaTrackType }
        val hasTrack =
            groups.isNotEmpty() || trackSelector.unmappedTrackCount(trackType = mediaTrackType) > 0
        if (!hasTrack || groups.any { it.isSupported(true) }) return

        handleDecoderFailure(trackType = trackType)
    }

    private fun handleDecoderFailure(trackType: DecoderTrackType) {
        val mode = when (trackType) {
            DecoderTrackType.VIDEO -> decoderManager.videoMode
            DecoderTrackType.AUDIO -> decoderManager.audioMode
        }
        val retry = decoderRecoveryManager.onDecoderFailure(
            trackType = trackType,
            mode = mode,
        )
        publishDecoderState()
        if (retry == null) return
        serviceScope.launch {
            if (!retryDecoderWith(retry = retry)) decoderRecoveryManager.onNonDecoderError()
        }
    }

    private fun selectDecoder(trackType: DecoderTrackType, mode: DecoderMode) {
        when (trackType) {
            DecoderTrackType.VIDEO -> decoderManager.selectVideoDecoder(mode = mode)
            DecoderTrackType.AUDIO -> decoderManager.selectAudioDecoder(mode = mode)
        }
        val player = mediaSession?.player
        val mediaItem = player?.currentMediaItem
        if (mediaItem != null) {
            val updatedItem = when (trackType) {
                DecoderTrackType.VIDEO -> mediaItem.copy(videoDecoderMode = mode)
                DecoderTrackType.AUDIO -> mediaItem.copy(audioDecoderMode = mode)
            }
            player.replaceMediaItem(
                player.currentMediaItemIndex,
                updatedItem,
            )
        }
        publishDecoderState()
    }

    private fun restoreDecoderChoices(mediaItem: MediaItem?) {
        val videoMode = mediaItem?.mediaMetadata?.videoDecoderMode ?: DecoderMode.AUTO
        val audioMode = mediaItem?.mediaMetadata?.audioDecoderMode ?: DecoderMode.AUTO
        decoderRecoveryManager.onUserSelection(
            DecoderTrackType.VIDEO,
            mode = videoMode,
        )
        decoderRecoveryManager.onUserSelection(
            DecoderTrackType.AUDIO,
            mode = audioMode,
        )
        selectDecoder(
            DecoderTrackType.VIDEO,
            mode = videoMode,
        )
        selectDecoder(
            DecoderTrackType.AUDIO,
            mode = audioMode,
        )
    }

    private fun DefaultTrackSelector.unmappedTrackCount(trackType: Int): Int {
        val trackGroups = currentMappedTrackInfo?.unmappedTrackGroups ?: return 0
        return (0 until trackGroups.length).count { index -> trackGroups[index].type == trackType }
    }

    private fun PlaybackException.decoderTrackType(): DecoderTrackType? {
        val playbackError = this as? ExoPlaybackException ?: return null
        val formatTrackType = MimeTypes.getTrackType(playbackError.rendererFormat?.sampleMimeType)
        val mediaTrackType = formatTrackType.takeIf {
            it == C.TRACK_TYPE_VIDEO || it == C.TRACK_TYPE_AUDIO
        } ?: trackSelector.currentMappedTrackInfo
            ?.takeIf { playbackError.rendererIndex in 0 until it.rendererCount }
            ?.getRendererType(playbackError.rendererIndex)

        return when (mediaTrackType) {
            C.TRACK_TYPE_VIDEO -> DecoderTrackType.VIDEO
            C.TRACK_TYPE_AUDIO -> DecoderTrackType.AUDIO
            else -> null
        }
    }

    private fun getDefaultArtworkUri(): Uri = Uri.Builder().apply {
        val defaultArtwork = R.drawable.artwork_default
        scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
        authority(resources.getResourcePackageName(defaultArtwork))
        appendPath(resources.getResourceTypeName(defaultArtwork))
        appendPath(resources.getResourceEntryName(defaultArtwork))
    }.build()

    private fun loadArtworkForCurrentMediaItem() {
        artworkLoadJob?.cancel()
        artworkLoadJob = serviceScope.launch(Dispatchers.Main) {
            val player = mediaSession?.player ?: return@launch
            val currentMediaItem = player.currentMediaItem ?: return@launch
            if (currentMediaItem.mediaMetadata.artworkData != null) return@launch

            val artworkUri = loadArtworkForMediaItem(mediaItem = currentMediaItem)
                ?: getDefaultArtworkUri()

            val updatedPlayer = mediaSession?.player ?: return@launch
            val updatedMediaItem = updatedPlayer.currentMediaItem ?: return@launch
            if (updatedMediaItem.mediaId != currentMediaItem.mediaId) return@launch

            updatedPlayer.replaceMediaItem(
                updatedPlayer.currentMediaItemIndex,
                updatedMediaItem.withArtwork(uri = artworkUri),
            )
        }
    }
    private suspend fun loadArtworkForMediaItem(mediaItem: MediaItem): Uri? =
        withContext(Dispatchers.IO) {
            val defaultArtwork = getDefaultArtworkUri()
            val uri = mediaItem.mediaMetadata.artworkUri
                ?.takeUnless { it == defaultArtwork }
                ?: if (mediaItem.isNetworkMediaItem()) {
                    return@withContext null
                } else {
                    mediaItem.mediaId.toUri()
                }
            return@withContext try {
                val request = ImageRequest.Builder(context = this@PlayerService)
                    .data(data = uri)
                    .size(
                        width = 512,
                        height = 512,
                    )
                    .build()
                imageLoader.execute(request = request)
                val diskCache = imageLoader.diskCache ?: return@withContext null
                return@withContext diskCache.openSnapshot(uri.toString())?.use { snapshot ->
                    snapshot.data.toFile().toUri()
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            }
        }

    private fun MediaItem.isNetworkMediaItem(): Boolean {
        val uri = localConfiguration?.uri ?: return false
        return uri.scheme?.lowercase() in REMOTE_SCHEMES || NetworkUri.isNetworkUri(uri = uri)
    }

    private fun MediaItem.withArtwork(uri: Uri): MediaItem = buildUpon()
        .setMediaMetadata(
            mediaMetadata.buildUpon()
                .setArtworkUri(uri)
                .build(),
        )
        .build()

    private fun setSkipSilenceState(enabled: Boolean) {
        mediaSession?.player?.playerSpecificSkipSilenceEnabled = enabled
        if (::silenceSkipController.isInitialized) {
            silenceSkipController.setEnabled(enabled)
        }
        mediaSession?.sessionExtras = Bundle(mediaSession?.sessionExtras ?: Bundle.EMPTY).apply {
            putBoolean(
                CustomCommands.SKIP_SILENCE_ENABLED_KEY,
                enabled,
            )
        }
        broadcastBridgeEvent(event = "silence")
    }

    private suspend fun applySkipSilencePreset(preset: SkipSilencePreset, enable: Boolean) {
        preferencesRepository.updatePlayerPreferences { prefs ->
            prefs.withSkipSilencePreset(preset = preset)
        }
        setSkipSilenceState(enabled = enable)
    }

    private fun publishAbState(abState: AbLoopState) {
        val session = mediaSession ?: return
        session.sessionExtras = Bundle(session.sessionExtras).apply {
            if (abState.aMs != null) {
                putLong(
                    CustomCommands.AB_A_MS_KEY,
                    abState.aMs,
                )
            } else {
                remove(CustomCommands.AB_A_MS_KEY)
            }
            if (abState.bMs != null) {
                putLong(
                    CustomCommands.AB_B_MS_KEY,
                    abState.bMs,
                )
            } else {
                remove(CustomCommands.AB_B_MS_KEY)
            }
        }
    }

    private fun applyRegularPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(
            minimumValue = 0.25f,
            maximumValue = 8.0f,
        )
        if (::silenceSkipController.isInitialized) {
            silenceSkipController.setRegularSpeedFromUser(clamped)
        } else {
            mediaSession?.player?.setPlaybackSpeed(clamped)
        }
    }

    private fun setBridgeLoudnessGain(gainMb: Int) {
        val clamped = gainMb.coerceIn(
            minimumValue = 0,
            maximumValue = 2000,
        )
        if (loudnessEnhancer == null) {
            val audioSessionId = (mediaSession?.player as? ExoPlayer)?.audioSessionId
                ?: C.AUDIO_SESSION_ID_UNSET
            if (audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                loudnessEnhancer = runCatching { LoudnessEnhancer(audioSessionId) }.getOrNull()
            }
        }
        setEnhancerTargetGain(gain = clamped)
        broadcastBridgeEvent(event = "state")
    }

    private fun stepFrame(dir: Int) {
        val exoPlayer = mediaSession?.player as? ExoPlayer ?: return
        val stepSign = dir.sign.takeIf { it != 0 } ?: 1
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        }
        val frameRate = exoPlayer.videoFormat?.frameRate?.takeIf { it > 0f } ?: 30f
        val frameDurationMs = (1000.0 / frameRate).roundToLong().coerceIn(
            minimumValue = 16L,
            maximumValue = 100L,
        )
        val duration = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L }
        val rawTarget = exoPlayer.currentPosition + (stepSign * frameDurationMs)
        val targetMs = if (duration != null) {
            rawTarget.coerceIn(
                minimumValue = 0L,
                maximumValue = duration,
            )
        } else {
            rawTarget.coerceAtLeast(0L)
        }
        exoPlayer.setSeekParameters(SeekParameters.EXACT)
        exoPlayer.seekTo(targetMs)
        broadcastBridgeEvent(event = "seek")
    }

    private fun updateBridgeTickLoop(isPlaying: Boolean) {
        bridgeTickJob?.cancel()
        bridgeTickJob = null
        if (!isPlaying || loopbackBridgeServer == null) return
        bridgeTickJob = serviceScope.launch(Dispatchers.Main) {
            while (isActive) {
                delay(BRIDGE_TICK_INTERVAL_MS)
                val player = mediaSession?.player
                if (player == null || !player.isPlaying) break
                if (loopbackBridgeServer?.hasClients == true) {
                    broadcastBridgeEvent(event = "tick")
                }
            }
        }
    }

    private fun broadcastBridgeEvent(event: String) {
        val server = loopbackBridgeServer ?: return
        if (!server.hasClients) return
        server.broadcast(
            event = event,
            snapshot = captureBridgeSnapshot(),
        )
    }

    private fun captureBridgeSnapshot(): BridgeStateSnapshot {
        val player = mediaSession?.player
        val currentItem = player?.currentMediaItem
        val dur = player?.duration?.takeIf { it != C.TIME_UNSET && it >= 0L } ?: 0L
        val pos = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
        val abState = if (::abRepeatController.isInitialized) {
            abRepeatController.state.value
        } else {
            AbLoopState()
        }
        val skipEnabled = if (::silenceSkipController.isInitialized) {
            silenceSkipController.isSkipSilenceEnabled
        } else {
            player?.playerSpecificSkipSilenceEnabled ?: false
        }
        return BridgeStateSnapshot(
            playing = player?.isPlaying == true,
            uri = currentItem?.localConfiguration?.uri?.toString() ?: currentItem?.mediaId,
            title = currentItem?.mediaMetadata?.title?.toString(),
            posMs = pos,
            durMs = dur,
            speed = player?.playbackParameters?.speed ?: 1.0f,
            skipSilence = skipEnabled,
            inSilence = SilenceVisualizerBus.status.value.isInSilence,
            loudnessMb = currentVolumeGain,
            ab = BridgeAbPayload(
                aMs = abState.aMs,
                bMs = abState.bMs,
                active = abState.active,
            ),
            chapter = player?.let(::currentChapterTitle),
            cue = currentCueText,
            displayId = currentDisplayId,
            floatingControls = playerPreferences.showFloatingControls,
        )
    }

    private fun currentChapterTitle(player: Player): String? {
        val durationMs = player.duration
        if (durationMs <= 0L || durationMs == C.TIME_UNSET) return null
        val positionMs = player.currentPosition.coerceAtLeast(0L)
        val periodOffsetMs = if (player.currentTimeline.isEmpty) {
            0L
        } else {
            player.currentTimeline.getPeriod(
                player.currentPeriodIndex,
                Timeline.Period(),
            ).positionInWindowMs
        }
        val chapters = player.currentTracks.groups.flatMap { group ->
            (0 until group.length).flatMap { idx ->
                group.getTrackFormat(idx)
                    .metadata?.getEntriesOfType(Chapter::class.java).orEmpty()
            }
        }.filter { !it.isHidden && it.startTimeMs >= 0L }
            .sortedBy { it.startTimeMs + periodOffsetMs }
        return chapters.lastOrNull { it.startTimeMs + periodOffsetMs <= positionMs }
            ?.title?.value
            ?.takeIf { it.isNotBlank() }
    }

    private suspend fun handleBridgeClientDisconnected(clientId: String) {
        val savedSpeed = turboPreSpeedByClient.remove(clientId) ?: return
        if (turboPreSpeedByClient.isNotEmpty()) return
        withContext(Dispatchers.Main) {
            applyRegularPlaybackSpeed(savedSpeed)
            broadcastBridgeEvent(event = "state")
        }
    }

    private fun JsonObject.primitive(key: String): JsonPrimitive? = this[key] as? JsonPrimitive

    private suspend fun handleBridgeRpc(clientId: String, request: JsonObject): JsonObject {
        val cmd = request.primitive("cmd")?.contentOrNull?.trim()?.lowercase()
        val reqId = request.primitive("id")?.contentOrNull
        if (cmd.isNullOrEmpty()) {
            return buildBridgeResponse(
                ok = false,
                id = reqId,
                cmd = null,
                error = "missing_cmd",
            )
        }
        return withContext(Dispatchers.Main) {
            runCatching {
                when (cmd) {
                    "ping", "get_state" -> buildBridgeResponse(
                        ok = true,
                        id = reqId,
                        cmd = cmd,
                        error = null,
                    )

                    "turbo" -> {
                        val on = request.primitive("on")?.booleanOrNull ?: true
                        val targetSpeed = request.primitive("val")?.floatOrNull
                            ?: request.primitive("speed")?.floatOrNull
                            ?: 2.0f
                        handleTurboRpc(
                            clientId = clientId,
                            on = on,
                            turboSpeed = targetSpeed,
                        )
                        buildBridgeResponse(
                            ok = true,
                            id = reqId,
                            cmd = cmd,
                            error = null,
                        )
                    }

                    "set_floating_controls", "toggle_floating_controls" -> {
                        val explicitOn = if (cmd == "toggle_floating_controls") {
                            null
                        } else {
                            request.primitive("on")?.booleanOrNull
                                ?: request.primitive("visible")?.booleanOrNull
                                ?: request.primitive("enabled")?.booleanOrNull
                                ?: request.primitive("show")?.booleanOrNull
                                ?: return@runCatching buildBridgeResponse(
                                    ok = false,
                                    id = reqId,
                                    cmd = cmd,
                                    error = "missing_boolean_value",
                                )
                        }
                        val nextVisible = updateFloatingControlsPreference(visible = explicitOn)
                        buildBridgeResponse(
                            ok = true,
                            id = reqId,
                            cmd = cmd,
                            error = null,
                        ) {
                            put(
                                "floatingControls",
                                JsonPrimitive(nextVisible),
                            )
                        }
                    }

                    "capture_frame" -> {
                        val saveBookmark = request.primitive("bookmark")?.booleanOrNull
                            ?: request.primitive("saveBookmark")?.booleanOrNull
                            ?: request.primitive("save_bookmark")?.booleanOrNull
                            ?: false
                        val label = request.primitive("label")?.contentOrNull
                        handleCaptureFrameRpc(
                            reqId = reqId,
                            saveBookmark = saveBookmark,
                            label = label,
                        )
                    }

                    "list_bookmarks" -> handleListBookmarksRpc(
                        reqId = reqId,
                        request = request,
                    )

                    "add_bookmark" -> handleAddBookmarkRpc(
                        reqId = reqId,
                        request = request,
                    )

                    "rename_bookmark" -> handleRenameBookmarkRpc(
                        reqId = reqId,
                        request = request,
                    )

                    "delete_bookmark" -> handleDeleteBookmarkRpc(
                        reqId = reqId,
                        request = request,
                    )

                    "import_bookmarks" -> handleImportBookmarksRpc(
                        reqId = reqId,
                        request = request,
                    )

                    else -> {
                        val command = BridgeCommand(
                            cmd = cmd,
                            ms = request.primitive("ms")?.longOrNull,
                            deltaMs = request.primitive("deltaMs")?.longOrNull
                                ?: request.primitive("delta_ms")?.longOrNull,
                            dir = request.primitive("dir")?.intOrNull,
                            speed = request.primitive("val")?.floatOrNull
                                ?: request.primitive("speed")?.floatOrNull,
                            on = request.primitive("on")?.booleanOrNull,
                            preset = request.primitive("preset")?.contentOrNull,
                            aMs = request.primitive("aMs")?.longOrNull
                                ?: request.primitive("a_ms")?.longOrNull,
                            bMs = request.primitive("bMs")?.longOrNull
                                ?: request.primitive("b_ms")?.longOrNull,
                            clear = request.primitive("clear")?.booleanOrNull == true,
                            mb = request.primitive("mb")?.intOrNull,
                            label = request.primitive("label")?.contentOrNull,
                            uri = request.primitive("uri")?.contentOrNull,
                            posMs = request.primitive("position_ms")?.longOrNull
                                ?: request.primitive("positionMs")?.longOrNull
                                ?: request.primitive("posMs")?.longOrNull
                                ?: request.primitive("pos_ms")?.longOrNull,
                            displayId = request.primitive("displayId")?.intOrNull
                                ?: request.primitive("display_id")?.intOrNull,
                        )
                        executeBridgeCommand(command)
                        buildBridgeResponse(
                            ok = true,
                            id = reqId,
                            cmd = cmd,
                            error = null,
                        )
                    }
                }
            }.getOrElse { err ->
                buildBridgeResponse(
                    ok = false,
                    id = reqId,
                    cmd = cmd,
                    error = err.message ?: "rpc_error",
                )
            }
        }
    }

    private suspend fun updateFloatingControlsPreference(visible: Boolean?): Boolean {
        var updated = playerPreferences.showFloatingControls
        preferencesRepository.updatePlayerPreferences { prefs ->
            updated = visible ?: !prefs.showFloatingControls
            prefs.copy(showFloatingControls = updated)
        }
        broadcastBridgeEvent(event = "state")
        return updated
    }

    private suspend fun handleCaptureFrameRpc(
        reqId: String?,
        saveBookmark: Boolean,
        label: String?,
    ): JsonObject {
        val captureHandler = VideoFrameCaptureBus.handler
            ?: return buildBridgeResponse(
                ok = false,
                id = reqId,
                cmd = "capture_frame",
                error = "no_active_video_surface",
            )
        val result = captureHandler()
        if (!result.ok) {
            return buildBridgeResponse(
                ok = false,
                id = reqId,
                cmd = "capture_frame",
                error = result.error ?: "frame_capture_failed",
            )
        }
        val savedBookmark = if (saveBookmark) {
            val mediaUri = mediaSession?.player?.currentMediaItem?.mediaId
            if (mediaUri != null) {
                val resolvedLabel = label?.trim().orEmpty().ifEmpty {
                    "Frame ${formatBookmarkTimestamp(result.positionMs)}"
                }
                lectureBookmarkRepository?.addBookmark(
                    mediaUri = mediaUri,
                    positionMs = result.positionMs,
                    label = resolvedLabel,
                )?.also {
                    broadcastBridgeEvent(event = "bookmark")
                }
            } else {
                null
            }
        } else {
            null
        }
        return buildBridgeResponse(
            ok = true,
            id = reqId,
            cmd = "capture_frame",
            error = null,
        ) {
            result.uri?.let {
                put(
                    "uri",
                    JsonPrimitive(it),
                )
            }
            result.fileName?.let {
                put(
                    "fileName",
                    JsonPrimitive(it),
                )
            }
            result.relativePath?.let {
                put(
                    "relativePath",
                    JsonPrimitive(it),
                )
            }
            put(
                "positionMs",
                JsonPrimitive(result.positionMs),
            )
            put(
                "width",
                JsonPrimitive(result.width),
            )
            put(
                "height",
                JsonPrimitive(result.height),
            )
            savedBookmark?.let { bookmark ->
                put(
                    "bookmarkId",
                    JsonPrimitive(bookmark.id),
                )
                put(
                    "bookmark",
                    bookmark.toBridgeJson(),
                )
            }
        }
    }

    private suspend fun handleListBookmarksRpc(reqId: String?, request: JsonObject): JsonObject {
        val mediaUri = request.primitive("uri")?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: mediaSession?.player?.currentMediaItem?.mediaId
            ?: return buildBridgeResponse(
                ok = false,
                id = reqId,
                cmd = "list_bookmarks",
                error = "no_active_media",
            )
        val repo = lectureBookmarkRepository
            ?: return buildBridgeResponse(
                ok = false,
                id = reqId,
                cmd = "list_bookmarks",
                error = "bookmark_repository_unavailable",
            )
        val bookmarks = repo.getBookmarks(mediaUri = mediaUri)
        return buildBridgeResponse(
            ok = true,
            id = reqId,
            cmd = "list_bookmarks",
            error = null,
        ) {
            put(
                "uri",
                JsonPrimitive(mediaUri),
            )
            put(
                "count",
                JsonPrimitive(bookmarks.size),
            )
            put(
                "bookmarks",
                buildJsonArray {
                    bookmarks.forEach { add(it.toBridgeJson()) }
                },
            )
        }
    }

    private suspend fun handleAddBookmarkRpc(reqId: String?, request: JsonObject): JsonObject {
        val player = mediaSession?.player
        val mediaUri = request.primitive("uri")?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: player?.currentMediaItem?.mediaId
            ?: return buildBridgeResponse(
                ok = false,
                id = reqId,
                cmd = "add_bookmark",
                error = "no_active_media",
            )
        val repo = lectureBookmarkRepository
            ?: return buildBridgeResponse(
                ok = false,
                id = reqId,
                cmd = "add_bookmark",
                error = "bookmark_repository_unavailable",
            )
        val rawSeconds = request.primitive("seconds")?.doubleOrNull
            ?: request.primitive("timeSec")?.doubleOrNull
            ?: request.primitive("time_sec")?.doubleOrNull
        val secondsPosMs = rawSeconds?.takeIf { it >= 0.0 }?.let { (it * 1000.0).roundToLong() }
        val rawTimestamp = request.primitive("timestamp")?.contentOrNull
            ?: request.primitive("time")?.contentOrNull
        val tsPosMs = rawTimestamp?.let(::parseTimestampToMs)
        val posMs = request.primitive("position_ms")?.longOrNull
            ?: request.primitive("positionMs")?.longOrNull
            ?: request.primitive("pos_ms")?.longOrNull
            ?: request.primitive("posMs")?.longOrNull
            ?: secondsPosMs
            ?: tsPosMs
            ?: player?.currentPosition?.coerceAtLeast(0L)
            ?: 0L
        val label = request.primitive("label")?.contentOrNull.orEmpty()
        val created = repo.addBookmark(
            mediaUri = mediaUri,
            positionMs = posMs,
            label = label,
        )
        broadcastBridgeEvent(event = "bookmark")
        return buildBridgeResponse(
            ok = true,
            id = reqId,
            cmd = "add_bookmark",
            error = null,
        ) {
            put(
                "bookmark",
                created.toBridgeJson(),
            )
        }
    }

    private suspend fun handleRenameBookmarkRpc(reqId: String?, request: JsonObject): JsonObject {
        val bookmarkId = request.primitive("bookmark_id")?.longOrNull
            ?: request.primitive("bookmarkId")?.longOrNull
            ?: return buildBridgeResponse(
                ok = false,
                id = reqId,
                cmd = "rename_bookmark",
                error = "missing_bookmark_id",
            )
        val label = request.primitive("label")?.contentOrNull.orEmpty()
        val repo = lectureBookmarkRepository
            ?: return buildBridgeResponse(
                ok = false,
                id = reqId,
                cmd = "rename_bookmark",
                error = "bookmark_repository_unavailable",
            )
        repo.updateBookmarkLabel(
            id = bookmarkId,
            label = label,
        )
        broadcastBridgeEvent(event = "bookmark")
        return buildBridgeResponse(
            ok = true,
            id = reqId,
            cmd = "rename_bookmark",
            error = null,
        ) {
            put(
                "bookmarkId",
                JsonPrimitive(bookmarkId),
            )
            put(
                "label",
                JsonPrimitive(label.trim()),
            )
        }
    }

    private suspend fun handleDeleteBookmarkRpc(reqId: String?, request: JsonObject): JsonObject {
        val bookmarkId = request.primitive("bookmark_id")?.longOrNull
            ?: request.primitive("bookmarkId")?.longOrNull
            ?: return buildBridgeResponse(
                ok = false,
                id = reqId,
                cmd = "delete_bookmark",
                error = "missing_bookmark_id",
            )
        val repo = lectureBookmarkRepository
            ?: return buildBridgeResponse(
                ok = false,
                id = reqId,
                cmd = "delete_bookmark",
                error = "bookmark_repository_unavailable",
            )
        repo.deleteBookmark(id = bookmarkId)
        broadcastBridgeEvent(event = "bookmark")
        return buildBridgeResponse(
            ok = true,
            id = reqId,
            cmd = "delete_bookmark",
            error = null,
        ) {
            put(
                "bookmarkId",
                JsonPrimitive(bookmarkId),
            )
        }
    }

    private suspend fun handleImportBookmarksRpc(reqId: String?, request: JsonObject): JsonObject {
        val mediaUri = request.primitive("uri")?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: mediaSession?.player?.currentMediaItem?.mediaId
            ?: return buildBridgeResponse(
                ok = false,
                id = reqId,
                cmd = "import_bookmarks",
                error = "no_active_media",
            )
        val repo = lectureBookmarkRepository
            ?: return buildBridgeResponse(
                ok = false,
                id = reqId,
                cmd = "import_bookmarks",
                error = "bookmark_repository_unavailable",
            )
        val arrayPayload = (request["bookmarks"] as? JsonArray)
            ?: (request["items"] as? JsonArray)
        val textPayload = request.primitive("text")?.contentOrNull
            ?: request.primitive("content")?.contentOrNull
            ?: request.primitive("data")?.contentOrNull
        val parsed = when {
            arrayPayload != null -> parseBookmarksFromJsonArray(arrayPayload)

            textPayload != null -> parseBookmarks(textPayload)

            else -> return buildBridgeResponse(
                ok = false,
                id = reqId,
                cmd = "import_bookmarks",
                error = "missing_bookmarks_payload",
            )
        }
        val imported = repo.importBookmarks(
            mediaUri = mediaUri,
            items = parsed.map { it.positionMs to it.label },
        )
        if (imported.isNotEmpty()) {
            broadcastBridgeEvent(event = "bookmark")
        }
        return buildBridgeResponse(
            ok = true,
            id = reqId,
            cmd = "import_bookmarks",
            error = null,
        ) {
            put(
                "uri",
                JsonPrimitive(mediaUri),
            )
            put(
                "parsedCount",
                JsonPrimitive(parsed.size),
            )
            put(
                "importedCount",
                JsonPrimitive(imported.size),
            )
            put(
                "skippedCount",
                JsonPrimitive(parsed.size - imported.size),
            )
            put(
                "bookmarks",
                buildJsonArray {
                    imported.forEach { add(it.toBridgeJson()) }
                },
            )
        }
    }

    private fun handleTurboRpc(clientId: String, on: Boolean, turboSpeed: Float) {
        val player = mediaSession?.player ?: return
        if (on) {
            if (!turboPreSpeedByClient.containsKey(clientId)) {
                val baseSpeed = if (::silenceSkipController.isInitialized) {
                    silenceSkipController.getRegularSpeed()
                } else {
                    player.playbackParameters.speed
                }
                turboPreSpeedByClient[clientId] = baseSpeed
            }
            applyRegularPlaybackSpeed(turboSpeed)
        } else {
            val saved = turboPreSpeedByClient.remove(clientId)
            if (saved != null && turboPreSpeedByClient.isEmpty()) {
                applyRegularPlaybackSpeed(saved)
            }
        }
        broadcastBridgeEvent(event = "state")
    }

    private suspend fun executeBridgeCommand(command: BridgeCommand) {
        val player = mediaSession?.player
        when (command.cmd) {
            "play" -> player?.play()

            "pause" -> player?.pause()

            "toggle" -> {
                if (player != null) {
                    if (player.isPlaying) player.pause() else player.play()
                }
            }

            "seek_abs" -> {
                val ms = command.ms ?: return
                val duration = player?.duration?.takeIf { it != C.TIME_UNSET && it > 0L }
                val target = ms.coerceAtLeast(0L).let { v ->
                    duration?.let { v.coerceAtMost(it) } ?: v
                }
                player?.seekTo(target)
            }

            "seek_rel" -> {
                val delta = command.deltaMs ?: return
                val current = player?.currentPosition ?: return
                val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                val target = (current + delta).coerceAtLeast(0L).let { v ->
                    duration?.let { v.coerceAtMost(it) } ?: v
                }
                player.seekTo(target)
            }

            "frame_step" -> stepFrame(dir = command.dir ?: 1)

            "set_speed" -> {
                val speed = command.speed ?: return
                applyRegularPlaybackSpeed(speed)
                broadcastBridgeEvent(event = "state")
            }

            "turbo" -> {
                handleTurboRpc(
                    clientId = "broadcast",
                    on = command.on ?: true,
                    turboSpeed = command.speed ?: 2.0f,
                )
            }

            "set_skip_silence" -> {
                val enabled = command.on ?: true
                val preset = SkipSilencePreset.fromWireName(command.preset)
                if (preset != null) {
                    applySkipSilencePreset(
                        preset = preset,
                        enable = enabled,
                    )
                } else {
                    setSkipSilenceState(enabled = enabled)
                }
            }

            "set_ab" -> {
                if (::abRepeatController.isInitialized) {
                    abRepeatController.setAb(
                        aMs = command.aMs,
                        bMs = command.bMs,
                        clear = command.clear,
                    )
                }
            }

            "set_loudness" -> {
                val mb = command.mb ?: return
                setBridgeLoudnessGain(gainMb = mb)
            }

            "add_bookmark" -> {
                val mediaUri = player?.currentMediaItem?.mediaId ?: return
                val posMs = command.posMs ?: player.currentPosition.coerceAtLeast(0L)
                val label = command.label.orEmpty()
                lectureBookmarkRepository?.addBookmark(
                    mediaUri = mediaUri,
                    positionMs = posMs,
                    label = label,
                )
                broadcastBridgeEvent(event = "bookmark")
            }

            "set_floating_controls" -> {
                updateFloatingControlsPreference(visible = command.on)
            }

            "toggle_floating_controls" -> {
                updateFloatingControlsPreference(visible = null)
            }

            "open_uri" -> {
                val rawUri = command.uri?.takeIf { it.isNotBlank() } ?: return
                launchPlayerUriOnDisplay(
                    uri = rawUri.toUri(),
                    positionMs = command.posMs,
                    displayId = command.displayId,
                )
            }
        }
    }

    private fun buildBridgeResponse(
        ok: Boolean,
        id: String?,
        cmd: String?,
        error: String?,
        extra: JsonObjectBuilder.() -> Unit = {},
    ): JsonObject = buildJsonObject {
        put(
            "ok",
            JsonPrimitive(ok),
        )
        if (id != null) {
            put(
                "id",
                JsonPrimitive(id),
            )
        }
        if (cmd != null) {
            put(
                "cmd",
                JsonPrimitive(cmd),
            )
        }
        if (error != null) {
            put(
                "error",
                JsonPrimitive(error),
            )
        }
        extra()
    }
}

internal val PlaybackException.isDecoderFailure: Boolean
    get() = when (errorCode) {
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
        -> true

        else -> false
    }

private val DecoderTrackType.mediaTrackType: Int
    get() = when (this) {
        DecoderTrackType.VIDEO -> C.TRACK_TYPE_VIDEO
        DecoderTrackType.AUDIO -> C.TRACK_TYPE_AUDIO
    }

private const val DECODER_LOG_TAG = "Decoder"
private const val MAX_SESSION_ARTWORK_SIZE = 500
private const val BRIDGE_TICK_INTERVAL_MS = 500L

@get:UnstableApi
@set:UnstableApi
private var Player.playerSpecificSkipSilenceEnabled: Boolean
    @OptIn(UnstableApi::class)
    get() = when (this) {
        is ExoPlayer -> this.skipSilenceEnabled
        else -> false
    }
    set(value) {
        when (this) {
            is ExoPlayer -> this.skipSilenceEnabled = value
        }
    }

@get:UnstableApi
@set:UnstableApi
private var Player.playerSpecificSubtitleDelayMilliseconds: Long
    @OptIn(UnstableApi::class)
    get() = when (this) {
        is ExoPlayer -> this.subtitleDelayMilliseconds
        else -> 0L
    }
    set(value) {
        when (this) {
            is ExoPlayer -> this.subtitleDelayMilliseconds = value
        }
    }

@get:UnstableApi
@set:UnstableApi
private var Player.playerSpecificSubtitleSpeed: Float
    @OptIn(UnstableApi::class)
    get() = when (this) {
        is ExoPlayer -> this.subtitleSpeed
        else -> 0f
    }
    set(value) {
        when (this) {
            is ExoPlayer -> this.subtitleSpeed = value
        }
    }

/** Schemes Media3 streams over the network itself, as opposed to reading from local storage. */
private val REMOTE_SCHEMES = setOf(
    "http",
    "https",
    "rtsp",
)
