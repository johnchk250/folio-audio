package com.example.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.example.data.db.BookEntity
import com.example.data.db.EventHistoryEntity
import com.example.data.db.TrackEntity
import com.example.data.model.AppSettings
import com.example.data.model.BluetoothButtonAction
import com.example.data.model.DspSettings
import com.example.data.model.EventType
import com.example.data.repository.FolioRepository
import com.example.widget.FolioAudioWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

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
    val motionSleepController: MotionSleepController
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val pcmProcessor = MonoAndBoostAudioProcessor()
    private val dspController = AudioDspController()

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    @Volatile
    private var currentSettings: AppSettings = AppSettings()
    private var lastPauseTimestampMs: Long = 0L
    private var lastTickTimestampMs: Long = 0L
    private var tickerJob: Job? = null
    private var persistCounter = 0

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
            .build()
            .apply {
                addListener(playerListener)
            }
    }

    init {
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

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) {
                lastPauseTimestampMs = System.currentTimeMillis()
                persistCurrentPosition()
            } else {
                lastTickTimestampMs = System.currentTimeMillis()
                motionSleepController.startMonitoringSensors()
                ensureForegroundServiceStarted()
                scope.launch { repository.recordListeningDelta(0L, incrementSession = true) }
                applyDspToPlayer(currentSettings.dspSettings)
            }
            refreshUiSnapshot()
            updateWidget()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                handleBookCompleted()
            }
            refreshUiSnapshot()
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
    }

    fun updateSettings(settings: AppSettings) {
        currentSettings = settings
        motionSleepController.shakeToResetEnabled = settings.shakeToResetSleep
        motionSleepController.faceDownPauseEnabled = settings.faceDownPause
        applyDspToPlayer(settings.dspSettings)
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

            // If same book already loaded, just resume or keep state
            if (_state.value.currentBook?.bookId == bookId && exoPlayer.mediaItemCount == tracks.size) {
                if (autoPlay && !exoPlayer.isPlaying) {
                    playWithAutoRewind("Resumed playback")
                }
                return@launch
            }

            val items = tracks.map { track ->
                val meta = MediaMetadata.Builder()
                    .setTitle(track.displayTitle)
                    .setAlbumTitle(book.title)
                    .setArtist(book.author)
                    .build()
                MediaItem.Builder()
                    .setMediaId("${book.bookId}:${track.trackOrder}")
                    .setUri(Uri.parse(track.uriString))
                    .setMediaMetadata(meta)
                    .build()
            }

            val startTrackIdx = book.currentTrackIndex.coerceIn(0, tracks.lastIndex)
            val startPosMs = book.currentTrackPositionMs.coerceAtLeast(0L)

            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            exoPlayer.setMediaItems(items, startTrackIdx, startPosMs)
            exoPlayer.prepare()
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

            startProgressTicker()
            if (autoPlay) {
                exoPlayer.play()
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

    fun togglePlayPause() {
        val s = _state.value
        if (s.currentBook == null) return
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
            logEventAsync(
                EventType.PAUSE,
                s.currentTrackIndex, s.currentTrackPositionMs,
                s.currentTrackIndex, s.currentTrackPositionMs,
                "Paused at ${formatClock(s.currentTrackPositionMs)}"
            )
        } else {
            playWithAutoRewind("Resumed playback")
        }
    }

    private fun playWithAutoRewind(reason: String) {
        val s = _state.value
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
        val currentId = _state.value.currentBook?.bookId ?: return
        scope.launch {
            val freshBook = repository.getBookOnce(currentId)
            val freshTracks = repository.getTracksOnce(currentId)
            if (freshBook != null) {
                _state.value = _state.value.copy(
                    currentBook = freshBook,
                    tracks = freshTracks.ifEmpty { _state.value.tracks }
                )
                updateWidget()
            }
        }
    }

    private fun handleBookCompleted() {
        val book = _state.value.currentBook ?: return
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
        tickerJob = scope.launch {
            while (true) {
                delay(500L)
                if (_state.value.currentBook != null) {
                    val now = System.currentTimeMillis()
                    if (exoPlayer.isPlaying && lastTickTimestampMs > 0L) {
                        val delta = (now - lastTickTimestampMs).coerceIn(0L, 2000L)
                        lastTickTimestampMs = now
                        persistCounter++
                        if (persistCounter % 10 == 0) {
                            repository.recordListeningDelta(delta * 10)
                            persistCurrentPosition()
                        }
                    } else {
                        lastTickTimestampMs = now
                    }
                    refreshUiSnapshot()
                }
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

    private fun ensureForegroundServiceStarted() {
        runCatching {
            val intent = Intent(context, FolioMediaLibraryService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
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
