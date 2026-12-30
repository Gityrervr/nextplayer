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

    override suspend fun updateBookmarkLabel(id: Long, label: String) {
        lectureBookmarkDao.updateLabel(
            id = id,
            label = label.trim(),
        )
    }

    override suspend fun importBookmarks(
        mediaUri: String,
        items: List<Pair<Long, String>>,
    ): List<LectureBookmark> {
        if (items.isEmpty()) return emptyList()
        val existingKeys = lectureBookmarkDao.getByMediaUri(mediaUri = mediaUri)
            .map { it.positionMs to it.label.trim() }
            .toMutableSet()
        val now = System.currentTimeMillis()
        val toInsert = mutableListOf<LectureBookmarkEntity>()
        items.forEachIndexed { index, (rawPositionMs, rawLabel) ->
            val positionMs = rawPositionMs.coerceAtLeast(0L)
            val label = rawLabel.trim()
            if (existingKeys.add(positionMs to label)) {
                toInsert.add(
                    LectureBookmarkEntity(
                        mediaUri = mediaUri,
                        positionMs = positionMs,
                        label = label,
                        createdAt = now + index,
                    ),
                )
            }
        }
        if (toInsert.isEmpty()) return emptyList()
        val insertedIds = lectureBookmarkDao.insertAll(bookmarks = toInsert)
        return toInsert.zip(insertedIds).map { (entity, id) ->
            entity.copy(id = id).toModel()
        }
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
