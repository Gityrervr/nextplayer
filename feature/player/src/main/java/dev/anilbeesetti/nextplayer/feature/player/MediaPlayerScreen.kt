package dev.anilbeesetti.nextplayer.feature.player

import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util.getStringForTime
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.theme.NextPlayerTheme
import dev.anilbeesetti.nextplayer.feature.player.service.FrameCaptureResult
import dev.anilbeesetti.nextplayer.feature.player.service.VideoFrameCaptureBus
import dev.anilbeesetti.nextplayer.feature.player.service.captureCleanVideoFrame
import dev.anilbeesetti.nextplayer.feature.player.service.formatBookmarkTimestamp
import dev.anilbeesetti.nextplayer.feature.player.state.ControlsVisibilityState
import dev.anilbeesetti.nextplayer.feature.player.state.PlayerOrientationEffect
import dev.anilbeesetti.nextplayer.feature.player.state.rememberBrightnessState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberControlsVisibilityState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberCuesState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberErrorState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberPictureInPictureState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberPlaybackParametersState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberSeekGestureState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberSubtitlePositionState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberTapGestureState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberVideoZoomAndContentScaleState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberVolumeAndBrightnessGestureState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberVolumeState
import dev.anilbeesetti.nextplayer.feature.player.ui.LocalAbLoopState
import dev.anilbeesetti.nextplayer.feature.player.ui.LocalLectureBookmarks
import dev.anilbeesetti.nextplayer.feature.player.ui.PlayerErrorDialogs
import dev.anilbeesetti.nextplayer.feature.player.ui.PlayerGestures
import dev.anilbeesetti.nextplayer.feature.player.ui.PlayerVerticalGestureIndicators
import dev.anilbeesetti.nextplayer.feature.player.ui.QuickStudyStrip
import dev.anilbeesetti.nextplayer.feature.player.ui.SubtitleConfiguration
import dev.anilbeesetti.nextplayer.feature.player.ui.TranscriptSideDrawer
import dev.anilbeesetti.nextplayer.feature.player.ui.preview.rememberPreviewPlayer
import dev.anilbeesetti.nextplayer.feature.player.utils.PlayerApi
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.launch

val LocalControlsVisibilityState = compositionLocalOf<ControlsVisibilityState?> { null }
val LocalUseMaterialYouControls = compositionLocalOf { false }

@OptIn(UnstableApi::class)
@Composable
fun MediaPlayerScreen(viewModel: PlayerViewModel, player: Player?, api: PlayerApi? = null) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    MediaPlayerContent(
        player = player,
        state = state,
        onAction = viewModel::onAction,
        api = api,
    )
}

@OptIn(UnstableApi::class)
@Composable
internal fun MediaPlayerContent(
    player: Player?,
    state: PlayerUiState,
    onAction: (PlayerAction) -> Unit,
    api: PlayerApi? = null,
) {
    val playerPreferences = state.playerPreferences
    val isPreview = LocalInspectionMode.current
    // Layout previews have neither a PlayerActivity nor a live video/audio session.
    val volumeState = if (!isPreview) {
        rememberVolumeState(
            player = player,
            showVolumePanelIfHeadsetIsOn = playerPreferences.showSystemVolumePanel,
        )
    } else {
        null
    }
    if (player == null) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }
    val context = LocalContext.current
    val controlsVisibilityState = rememberControlsVisibilityState(
        player = player,
        hideAfter = playerPreferences.controllerAutoHideTimeout.seconds,
    )
    val tapGestureState = rememberTapGestureState(
        player = player,
        doubleTapGesture = playerPreferences.doubleTapGesture,
        seekIncrementMillis = playerPreferences.seekIncrement.seconds.inWholeMilliseconds,
        useLongPressGesture = playerPreferences.useLongPressControls,
        longPressSpeed = playerPreferences.longPressControlsSpeed,
    )
    val seekGestureState = rememberSeekGestureState(
        player = player,
        sensitivity = playerPreferences.seekSensitivity,
        enableSeekGesture = playerPreferences.useSeekControls,
    )
    val pictureInPictureState = if (!isPreview) {
        rememberPictureInPictureState(
            player = player,
            autoEnter = playerPreferences.autoPip,
        )
    } else {
        null
    }
    val videoZoomAndContentScaleState = rememberVideoZoomAndContentScaleState(
        player = player,
        initialContentScale = api?.videoContentScale ?: playerPreferences.playerVideoZoom,
        enableZoomGesture = playerPreferences.useZoomControls,
        enablePanGesture = playerPreferences.enablePanGesture,
        onEvent = { onAction(PlayerAction.OnVideoZoomEvent(event = it)) },
    )
    val brightnessState = if (!isPreview) rememberBrightnessState() else null
    val volumeAndBrightnessGestureState = if (volumeState != null && brightnessState != null) {
        rememberVolumeAndBrightnessGestureState(
            volumeState = volumeState,
            brightnessState = brightnessState,
            enableVolumeGesture = playerPreferences.enableVolumeSwipeGesture,
            enableBrightnessGesture = playerPreferences.enableBrightnessSwipeGesture,
            volumeGestureSensitivity = playerPreferences.volumeGestureSensitivity,
            brightnessGestureSensitivity = playerPreferences.brightnessGestureSensitivity,
        )
    } else {
        null
    }
    if (!isPreview) {
        PlayerOrientationEffect(
            player = player,
            screenOrientation = playerPreferences.playerScreenOrientation,
            orientationOverride = api?.orientation,
        )
    }
    val errorState = rememberErrorState(player = player)
    val cuesState = rememberCuesState(player = player)
    val playbackParametersState = rememberPlaybackParametersState(player = player)
    val subtitlePositionState = rememberSubtitlePositionState(
        savedOffsetY = playerPreferences.subtitleOffsetY,
        onPositionSaved = { onAction(PlayerAction.UpdateSubtitleOffset(it)) },
    )
    val hapticFeedback = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val rootView = LocalView.current.rootView
    var isPlaying by remember(player) { mutableStateOf(player.isPlaying) }
    var namedBookmarkPosMs by remember { mutableStateOf<Long?>(null) }
    var namedBookmarkLabel by remember { mutableStateOf("") }
    var captureBookmarkDialogPosMs by remember { mutableStateOf<Long?>(null) }
    var captureBookmarkLabel by remember { mutableStateOf("") }
    var captureDialogWasPlaying by remember { mutableStateOf(false) }

    LaunchedEffect(state.skipSilenceEnabled) {
        state.skipSilenceEnabled?.let(playbackParametersState::syncSkipSilenceEnabled)
    }

    if (!isPreview) {
        DisposableEffect(
            player,
            rootView,
            context,
        ) {
            val captureHandler: suspend () -> FrameCaptureResult = {
                captureCleanVideoFrame(
                    context = context,
                    rootView = rootView,
                    player = player,
                )
            }
            VideoFrameCaptureBus.handler = captureHandler
            onDispose {
                if (VideoFrameCaptureBus.handler === captureHandler) {
                    VideoFrameCaptureBus.handler = null
                }
            }
        }
    }

    fun triggerFrameCapture(
        saveBookmark: Boolean,
        label: String? = null,
        onCompleted: () -> Unit = {},
    ) {
        coroutineScope.launch {
            val result = try {
                captureCleanVideoFrame(
                    context = context,
                    rootView = rootView,
                    player = player,
                )
            } finally {
                onCompleted()
            }
            if (result.ok) {
                if (saveBookmark) {
                    val resolvedLabel = label?.trim().orEmpty().ifEmpty {
                        context.getString(
                            R.string.capture_frame_default_bookmark_label,
                            formatBookmarkTimestamp(result.positionMs),
                        )
                    }
                    onAction(
                        PlayerAction.AddBookmark(
                            positionMs = result.positionMs,
                            label = resolvedLabel,
                        ),
                    )
                    Toast.makeText(
                        context,
                        context.getString(
                            R.string.frame_capture_saved_with_bookmark,
                            formatBookmarkTimestamp(result.positionMs),
                        ),
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    Toast.makeText(
                        context,
                        context.getString(
                            R.string.frame_capture_saved,
                            result.fileName.orEmpty(),
                        ),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            } else {
                Toast.makeText(
                    context,
                    R.string.frame_capture_failed,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                onAction(PlayerAction.UpdateCurrentMediaUri(mediaItem?.mediaId))
            }
        }
        isPlaying = player.isPlaying
        onAction(PlayerAction.UpdateCurrentMediaUri(player.currentMediaItem?.mediaId))
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    var wasDraggingSubtitle by remember { mutableStateOf(false) }
    LaunchedEffect(subtitlePositionState.isDragging) {
        if (subtitlePositionState.isDragging) {
            wasDraggingSubtitle = true
            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
            controlsVisibilityState.hideControls()
        } else if (wasDraggingSubtitle) {
            wasDraggingSubtitle = false
            controlsVisibilityState.showControls()
        }
    }

    LaunchedEffect(pictureInPictureState?.isInPictureInPictureMode) {
        if (pictureInPictureState?.isInPictureInPictureMode == true) {
            controlsVisibilityState.hideControls()
        }
    }
    LaunchedEffect(tapGestureState.isLongPressGestureInAction) {
        if (tapGestureState.isLongPressGestureInAction) controlsVisibilityState.hideControls()
    }
    if (brightnessState != null) {
        LifecycleEventEffect(Lifecycle.Event.ON_START) {
            if (playerPreferences.rememberPlayerBrightness) {
                brightnessState.setBrightness(playerPreferences.playerBrightness)
            }
        }
        LaunchedEffect(brightnessState.currentBrightness) {
            if (playerPreferences.rememberPlayerBrightness) {
                onAction(PlayerAction.UpdatePlayerBrightness(brightnessState.currentBrightness))
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (pictureInPictureState != null) {
            PlayerContentFrame(
                player = player,
                pictureInPictureState = pictureInPictureState,
                videoZoomAndContentScaleState = videoZoomAndContentScaleState,
                videoVisible = api?.videoVisible ?: true,
                displayAspectRatio = api?.displayAspectRatio,
                cuesState = cuesState,
                subtitlePositionState = subtitlePositionState,
                subtitleConfiguration = SubtitleConfiguration(
                    useSystemCaptionStyle = playerPreferences.useSystemCaptionStyle,
                    showBackground = playerPreferences.subtitleBackground,
                    font = playerPreferences.subtitleFont,
                    textSize = playerPreferences.subtitleTextSize,
                    textBold = playerPreferences.subtitleTextBold,
                    applyEmbeddedStyles = playerPreferences.applyEmbeddedStyles,
                    useMaterialYouControls = playerPreferences.useMaterialYouControls,
                    controlsVisible = controlsVisibilityState.controlsVisible &&
                        !controlsVisibilityState.controlsLocked,
                ),
            )
            if (volumeAndBrightnessGestureState != null) {
                PlayerGestures(
                    controlsVisibilityState = controlsVisibilityState,
                    tapGestureState = tapGestureState,
                    pictureInPictureState = pictureInPictureState,
                    seekGestureState = seekGestureState,
                    videoZoomAndContentScaleState = videoZoomAndContentScaleState,
                    volumeAndBrightnessGestureState = volumeAndBrightnessGestureState,
                    subtitlePositionState = subtitlePositionState,
                    hasSubtitles = cuesState.currentCues?.cues?.isNotEmpty() == true,
                    canRepositionSubtitles = cuesState.canReposition,
                    playbackParametersState = playbackParametersState,
                )
            }
        }
        CompositionLocalProvider(
            LocalLectureBookmarks provides state.bookmarks,
            LocalAbLoopState provides state.abLoopState,
        ) {
            MediaPlayerControls(
                player = player,
                state = state,
                onAction = onAction,
                controlsVisibilityState = controlsVisibilityState,
                tapGestureState = tapGestureState,
                seekGestureState = seekGestureState,
                videoZoomAndContentScaleState = videoZoomAndContentScaleState,
                dpadUpDown = api?.dpadUpDown,
                playbackParametersState = playbackParametersState,
                isInPictureInPictureMode = pictureInPictureState?.isInPictureInPictureMode == true,
                isPipSupported = pictureInPictureState?.isPipSupported == true,
                onPictureInPictureClick = {
                    pictureInPictureState?.let {
                        if (!it.hasPipPermission) {
                            Toast.makeText(
                                context,
                                R.string.enable_pip_from_settings,
                                Toast.LENGTH_SHORT,
                            ).show()
                            it.openPictureInPictureSettings()
                        } else {
                            it.enterPictureInPictureMode()
                        }
                    }
                },
            )
        }
        AnimatedVisibility(
            visible = controlsVisibilityState.controlsVisible &&
                !controlsVisibilityState.controlsLocked &&
                !state.isTranscriptDrawerOpen &&
                pictureInPictureState?.isInPictureInPictureMode != true,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(
                    top = 56.dp,
                    start = 12.dp,
                    end = 12.dp,
                ),
        ) {
            QuickStudyStrip(
                currentSpeed = playbackParametersState.speed,
                isPlaying = isPlaying,
                isSkipSilenceEnabled = playbackParametersState.skipSilenceEnabled,
                abLoopState = state.abLoopState,
                playerPreferences = playerPreferences,
                isTranscriptOpen = state.isTranscriptDrawerOpen,
                onSelectSpeed = { speed ->
                    playbackParametersState.setPlaybackSpeed(speed)
                    controlsVisibilityState.showControls()
                },
                onSeekRelativeMs = { deltaMs ->
                    val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                    val raw = (player.currentPosition + deltaMs).coerceAtLeast(0L)
                    val target = duration?.let { raw.coerceAtMost(it) } ?: raw
                    player.seekTo(target)
                    controlsVisibilityState.showControls()
                },
                onFrameStep = { dir ->
                    onAction(PlayerAction.StepFrame(dir = dir))
                    controlsVisibilityState.showControls()
                },
                onCycleAbLoop = {
                    val ab = state.abLoopState
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    when {
                        ab.active -> onAction(PlayerAction.SetAbRepeat(clear = true))
                        ab.aMs == null -> onAction(PlayerAction.SetAbRepeat(aMs = pos))
                        else -> onAction(PlayerAction.SetAbRepeat(bMs = pos))
                    }
                    controlsVisibilityState.showControls()
                },
                onAddBookmark = {
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    onAction(PlayerAction.AddBookmark(positionMs = pos))
                    Toast.makeText(
                        context,
                        context.getString(
                            R.string.study_strip_bookmark_added,
                            getStringForTime(pos),
                        ),
                        Toast.LENGTH_SHORT,
                    ).show()
                    controlsVisibilityState.showControls()
                },
                onAddBookmarkLongClick = {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                    namedBookmarkPosMs = player.currentPosition.coerceAtLeast(0L)
                    namedBookmarkLabel = ""
                    controlsVisibilityState.showControls()
                },
                onCaptureFrame = {
                    triggerFrameCapture(saveBookmark = false)
                    controlsVisibilityState.showControls()
                },
                onCaptureFrameLongClick = {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                    val wasPlaying = player.isPlaying
                    captureDialogWasPlaying = wasPlaying
                    if (wasPlaying) {
                        player.pause()
                    }
                    captureBookmarkDialogPosMs = player.currentPosition.coerceAtLeast(0L)
                    captureBookmarkLabel = ""
                    controlsVisibilityState.showControls()
                },
                onSelectSkipSilencePreset = { preset ->
                    onAction(PlayerAction.ApplySkipSilencePreset(preset = preset))
                    playbackParametersState.setIsSkipSilenceEnabled(true)
                    controlsVisibilityState.showControls()
                },
                onToggleFloatingControls = {
                    onAction(PlayerAction.ToggleFloatingControls)
                    controlsVisibilityState.showControls()
                },
                onToggleTranscript = {
                    controlsVisibilityState.hideControls()
                    onAction(PlayerAction.ToggleTranscriptDrawer)
                },
            )
        }
        TranscriptSideDrawer(
            show = state.isTranscriptDrawerOpen,
            selectedTab = state.selectedTranscriptTab,
            showImportDialog = state.showBookmarkImportDialog,
            importDraft = state.bookmarkImportDraft,
            mediaId = state.currentMediaUri,
            player = player,
            cuesState = cuesState,
            bookmarks = state.bookmarks,
            onSelectTab = { tab ->
                onAction(PlayerAction.SelectTranscriptTab(tab = tab))
            },
            onSetShowImportDialog = { showDialog, resetDraft ->
                onAction(
                    PlayerAction.SetShowBookmarkImportDialog(
                        show = showDialog,
                        resetDraft = resetDraft,
                    ),
                )
            },
            onSetImportDraft = { draft ->
                onAction(PlayerAction.SetBookmarkImportDraft(draft = draft))
            },
            onPickImportFile = {
                onAction(PlayerAction.PickBookmarkImportFile)
            },
            onExportJsonFile = { suggestedFileName, content ->
                onAction(
                    PlayerAction.ExportBookmarksJsonFile(
                        suggestedFileName = suggestedFileName,
                        content = content,
                    ),
                )
            },
            onExportMarkdownFile = { suggestedFileName, content ->
                onAction(
                    PlayerAction.ExportBookmarksMarkdownFile(
                        suggestedFileName = suggestedFileName,
                        content = content,
                    ),
                )
            },
            onSeekTo = { positionMs ->
                player.seekTo(positionMs)
            },
            onRenameBookmark = { id, label ->
                onAction(
                    PlayerAction.RenameBookmark(
                        id = id,
                        label = label,
                    ),
                )
            },
            onImportBookmarks = { entries, onComplete ->
                onAction(
                    PlayerAction.ImportBookmarks(
                        entries = entries,
                        onComplete = onComplete,
                    ),
                )
            },
            onDeleteBookmark = { id ->
                onAction(PlayerAction.DeleteBookmark(id = id))
            },
            onDismiss = {
                onAction(PlayerAction.DismissTranscriptDrawer)
            },
        )
        namedBookmarkPosMs?.let { posMs ->
            AlertDialog(
                onDismissRequest = { namedBookmarkPosMs = null },
                title = {
                    Text(text = stringResource(R.string.add_bookmark_title))
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = formatBookmarkTimestamp(posMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        OutlinedTextField(
                            value = namedBookmarkLabel,
                            onValueChange = { namedBookmarkLabel = it },
                            placeholder = {
                                Text(text = stringResource(R.string.bookmark_label_hint))
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            onAction(
                                PlayerAction.AddBookmark(
                                    positionMs = posMs,
                                    label = namedBookmarkLabel,
                                ),
                            )
                            Toast.makeText(
                                context,
                                context.getString(
                                    R.string.study_strip_bookmark_added,
                                    getStringForTime(posMs),
                                ),
                                Toast.LENGTH_SHORT,
                            ).show()
                            namedBookmarkPosMs = null
                        },
                    ) {
                        Text(text = stringResource(R.string.save))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { namedBookmarkPosMs = null }) {
                        Text(text = stringResource(R.string.cancel))
                    }
                },
            )
        }
        captureBookmarkDialogPosMs?.let { posMs ->
            fun consumeResumeCallback(): () -> Unit {
                val shouldResume = captureDialogWasPlaying
                captureDialogWasPlaying = false
                return {
                    if (shouldResume) {
                        player.play()
                    }
                }
            }
            AlertDialog(
                onDismissRequest = {
                    val resume = consumeResumeCallback()
                    captureBookmarkDialogPosMs = null
                    resume()
                },
                title = {
                    Text(text = stringResource(R.string.capture_frame_bookmark_title))
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = formatBookmarkTimestamp(posMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        OutlinedTextField(
                            value = captureBookmarkLabel,
                            onValueChange = { captureBookmarkLabel = it },
                            placeholder = {
                                Text(text = stringResource(R.string.bookmark_label_hint))
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedButton(
                            onClick = {
                                val resume = consumeResumeCallback()
                                captureBookmarkDialogPosMs = null
                                triggerFrameCapture(
                                    saveBookmark = false,
                                    onCompleted = resume,
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(text = stringResource(R.string.capture_frame_only))
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val label = captureBookmarkLabel
                            val resume = consumeResumeCallback()
                            captureBookmarkDialogPosMs = null
                            triggerFrameCapture(
                                saveBookmark = true,
                                label = label,
                                onCompleted = resume,
                            )
                        },
                    ) {
                        Text(text = stringResource(R.string.capture_frame_and_bookmark))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            val resume = consumeResumeCallback()
                            captureBookmarkDialogPosMs = null
                            resume()
                        },
                    ) {
                        Text(text = stringResource(R.string.cancel))
                    }
                },
            )
        }
        if (volumeAndBrightnessGestureState != null && volumeState != null &&
            brightnessState != null
        ) {
            PlayerVerticalGestureIndicators(
                activeGesture = volumeAndBrightnessGestureState.activeGesture,
                volumePercentage = volumeState.volumePercentage,
                maxVolumePercentage = volumeState.maxVolumePercentage,
                brightnessPercentage = brightnessState.brightnessPercentage,
            )
        }
    }

    if (api?.suppressErrorMessage != true) {
        PlayerErrorDialogs(
            decoderRecoveryState = state.decoderServiceState.recoveryState,
            playbackError = errorState.playbackError,
            hasNextMediaItem = player.hasNextMediaItem(),
            onTryDecoderFallback = { onAction(PlayerAction.TryDecoderFallback) },
            onPlayNextVideo = {
                errorState.dismiss()
                player.seekToNext()
                player.play()
            },
            onExit = {
                errorState.dismiss()
                onAction(PlayerAction.NavigateUp)
            },
        )
    }
}

@OptIn(UnstableApi::class)
@Preview(
    name = "Landscape",
    widthDp = 960,
    heightDp = 540,
)
@Preview(
    name = "Portrait",
    widthDp = 540,
    heightDp = 960,
)
@Composable
private fun MediaPlayerContentPreview() {
    NextPlayerTheme(darkTheme = true) {
        MediaPlayerContent(
            player = rememberPreviewPlayer(),
            state = PlayerUiState(),
            onAction = {},
        )
    }
}
