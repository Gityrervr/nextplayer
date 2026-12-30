package dev.anilbeesetti.nextplayer.feature.player

import androidx.lifecycle.viewModelScope
import dev.anilbeesetti.nextplayer.core.data.repository.fake.FakeLectureBookmarkRepository
import dev.anilbeesetti.nextplayer.core.data.repository.fake.FakeMediaRepository
import dev.anilbeesetti.nextplayer.core.data.repository.fake.FakePreferencesRepository
import dev.anilbeesetti.nextplayer.core.domain.GetSortedPlaylistUseCase
import dev.anilbeesetti.nextplayer.core.domain.GetSortedVideosUseCase
import dev.anilbeesetti.nextplayer.feature.player.model.DecoderServiceState
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PlayerViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val preferences = FakePreferencesRepository()
    private lateinit var viewModel: PlayerViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher = dispatcher)
        val mediaRepository = FakeMediaRepository()
        viewModel = PlayerViewModel(
            mediaRepository = mediaRepository,
            preferencesRepository = preferences,
            getSortedPlaylistUseCase = GetSortedPlaylistUseCase(
                getSortedVideosUseCase = GetSortedVideosUseCase(
                    mediaRepository = mediaRepository,
                    preferencesRepository = preferences,
                    defaultDispatcher = dispatcher,
                ),
                preferencesRepository = preferences,
                context = RuntimeEnvironment.getApplication(),
                defaultDispatcher = dispatcher,
            ),
            lectureBookmarkRepository = FakeLectureBookmarkRepository(),
            output = PlayerViewModel.Output(
                navigateUp = {},
                selectSubtitle = {},
                selectAudio = {},
                playInBackground = {},
                setVideoDecoderMode = {},
                setAudioDecoderMode = {},
                tryDecoderFallback = {},
            ),
        )
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun `preference and decoder updates preserve paused playback without a state subscriber`() =
        runTest(context = dispatcher) {
            viewModel.onAction(PlayerAction.UpdatePlayWhenReady(playWhenReady = false))
            assertFalse(viewModel.state.value.playWhenReady)
            val decoderState = DecoderServiceState(videoMode = DecoderMode.SOFTWARE)
            viewModel.onAction(PlayerAction.UpdateDecoderServiceState(state = decoderState))

            preferences.updatePlayerPreferences { it.copy(playerBrightness = 0.4f) }
            runCurrent()

            assertFalse(viewModel.state.value.playWhenReady)
            assertEquals(
                0.4f,
                viewModel.state.value.playerPreferences.playerBrightness,
            )
            assertEquals(
                decoderState,
                viewModel.state.value.decoderServiceState,
            )

            viewModel.onAction(PlayerAction.UpdatePlayWhenReady(playWhenReady = true))
            assertTrue(viewModel.state.value.playWhenReady)
            assertEquals(
                0.4f,
                viewModel.state.value.playerPreferences.playerBrightness,
            )
        }

    @Test
    fun `subtitle offset update is saved to preferences`() = runTest(context = dispatcher) {
        viewModel.onAction(PlayerAction.UpdateSubtitleOffset(y = -0.4f))
        runCurrent()

        assertEquals(
            -0.4f,
            viewModel.state.value.playerPreferences.subtitleOffsetY,
        )
    }

    @Test
    fun `queued toggles use latest preferences and preserve playback state`() =
        runTest(context = dispatcher) {
            preferences.updatePlayerPreferences { it.copy(showRemainingTime = false) }
            viewModel.onAction(PlayerAction.UpdatePlayWhenReady(playWhenReady = false))
            viewModel.onAction(action = PlayerAction.ToggleTimeDisplay)
            viewModel.onAction(PlayerAction.UpdatePlayerBrightness(value = 0.7f))
            viewModel.onAction(action = PlayerAction.ToggleTimeDisplay)
            runCurrent()

            assertFalse(viewModel.state.value.playerPreferences.showRemainingTime)
            assertEquals(
                0.7f,
                viewModel.state.value.playerPreferences.playerBrightness,
            )
            assertFalse(viewModel.state.value.playWhenReady)

            viewModel.onAction(action = PlayerAction.ToggleTimeDisplay)
            runCurrent()
            assertTrue(viewModel.state.value.playerPreferences.showRemainingTime)
        }

    @Test
    fun `floating controls visibility toggle persists to preferences`() =
        runTest(context = dispatcher) {
            assertTrue(viewModel.state.value.playerPreferences.showFloatingControls)

            viewModel.onAction(PlayerAction.SetFloatingControlsVisible(visible = false))
            runCurrent()
            assertFalse(viewModel.state.value.playerPreferences.showFloatingControls)

            viewModel.onAction(PlayerAction.ToggleFloatingControls)
            runCurrent()
            assertTrue(viewModel.state.value.playerPreferences.showFloatingControls)
        }

    @Test
    fun `bookmarks support add rename deduplicated import and delete`() =
        runTest(context = dispatcher) {
            val uri = "content://media/external/video/42"
            viewModel.onAction(PlayerAction.UpdateCurrentMediaUri(uri = uri))
            runCurrent()

            viewModel.onAction(
                PlayerAction.AddBookmark(
                    positionMs = 15_000L,
                    label = "",
                ),
            )
            runCurrent()
            assertEquals(
                1,
                viewModel.state.value.bookmarks.size,
            )
            val createdId = viewModel.state.value.bookmarks.single().id

            viewModel.onAction(
                PlayerAction.RenameBookmark(
                    id = createdId,
                    label = "  Theorem 1  ",
                ),
            )
            runCurrent()
            assertEquals(
                "Theorem 1",
                viewModel.state.value.bookmarks.single().label,
            )

            var importedCount = -1
            viewModel.onAction(
                PlayerAction.ImportBookmarks(
                    entries = listOf(
                        15_000L to "Theorem 1",
                        65_000L to "Proof",
                        65_000L to "Proof",
                    ),
                    onComplete = { importedCount = it },
                ),
            )
            runCurrent()
            assertEquals(
                1,
                importedCount,
            )
            assertEquals(
                2,
                viewModel.state.value.bookmarks.size,
            )

            viewModel.onAction(PlayerAction.DeleteBookmark(id = createdId))
            runCurrent()
            assertEquals(
                1,
                viewModel.state.value.bookmarks.size,
            )
            assertEquals(
                "Proof",
                viewModel.state.value.bookmarks.single().label,
            )
        }

    @Test
    fun `transcript bookmark import dialog state and SAF outputs survive viewmodel actions`() =
        runTest(context = dispatcher) {
            var pickedFile = false
            var exportedJson: Pair<String, String>? = null
            var exportedMd: Pair<String, String>? = null
            viewModel.output = viewModel.output.copy(
                pickBookmarkImportFile = { pickedFile = true },
                exportBookmarksJsonFile = { name, body -> exportedJson = name to body },
                exportBookmarksMarkdownFile = { name, body -> exportedMd = name to body },
            )

            viewModel.onAction(PlayerAction.SelectTranscriptTab(tab = 1))
            viewModel.onAction(
                PlayerAction.SetShowBookmarkImportDialog(
                    show = true,
                    resetDraft = true,
                ),
            )
            viewModel.onAction(PlayerAction.SetBookmarkImportDraft(draft = "05:30 Intro"))
            viewModel.onAction(PlayerAction.PickBookmarkImportFile)
            viewModel.onAction(
                PlayerAction.ExportBookmarksJsonFile(
                    suggestedFileName = "lec_bookmarks.json",
                    content = "{}",
                ),
            )
            viewModel.onAction(
                PlayerAction.ExportBookmarksMarkdownFile(
                    suggestedFileName = "lec_bookmarks.md",
                    content = "# Bookmarks",
                ),
            )

            assertEquals(
                1,
                viewModel.state.value.selectedTranscriptTab,
            )
            assertTrue(viewModel.state.value.showBookmarkImportDialog)
            assertEquals(
                "05:30 Intro",
                viewModel.state.value.bookmarkImportDraft,
            )
            assertTrue(pickedFile)
            assertEquals(
                "lec_bookmarks.json" to "{}",
                exportedJson,
            )
            assertEquals(
                "lec_bookmarks.md" to "# Bookmarks",
                exportedMd,
            )
        }
}
