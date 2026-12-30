package dev.anilbeesetti.nextplayer.core.data.repository

import dev.anilbeesetti.nextplayer.core.model.LectureBookmark
import kotlinx.coroutines.flow.Flow

interface LectureBookmarkRepository {

    fun observeBookmarks(mediaUri: String): Flow<List<LectureBookmark>>

    suspend fun getBookmarks(mediaUri: String): List<LectureBookmark>

    suspend fun addBookmark(
        mediaUri: String,
        positionMs: Long,
        label: String = "",
    ): LectureBookmark

    suspend fun updateBookmarkLabel(id: Long, label: String)

    suspend fun importBookmarks(
        mediaUri: String,
        items: List<Pair<Long, String>>,
    ): List<LectureBookmark>

    suspend fun deleteBookmark(id: Long)
}
