package dev.anilbeesetti.nextplayer.core.data.repository.fake

import dev.anilbeesetti.nextplayer.core.data.repository.LectureBookmarkRepository
import dev.anilbeesetti.nextplayer.core.model.LectureBookmark
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakeLectureBookmarkRepository : LectureBookmarkRepository {

    private var nextId = 1L
    private val bookmarks = MutableStateFlow<List<LectureBookmark>>(emptyList())

    override fun observeBookmarks(mediaUri: String): Flow<List<LectureBookmark>> =
        bookmarks.map { items ->
            items.filter { it.mediaUri == mediaUri }.sortedBy { it.positionMs }
        }

    override suspend fun getBookmarks(mediaUri: String): List<LectureBookmark> =
        bookmarks.value.filter { it.mediaUri == mediaUri }.sortedBy { it.positionMs }

    override suspend fun addBookmark(
        mediaUri: String,
        positionMs: Long,
        label: String,
    ): LectureBookmark {
        val item = LectureBookmark(
            id = nextId++,
            mediaUri = mediaUri,
            positionMs = positionMs.coerceAtLeast(0L),
            label = label.trim(),
            createdAt = System.currentTimeMillis(),
        )
        bookmarks.value = bookmarks.value + item
        return item
    }

    override suspend fun deleteBookmark(id: Long) {
        bookmarks.value = bookmarks.value.filterNot { it.id == id }
    }
}
