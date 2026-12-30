package dev.anilbeesetti.nextplayer.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import dev.anilbeesetti.nextplayer.core.database.entities.LectureBookmarkEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LectureBookmarkDao {

    @Insert
    suspend fun insert(bookmark: LectureBookmarkEntity): Long

    @Insert
    suspend fun insertAll(bookmarks: List<LectureBookmarkEntity>): List<Long>

    @Query(
        "SELECT * FROM lecture_bookmark WHERE media_uri = :mediaUri " +
            "ORDER BY position_ms ASC, id ASC",
    )
    fun observeByMediaUri(mediaUri: String): Flow<List<LectureBookmarkEntity>>

    @Query(
        "SELECT * FROM lecture_bookmark WHERE media_uri = :mediaUri " +
            "ORDER BY position_ms ASC, id ASC",
    )
    suspend fun getByMediaUri(mediaUri: String): List<LectureBookmarkEntity>

    @Query("UPDATE lecture_bookmark SET label = :label WHERE id = :id")
    suspend fun updateLabel(id: Long, label: String)

    @Query("DELETE FROM lecture_bookmark WHERE id = :id")
    suspend fun deleteById(id: Long)
}
