package com.example.player

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.example.MainActivity
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.runBlocking

/**
 * Media3 MediaLibraryService providing:
 * - Persistent lock-screen & notification transport controls
 * - Bluetooth headset button mapping (short jump / long jump / chapter skip)
 * - Android Auto hierarchical browsing (Started Books, All Books, Up Next Queue)
 */
@OptIn(UnstableApi::class)
class FolioMediaLibraryService : MediaLibraryService() {

    private var mediaLibrarySession: MediaLibrarySession? = null

    companion object {
        private const val ROOT_ID = "folio_root"
        private const val NODE_STARTED = "folio_started"
        private const val NODE_ALL = "folio_all"
        private const val NODE_QUEUE = "folio_queue"
        private const val PREFIX_BOOK = "book:"
    }

    override fun onCreate() {
        super.onCreate()
        FolioEngineHolder.ensureInitialized(this)
        val controller = FolioEngineHolder.playbackController

        // ForwardingPlayer intercepts Bluetooth headset next/prev commands for customizable skips
        val forwardingPlayer = object : ForwardingPlayer(controller.exoPlayer) {
            override fun seekToNext() {
                controller.handleBluetoothNext()
            }

            override fun seekToNextMediaItem() {
                controller.handleBluetoothNext()
            }

            override fun seekToPrevious() {
                controller.handleBluetoothPrevious()
            }

            override fun seekToPreviousMediaItem() {
                controller.handleBluetoothPrevious()
            }
        }

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaLibrarySession = MediaLibrarySession.Builder(this, forwardingPlayer, libraryCallback)
            .setSessionActivity(sessionActivityIntent)
            .build()
    }

    private val libraryCallback = object : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = MediaItem.Builder()
                .setMediaId(ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("Folio Audio")
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .build()
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val items = when (parentId) {
                ROOT_ID -> listOf(
                    browsableCategory(NODE_STARTED, "Continue Listening"),
                    browsableCategory(NODE_ALL, "All Audiobooks"),
                    browsableCategory(NODE_QUEUE, "Up Next Queue")
                )
                NODE_STARTED, NODE_ALL, NODE_QUEUE -> {
                    val books = runBlocking { FolioEngineHolder.repository.getAllBooksOnce() }
                        .filter { !it.isAudioArchived }
                    val filtered = when (parentId) {
                        NODE_STARTED -> books.filter { it.status == "STARTED" }
                        NODE_QUEUE -> books.filter { it.queueOrder >= 0 }.sortedBy { it.queueOrder }
                        else -> books
                    }
                    filtered.map { book ->
                        MediaItem.Builder()
                            .setMediaId("$PREFIX_BOOK${book.bookId}")
                            .setMediaMetadata(
                                MediaMetadata.Builder()
                                    .setTitle(book.title)
                                    .setArtist(book.author)
                                    .setIsBrowsable(false)
                                    .setIsPlayable(true)
                                    .build()
                            )
                            .build()
                    }
                }
                else -> emptyList()
            }
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val firstId = mediaItems.firstOrNull()?.mediaId.orEmpty()
            if (firstId.startsWith(PREFIX_BOOK)) {
                val bookId = firstId.removePrefix(PREFIX_BOOK)
                FolioEngineHolder.playbackController.openBook(bookId, autoPlay = true)
            }
            return Futures.immediateFuture(mediaItems)
        }
    }

    private fun browsableCategory(id: String, title: String): MediaItem {
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .build()
            )
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onDestroy() {
        mediaLibrarySession?.release()
        mediaLibrarySession = null
        super.onDestroy()
    }
}
