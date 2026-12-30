package dev.anilbeesetti.nextplayer.core.model

import kotlinx.serialization.Serializable

@Serializable
data class LectureBookmark(
    val id: Long = 0,
    val mediaUri: String,
    val positionMs: Long,
    val label: String = "",
    val createdAt: Long = 0L,
)
