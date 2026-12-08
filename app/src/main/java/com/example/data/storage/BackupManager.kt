package com.example.data.storage

import android.content.Context
import android.net.Uri
import com.example.data.db.BookDao
import com.example.data.db.BookEntity
import com.example.data.db.BookmarkDao
import com.example.data.db.BookmarkEntity
import com.example.data.db.CharacterDao
import com.example.data.db.CharacterEntity
import com.example.data.db.EventHistoryDao
import com.example.data.db.EventHistoryEntity
import com.example.data.db.ListeningStatDao
import com.example.data.db.ListeningStatEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class BackupManager(
    private val context: Context,
    private val bookDao: BookDao,
    private val bookmarkDao: BookmarkDao,
    private val characterDao: CharacterDao,
    private val eventHistoryDao: EventHistoryDao,
    private val listeningStatDao: ListeningStatDao
) {
    suspend fun exportToUri(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject()
            root.put("format", "folio-audio-backup-v1")
            root.put("exportedAt", System.currentTimeMillis())

            val books = bookDao.getAllBooksOnce()
            val booksArray = JSONArray()
            books.forEach { b ->
                booksArray.put(JSONObject().apply {
                    put("bookId", b.bookId)
                    put("rootUri", b.rootUri)
                    put("folderUri", b.folderUri)
                    put("relativePath", b.relativePath)
                    put("title", b.title)
                    put("author", b.author)
                    put("series", b.series)
                    put("totalDurationMs", b.totalDurationMs)
                    put("currentTrackIndex", b.currentTrackIndex)
                    put("currentTrackPositionMs", b.currentTrackPositionMs)
                    put("totalElapsedMs", b.totalElapsedMs)
                    put("status", b.status)
                    put("isAudioArchived", b.isAudioArchived)
                    put("queueOrder", b.queueOrder)
                    put("dateAdded", b.dateAdded)
                    put("lastPlayedAt", b.lastPlayedAt)
                })
            }
            root.put("books", booksArray)

            val bookmarks = bookmarkDao.getAllBookmarksOnce()
            val bmArray = JSONArray()
            bookmarks.forEach { bm ->
                bmArray.put(JSONObject().apply {
                    put("bookId", bm.bookId)
                    put("trackIndex", bm.trackIndex)
                    put("trackTitle", bm.trackTitle)
                    put("positionMs", bm.positionMs)
                    put("totalBookPositionMs", bm.totalBookPositionMs)
                    put("note", bm.note)
                    put("createdAt", bm.createdAt)
                })
            }
            root.put("bookmarks", bmArray)

            val characters = characterDao.getAllCharactersOnce()
            val charArray = JSONArray()
            characters.forEach { c ->
                charArray.put(JSONObject().apply {
                    put("bookId", c.bookId)
                    put("name", c.name)
                    put("role", c.role)
                    put("notes", c.notes)
                    put("aiSummary", c.aiSummary)
                    put("updatedAt", c.updatedAt)
                })
            }
            root.put("characters", charArray)

            val events = eventHistoryDao.getRecentEventsOnce()
            val evArray = JSONArray()
            events.forEach { e ->
                evArray.put(JSONObject().apply {
                    put("bookId", e.bookId)
                    put("eventType", e.eventType)
                    put("fromTrackIndex", e.fromTrackIndex)
                    put("fromPositionMs", e.fromPositionMs)
                    put("toTrackIndex", e.toTrackIndex)
                    put("toPositionMs", e.toPositionMs)
                    put("description", e.description)
                    put("timestamp", e.timestamp)
                })
            }
            root.put("events", evArray)

            val stats = listeningStatDao.getAllStatsOnce()
            val statsArray = JSONArray()
            stats.forEach { s ->
                statsArray.put(JSONObject().apply {
                    put("dateKey", s.dateKey)
                    put("listenedMs", s.listenedMs)
                    put("sessionsCount", s.sessionsCount)
                })
            }
            root.put("stats", statsArray)

            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(root.toString(2).toByteArray(Charsets.UTF_8))
            } ?: error("Unable to open backup destination")

            "Exported ${books.size} books, ${bookmarks.size} bookmarks, and ${characters.size} character dossiers."
        }
    }

    suspend fun importFromUri(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val content = context.contentResolver.openInputStream(uri)?.use { input ->
                input.bufferedReader().readText()
            } ?: error("Unable to read backup file")

            val root = JSONObject(content)
            val booksArray = root.optJSONArray("books") ?: JSONArray()
            var importedBooks = 0
            for (i in 0 until booksArray.length()) {
                val obj = booksArray.getJSONObject(i)
                val bookId = obj.getString("bookId")
                val existing = bookDao.getBookById(bookId)
                if (existing != null) {
                    bookDao.updatePlaybackProgress(
                        bookId = bookId,
                        trackIndex = obj.optInt("currentTrackIndex", existing.currentTrackIndex),
                        positionMs = obj.optLong("currentTrackPositionMs", existing.currentTrackPositionMs),
                        totalElapsedMs = obj.optLong("totalElapsedMs", existing.totalElapsedMs),
                        status = obj.optString("status", existing.status),
                        lastPlayedAt = obj.optLong("lastPlayedAt", existing.lastPlayedAt)
                    )
                } else {
                    bookDao.upsertBook(
                        BookEntity(
                            bookId = bookId,
                            rootUri = obj.optString("rootUri"),
                            folderUri = obj.optString("folderUri"),
                            relativePath = obj.optString("relativePath"),
                            title = obj.optString("title", "Restored Book"),
                            author = obj.optString("author", "Unknown Author"),
                            series = obj.optString("series", ""),
                            totalDurationMs = obj.optLong("totalDurationMs", 0L),
                            currentTrackIndex = obj.optInt("currentTrackIndex", 0),
                            currentTrackPositionMs = obj.optLong("currentTrackPositionMs", 0L),
                            totalElapsedMs = obj.optLong("totalElapsedMs", 0L),
                            status = obj.optString("status", "NEW"),
                            isAudioArchived = true,
                            queueOrder = obj.optInt("queueOrder", -1),
                            dateAdded = obj.optLong("dateAdded", System.currentTimeMillis()),
                            lastPlayedAt = obj.optLong("lastPlayedAt", 0L)
                        )
                    )
                }
                importedBooks++
            }

            val bmArray = root.optJSONArray("bookmarks") ?: JSONArray()
            for (i in 0 until bmArray.length()) {
                val obj = bmArray.getJSONObject(i)
                bookmarkDao.insertBookmark(
                    BookmarkEntity(
                        bookId = obj.getString("bookId"),
                        trackIndex = obj.optInt("trackIndex", 0),
                        trackTitle = obj.optString("trackTitle", "Chapter"),
                        positionMs = obj.optLong("positionMs", 0L),
                        totalBookPositionMs = obj.optLong("totalBookPositionMs", 0L),
                        note = obj.optString("note", ""),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                    )
                )
            }

            val charArray = root.optJSONArray("characters") ?: JSONArray()
            for (i in 0 until charArray.length()) {
                val obj = charArray.getJSONObject(i)
                characterDao.upsertCharacter(
                    CharacterEntity(
                        bookId = obj.getString("bookId"),
                        name = obj.getString("name"),
                        role = obj.optString("role", ""),
                        notes = obj.optString("notes", ""),
                        aiSummary = obj.optString("aiSummary", ""),
                        updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
            }

            val statsArray = root.optJSONArray("stats") ?: JSONArray()
            for (i in 0 until statsArray.length()) {
                val obj = statsArray.getJSONObject(i)
                listeningStatDao.upsertStat(
                    ListeningStatEntity(
                        dateKey = obj.getString("dateKey"),
                        listenedMs = obj.optLong("listenedMs", 0L),
                        sessionsCount = obj.optInt("sessionsCount", 1)
                    )
                )
            }

            val evArray = root.optJSONArray("events") ?: JSONArray()
            for (i in 0 until evArray.length()) {
                val obj = evArray.getJSONObject(i)
                eventHistoryDao.insertEvent(
                    EventHistoryEntity(
                        bookId = obj.getString("bookId"),
                        eventType = obj.optString("eventType", "PLAY"),
                        fromTrackIndex = obj.optInt("fromTrackIndex", 0),
                        fromPositionMs = obj.optLong("fromPositionMs", 0L),
                        toTrackIndex = obj.optInt("toTrackIndex", 0),
                        toPositionMs = obj.optLong("toPositionMs", 0L),
                        description = obj.optString("description", "Restored event"),
                        timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                    )
                )
            }

            "Restored $importedBooks books, ${bmArray.length()} bookmarks, and ${charArray.length()} character entries."
        }
    }
}
