package dev.anilbeesetti.nextplayer.feature.player.ui

import androidx.compose.runtime.compositionLocalOf
import dev.anilbeesetti.nextplayer.core.model.LectureBookmark
import dev.anilbeesetti.nextplayer.feature.player.service.AbLoopState

val LocalLectureBookmarks = compositionLocalOf<List<LectureBookmark>> { emptyList() }
val LocalAbLoopState = compositionLocalOf { AbLoopState() }
