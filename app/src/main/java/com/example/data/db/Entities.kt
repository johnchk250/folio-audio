package com.example.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val bookId: String,
    val rootUri: String,
    val folderUri: String,
    val relativePath: String,
    val title: String,
    val author: String,
    val series: String = "",
    val coverPath: String? = null,
    val totalDurationMs: Long = 0L,
    val currentTrackIndex: Int = 0,
    val currentTrackPositionMs: Long = 0L,
    val totalElapsedMs: Long = 0L,
    val status: String = "NEW", // NEW, STARTED, FINISHED
    val isAudioArchived: Boolean = false,
    val queueOrder: Int = -1,
    val dateAdded: Long = System.currentTimeMillis(),
    val lastPlayedAt: Long = 0L,
    val trackCount: Int = 0,
    val totalSizeBytes: Long = 0L,
    val isOpusTranscoded: Boolean = false
)

@Entity(
    tableName = "tracks",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["bookId"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("bookId")]
)
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val uriString: String,
    val fileName: String,
    val displayTitle: String,
    val trackOrder: Int,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val mimeType: String = "audio/*"
)

@Entity(
    tableName = "bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["bookId"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("bookId")]
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val trackIndex: Int,
    val trackTitle: String,
    val positionMs: Long,
    val totalBookPositionMs: Long,
    val note: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "characters",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["bookId"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("bookId")]
)
data class CharacterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val name: String,
    val role: String,
    val notes: String,
    val aiSummary: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "event_history",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["bookId"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("bookId")]
)
data class EventHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val eventType: String,
    val fromTrackIndex: Int,
    val fromPositionMs: Long,
    val toTrackIndex: Int,
    val toPositionMs: Long,
    val description: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "listening_stats")
data class ListeningStatEntity(
    @PrimaryKey val dateKey: String, // yyyy-MM-dd
    val listenedMs: Long = 0L,
    val sessionsCount: Int = 0
)
