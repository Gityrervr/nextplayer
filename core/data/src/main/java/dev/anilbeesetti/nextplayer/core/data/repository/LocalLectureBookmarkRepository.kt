package dev.anilbeesetti.nextplayer.core.data.repository

import dev.anilbeesetti.nextplayer.core.database.dao.LectureBookmarkDao
import dev.anilbeesetti.nextplayer.core.database.entities.LectureBookmarkEntity
import dev.anilbeesetti.nextplayer.core.model.LectureBookmark
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.koin.core.annotation.Single

@Single
class LocalLectureBookmarkRepository(private val lectureBookmarkDao: LectureBookmarkDao) :
    LectureBookmarkRepository {

    override fun observeBookmarks(mediaUri: String): Flow<List<LectureBookmark>> =
        lectureBookmarkDao.observeByMediaUri(mediaUri = mediaUri).map { entities ->
            entities.map { it.toModel() }
        }

    override suspend fun getBookmarks(mediaUri: String): List<LectureBookmark> =
        lectureBookmarkDao.getByMediaUri(mediaUri = mediaUri).map { it.toModel() }

    override suspend fun addBookmark(
        mediaUri: String,
        positionMs: Long,
        label: String,
    ): LectureBookmark {
        val createdAt = System.currentTimeMillis()
        val entity = LectureBookmarkEntity(
            mediaUri = mediaUri,
            positionMs = positionMs.coerceAtLeast(0L),
            label = label.trim(),
            createdAt = createdAt,
        )
        val id = lectureBookmarkDao.insert(bookmark = entity)
        return entity.copy(id = id).toModel()
    }

    override suspend fun deleteBookmark(id: Long) {
        lectureBookmarkDao.deleteById(id = id)
    }

    private fun LectureBookmarkEntity.toModel() = LectureBookmark(
        id = id,
        mediaUri = mediaUri,
        positionMs = positionMs,
        label = label,
        createdAt = createdAt,
    )
}
