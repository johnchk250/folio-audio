package com.example.player

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionToken
import com.example.R
import com.example.data.db.BookEntity
import com.example.data.db.EventHistoryEntity
import com.example.data.db.TrackEntity
import com.example.data.model.AppSettings
import com.example.data.model.BluetoothButtonAction
import com.example.data.model.DspSettings
import com.example.data.model.EventType
import com.example.data.prefs.SettingsRepository
import com.example.data.repository.FolioRepository
import com.example.widget.FolioAudioWidgetProvider
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

data class PlaybackUiState(
    val currentBook: BookEntity? = null,
    val tracks: List<TrackEntity> = emptyList(),
    val currentTrackIndex: Int = 0,
    val currentTrackPositionMs: Long = 0L,
    val currentTrackDurationMs: Long = 0L,
    val totalBookElapsedMs: Long = 0L,
    val totalBookDurationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val errorMessage: String? = null
) {
    val currentTrack: TrackEntity?
        get() = tracks.getOrNull(currentTrackIndex)

    val remainingTrackMs: Long
        get() = (currentTrackDurationMs - currentTrackPositionMs).coerceAtLeast(0L)

    val remainingBookMs: Long
        get() = (totalBookDurationMs - totalBookElapsedMs).coerceAtLeast(0L)
}

@OptIn(UnstableApi::class)
class PlaybackController(
    private val context: Context,
    private val repository: FolioRepository,
    val motionSleepController: MotionSleepController,
    private val settingsRepository: SettingsRepository? = null
) {
    companion object {
        private const val TAG = "PlaybackController"
        private const val ARTWORK_MAX_DIM_PX = 512
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val pcmProcessor = MonoAndBoostAudioProcessor()
    private val dspController = AudioDspController()

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    @Volatile
    private var currentSettings: AppSettings = AppSettings()
    val currentShortSkipSec: Int
        get() = currentSettings.shortSkipSec

    var onSkipIntervalChanged: ((Int) -> Unit)? = null

    private var lastPauseTimestampMs: Long = 0L
    private var lastTickTimestampMs: Long = 0L
    private var accumulatedListeningMs: Long = 0L
    private var tickerJob: Job? = null
    private var persistCounter = 0

    // Media3 session controller binding — lets MediaSessionService manage foreground state & notifications safely
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    // Single-entry artwork byte cache for the active book
    private var cachedArtworkKey: String? = null
    private var cachedArtworkBytes: ByteArray? = null

    val exoPlayer: ExoPlayer by lazy {
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(pcmProcessor))
                    .build()
            }
        }

        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .setUsage(C.USAGE_MEDIA)
            .build()

        ExoPlayer.Builder(context, renderersFactory)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(currentSettings.shortSkipSec * 1000L)
            .setSeekForwardIncrementMs(currentSettings.shortSkipSec * 1000L)
            .build()
            .apply {
                addListener(playerListener)
            }
    }

    init {
        settingsRepository?.let { repo ->
            scope.launch {
                repo.settingsFlow.collect { appSettings ->
                    updateSettings(appSettings)
                }
            }
        }

        motionSleepController.callback = object : MotionSleepController.Callback {
            override fun onSetPlayerVolume(volume: Float) {
                exoPlayer.volume = volume.coerceIn(0f, 1f)
            }

            override fun onSleepTimerExpired() {
                if (exoPlayer.isPlaying) {
                    val s = _state.value
                    exoPlayer.pause()
                    logEventAsync(
                        EventType.SLEEP_EXPIRED,
                        s.currentTrackIndex, s.currentTrackPositionMs,
                        s.currentTrackIndex, s.currentTrackPositionMs,
                        "Sleep timer faded out and paused playback"
                    )
                }
            }

            override fun onShakeResetTimerAndResume() {
                if (!exoPlayer.isPlaying && _state.value.currentBook != null) {
                    playWithAutoRewind("Resumed via motion shake")
                }
            }

            override fun onFaceDownPause() {
                if (exoPlayer.isPlaying) {
                    val s = _state.value
                    exoPlayer.pause()
                    logEventAsync(
                        EventType.FACE_DOWN_PAUSE,
                        s.currentTrackIndex, s.currentTrackPositionMs,
                        s.currentTrackIndex, s.currentTrackPositionMs,
                        "Paused automatically when placed face-down"
                    )
                }
            }

            override fun isCurrentlyPlaying(): Boolean = exoPlayer.isPlaying
        }
    }

    /**
     * Connects a MediaController to FolioMediaLibraryService so Media3's MediaNotificationManager
     * automatically manages the foreground service lifecycle and persistent media notification
     * without ever risking ForegroundServiceDidNotStartInTimeException.
     */
    fun connectMediaSession() {
        val active = mediaController
        if (active != null && active.isConnected) return
        val existingFuture = controllerFuture
        if (existingFuture != null && !existingFuture.isDone) return

        runCatching {
            val sessionToken = SessionToken(
                context,
                ComponentName(context, FolioMediaLibraryService::class.java)
            )
            val future = MediaController.Builder(context, sessionToken)
                .setListener(object : MediaController.Listener {
                    override fun onDisconnected(controller: MediaController) {
                        if (mediaController === controller) {
                            mediaController = null
                            controllerFuture = null
                        }
                    }
                })
                .buildAsync()
            controllerFuture = future
            future.addListener(
                {
                    runCatching {
                        mediaController = future.get()
                    }.onFailure { err ->
                        Log.w(TAG, "Unable to connect MediaController: ${err.message}")
                        controllerFuture = null
                        mediaController = null
                    }
                },
                ContextCompat.getMainExecutor(context)
            )
        }.onFailure { err ->
            Log.w(TAG, "Failed initiating MediaController connection: ${err.message}")
            controllerFuture = null
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) {
                lastPauseTimestampMs = System.currentTimeMillis()
                flushAccumulatedListening()
                stopProgressTicker()
                motionSleepController.syncSensorRegistration(isPlaying = false)
                persistCurrentPosition()
            } else {
                lastTickTimestampMs = System.currentTimeMillis()
                connectMediaSession()
                startProgressTicker()
                motionSleepController.syncSensorRegistration(isPlaying = true)
                scope.launch { repository.recordListeningDelta(0L, incrementSession = true) }
                applyDspToPlayer(currentSettings.dspSettings)
                if (_state.value.errorMessage != null) {
                    _state.value = _state.value.copy(errorMessage = null)
                }
            }
            refreshUiSnapshot()
            updateWidget()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                handleBookCompleted()
            } else if (playbackState == Player.STATE_READY && _state.value.errorMessage != null) {
                _state.value = _state.value.copy(errorMessage = null)
            }
            refreshUiSnapshot()
            updateWidget()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                motionSleepController.onChapterBoundaryReached()
            }
            refreshUiSnapshot()
            persistCurrentPosition()
            updateWidget()
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            dspController.attachToSession(audioSessionId, currentSettings.dspSettings)
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.e(TAG, "ExoPlayer error (${error.errorCodeName}): ${error.message}", error)
            flushAccumulatedListening()
            stopProgressTicker()
            motionSleepController.syncSensorRegistration(isPlaying = false)
            persistCurrentPosition()

            val friendlyMsg = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
                PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED ->
                    "Audio file could not be read. Re-select your root folder in Settings if storage permissions changed."
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ->
                    "This chapter's audio format could not be decoded on this device."
                PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
                PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ->
                    "Audio output was interrupted. Tap Play to resume."
                else -> "Playback interrupted (${error.errorCodeName}). Tap Play to retry."
            }

            _state.value = _state.value.copy(
                isPlaying = false,
                isBuffering = false,
                errorMessage = friendlyMsg
            )
            updateWidget()
        }
    }

    fun updateSettings(settings: AppSettings) {
        val skipChanged = currentSettings.shortSkipSec != settings.shortSkipSec
        currentSettings = settings
        motionSleepController.shakeToResetEnabled = settings.shakeToResetSleep
        motionSleepController.faceDownPauseEnabled = settings.faceDownPause
        motionSleepController.syncSensorRegistration(isPlaying = _state.value.isPlaying)
        applyDspToPlayer(settings.dspSettings)
        if (skipChanged) {
            onSkipIntervalChanged?.invoke(settings.shortSkipSec)
        }
    }

    private fun applyDspToPlayer(dsp: DspSettings) {
        val speed = dsp.playbackSpeed.coerceIn(0.5f, 3.0f)
        val pitch = dsp.pitch.coerceIn(0.6f, 1.5f)
        val skipSilence = dsp.skipSilence

        exoPlayer.playbackParameters = PlaybackParameters(speed, pitch)
        exoPlayer.skipSilenceEnabled = skipSilence

        pcmProcessor.monoMixdown = dsp.monoMixdown
        pcmProcessor.noiseReduction = dsp.noiseReduction
        pcmProcessor.preAmpBoostDb = dsp.volumeBoostDb * 0.45f

        dspController.attachToSession(exoPlayer.audioSessionId, dsp)
    }

    fun openBook(bookId: String, autoPlay: Boolean = true) {
        scope.launch {
            val book = repository.getBookOnce(bookId) ?: return@launch
            if (book.isAudioArchived) {
                _state.value = _state.value.copy(
                    currentBook = book,
                    tracks = emptyList(),
                    errorMessage = "Audio files were removed from storage. Your history, bookmarks, and notes remain preserved."
                )
                return@launch
            }
            val tracks = repository.getTracksOnce(bookId)
            if (tracks.isEmpty()) {
                _state.value = _state.value.copy(
                    currentBook = book,
                    tracks = emptyList(),
                    errorMessage = "No playable audio chapters found in this book folder."
                )
                return@launch
            }

            // Ensure Media3 session service is connected before playback starts
            connectMediaSession()

            // If same book already loaded and player is healthy, just resume or keep state
            if (_state.value.currentBook?.bookId == bookId &&
                exoPlayer.mediaItemCount == tracks.size &&
                exoPlayer.playbackState != Player.STATE_IDLE
            ) {
                if (autoPlay && !exoPlayer.isPlaying) {
                    playWithAutoRewind("Resumed playback")
                }
                return@launch
            }

            val artworkBytes = loadArtworkBytes(book.bookId, book.coverPath)
            val items = buildMediaItems(book, tracks, artworkBytes)

            val startTrackIdx = book.currentTrackIndex.coerceIn(0, tracks.lastIndex)
            val startPosMs = book.currentTrackPositionMs.coerceAtLeast(0L)

            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            exoPlayer.setMediaItems(items, startTrackIdx, startPosMs)
            exoPlayer.prepare()
            if (!motionSleepController.state.value.isFadingOut) {
                exoPlayer.volume = 1.0f
            }
            applyDspToPlayer(currentSettings.dspSettings)

            _state.value = PlaybackUiState(
                currentBook = book,
                tracks = tracks,
                currentTrackIndex = startTrackIdx,
                currentTrackPositionMs = startPosMs,
                currentTrackDurationMs = tracks[startTrackIdx].durationMs,
                totalBookElapsedMs = computeBookElapsed(tracks, startTrackIdx, startPosMs),
                totalBookDurationMs = tracks.sumOf { it.durationMs }.coerceAtLeast(book.totalDurationMs),
                isPlaying = autoPlay,
                errorMessage = null
            )

            if (autoPlay) {
                exoPlayer.play()
                startProgressTicker()
                logEventAsync(
                    EventType.PLAY,
                    startTrackIdx, startPosMs,
                    startTrackIdx, startPosMs,
                    "Started \"${tracks[startTrackIdx].displayTitle}\""
                )
            }
            updateWidget()
        }
    }

    /**
     * Loads and optionally starts playing the most recently played non-archived book.
     * Used for cold-start playback resumption from widgets, lock screen, and Bluetooth headsets.
     */
    fun resumeLastPlayedBook(autoPlay: Boolean = true) {
        scope.launch {
            val candidate = repository.getAllBooksOnce()
                .filter { !it.isAudioArchived }
                .maxByOrNull { maxOf(it.lastPlayedAt, it.dateAdded) }
                ?: return@launch
            openBook(candidate.bookId, autoPlay = autoPlay)
        }
    }

    /**
     * Builds Media3 MediaItemsWithStartPosition for MediaLibrarySession.Callback.onPlaybackResumption
     * so Android system media resumption can restart the last audiobook after process death.
     */
    suspend fun prepareResumptionItems(): MediaSession.MediaItemsWithStartPosition? {
        val currentBook = _state.value.currentBook
        val book = currentBook?.takeIf { !it.isAudioArchived }
            ?: repository.getAllBooksOnce()
                .filter { !it.isAudioArchived }
                .maxByOrNull { maxOf(it.lastPlayedAt, it.dateAdded) }
            ?: return null

        val tracks = repository.getTracksOnce(book.bookId)
        if (tracks.isEmpty()) return null

        val artworkBytes = loadArtworkBytes(book.bookId, book.coverPath)
        val items = buildMediaItems(book, tracks, artworkBytes)
        val startIdx = book.currentTrackIndex.coerceIn(0, tracks.lastIndex)
        val startPos = book.currentTrackPositionMs.coerceAtLeast(0L)

        withContext(Dispatchers.Main.immediate) {
            _state.value = PlaybackUiState(
                currentBook = book,
                tracks = tracks,
                currentTrackIndex = startIdx,
                currentTrackPositionMs = startPos,
                currentTrackDurationMs = tracks[startIdx].durationMs,
                totalBookElapsedMs = computeBookElapsed(tracks, startIdx, startPos),
                totalBookDurationMs = tracks.sumOf { it.durationMs }.coerceAtLeast(book.totalDurationMs),
                isPlaying = false,
                errorMessage = null
            )
        }
        return MediaSession.MediaItemsWithStartPosition(items, startIdx, startPos)
    }

    fun togglePlayPause() {
        val s = _state.value
        if (s.currentBook == null) {
            resumeLastPlayedBook(autoPlay = true)
            return
        }
        if (exoPlayer.isPlaying) {
            pauseInternal("Paused at ${formatClock(s.currentTrackPositionMs)}")
        } else {
            playWithAutoRewind("Resumed playback")
        }
    }

    /** Called by MediaSession ForwardingPlayer when Play is triggered from notification/lock screen/BT. */
    fun playFromMediaSession() {
        val s = _state.value
        if (s.currentBook == null) {
            resumeLastPlayedBook(autoPlay = true)
            return
        }
        if (!exoPlayer.isPlaying) {
            playWithAutoRewind("Resumed via media controls")
        }
    }

    /** Called by MediaSession ForwardingPlayer when Pause is triggered from notification/lock screen/BT. */
    fun pauseFromMediaSession() {
        val s = _state.value
        if (exoPlayer.isPlaying || exoPlayer.playWhenReady) {
            pauseInternal("Paused via media controls at ${formatClock(s.currentTrackPositionMs)}")
        }
    }

    private fun pauseInternal(logDescription: String) {
        val s = _state.value
        exoPlayer.pause()
        logEventAsync(
            EventType.PAUSE,
            s.currentTrackIndex, s.currentTrackPositionMs,
            s.currentTrackIndex, s.currentTrackPositionMs,
            logDescription
        )
    }

    private fun playWithAutoRewind(reason: String) {
        val s = _state.value
        val book = s.currentBook
        if (book == null) {
            resumeLastPlayedBook(autoPlay = true)
            return
        }
        connectMediaSession()

        // Recover gracefully if player had no items or stopped with an error
        if (exoPlayer.mediaItemCount == 0) {
            openBook(book.bookId, autoPlay = true)
            return
        }
        if (exoPlayer.playbackState == Player.STATE_IDLE) {
            exoPlayer.prepare()
        } else if (exoPlayer.playbackState == Player.STATE_ENDED) {
            exoPlayer.seekTo(0, 0L)
        }

        if (!motionSleepController.state.value.isFadingOut) {
            exoPlayer.volume = 1.0f
        }

        val rewindSec = currentSettings.autoRewindOnResumeSec
        val pausedForMs = if (lastPauseTimestampMs > 0L) System.currentTimeMillis() - lastPauseTimestampMs else 0L
        if (rewindSec > 0 && pausedForMs > 4_000L && s.currentTrackPositionMs > 1_000L) {
            val fromPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val targetPos = (fromPos - rewindSec * 1000L).coerceAtLeast(0L)
            exoPlayer.seekTo(targetPos)
            logEventAsync(
                EventType.AUTO_REWIND,
                s.currentTrackIndex, fromPos,
                s.currentTrackIndex, targetPos,
                "Auto-rewound ${rewindSec}s for sentence context ($reason)"
            )
        } else {
            logEventAsync(
                EventType.PLAY,
                s.currentTrackIndex, s.currentTrackPositionMs,
                s.currentTrackIndex, s.currentTrackPositionMs,
                reason
            )
        }
        exoPlayer.play()
    }

    fun jumpRelativeSeconds(seconds: Int, isLongJump: Boolean) {
        val s = _state.value
        if (s.tracks.isEmpty()) return
        val fromTrack = exoPlayer.currentMediaItemIndex.coerceIn(0, s.tracks.lastIndex)
        val fromPos = exoPlayer.currentPosition.coerceAtLeast(0L)

        val deltaMs = seconds * 1000L
        val targetTotal = (computeBookElapsed(s.tracks, fromTrack, fromPos) + deltaMs)
            .coerceIn(0L, s.totalBookDurationMs.coerceAtLeast(1L))
        val (toTrack, toPos) = resolveTrackAndPosition(s.tracks, targetTotal)

        exoPlayer.seekTo(toTrack, toPos)
        refreshUiSnapshot()
        persistCurrentPosition()
        logEventAsync(
            if (isLongJump) EventType.LONG_SKIP else EventType.SHORT_SKIP,
            fromTrack, fromPos,
            toTrack, toPos,
            "${if (seconds >= 0) "+" else ""}${seconds}s jump"
        )
    }

    fun skipToPreviousChapter() {
        val s = _state.value
        if (s.tracks.isEmpty()) return
        val fromTrack = exoPlayer.currentMediaItemIndex.coerceIn(0, s.tracks.lastIndex)
        val fromPos = exoPlayer.currentPosition.coerceAtLeast(0L)

        val targetTrack = if (fromPos > 4_000L || fromTrack == 0) fromTrack else fromTrack - 1
        exoPlayer.seekTo(targetTrack, 0L)
        refreshUiSnapshot()
        persistCurrentPosition()
        logEventAsync(
            EventType.CHAPTER_SKIP,
            fromTrack, fromPos,
            targetTrack, 0L,
            "Chapter skip to ${s.tracks[targetTrack].displayTitle}"
        )
    }

    fun skipToNextChapter() {
        val s = _state.value
        if (s.tracks.isEmpty()) return
        val fromTrack = exoPlayer.currentMediaItemIndex.coerceIn(0, s.tracks.lastIndex)
        val fromPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        if (fromTrack < s.tracks.lastIndex) {
            val targetTrack = fromTrack + 1
            exoPlayer.seekTo(targetTrack, 0L)
            refreshUiSnapshot()
            persistCurrentPosition()
            logEventAsync(
                EventType.CHAPTER_SKIP,
                fromTrack, fromPos,
                targetTrack, 0L,
                "Chapter skip to ${s.tracks[targetTrack].displayTitle}"
            )
        }
    }

    fun selectChapter(trackIndex: Int) {
        val s = _state.value
        if (trackIndex !in s.tracks.indices) return
        val fromTrack = exoPlayer.currentMediaItemIndex.coerceIn(0, s.tracks.lastIndex)
        val fromPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        exoPlayer.seekTo(trackIndex, 0L)
        refreshUiSnapshot()
        persistCurrentPosition()
        logEventAsync(
            EventType.CHAPTER_SKIP,
            fromTrack, fromPos,
            trackIndex, 0L,
            "Jumped to chapter ${trackIndex + 1}: ${s.tracks[trackIndex].displayTitle}"
        )
    }

    fun seekToTrackPosition(positionMs: Long) {
        val s = _state.value
        if (s.tracks.isEmpty()) return
        val trackIdx = exoPlayer.currentMediaItemIndex.coerceIn(0, s.tracks.lastIndex)
        val fromPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val clamped = positionMs.coerceIn(0L, s.currentTrackDurationMs.coerceAtLeast(1L))
        exoPlayer.seekTo(trackIdx, clamped)
        refreshUiSnapshot()
        persistCurrentPosition()
        logEventAsync(
            EventType.SCRUB,
            trackIdx, fromPos,
            trackIdx, clamped,
            "Scrubbed from ${formatClock(fromPos)} to ${formatClock(clamped)}"
        )
    }

    fun jumpToExactPosition(trackIndex: Int, positionMs: Long, logDescription: String, eventType: EventType = EventType.REVERTED) {
        val s = _state.value
        if (s.tracks.isEmpty()) return
        val fromTrack = exoPlayer.currentMediaItemIndex.coerceIn(0, s.tracks.lastIndex)
        val fromPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val safeTrack = trackIndex.coerceIn(0, s.tracks.lastIndex)
        val safePos = positionMs.coerceAtLeast(0L)
        exoPlayer.seekTo(safeTrack, safePos)
        refreshUiSnapshot()
        persistCurrentPosition()
        logEventAsync(eventType, fromTrack, fromPos, safeTrack, safePos, logDescription)
    }

    fun revertToHistoryEvent(event: EventHistoryEntity) {
        jumpToExactPosition(
            trackIndex = event.fromTrackIndex,
            positionMs = event.fromPositionMs,
            logDescription = "Reverted to Ch ${event.fromTrackIndex + 1} • ${formatClock(event.fromPositionMs)}",
            eventType = EventType.REVERTED
        )
    }

    fun handleBluetoothNext() {
        when (currentSettings.bluetoothNextAction) {
            BluetoothButtonAction.SHORT_SKIP -> jumpRelativeSeconds(currentSettings.shortSkipSec, false)
            BluetoothButtonAction.LONG_SKIP -> jumpRelativeSeconds(currentSettings.longSkipSec, true)
            BluetoothButtonAction.CHAPTER_SKIP -> skipToNextChapter()
        }
    }

    fun handleBluetoothPrevious() {
        when (currentSettings.bluetoothPrevAction) {
            BluetoothButtonAction.SHORT_SKIP -> jumpRelativeSeconds(-currentSettings.shortSkipSec, false)
            BluetoothButtonAction.LONG_SKIP -> jumpRelativeSeconds(-currentSettings.longSkipSec, true)
            BluetoothButtonAction.CHAPTER_SKIP -> skipToPreviousChapter()
        }
    }

    fun reloadCurrentBookMetadata() {
        val currentBook = _state.value.currentBook ?: return
        val currentId = currentBook.bookId
        scope.launch {
            val freshBook = repository.getBookOnce(currentId)
            val freshTracks = repository.getTracksOnce(currentId)
            if (freshBook != null) {
                val tracks = freshTracks.ifEmpty { _state.value.tracks }
                val metadataChanged = freshBook.coverPath != currentBook.coverPath ||
                    freshBook.title != currentBook.title ||
                    freshBook.author != currentBook.author
                _state.value = _state.value.copy(
                    currentBook = freshBook,
                    tracks = tracks
                )
                if (metadataChanged && exoPlayer.mediaItemCount == tracks.size) {
                    cachedArtworkKey = null
                    val artworkBytes = loadArtworkBytes(freshBook.bookId, freshBook.coverPath)
                    val updatedItems = buildMediaItems(freshBook, tracks, artworkBytes)
                    updatedItems.forEachIndexed { idx, item ->
                        if (idx < exoPlayer.mediaItemCount) {
                            runCatching { exoPlayer.replaceMediaItem(idx, item) }
                        }
                    }
                }
                updateWidget()
            }
        }
    }

    fun persistProgressNow() {
        refreshUiSnapshot()
        flushAccumulatedListening()
        persistCurrentPosition()
    }

    private fun buildMediaItems(
        book: BookEntity,
        tracks: List<TrackEntity>,
        artworkBytes: ByteArray?
    ): List<MediaItem> {
        val authorLabel = book.author.takeIf { it.isNotBlank() && !it.equals("Unknown Author", ignoreCase = true) }
        return tracks.map { track ->
            val artistLine = if (authorLabel != null) {
                "$authorLabel • ${track.displayTitle}"
            } else {
                track.displayTitle
            }
            val meta = MediaMetadata.Builder()
                .setTitle(book.title)
                .setDisplayTitle(book.title)
                .setArtist(artistLine)
                .setSubtitle(track.displayTitle)
                .setAlbumTitle(book.title)
                .setAlbumArtist(book.author)
                .apply {
                    if (artworkBytes != null) {
                        setArtworkData(artworkBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                    }
                }
                .build()
            MediaItem.Builder()
                .setMediaId("${book.bookId}:${track.trackOrder}")
                .setUri(Uri.parse(track.uriString))
                .setMediaMetadata(meta)
                .build()
        }
    }

    private suspend fun loadArtworkBytes(bookId: String, coverPath: String?): ByteArray? {
        val cacheKey = "$bookId::${coverPath.orEmpty()}"
        if (cachedArtworkKey == cacheKey && cachedArtworkBytes != null) {
            return cachedArtworkBytes
        }
        val bytes = withContext(Dispatchers.IO) {
            val fromFile = coverPath?.takeIf { it.isNotBlank() && !it.startsWith("http") }?.let { path ->
                val file = File(path)
                if (file.exists() && file.length() > 0L) {
                    decodeScaledJpeg { opts -> BitmapFactory.decodeFile(file.absolutePath, opts) }
                } else null
            }
            fromFile ?: decodeScaledJpeg { opts ->
                BitmapFactory.decodeResource(context.resources, R.drawable.img_default_cover, opts)
            }
        }
        cachedArtworkKey = cacheKey
        cachedArtworkBytes = bytes
        return bytes
    }

    private fun decodeScaledJpeg(decoder: (BitmapFactory.Options) -> Bitmap?): ByteArray? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            decoder(bounds)
            val rawW = bounds.outWidth
            val rawH = bounds.outHeight
            if (rawW <= 0 || rawH <= 0) return null

            var sampleSize = 1
            while ((rawW / sampleSize) > ARTWORK_MAX_DIM_PX * 2 || (rawH / sampleSize) > ARTWORK_MAX_DIM_PX * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = decoder(decodeOpts) ?: return null
            val out = ByteArrayOutputStream()
            try {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
                out.toByteArray()
            } finally {
                bitmap.recycle()
            }
        }.getOrNull()
    }

    private fun handleBookCompleted() {
        val book = _state.value.currentBook ?: return
        flushAccumulatedListening()
        stopProgressTicker()
        scope.launch {
            repository.updateProgress(
                bookId = book.bookId,
                trackIndex = (_state.value.tracks.lastIndex).coerceAtLeast(0),
                trackPositionMs = _state.value.tracks.lastOrNull()?.durationMs ?: 0L,
                totalElapsedMs = _state.value.totalBookDurationMs,
                totalDurationMs = _state.value.totalBookDurationMs
            )
            // Automated Book Queue
            val queued = repository.getAllBooksOnce()
                .filter { it.queueOrder >= 0 && it.bookId != book.bookId && !it.isAudioArchived }
                .sortedBy { it.queueOrder }
            val nextBook = queued.firstOrNull()
            if (nextBook != null) {
                repository.removeFromQueue(nextBook.bookId)
                openBook(nextBook.bookId, autoPlay = true)
            }
        }
    }

    private fun startProgressTicker() {
        if (tickerJob?.isActive == true) return
        lastTickTimestampMs = System.currentTimeMillis()
        tickerJob = scope.launch {
            while (true) {
                delay(500L)
                if (_state.value.currentBook == null || !exoPlayer.isPlaying) {
                    break
                }
                val now = System.currentTimeMillis()
                if (lastTickTimestampMs > 0L) {
                    val delta = (now - lastTickTimestampMs).coerceIn(0L, 2000L)
                    accumulatedListeningMs += delta
                }
                lastTickTimestampMs = now
                persistCounter++
                if (persistCounter % 10 == 0) {
                    flushAccumulatedListening()
                    persistCurrentPosition()
                }
                refreshUiSnapshot()
            }
        }
    }

    private fun stopProgressTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun flushAccumulatedListening() {
        val delta = accumulatedListeningMs
        if (delta > 0L) {
            accumulatedListeningMs = 0L
            scope.launch {
                repository.recordListeningDelta(delta)
            }
        }
    }

    private fun refreshUiSnapshot() {
        val s = _state.value
        if (s.tracks.isEmpty()) return
        val idx = exoPlayer.currentMediaItemIndex.coerceIn(0, s.tracks.lastIndex)
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val dur = exoPlayer.duration.takeIf { it > 0L && it != C.TIME_UNSET }
            ?: s.tracks[idx].durationMs
        val totalElapsed = computeBookElapsed(s.tracks, idx, pos)
        val totalDur = s.tracks.sumOf { it.durationMs }.coerceAtLeast(dur)
        _state.value = s.copy(
            currentTrackIndex = idx,
            currentTrackPositionMs = pos,
            currentTrackDurationMs = dur,
            totalBookElapsedMs = totalElapsed,
            totalBookDurationMs = totalDur,
            isPlaying = exoPlayer.isPlaying,
            isBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING
        )
    }

    private fun persistCurrentPosition() {
        val s = _state.value
        val book = s.currentBook ?: return
        scope.launch {
            repository.updateProgress(
                bookId = book.bookId,
                trackIndex = s.currentTrackIndex,
                trackPositionMs = s.currentTrackPositionMs,
                totalElapsedMs = s.totalBookElapsedMs,
                totalDurationMs = s.totalBookDurationMs
            )
        }
    }

    private fun logEventAsync(
        type: EventType,
        fromTrack: Int,
        fromPosMs: Long,
        toTrack: Int,
        toPosMs: Long,
        description: String
    ) {
        val bookId = _state.value.currentBook?.bookId ?: return
        scope.launch {
            repository.logEvent(bookId, type, fromTrack, fromPosMs, toTrack, toPosMs, description)
        }
    }

    private fun computeBookElapsed(tracks: List<TrackEntity>, trackIdx: Int, posMs: Long): Long {
        var acc = 0L
        for (i in 0 until trackIdx.coerceIn(0, tracks.size)) {
            acc += tracks[i].durationMs
        }
        return acc + posMs.coerceAtLeast(0L)
    }

    private fun resolveTrackAndPosition(tracks: List<TrackEntity>, totalMs: Long): Pair<Int, Long> {
        var remaining = totalMs.coerceAtLeast(0L)
        tracks.forEachIndexed { idx, track ->
            if (remaining < track.durationMs || idx == tracks.lastIndex) {
                return idx to remaining.coerceIn(0L, track.durationMs.coerceAtLeast(1L))
            }
            remaining -= track.durationMs
        }
        return 0 to 0L
    }

    private fun updateWidget() {
        FolioAudioWidgetProvider.updateAllWidgets(context, _state.value)
    }

    private fun formatClock(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val sec = totalSec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }
}
