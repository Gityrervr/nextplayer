package dev.anilbeesetti.nextplayer.feature.player

import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.lifecycle.viewModelScope
import dev.anilbeesetti.nextplayer.core.data.repository.LectureBookmarkRepository
import dev.anilbeesetti.nextplayer.core.data.repository.MediaRepository
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.domain.GetSortedPlaylistUseCase
import dev.anilbeesetti.nextplayer.core.model.LectureBookmark
import dev.anilbeesetti.nextplayer.core.model.LoopMode
import dev.anilbeesetti.nextplayer.core.model.PlayerPreferences
import dev.anilbeesetti.nextplayer.core.model.Video
import dev.anilbeesetti.nextplayer.core.model.VideoContentScale
import dev.anilbeesetti.nextplayer.core.ui.base.MviViewModel
import dev.anilbeesetti.nextplayer.feature.player.model.DecoderServiceState
import dev.anilbeesetti.nextplayer.feature.player.service.AbLoopState
import dev.anilbeesetti.nextplayer.feature.player.service.SkipSilencePreset
import dev.anilbeesetti.nextplayer.feature.player.service.withSkipSilencePreset
import dev.anilbeesetti.nextplayer.feature.player.state.SubtitleOptionsEvent
import dev.anilbeesetti.nextplayer.feature.player.state.VideoZoomEvent
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.annotation.InjectedParam
import org.koin.core.annotation.KoinViewModel

@KoinViewModel
class PlayerViewModel(
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val getSortedPlaylistUseCase: GetSortedPlaylistUseCase,
    private val lectureBookmarkRepository: LectureBookmarkRepository,
    @InjectedParam internal var output: Output,
) : MviViewModel<PlayerUiState, PlayerAction>() {

    data class Output(
        val navigateUp: () -> Unit,
        val selectSubtitle: () -> Unit,
        val selectAudio: () -> Unit,
        val playInBackground: () -> Unit,
        val setVideoDecoderMode: (DecoderMode) -> Unit,
        val setAudioDecoderMode: (DecoderMode) -> Unit,
        val tryDecoderFallback: () -> Unit,
        val setAbRepeat: (aMs: Long?, bMs: Long?, clear: Boolean) -> Unit = { _, _, _ -> },
        val stepFrame: (dir: Int) -> Unit = {},
        val applySkipSilencePreset: (SkipSilencePreset) -> Unit = {},
        val pickBookmarkImportFile: () -> Unit = {},
        val exportBookmarksJsonFile: (suggestedFileName: String, content: String) -> Unit =
            { _, _ -> },
        val exportBookmarksMarkdownFile: (suggestedFileName: String, content: String) -> Unit =
            { _, _ -> },
    )

    private var bookmarksJob: Job? = null

    private val stateInternal = MutableStateFlow(
        value = PlayerUiState(
            playerPreferences = preferencesRepository.playerPreferences.value,
        ),
    )
    override val state: StateFlow<PlayerUiState> = stateInternal.asStateFlow()

    init {
        viewModelScope.launch {
            preferencesRepository.playerPreferences.collect { prefs ->
                stateInternal.update { it.copy(playerPreferences = prefs) }
            }
        }
    }

    override fun onAction(action: PlayerAction) {
        when (action) {
            is PlayerAction.NavigateUp -> output.navigateUp()

            is PlayerAction.SelectSubtitle -> output.selectSubtitle()

            is PlayerAction.SelectAudio -> output.selectAudio()

            is PlayerAction.PlayInBackground -> output.playInBackground()

            is PlayerAction.SetVideoDecoderMode -> output.setVideoDecoderMode(action.mode)

            is PlayerAction.SetAudioDecoderMode -> output.setAudioDecoderMode(action.mode)

            is PlayerAction.TryDecoderFallback -> output.tryDecoderFallback()

            is PlayerAction.UpdateDecoderServiceState -> stateInternal.update {
                it.copy(decoderServiceState = action.state)
            }

            is PlayerAction.UpdatePlayWhenReady -> stateInternal.update {
                it.copy(playWhenReady = action.playWhenReady)
            }

            is PlayerAction.UpdatePlayerBrightness -> updatePlayerBrightness(action.value)

            is PlayerAction.UpdateSubtitleOffset -> updateSubtitleOffset(action.y)

            is PlayerAction.SetLoopMode -> setLoopMode(action.loopMode)

            is PlayerAction.ToggleTimeDisplay -> toggleTimeDisplay()

            is PlayerAction.OnVideoZoomEvent -> onVideoZoomEvent(action.event)

            is PlayerAction.OnSubtitleOptionEvent -> onSubtitleOptionEvent(action.event)

            is PlayerAction.UpdateSkipSilenceConfig -> updateSkipSilenceConfig(action)

            is PlayerAction.SetFloatingControlsVisible -> setFloatingControlsVisible(action.visible)

            is PlayerAction.ToggleFloatingControls -> toggleFloatingControls()

            is PlayerAction.UpdateSkipSilenceEnabled -> stateInternal.update {
                it.copy(skipSilenceEnabled = action.enabled)
            }

            is PlayerAction.UpdateCurrentMediaUri -> observeBookmarksForUri(action.uri)

            is PlayerAction.AddBookmark -> addBookmark(
                positionMs = action.positionMs,
                label = action.label,
            )

            is PlayerAction.RenameBookmark -> renameBookmark(
                id = action.id,
                label = action.label,
            )

            is PlayerAction.ImportBookmarks -> importBookmarks(
                entries = action.entries,
                onComplete = action.onComplete,
            )

            is PlayerAction.DeleteBookmark -> deleteBookmark(action.id)

            is PlayerAction.SetAbRepeat -> output.setAbRepeat(
                action.aMs,
                action.bMs,
                action.clear,
            )

            is PlayerAction.UpdateAbLoopState -> stateInternal.update {
                it.copy(abLoopState = action.state)
            }

            is PlayerAction.StepFrame -> output.stepFrame(action.dir)

            is PlayerAction.ApplySkipSilencePreset -> applySkipSilencePreset(action.preset)

            is PlayerAction.ToggleTranscriptDrawer -> stateInternal.update {
                it.copy(isTranscriptDrawerOpen = !it.isTranscriptDrawerOpen)
            }

            is PlayerAction.DismissTranscriptDrawer -> stateInternal.update {
                it.copy(isTranscriptDrawerOpen = false)
            }

            is PlayerAction.SelectTranscriptTab -> stateInternal.update {
                it.copy(selectedTranscriptTab = action.tab)
            }

            is PlayerAction.SetShowBookmarkImportDialog -> stateInternal.update {
                it.copy(
                    showBookmarkImportDialog = action.show,
                    bookmarkImportDraft = if (action.resetDraft) "" else it.bookmarkImportDraft,
                )
            }

            is PlayerAction.SetBookmarkImportDraft -> stateInternal.update {
                it.copy(bookmarkImportDraft = action.draft)
            }

            is PlayerAction.PickBookmarkImportFile -> output.pickBookmarkImportFile()

            is PlayerAction.ExportBookmarksJsonFile -> output.exportBookmarksJsonFile(
                action.suggestedFileName,
                action.content,
            )

            is PlayerAction.ExportBookmarksMarkdownFile -> output.exportBookmarksMarkdownFile(
                action.suggestedFileName,
                action.content,
            )
        }
    }

    suspend fun getPlaylistFromUri(uri: Uri): List<Video> = getSortedPlaylistUseCase.invoke(uri)

    private fun updateVideoZoom(uri: String, zoom: Float) {
        viewModelScope.launch {
            mediaRepository.updateMediumZoom(
                uri = uri,
                zoom = zoom,
            )
        }
    }

    private fun updatePlayerBrightness(value: Float) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences { it.copy(playerBrightness = value) }
        }
    }

    private fun updateSubtitleOffset(y: Float) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences { it.copy(subtitleOffsetY = y) }
        }
    }

    private fun updateVideoContentScale(contentScale: VideoContentScale) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(playerVideoZoom = contentScale)
            }
        }
    }

    private fun setLoopMode(loopMode: LoopMode) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences { it.copy(loopMode = loopMode) }
        }
    }

    private fun toggleTimeDisplay() {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(showRemainingTime = !it.showRemainingTime)
            }
        }
    }

    private fun onVideoZoomEvent(event: VideoZoomEvent) {
        when (event) {
            is VideoZoomEvent.ContentScaleChanged -> {
                updateVideoContentScale(event.contentScale)
            }

            is VideoZoomEvent.ZoomChanged -> {
                updateVideoZoom(
                    event.mediaItem.mediaId,
                    event.zoom,
                )
            }
        }
    }

    private fun onSubtitleOptionEvent(event: SubtitleOptionsEvent) {
        when (event) {
            is SubtitleOptionsEvent.DelayChanged -> {
                updateSubtitleDelay(
                    event.mediaItem.mediaId,
                    event.delay,
                )
            }

            is SubtitleOptionsEvent.SpeedChanged -> {
                updateSubtitleSpeed(
                    event.mediaItem.mediaId,
                    event.speed,
                )
            }
        }
    }

    private fun updateSubtitleDelay(uri: String, delay: Long) {
        viewModelScope.launch {
            mediaRepository.updateSubtitleDelay(
                uri = uri,
                delay = delay,
            )
        }
    }

    private fun updateSubtitleSpeed(uri: String, speed: Float) {
        viewModelScope.launch {
            mediaRepository.updateSubtitleSpeed(
                uri = uri,
                speed = speed,
            )
        }
    }

    private fun updateSkipSilenceConfig(action: PlayerAction.UpdateSkipSilenceConfig) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences { prefs ->
                prefs.copy(
                    skipSilenceThreshold = action.threshold ?: prefs.skipSilenceThreshold,
                    skipSilenceSpeed = action.silenceSpeed ?: prefs.skipSilenceSpeed,
                    skipSilenceMarginBeforeMs =
                        action.marginBeforeMs ?: prefs.skipSilenceMarginBeforeMs,
                    skipSilenceMarginAfterMs =
                        action.marginAfterMs ?: prefs.skipSilenceMarginAfterMs,
                    skipSilenceDirectSkipEnabled =
                        action.directSkipEnabled ?: prefs.skipSilenceDirectSkipEnabled,
                    skipSilenceMinGapForDirectSkipMs =
                        action.minGapForDirectSkipMs ?: prefs.skipSilenceMinGapForDirectSkipMs,
                )
            }
        }
    }

    private fun setFloatingControlsVisible(visible: Boolean) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(showFloatingControls = visible)
            }
        }
    }

    private fun toggleFloatingControls() {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(showFloatingControls = !it.showFloatingControls)
            }
        }
    }

    private fun observeBookmarksForUri(uri: String?) {
        if (stateInternal.value.currentMediaUri == uri && bookmarksJob != null) return
        bookmarksJob?.cancel()
        stateInternal.update {
            it.copy(
                currentMediaUri = uri,
                bookmarks = if (uri == null) emptyList() else it.bookmarks,
            )
        }
        if (uri.isNullOrBlank()) {
            bookmarksJob = null
            return
        }
        bookmarksJob = viewModelScope.launch {
            lectureBookmarkRepository.observeBookmarks(mediaUri = uri).collect { list ->
                stateInternal.update { it.copy(bookmarks = list) }
            }
        }
    }

    private fun addBookmark(positionMs: Long, label: String) {
        val uri = stateInternal.value.currentMediaUri ?: return
        viewModelScope.launch {
            lectureBookmarkRepository.addBookmark(
                mediaUri = uri,
                positionMs = positionMs,
                label = label,
            )
        }
    }

    private fun renameBookmark(id: Long, label: String) {
        viewModelScope.launch {
            lectureBookmarkRepository.updateBookmarkLabel(
                id = id,
                label = label,
            )
        }
    }

    private fun importBookmarks(entries: List<Pair<Long, String>>, onComplete: (Int) -> Unit) {
        val uri = stateInternal.value.currentMediaUri
        if (uri == null || entries.isEmpty()) {
            onComplete(0)
            return
        }
        viewModelScope.launch {
            val imported = lectureBookmarkRepository.importBookmarks(
                mediaUri = uri,
                items = entries,
            )
            onComplete(imported.size)
        }
    }

    private fun deleteBookmark(id: Long) {
        viewModelScope.launch {
            lectureBookmarkRepository.deleteBookmark(id = id)
        }
    }

    private fun applySkipSilencePreset(preset: SkipSilencePreset) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences { prefs ->
                prefs.withSkipSilencePreset(preset = preset)
            }
        }
        output.applySkipSilencePreset(preset)
    }
}

@Stable
data class PlayerUiState(
    val playerPreferences: PlayerPreferences = PlayerPreferences(),
    val playWhenReady: Boolean = true,
    val decoderServiceState: DecoderServiceState = DecoderServiceState(),
    val currentMediaUri: String? = null,
    val bookmarks: List<LectureBookmark> = emptyList(),
    val abLoopState: AbLoopState = AbLoopState(),
    val isTranscriptDrawerOpen: Boolean = false,
    val selectedTranscriptTab: Int = 0,
    val showBookmarkImportDialog: Boolean = false,
    val bookmarkImportDraft: String = "",
    val skipSilenceEnabled: Boolean? = null,
)

sealed interface PlayerAction {
    data object NavigateUp : PlayerAction
    data object SelectSubtitle : PlayerAction
    data object SelectAudio : PlayerAction
    data object PlayInBackground : PlayerAction
    data class SetVideoDecoderMode(val mode: DecoderMode) : PlayerAction
    data class SetAudioDecoderMode(val mode: DecoderMode) : PlayerAction
    data object TryDecoderFallback : PlayerAction
    data class UpdateDecoderServiceState(val state: DecoderServiceState) : PlayerAction
    data class UpdatePlayWhenReady(val playWhenReady: Boolean) : PlayerAction
    data class UpdatePlayerBrightness(val value: Float) : PlayerAction
    data class UpdateSubtitleOffset(val y: Float) : PlayerAction
    data class SetLoopMode(val loopMode: LoopMode) : PlayerAction
    data object ToggleTimeDisplay : PlayerAction
    data class OnVideoZoomEvent(val event: VideoZoomEvent) : PlayerAction
    data class OnSubtitleOptionEvent(val event: SubtitleOptionsEvent) : PlayerAction
    data class UpdateSkipSilenceConfig(
        val threshold: Float? = null,
        val silenceSpeed: Float? = null,
        val marginBeforeMs: Int? = null,
        val marginAfterMs: Int? = null,
        val directSkipEnabled: Boolean? = null,
        val minGapForDirectSkipMs: Long? = null,
    ) : PlayerAction

    data class SetFloatingControlsVisible(val visible: Boolean) : PlayerAction
    data object ToggleFloatingControls : PlayerAction
    data class UpdateSkipSilenceEnabled(val enabled: Boolean) : PlayerAction
    data class UpdateCurrentMediaUri(val uri: String?) : PlayerAction
    data class AddBookmark(val positionMs: Long, val label: String = "") : PlayerAction
    data class RenameBookmark(val id: Long, val label: String) : PlayerAction
    data class ImportBookmarks(
        val entries: List<Pair<Long, String>>,
        val onComplete: (Int) -> Unit = {},
    ) : PlayerAction

    data class DeleteBookmark(val id: Long) : PlayerAction
    data class SetAbRepeat(
        val aMs: Long? = null,
        val bMs: Long? = null,
        val clear: Boolean = false,
    ) : PlayerAction

    data class UpdateAbLoopState(val state: AbLoopState) : PlayerAction
    data class StepFrame(val dir: Int) : PlayerAction
    data class ApplySkipSilencePreset(val preset: SkipSilencePreset) : PlayerAction
    data object ToggleTranscriptDrawer : PlayerAction
    data object DismissTranscriptDrawer : PlayerAction
    data class SelectTranscriptTab(val tab: Int) : PlayerAction
    data class SetShowBookmarkImportDialog(
        val show: Boolean,
        val resetDraft: Boolean = false,
    ) : PlayerAction

    data class SetBookmarkImportDraft(val draft: String) : PlayerAction
    data object PickBookmarkImportFile : PlayerAction
    data class ExportBookmarksJsonFile(
        val suggestedFileName: String,
        val content: String,
    ) : PlayerAction

    data class ExportBookmarksMarkdownFile(
        val suggestedFileName: String,
        val content: String,
    ) : PlayerAction
}
