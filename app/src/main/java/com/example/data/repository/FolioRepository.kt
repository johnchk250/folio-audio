package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.ai.CharacterAiRepository
import com.example.data.ai.CharacterSummaryResult
import com.example.data.ai.LocalPlaceholderCharacterAiRepository
import com.example.data.db.BookEntity
import com.example.data.db.BookmarkEntity
import com.example.data.db.CharacterEntity
import com.example.data.db.EventHistoryEntity
import com.example.data.db.FolioDatabase
import com.example.data.db.ListeningStatEntity
import com.example.data.db.TrackEntity
import com.example.data.model.EventType
import com.example.data.model.TranscodeProgress
import com.example.data.model.WebCoverResult
import com.example.data.network.CoverLookupService
import com.example.data.storage.BackupManager
import com.example.data.storage.DirectoryIndexer
import com.example.data.storage.SampleBookGenerator
import com.example.data.storage.ScanSummary
import com.example.data.transcoder.OpusTranscoder
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FolioRepository(context: Context) {
    private val appContext = context.applicationContext
    private val db = FolioDatabase.getDatabase(appContext)
    private val bookDao = db.bookDao()
    private val trackDao = db.trackDao()
    private val bookmarkDao = db.bookmarkDao()
    private val characterDao = db.characterDao()
    private val eventHistoryDao = db.eventHistoryDao()
    private val listeningStatDao = db.listeningStatDao()

    private val indexer = DirectoryIndexer(appContext, bookDao, trackDao)
    private val backupManager = BackupManager(
        appContext, bookDao, bookmarkDao, characterDao, eventHistoryDao, listeningStatDao
    )
    private val coverLookupService = CoverLookupService(appContext)
    private val sampleGenerator = SampleBookGenerator(appContext)
    private val opusTranscoder = OpusTranscoder(appContext, bookDao, trackDao)
    private val aiRepository: CharacterAiRepository = LocalPlaceholderCharacterAiRepository()

    val allBooks: Flow<List<BookEntity>> = bookDao.observeAllBooks()
    val queuedBooks: Flow<List<BookEntity>> = bookDao.observeQueuedBooks()
    val listeningStats: Flow<List<ListeningStatEntity>> = listeningStatDao.observeStats()

    fun observeBook(bookId: String): Flow<BookEntity?> = bookDao.observeBook(bookId)
    fun observeTracks(bookId: String): Flow<List<TrackEntity>> = trackDao.observeTracksForBook(bookId)
    fun observeBookmarks(bookId: String): Flow<List<BookmarkEntity>> = bookmarkDao.observeBookmarks(bookId)
    fun observeCharacters(bookId: String): Flow<List<CharacterEntity>> = characterDao.observeCharacters(bookId)
    fun observeEvents(bookId: String): Flow<List<EventHistoryEntity>> = eventHistoryDao.observeEventsForBook(bookId)

    suspend fun getBookOnce(bookId: String): BookEntity? = bookDao.getBookById(bookId)
    suspend fun getAllBooksOnce(): List<BookEntity> = bookDao.getAllBooksOnce()
    suspend fun getTracksOnce(bookId: String): List<TrackEntity> = trackDao.getTracksForBookOnce(bookId)

    suspend fun scanRoots(rootUris: List<String>): ScanSummary = indexer.scanRoots(rootUris)

    suspend fun createSampleRootFolder(): String = sampleGenerator.createSampleRootFolder()

    suspend fun updateProgress(
        bookId: String,
        trackIndex: Int,
        trackPositionMs: Long,
        totalElapsedMs: Long,
        totalDurationMs: Long
    ) {
        val status = when {
            totalDurationMs > 0 && totalElapsedMs >= (totalDurationMs - 5_000L) -> "FINISHED"
            totalElapsedMs > 1_000L || trackIndex > 0 -> "STARTED"
            else -> "NEW"
        }
        bookDao.updatePlaybackProgress(
            bookId = bookId,
            trackIndex = trackIndex,
            positionMs = trackPositionMs,
            totalElapsedMs = totalElapsedMs.coerceIn(0L, totalDurationMs.coerceAtLeast(1L)),
            status = status,
            lastPlayedAt = System.currentTimeMillis()
        )
    }

    suspend fun markBookStatus(bookId: String, status: String) {
        bookDao.updateStatus(bookId, status)
    }

    suspend fun toggleQueue(book: BookEntity) {
        if (book.queueOrder >= 0) {
            bookDao.updateQueueOrder(book.bookId, -1)
        } else {
            val nextOrder = bookDao.getMaxQueueOrder() + 1
            bookDao.updateQueueOrder(book.bookId, nextOrder)
        }
    }

    suspend fun removeFromQueue(bookId: String) {
        bookDao.updateQueueOrder(bookId, -1)
    }

    suspend fun moveQueueItem(orderedBookIds: List<String>) {
        orderedBookIds.forEachIndexed { idx, id ->
            bookDao.updateQueueOrder(id, idx)
        }
    }

    suspend fun addBookmark(
        bookId: String,
        trackIndex: Int,
        trackTitle: String,
        positionMs: Long,
        totalBookPositionMs: Long,
        note: String
    ) {
        bookmarkDao.insertBookmark(
            BookmarkEntity(
                bookId = bookId,
                trackIndex = trackIndex,
                trackTitle = trackTitle,
                positionMs = positionMs,
                totalBookPositionMs = totalBookPositionMs,
                note = note.trim().ifBlank { "Bookmark at $trackTitle" }
            )
        )
    }

    suspend fun deleteBookmark(id: Long) = bookmarkDao.deleteBookmark(id)

    suspend fun saveCharacter(character: CharacterEntity) {
        characterDao.upsertCharacter(character.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteCharacter(id: Long) = characterDao.deleteCharacter(id)

    suspend fun generateCharacterAiSummary(
        bookTitle: String,
        author: String,
        character: CharacterEntity,
        allCharacters: List<CharacterEntity>
    ): CharacterSummaryResult {
        val result = aiRepository.generateCharacterSummary(bookTitle, author, character, allCharacters)
        characterDao.updateAiSummary(character.id, result.summary, System.currentTimeMillis())
        return result
    }

    suspend fun logEvent(
        bookId: String,
        type: EventType,
        fromTrack: Int,
        fromPosMs: Long,
        toTrack: Int,
        toPosMs: Long,
        description: String
    ) {
        eventHistoryDao.insertEvent(
            EventHistoryEntity(
                bookId = bookId,
                eventType = type.name,
                fromTrackIndex = fromTrack,
                fromPositionMs = fromPosMs,
                toTrackIndex = toTrack,
                toPositionMs = toPosMs,
                description = description
            )
        )
    }

    suspend fun clearEvents(bookId: String) = eventHistoryDao.clearEventsForBook(bookId)

    suspend fun recordListeningDelta(deltaMs: Long, incrementSession: Boolean = false) {
        if (deltaMs <= 0L && !incrementSession) return
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val existing = listeningStatDao.getStatForDate(today)
        val updated = ListeningStatEntity(
            dateKey = today,
            listenedMs = (existing?.listenedMs ?: 0L) + deltaMs.coerceAtLeast(0L),
            sessionsCount = (existing?.sessionsCount ?: 0) + if (incrementSession) 1 else 0
        )
        listeningStatDao.upsertStat(updated)
    }

    suspend fun searchWebCovers(query: String): Result<List<WebCoverResult>> =
        coverLookupService.searchCovers(query)

    suspend fun applyWebCover(bookId: String, cover: WebCoverResult, updateAuthorTitle: Boolean): Result<String> {
        val dl = coverLookupService.downloadCoverForBook(bookId, cover.artworkUrl)
        dl.onSuccess { localPath ->
            bookDao.updateCover(bookId, localPath)
            if (updateAuthorTitle) {
                bookDao.updateBookMetadata(bookId, cover.title, cover.author)
            }
        }
        return dl
    }

    fun transcodeBookToOpus(bookId: String, bookTitle: String): Flow<TranscodeProgress> =
        opusTranscoder.transcodeBook(bookId, bookTitle)

    suspend fun exportBackup(uri: Uri): Result<String> = backupManager.exportToUri(uri)
    suspend fun importBackup(uri: Uri): Result<String> = backupManager.importFromUri(uri)

    fun getDecoupledDbPath(): String = FolioDatabase.getDecoupledDbFolder(appContext).absolutePath
}
