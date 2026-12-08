package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.db.BookEntity
import com.example.data.db.BookmarkEntity
import com.example.data.db.CharacterEntity
import com.example.data.db.EventHistoryEntity
import com.example.data.db.ListeningStatEntity
import com.example.data.model.ActionBarConfig
import com.example.data.model.AppSettings
import com.example.data.model.BluetoothButtonAction
import com.example.data.model.CastRouteInfo
import com.example.data.model.DspSettings
import com.example.data.model.FolderNode
import com.example.data.model.LibraryFilterTab
import com.example.data.model.LibrarySortOrder
import com.example.data.model.PlayerLayoutPreset
import com.example.data.model.SleepTimerState
import com.example.data.model.TranscodeProgress
import com.example.data.model.WebCoverResult
import com.example.player.FolioEngineHolder
import com.example.player.PlaybackUiState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class FolioViewModel(application: Application) : AndroidViewModel(application) {

    init {
        FolioEngineHolder.ensureInitialized(application)
    }

    private val repository = FolioEngineHolder.repository
    private val settingsRepo = FolioEngineHolder.settingsRepository
    private val playbackController = FolioEngineHolder.playbackController
    private val motionSleepController = FolioEngineHolder.motionSleepController
    private val castRouteManager = FolioEngineHolder.castRouteManager

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val allBooks: StateFlow<List<BookEntity>> = repository.allBooks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val queuedBooks: StateFlow<List<BookEntity>> = repository.queuedBooks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val listeningStats: StateFlow<List<ListeningStatEntity>> = repository.listeningStats
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playbackState: StateFlow<PlaybackUiState> = playbackController.state
    val sleepTimerState: StateFlow<SleepTimerState> = motionSleepController.state
    val castRoutes: StateFlow<List<CastRouteInfo>> = castRouteManager.routes
    val activeRouteName: StateFlow<String> = castRouteManager.activeRouteName

    private val _selectedTab = MutableStateFlow(LibraryFilterTab.ALL)
    val selectedTab: StateFlow<LibraryFilterTab> = _selectedTab.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isSearchVisible = MutableStateFlow(false)
    val isSearchVisible: StateFlow<Boolean> = _isSearchVisible.asStateFlow()

    private val _isFolderView = MutableStateFlow(false)
    val isFolderView: StateFlow<Boolean> = _isFolderView.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _isScreenLocked = MutableStateFlow(false)
    val isScreenLocked: StateFlow<Boolean> = _isScreenLocked.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _webCoverResults = MutableStateFlow<List<WebCoverResult>>(emptyList())
    val webCoverResults: StateFlow<List<WebCoverResult>> = _webCoverResults.asStateFlow()

    private val _isSearchingCovers = MutableStateFlow(false)
    val isSearchingCovers: StateFlow<Boolean> = _isSearchingCovers.asStateFlow()

    private val _transcodeProgress = MutableStateFlow<TranscodeProgress?>(null)
    val transcodeProgress: StateFlow<TranscodeProgress?> = _transcodeProgress.asStateFlow()

    private val _aiSummaryNotice = MutableStateFlow<String?>(null)
    val aiSummaryNotice: StateFlow<String?> = _aiSummaryNotice.asStateFlow()

    val filteredBooks: StateFlow<List<BookEntity>> = combine(
        allBooks,
        _selectedTab,
        _searchQuery,
        settings.map { it.sortOrder }.distinctUntilChanged()
    ) { books, tab, query, sort ->
        val byTab = when (tab) {
            LibraryFilterTab.ALL -> books
            LibraryFilterTab.NEW -> books.filter { it.status == "NEW" }
            LibraryFilterTab.STARTED -> books.filter { it.status == "STARTED" }
            LibraryFilterTab.FINISHED -> books.filter { it.status == "FINISHED" }
        }
        val byQuery = if (query.isBlank()) {
            byTab
        } else {
            val q = query.trim().lowercase()
            byTab.filter {
                it.title.lowercase().contains(q) ||
                    it.author.lowercase().contains(q) ||
                    it.series.lowercase().contains(q) ||
                    it.relativePath.lowercase().contains(q)
            }
        }
        when (sort) {
            LibrarySortOrder.RECENT -> byQuery.sortedWith(
                compareByDescending<BookEntity> { it.lastPlayedAt }.thenByDescending { it.dateAdded }
            )
            LibrarySortOrder.TITLE -> byQuery.sortedBy { it.title.lowercase() }
            LibrarySortOrder.PATH -> byQuery.sortedBy { it.relativePath.lowercase() }
            LibrarySortOrder.DURATION -> byQuery.sortedByDescending { it.totalDurationMs }
            LibrarySortOrder.DATE_ADDED -> byQuery.sortedByDescending { it.dateAdded }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folderTreeNodes: StateFlow<List<FolderNode>> = filteredBooks.map { books ->
        buildFolderTree(books)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val currentBookIdFlow = playbackState.map { it.currentBook?.bookId }.distinctUntilChanged()

    val activeBookmarks: StateFlow<List<BookmarkEntity>> = currentBookIdFlow
        .flatMapLatest { id -> if (id != null) repository.observeBookmarks(id) else flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeCharacters: StateFlow<List<CharacterEntity>> = currentBookIdFlow
        .flatMapLatest { id -> if (id != null) repository.observeCharacters(id) else flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeEvents: StateFlow<List<EventHistoryEntity>> = currentBookIdFlow
        .flatMapLatest { id -> if (id != null) repository.observeEvents(id) else flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            settings.collect { appSettings ->
                playbackController.updateSettings(appSettings)
            }
        }
        // Auto-load most recently played book into player bar (paused) if available
        viewModelScope.launch {
            allBooks.collect { books ->
                if (playbackState.value.currentBook == null && books.isNotEmpty()) {
                    val candidate = books.firstOrNull { !it.isAudioArchived }
                    if (candidate != null) {
                        playbackController.openBook(candidate.bookId, autoPlay = false)
                    }
                }
            }
        }
    }

    // --- Library & Storage ---

    fun selectTab(tab: LibraryFilterTab) {
        _selectedTab.value = tab
    }

    fun updateSearchQuery(q: String) {
        _searchQuery.value = q
    }

    fun toggleSearchBar() {
        val next = !_isSearchVisible.value
        _isSearchVisible.value = next
        if (!next) _searchQuery.value = ""
    }

    fun toggleFolderView() {
        _isFolderView.value = !_isFolderView.value
    }

    fun updateSortOrder(order: LibrarySortOrder) {
        viewModelScope.launch { settingsRepo.updateSortOrder(order) }
    }

    fun onRootFolderPicked(treeUri: Uri) {
        val app = getApplication<Application>()
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            app.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        viewModelScope.launch {
            settingsRepo.addRootFolder(treeUri.toString())
            rescanLibrary(settings.value.rootFolderUris + treeUri.toString())
        }
    }

    fun removeRootFolder(uri: String) {
        viewModelScope.launch {
            settingsRepo.removeRootFolder(uri)
            val remaining = settings.value.rootFolderUris.filter { it != uri }
            rescanLibrary(remaining)
        }
    }

    fun createSampleAudiobookRoot() {
        viewModelScope.launch {
            _isScanning.value = true
            runCatching {
                val sampleRootUri = repository.createSampleRootFolder()
                settingsRepo.addRootFolder(sampleRootUri)
                val allRoots = (settings.value.rootFolderUris + sampleRootUri).distinct()
                val summary = repository.scanRoots(allRoots)
                showMessage("Indexed ${summary.booksFound} audiobooks • .nomedia verified in ${summary.nomediaVerifiedCount} root(s)")
            }.onFailure {
                showMessage("Failed creating sample folder: ${it.localizedMessage}")
            }
            _isScanning.value = false
        }
    }

    fun rescanLibrary(overrideRoots: List<String>? = null) {
        viewModelScope.launch {
            val roots = (overrideRoots ?: settings.value.rootFolderUris).distinct()
            if (roots.isEmpty()) {
                showMessage("Assign a root folder in Settings first.")
                return@launch
            }
            _isScanning.value = true
            runCatching {
                val summary = repository.scanRoots(roots)
                val archiveMsg = if (summary.archivedPreserved > 0) {
                    " • ${summary.archivedPreserved} archived histories preserved"
                } else ""
                showMessage("Scan complete: ${summary.booksFound} books indexed$archiveMsg")
            }.onFailure {
                showMessage("Folder scan error: ${it.localizedMessage}")
            }
            _isScanning.value = false
        }
    }

    fun markBookStatus(bookId: String, status: String) {
        viewModelScope.launch {
            repository.markBookStatus(bookId, status)
            playbackController.reloadCurrentBookMetadata()
        }
    }

    fun toggleBookInQueue(book: BookEntity) {
        viewModelScope.launch {
            val wasQueued = book.queueOrder >= 0
            repository.toggleQueue(book)
            showMessage(if (wasQueued) "Removed \"${book.title}\" from queue" else "Added \"${book.title}\" to Up Next queue")
        }
    }

    fun moveQueuedBook(fromIndex: Int, toIndex: Int) {
        val list = queuedBooks.value.toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices) return
        val item = list.removeAt(fromIndex)
        list.add(toIndex, item)
        viewModelScope.launch {
            repository.moveQueueItem(list.map { it.bookId })
        }
    }

    // --- Playback & Controls ---

    fun openBook(bookId: String, autoPlay: Boolean = true) {
        playbackController.openBook(bookId, autoPlay)
    }

    fun togglePlayPause() = playbackController.togglePlayPause()

    fun shortJump(forward: Boolean) {
        val sec = settings.value.shortSkipSec
        playbackController.jumpRelativeSeconds(if (forward) sec else -sec, isLongJump = false)
    }

    fun longJump(forward: Boolean) {
        val sec = settings.value.longSkipSec
        playbackController.jumpRelativeSeconds(if (forward) sec else -sec, isLongJump = true)
    }

    fun skipPreviousChapter() = playbackController.skipToPreviousChapter()
    fun skipNextChapter() = playbackController.skipToNextChapter()
    fun selectChapter(trackIndex: Int) = playbackController.selectChapter(trackIndex)
    fun seekToTrackPosition(positionMs: Long) = playbackController.seekToTrackPosition(positionMs)

    fun toggleScreenLock() {
        _isScreenLocked.value = !_isScreenLocked.value
    }

    fun unlockScreen() {
        _isScreenLocked.value = false
    }

    // --- DSP & Audio Processing ---

    fun updateDsp(transform: (DspSettings) -> DspSettings) {
        viewModelScope.launch {
            val updated = transform(settings.value.dspSettings)
            settingsRepo.updateDspSettings(updated)
        }
    }

    // --- Sleep Timer & Motion ---

    fun startSleepTimerMinutes(minutes: Int) {
        motionSleepController.startSleepTimer(minutes)
        showMessage("Sleep timer set for $minutes min (shake to extend)")
    }

    fun startSleepEndOfChapter() {
        motionSleepController.startEndOfChapterTimer()
        showMessage("Will pause at the end of current chapter")
    }

    fun cancelSleepTimer() {
        motionSleepController.cancelSleepTimer()
        showMessage("Sleep timer cancelled")
    }

    fun testMotionExtend() {
        motionSleepController.simulateMotionReset()
    }

    // --- Bookmarks, Characters & Event History ---

    fun addBookmarkAtCurrentPosition(note: String) {
        val s = playbackState.value
        val book = s.currentBook ?: return
        viewModelScope.launch {
            repository.addBookmark(
                bookId = book.bookId,
                trackIndex = s.currentTrackIndex,
                trackTitle = s.currentTrack?.displayTitle ?: "Chapter ${s.currentTrackIndex + 1}",
                positionMs = s.currentTrackPositionMs,
                totalBookPositionMs = s.totalBookElapsedMs,
                note = note
            )
            showMessage("Bookmark saved")
        }
    }

    fun jumpToBookmark(bookmark: BookmarkEntity) {
        playbackController.jumpToExactPosition(
            trackIndex = bookmark.trackIndex,
            positionMs = bookmark.positionMs,
            logDescription = "Jumped to bookmark: ${bookmark.note}"
        )
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch { repository.deleteBookmark(id) }
    }

    fun saveCharacter(existingId: Long, name: String, role: String, notes: String) {
        val bookId = playbackState.value.currentBook?.bookId ?: return
        if (name.isBlank()) return
        viewModelScope.launch {
            val existing = activeCharacters.value.find { it.id == existingId }
            repository.saveCharacter(
                CharacterEntity(
                    id = existingId,
                    bookId = bookId,
                    name = name.trim(),
                    role = role.trim(),
                    notes = notes.trim(),
                    aiSummary = existing?.aiSummary.orEmpty()
                )
            )
        }
    }

    fun deleteCharacter(id: Long) {
        viewModelScope.launch { repository.deleteCharacter(id) }
    }

    fun generateAiSummaryForCharacter(character: CharacterEntity) {
        val book = playbackState.value.currentBook ?: return
        viewModelScope.launch {
            val res = repository.generateCharacterAiSummary(
                bookTitle = book.title,
                author = book.author,
                character = character,
                allCharacters = activeCharacters.value
            )
            _aiSummaryNotice.value = res.notice
        }
    }

    fun revertToEvent(event: EventHistoryEntity) {
        playbackController.revertToHistoryEvent(event)
        showMessage("Reverted position to Chapter ${event.fromTrackIndex + 1}")
    }

    fun clearEventHistory() {
        val bookId = playbackState.value.currentBook?.bookId ?: return
        viewModelScope.launch { repository.clearEvents(bookId) }
    }

    // --- Web Cover & Metadata Lookup ---

    fun searchWebCovers(query: String) {
        viewModelScope.launch {
            _isSearchingCovers.value = true
            repository.searchWebCovers(query)
                .onSuccess { _webCoverResults.value = it }
                .onFailure { showMessage("Cover lookup failed: ${it.localizedMessage}") }
            _isSearchingCovers.value = false
        }
    }

    fun applyWebCover(bookId: String, cover: WebCoverResult, updateMetadata: Boolean) {
        viewModelScope.launch {
            repository.applyWebCover(bookId, cover, updateMetadata)
                .onSuccess {
                    playbackController.reloadCurrentBookMetadata()
                    showMessage("Updated cover art from ${cover.source}")
                }
                .onFailure {
                    showMessage("Could not save cover: ${it.localizedMessage}")
                }
        }
    }

    // --- Opus Transcoder ---

    fun startOpusTranscode(book: BookEntity) {
        viewModelScope.launch {
            repository.transcodeBookToOpus(book.bookId, book.title).collect { progress ->
                _transcodeProgress.value = progress
                if (progress.isComplete) {
                    playbackController.reloadCurrentBookMetadata()
                    showMessage(progress.statusMessage)
                }
            }
        }
    }

    fun clearTranscodeProgress() {
        _transcodeProgress.value = null
    }

    // --- Wireless Cast ---

    fun refreshCastRoutes() = castRouteManager.refreshRoutes()

    fun selectCastRoute(routeId: String) {
        castRouteManager.selectRouteById(routeId)
        showMessage("Audio output route updated")
    }

    fun openSystemCastPicker() {
        if (!castRouteManager.openSystemCastPicker()) {
            showMessage("System Cast picker is unavailable on this device")
        }
    }

    // --- Backup & Settings ---

    fun exportBackupToUri(uri: Uri) {
        viewModelScope.launch {
            repository.exportBackup(uri)
                .onSuccess { showMessage(it) }
                .onFailure { showMessage("Backup failed: ${it.localizedMessage}") }
        }
    }

    fun importBackupFromUri(uri: Uri) {
        viewModelScope.launch {
            repository.importBackup(uri)
                .onSuccess { showMessage(it) }
                .onFailure { showMessage("Restore failed: ${it.localizedMessage}") }
        }
    }

    fun getDecoupledDbPath(): String = repository.getDecoupledDbPath()

    fun updateActionBarConfig(config: ActionBarConfig) {
        viewModelScope.launch { settingsRepo.updateActionBarConfig(config) }
    }

    fun updateDarkTheme(dark: Boolean) {
        viewModelScope.launch { settingsRepo.updateDarkTheme(dark) }
    }

    fun updateSkipIntervals(shortSec: Int, longSec: Int, autoRewindSec: Int) {
        viewModelScope.launch { settingsRepo.updateSkipIntervals(shortSec, longSec, autoRewindSec) }
    }

    fun updateLayoutPreset(preset: PlayerLayoutPreset) {
        viewModelScope.launch { settingsRepo.updateLayoutPreset(preset) }
    }

    fun updateSensorSettings(shakeToReset: Boolean, faceDownPause: Boolean) {
        viewModelScope.launch { settingsRepo.updateSensorSettings(shakeToReset, faceDownPause) }
    }

    fun updateBluetoothMapping(next: BluetoothButtonAction, prev: BluetoothButtonAction) {
        viewModelScope.launch { settingsRepo.updateBluetoothMapping(next, prev) }
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    private fun buildFolderTree(books: List<BookEntity>): List<FolderNode> {
        val nodes = mutableListOf<FolderNode>()
        val seenDirs = mutableSetOf<String>()
        val sorted = books.sortedBy { it.relativePath.lowercase() }
        for (book in sorted) {
            val parts = book.relativePath.split(" / ").filter { it.isNotBlank() }
            if (parts.isEmpty()) continue
            for (depth in 0 until parts.lastIndex) {
                val pathPrefix = parts.subList(0, depth + 1).joinToString(" / ")
                if (seenDirs.add(pathPrefix)) {
                    val count = sorted.count { it.relativePath.startsWith("$pathPrefix / ") }
                    nodes.add(
                        FolderNode(
                            name = parts[depth],
                            fullPath = pathPrefix,
                            depth = depth,
                            bookId = null,
                            bookCount = count
                        )
                    )
                }
            }
            nodes.add(
                FolderNode(
                    name = parts.last(),
                    fullPath = book.relativePath,
                    depth = parts.lastIndex,
                    bookId = book.bookId,
                    bookCount = 1
                )
            )
        }
        return nodes
    }
}
