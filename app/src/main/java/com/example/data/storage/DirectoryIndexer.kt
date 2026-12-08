package com.example.data.storage

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.example.data.db.BookDao
import com.example.data.db.BookEntity
import com.example.data.db.FolioDatabase
import com.example.data.db.TrackDao
import com.example.data.db.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

data class ScanSummary(
    val booksFound: Int,
    val archivedPreserved: Int,
    val nomediaVerifiedCount: Int
)

class DirectoryIndexer(
    private val context: Context,
    private val bookDao: BookDao,
    private val trackDao: TrackDao
) {
    companion object {
        private const val TAG = "DirectoryIndexer"
        private val AUDIO_EXTENSIONS = setOf(
            "mp3", "m4b", "m4a", "opus", "ogg", "wav", "flac", "aac", "oga", "wma"
        )
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
    }

    private val coverCacheDir: File by lazy {
        File(FolioDatabase.getDecoupledDbFolder(context), "covers").apply { mkdirs() }
    }

    suspend fun scanRoots(rootUris: List<String>): ScanSummary = withContext(Dispatchers.IO) {
        val discoveredBookIds = mutableSetOf<String>()
        var nomediaVerified = 0

        for (rootUriStr in rootUris) {
            if (rootUriStr.startsWith("file://") || rootUriStr.startsWith("/")) {
                val rootFile = File(Uri.parse(rootUriStr).path ?: rootUriStr)
                if (rootFile.exists() && rootFile.isDirectory) {
                    if (ensureLocalNoMedia(rootFile)) nomediaVerified++
                    scanLocalDirectory(rootUriStr, rootFile, emptyList(), discoveredBookIds)
                }
            } else {
                val treeUri = Uri.parse(rootUriStr)
                val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
                if (rootDoc != null && rootDoc.exists() && rootDoc.isDirectory) {
                    if (ensureSafNoMedia(rootDoc)) nomediaVerified++
                    scanSafDirectory(rootUriStr, rootDoc, emptyList(), discoveredBookIds)
                }
            }
        }

        // Decoupled state preservation: archive books whose audio files are gone instead of deleting
        val allExisting = bookDao.getAllBooksOnce()
        var archivedCount = 0
        for (existing in allExisting) {
            val isMissing = existing.bookId !in discoveredBookIds
            if (isMissing && !existing.isAudioArchived) {
                bookDao.setAudioArchived(existing.bookId, true)
                archivedCount++
            } else if (!isMissing && existing.isAudioArchived) {
                bookDao.setAudioArchived(existing.bookId, false)
            } else if (existing.isAudioArchived) {
                archivedCount++
            }
        }

        ScanSummary(
            booksFound = discoveredBookIds.size,
            archivedPreserved = archivedCount,
            nomediaVerifiedCount = nomediaVerified
        )
    }

    fun ensureLocalNoMedia(rootDir: File): Boolean {
        return runCatching {
            val noMedia = File(rootDir, ".nomedia")
            if (!noMedia.exists()) noMedia.createNewFile()
            noMedia.exists()
        }.getOrDefault(false)
    }

    fun ensureSafNoMedia(rootDoc: DocumentFile): Boolean {
        return runCatching {
            val existing = rootDoc.findFile(".nomedia")
            if (existing != null && existing.exists()) {
                true
            } else {
                rootDoc.createFile("application/octet-stream", ".nomedia") != null
            }
        }.getOrDefault(false)
    }

    private suspend fun scanLocalDirectory(
        rootUriStr: String,
        dir: File,
        segments: List<String>,
        discoveredIds: MutableSet<String>
    ) {
        val children = dir.listFiles()?.toList().orEmpty()
        val audioFiles = children
            .filter { it.isFile && isAudioName(it.name) }
            .sortedWith(NaturalFileNameComparator { it.name })

        // Strict subfolder-per-book indexing: only subfolders (segments not empty) create books
        if (audioFiles.isNotEmpty() && segments.isNotEmpty()) {
            val coverFile = children.firstOrNull { it.isFile && isImageName(it.name) }
            indexBookFromLocalFiles(rootUriStr, dir, segments, audioFiles, coverFile, discoveredIds)
        }

        val subDirs = children
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .sortedBy { it.name.lowercase() }
        for (sub in subDirs) {
            scanLocalDirectory(rootUriStr, sub, segments + sub.name, discoveredIds)
        }
    }

    private suspend fun scanSafDirectory(
        rootUriStr: String,
        dir: DocumentFile,
        segments: List<String>,
        discoveredIds: MutableSet<String>
    ) {
        val children = dir.listFiles().toList()
        val audioDocs = children
            .filter { it.isFile && isAudioName(it.name.orEmpty()) }
            .sortedWith(NaturalFileNameComparator { it.name.orEmpty() })

        if (audioDocs.isNotEmpty() && segments.isNotEmpty()) {
            val coverDoc = children.firstOrNull { it.isFile && isImageName(it.name.orEmpty()) }
            indexBookFromSafDocs(rootUriStr, dir, segments, audioDocs, coverDoc, discoveredIds)
        }

        val subDirs = children
            .filter { it.isDirectory && !(it.name.orEmpty().startsWith(".")) }
            .sortedBy { it.name.orEmpty().lowercase() }
        for (sub in subDirs) {
            val name = sub.name ?: "Folder"
            scanSafDirectory(rootUriStr, sub, segments + name, discoveredIds)
        }
    }

    private suspend fun indexBookFromLocalFiles(
        rootUriStr: String,
        folder: File,
        segments: List<String>,
        audioFiles: List<File>,
        coverFile: File?,
        discoveredIds: MutableSet<String>
    ) {
        val relativePath = segments.joinToString(" / ")
        val bookId = sha1Short("$rootUriStr::$relativePath")
        discoveredIds.add(bookId)

        val (parsedAuthor, parsedSeries, parsedTitle) = parseHierarchy(segments)
        var detectedAuthor = parsedAuthor
        var totalDuration = 0L
        var totalSize = 0L
        var embeddedCoverPath: String? = coverFile?.absolutePath
        val tracks = mutableListOf<TrackEntity>()

        audioFiles.forEachIndexed { index, file ->
            val meta = extractMetadataFromFile(file, bookId, embeddedCoverPath == null)
            if (detectedAuthor == "Unknown Author" && !meta.author.isNullOrBlank()) {
                detectedAuthor = meta.author
            }
            if (embeddedCoverPath == null && meta.extractedCoverPath != null) {
                embeddedCoverPath = meta.extractedCoverPath
            }
            val dur = meta.durationMs.coerceAtLeast(1000L)
            totalDuration += dur
            totalSize += file.length()
            tracks.add(
                TrackEntity(
                    bookId = bookId,
                    uriString = Uri.fromFile(file).toString(),
                    fileName = file.name,
                    displayTitle = meta.title?.takeIf { it.isNotBlank() } ?: cleanTrackTitle(file.name, index + 1),
                    trackOrder = index,
                    durationMs = dur,
                    fileSizeBytes = file.length(),
                    mimeType = guessMimeType(file.name)
                )
            )
        }

        val existing = bookDao.getBookById(bookId)
        val mergedBook = if (existing != null) {
            existing.copy(
                folderUri = Uri.fromFile(folder).toString(),
                relativePath = relativePath,
                coverPath = existing.coverPath ?: embeddedCoverPath,
                totalDurationMs = totalDuration,
                trackCount = tracks.size,
                totalSizeBytes = totalSize,
                isAudioArchived = false,
                isOpusTranscoded = tracks.all { it.fileName.endsWith(".opus", true) || it.fileName.endsWith(".ogg", true) }
            )
        } else {
            BookEntity(
                bookId = bookId,
                rootUri = rootUriStr,
                folderUri = Uri.fromFile(folder).toString(),
                relativePath = relativePath,
                title = parsedTitle,
                author = detectedAuthor,
                series = parsedSeries,
                coverPath = embeddedCoverPath,
                totalDurationMs = totalDuration,
                trackCount = tracks.size,
                totalSizeBytes = totalSize,
                isOpusTranscoded = tracks.all { it.fileName.endsWith(".opus", true) || it.fileName.endsWith(".ogg", true) }
            )
        }

        bookDao.upsertBook(mergedBook)
        trackDao.deleteTracksForBook(bookId)
        trackDao.insertTracks(tracks)
    }

    private suspend fun indexBookFromSafDocs(
        rootUriStr: String,
        folder: DocumentFile,
        segments: List<String>,
        audioDocs: List<DocumentFile>,
        coverDoc: DocumentFile?,
        discoveredIds: MutableSet<String>
    ) {
        val relativePath = segments.joinToString(" / ")
        val bookId = sha1Short("$rootUriStr::$relativePath")
        discoveredIds.add(bookId)

        val (parsedAuthor, parsedSeries, parsedTitle) = parseHierarchy(segments)
        var detectedAuthor = parsedAuthor
        var totalDuration = 0L
        var totalSize = 0L
        var coverPath: String? = coverDoc?.let { cacheSafCover(it, bookId) }
        val tracks = mutableListOf<TrackEntity>()

        audioDocs.forEachIndexed { index, doc ->
            val fileName = doc.name ?: "Chapter_${index + 1}"
            val meta = extractMetadataFromUri(doc.uri, bookId, coverPath == null)
            if (detectedAuthor == "Unknown Author" && !meta.author.isNullOrBlank()) {
                detectedAuthor = meta.author
            }
            if (coverPath == null && meta.extractedCoverPath != null) {
                coverPath = meta.extractedCoverPath
            }
            val dur = meta.durationMs.coerceAtLeast(1000L)
            val size = doc.length().coerceAtLeast(0L)
            totalDuration += dur
            totalSize += size
            tracks.add(
                TrackEntity(
                    bookId = bookId,
                    uriString = doc.uri.toString(),
                    fileName = fileName,
                    displayTitle = meta.title?.takeIf { it.isNotBlank() } ?: cleanTrackTitle(fileName, index + 1),
                    trackOrder = index,
                    durationMs = dur,
                    fileSizeBytes = size,
                    mimeType = doc.type ?: guessMimeType(fileName)
                )
            )
        }

        val existing = bookDao.getBookById(bookId)
        val mergedBook = if (existing != null) {
            existing.copy(
                folderUri = folder.uri.toString(),
                relativePath = relativePath,
                coverPath = existing.coverPath ?: coverPath,
                totalDurationMs = totalDuration,
                trackCount = tracks.size,
                totalSizeBytes = totalSize,
                isAudioArchived = false,
                isOpusTranscoded = tracks.all { it.fileName.endsWith(".opus", true) || it.fileName.endsWith(".ogg", true) }
            )
        } else {
            BookEntity(
                bookId = bookId,
                rootUri = rootUriStr,
                folderUri = folder.uri.toString(),
                relativePath = relativePath,
                title = parsedTitle,
                author = detectedAuthor,
                series = parsedSeries,
                coverPath = coverPath,
                totalDurationMs = totalDuration,
                trackCount = tracks.size,
                totalSizeBytes = totalSize,
                isOpusTranscoded = tracks.all { it.fileName.endsWith(".opus", true) || it.fileName.endsWith(".ogg", true) }
            )
        }

        bookDao.upsertBook(mergedBook)
        trackDao.deleteTracksForBook(bookId)
        trackDao.insertTracks(tracks)
    }

    private data class TrackMeta(
        val title: String?,
        val author: String?,
        val durationMs: Long,
        val extractedCoverPath: String?
    )

    private fun extractMetadataFromFile(file: File, bookId: String, extractCover: Boolean): TrackMeta {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            readRetrieverMeta(retriever, bookId, extractCover)
        } catch (e: Exception) {
            Log.w(TAG, "Metadata extraction failed for ${file.name}", e)
            TrackMeta(null, null, 60_000L, null)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractMetadataFromUri(uri: Uri, bookId: String, extractCover: Boolean): TrackMeta {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            readRetrieverMeta(retriever, bookId, extractCover)
        } catch (e: Exception) {
            Log.w(TAG, "Metadata extraction failed for $uri", e)
            TrackMeta(null, null, 60_000L, null)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun readRetrieverMeta(
        retriever: MediaMetadataRetriever,
        bookId: String,
        extractCover: Boolean
    ): TrackMeta {
        val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
        val author = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_AUTHOR)
        val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 60_000L
        var coverPath: String? = null
        if (extractCover) {
            val art = retriever.embeddedPicture
            if (art != null && art.isNotEmpty()) {
                val outFile = File(coverCacheDir, "embedded_$bookId.jpg")
                outFile.writeBytes(art)
                coverPath = outFile.absolutePath
            }
        }
        return TrackMeta(title, author, dur, coverPath)
    }

    private fun cacheSafCover(doc: DocumentFile, bookId: String): String? {
        return runCatching {
            val outFile = File(coverCacheDir, "folder_$bookId.jpg")
            context.contentResolver.openInputStream(doc.uri)?.use { input ->
                outFile.outputStream().use { output -> input.copyTo(output) }
            }
            outFile.takeIf { it.exists() && it.length() > 0 }?.absolutePath
        }.getOrNull()
    }

    private fun parseHierarchy(segments: List<String>): Triple<String, String, String> {
        return when (segments.size) {
            1 -> Triple("Unknown Author", "", segments[0])
            2 -> Triple(segments[0], "", segments[1])
            else -> Triple(
                segments[0],
                segments.subList(1, segments.size - 1).joinToString(" • "),
                segments.last()
            )
        }
    }

    private fun isAudioName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in AUDIO_EXTENSIONS
    }

    private fun isImageName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in IMAGE_EXTENSIONS
    }

    private fun cleanTrackTitle(fileName: String, chapterNumber: Int): String {
        val stem = fileName.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim()
        return stem.ifBlank { "Chapter $chapterNumber" }
    }

    private fun guessMimeType(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "mp3" -> "audio/mpeg"
            "m4b", "m4a", "aac" -> "audio/mp4"
            "opus", "ogg", "oga" -> "audio/ogg"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            else -> "audio/*"
        }
    }

    private fun sha1Short(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-1").digest(input.toByteArray())
        return bytes.take(10).joinToString("") { "%02x".format(it) }
    }
}

private class NaturalFileNameComparator<T>(private val selector: (T) -> String) : Comparator<T> {
    private val tokenRegex = Regex("(\\d+|\\D+)")
    override fun compare(a: T, b: T): Int {
        val partsA = tokenRegex.findAll(selector(a).lowercase()).map { it.value }.toList()
        val partsB = tokenRegex.findAll(selector(b).lowercase()).map { it.value }.toList()
        val minSize = minOf(partsA.size, partsB.size)
        for (i in 0 until minSize) {
            val numA = partsA[i].toLongOrNull()
            val numB = partsB[i].toLongOrNull()
            val cmp = if (numA != null && numB != null) {
                numA.compareTo(numB)
            } else {
                partsA[i].compareTo(partsB[i])
            }
            if (cmp != 0) return cmp
        }
        return partsA.size.compareTo(partsB.size)
    }
}
