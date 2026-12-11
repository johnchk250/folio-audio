package com.example.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.MainActivity
import com.example.R
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Media3 MediaLibraryService providing:
 * - Foreground service lifecycle managed safely by Media3's MediaNotificationManager
 * - Rich lock-screen & notification transport controls with cover art and custom skip buttons
 * - Bluetooth headset button mapping (short jump / long jump / chapter skip)
 * - System playback resumption after process death
 * - Android Auto hierarchical browsing (Continue Listening, All Audiobooks, Up Next Queue)
 */
@OptIn(UnstableApi::class)
class FolioMediaLibraryService : MediaLibraryService() {

    private var mediaLibrarySession: MediaLibrarySession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    companion object {
        private const val TAG = "FolioMediaService"
        const val CHANNEL_ID = "folio_audio_playback"
        const val NOTIFICATION_ID = 4041

        private const val ROOT_ID = "folio_root"
        private const val NODE_STARTED = "folio_started"
        private const val NODE_ALL = "folio_all"
        private const val NODE_QUEUE = "folio_queue"
        private const val PREFIX_BOOK = "book:"

        const val ACTION_SKIP_BACK = "com.example.action.SESSION_SKIP_BACK"
        const val ACTION_SKIP_FORWARD = "com.example.action.SESSION_SKIP_FORWARD"

        private val SESSION_CMD_SKIP_BACK = SessionCommand(ACTION_SKIP_BACK, Bundle.EMPTY)
        private val SESSION_CMD_SKIP_FORWARD = SessionCommand(ACTION_SKIP_FORWARD, Bundle.EMPTY)
    }

    private val serviceListener = object : Listener {
        override fun onForegroundServiceStartNotAllowedException() {
            Log.w(TAG, "Foreground service start not allowed from background; playback state preserved.")
        }
    }

    override fun onCreate() {
        super.onCreate()
        FolioEngineHolder.ensureInitialized(this)
        val controller = FolioEngineHolder.playbackController

        // Configure Media3's notification provider with dedicated channel & monochrome status bar icon
        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(CHANNEL_ID)
            .setChannelName(R.string.notification_channel_playback)
            .setNotificationId(NOTIFICATION_ID)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_stat_folio_audio)
            }
        setMediaNotificationProvider(notificationProvider)
        setListener(serviceListener)

        // ForwardingPlayer unifies notification, lock screen, Android Auto, and Bluetooth controls
        val forwardingPlayer = object : ForwardingPlayer(controller.exoPlayer) {
            override fun play() {
                controller.playFromMediaSession()
            }

            override fun pause() {
                controller.pauseFromMediaSession()
            }

            override fun setPlayWhenReady(playWhenReady: Boolean) {
                if (playWhenReady) {
                    controller.playFromMediaSession()
                } else {
                    controller.pauseFromMediaSession()
                }
            }

            override fun seekBack() {
                controller.jumpRelativeSeconds(-controller.currentShortSkipSec, isLongJump = false)
            }

            override fun seekForward() {
                controller.jumpRelativeSeconds(controller.currentShortSkipSec, isLongJump = false)
            }

            override fun getSeekBackIncrement(): Long {
                return controller.currentShortSkipSec * 1000L
            }

            override fun getSeekForwardIncrement(): Long {
                return controller.currentShortSkipSec * 1000L
            }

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

            override fun getAvailableCommands(): Player.Commands {
                val base = super.getAvailableCommands()
                val hasBook = controller.state.value.tracks.isNotEmpty() || mediaItemCount > 0
                if (!hasBook) return base
                return base.buildUpon()
                    .addAll(
                        Player.COMMAND_SEEK_BACK,
                        Player.COMMAND_SEEK_FORWARD,
                        Player.COMMAND_SEEK_TO_NEXT,
                        Player.COMMAND_SEEK_TO_PREVIOUS,
                        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
                    )
                    .build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                val hasBook = controller.state.value.tracks.isNotEmpty() || mediaItemCount > 0
                if (hasBook && command in setOf(
                        Player.COMMAND_SEEK_BACK,
                        Player.COMMAND_SEEK_FORWARD,
                        Player.COMMAND_SEEK_TO_NEXT,
                        Player.COMMAND_SEEK_TO_PREVIOUS,
                        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
                    )
                ) {
                    return true
                }
                return super.isCommandAvailable(command)
            }
        }

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val buttons = buildSkipButtons(controller.currentShortSkipSec)
        val session = MediaLibrarySession.Builder(this, forwardingPlayer, libraryCallback)
            .setSessionActivity(sessionActivityIntent)
            .setMediaButtonPreferences(buttons)
            .build()
        mediaLibrarySession = session

        // Register immediately with MediaSessionService so MediaNotificationManager tracks
        // playback state and manages foreground notifications right away.
        addSession(session)

        controller.onSkipIntervalChanged = { newSkipSec ->
            mediaLibrarySession?.setMediaButtonPreferences(buildSkipButtons(newSkipSec))
        }

        // If playback already started before the service finished onCreate(), ensure notification posts now
        if (controller.exoPlayer.playWhenReady) {
            onUpdateNotification(session, true)
        }
    }

    private fun buildSkipButtons(shortSkipSec: Int): ImmutableList<CommandButton> {
        val backIcon = when (shortSkipSec) {
            5 -> CommandButton.ICON_SKIP_BACK_5
            10 -> CommandButton.ICON_SKIP_BACK_10
            15 -> CommandButton.ICON_SKIP_BACK_15
            30 -> CommandButton.ICON_SKIP_BACK_30
            else -> CommandButton.ICON_SKIP_BACK
        }
        val forwardIcon = when (shortSkipSec) {
            5 -> CommandButton.ICON_SKIP_FORWARD_5
            10 -> CommandButton.ICON_SKIP_FORWARD_10
            15 -> CommandButton.ICON_SKIP_FORWARD_15
            30 -> CommandButton.ICON_SKIP_FORWARD_30
            else -> CommandButton.ICON_SKIP_FORWARD
        }

        val rewindButton = CommandButton.Builder(backIcon)
            .setSessionCommand(SESSION_CMD_SKIP_BACK)
            .setDisplayName("Rewind ${shortSkipSec}s")
            .setSlots(CommandButton.SLOT_BACK)
            .build()

        val forwardButton = CommandButton.Builder(forwardIcon)
            .setSessionCommand(SESSION_CMD_SKIP_FORWARD)
            .setDisplayName("Forward ${shortSkipSec}s")
            .setSlots(CommandButton.SLOT_FORWARD)
            .build()

        return ImmutableList.of(rewindButton, forwardButton)
    }

    private val libraryCallback = object : MediaLibrarySession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val defaultResult = super.onConnect(session, controller)
            val sessionCommands = defaultResult.availableSessionCommands.buildUpon()
                .add(SESSION_CMD_SKIP_BACK)
                .add(SESSION_CMD_SKIP_FORWARD)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .setAvailablePlayerCommands(defaultResult.availablePlayerCommands)
                .setMediaButtonPreferences(buildSkipButtons(FolioEngineHolder.playbackController.currentShortSkipSec))
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            val playbackController = FolioEngineHolder.playbackController
            when (customCommand.customAction) {
                ACTION_SKIP_BACK -> {
                    playbackController.jumpRelativeSeconds(
                        -playbackController.currentShortSkipSec,
                        isLongJump = false
                    )
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                ACTION_SKIP_FORWARD -> {
                    playbackController.jumpRelativeSeconds(
                        playbackController.currentShortSkipSec,
                        isLongJump = false
                    )
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            serviceScope.launch {
                val items = runCatching {
                    FolioEngineHolder.playbackController.prepareResumptionItems()
                }.getOrNull()
                if (items != null) {
                    future.set(items)
                } else {
                    future.setException(UnsupportedOperationException("No audiobook available to resume"))
                }
            }
            return future
        }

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
            if (parentId == ROOT_ID) {
                val categories = ImmutableList.of(
                    browsableCategory(NODE_STARTED, "Continue Listening"),
                    browsableCategory(NODE_ALL, "All Audiobooks"),
                    browsableCategory(NODE_QUEUE, "Up Next Queue")
                )
                return Futures.immediateFuture(LibraryResult.ofItemList(categories, params))
            }

            if (parentId != NODE_STARTED && parentId != NODE_ALL && parentId != NODE_QUEUE) {
                return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.of(), params))
            }

            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch(Dispatchers.IO) {
                runCatching {
                    val books = FolioEngineHolder.repository.getAllBooksOnce()
                        .filter { !it.isAudioArchived }
                    val filtered = when (parentId) {
                        NODE_STARTED -> books.filter { it.status == "STARTED" }
                        NODE_QUEUE -> books.filter { it.queueOrder >= 0 }.sortedBy { it.queueOrder }
                        else -> books
                    }
                    val items = filtered.map { book ->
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
                    future.set(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
                }.onFailure { err ->
                    Log.w(TAG, "Failed loading library children for $parentId: ${err.message}")
                    future.set(LibraryResult.ofItemList(ImmutableList.of(), params))
                }
            }
            return future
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

    override fun onTaskRemoved(rootIntent: Intent?) {
        runCatching {
            FolioEngineHolder.playbackController.persistProgressNow()
        }
        // Keep playing in foreground when audio is actively playing; cleanly stop if paused/idle
        if (!isPlaybackOngoing) {
            pauseAllPlayersAndStopSelf()
        }
    }

    override fun onDestroy() {
        runCatching {
            FolioEngineHolder.playbackController.onSkipIntervalChanged = null
            FolioEngineHolder.playbackController.persistProgressNow()
        }
        mediaLibrarySession?.let { session ->
            removeSession(session)
            session.release()
        }
        mediaLibrarySession = null
        clearListener()
        serviceScope.cancel()
        super.onDestroy()
    }
}
