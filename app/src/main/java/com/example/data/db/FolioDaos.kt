package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY lastPlayedAt DESC, dateAdded DESC")
    fun observeAllBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE queueOrder >= 0 ORDER BY queueOrder ASC")
    fun observeQueuedBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE bookId = :bookId")
    fun observeBook(bookId: String): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE bookId = :bookId")
    suspend fun getBookById(bookId: String): BookEntity?

    @Query("SELECT * FROM books")
    suspend fun getAllBooksOnce(): List<BookEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBook(book: BookEntity)

    @Update
    suspend fun updateBook(book: BookEntity)

    @Query(
        """
        UPDATE books SET 
            currentTrackIndex = :trackIndex,
            currentTrackPositionMs = :positionMs,
            totalElapsedMs = :totalElapsedMs,
            status = :status,
            lastPlayedAt = :lastPlayedAt
        WHERE bookId = :bookId
        """
    )
    suspend fun updatePlaybackProgress(
        bookId: String,
        trackIndex: Int,
        positionMs: Long,
        totalElapsedMs: Long,
        status: String,
        lastPlayedAt: Long
    )

    @Query("UPDATE books SET coverPath = :coverPath WHERE bookId = :bookId")
    suspend fun updateCover(bookId: String, coverPath: String)

    @Query("UPDATE books SET title = :title, author = :author WHERE bookId = :bookId")
    suspend fun updateBookMetadata(bookId: String, title: String, author: String)

    @Query("UPDATE books SET queueOrder = :queueOrder WHERE bookId = :bookId")
    suspend fun updateQueueOrder(bookId: String, queueOrder: Int)

    @Query("UPDATE books SET status = :status WHERE bookId = :bookId")
    suspend fun updateStatus(bookId: String, status: String)

    @Query("UPDATE books SET isAudioArchived = :archived WHERE bookId = :bookId")
    suspend fun setAudioArchived(bookId: String, archived: Boolean)

    @Query("UPDATE books SET isOpusTranscoded = :transcoded, totalSizeBytes = :totalSizeBytes WHERE bookId = :bookId")
    suspend fun updateOpusState(bookId: String, transcoded: Boolean, totalSizeBytes: Long)

    @Query("SELECT COALESCE(MAX(queueOrder), -1) FROM books")
    suspend fun getMaxQueueOrder(): Int
}

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks WHERE bookId = :bookId ORDER BY trackOrder ASC")
    fun observeTracksForBook(bookId: String): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE bookId = :bookId ORDER BY trackOrder ASC")
    suspend fun getTracksForBookOnce(bookId: String): List<TrackEntity>

    @Query("DELETE FROM tracks WHERE bookId = :bookId")
    suspend fun deleteTracksForBook(bookId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTracks(tracks: List<TrackEntity>)

    @Update
    suspend fun updateTrack(track: TrackEntity)
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY totalBookPositionMs ASC")
    fun observeBookmarks(bookId: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks")
    suspend fun getAllBookmarksOnce(): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBookmark(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteBookmark(id: Long)
}

@Dao
interface CharacterDao {
    @Query("SELECT * FROM characters WHERE bookId = :bookId ORDER BY name ASC")
    fun observeCharacters(bookId: String): Flow<List<CharacterEntity>>

    @Query("SELECT * FROM characters")
    suspend fun getAllCharactersOnce(): List<CharacterEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCharacter(character: CharacterEntity)

    @Query("UPDATE characters SET aiSummary = :summary, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateAiSummary(id: Long, summary: String, updatedAt: Long)

    @Query("DELETE FROM characters WHERE id = :id")
    suspend fun deleteCharacter(id: Long)
}

@Dao
interface EventHistoryDao {
    @Query("SELECT * FROM event_history WHERE bookId = :bookId ORDER BY timestamp DESC LIMIT 120")
    fun observeEventsForBook(bookId: String): Flow<List<EventHistoryEntity>>

    @Query("SELECT * FROM event_history ORDER BY timestamp DESC LIMIT 300")
    suspend fun getRecentEventsOnce(): List<EventHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: EventHistoryEntity)

    @Query("DELETE FROM event_history WHERE bookId = :bookId")
    suspend fun clearEventsForBook(bookId: String)
}

@Dao
interface ListeningStatDao {
    @Query("SELECT * FROM listening_stats ORDER BY dateKey DESC")
    fun observeStats(): Flow<List<ListeningStatEntity>>

    @Query("SELECT * FROM listening_stats WHERE dateKey = :dateKey")
    suspend fun getStatForDate(dateKey: String): ListeningStatEntity?

    @Query("SELECT * FROM listening_stats")
    suspend fun getAllStatsOnce(): List<ListeningStatEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStat(stat: ListeningStatEntity)
}
