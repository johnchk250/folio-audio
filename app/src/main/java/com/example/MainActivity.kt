package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.db.BookEntity
import com.example.player.FolioEngineHolder
import com.example.ui.FolioViewModel
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.TimeFormatter
import com.example.ui.screens.BookQueueSheet
import com.example.ui.screens.BookmarksSheet
import com.example.ui.screens.CastRouteSheet
import com.example.ui.screens.ChapterListSheet
import com.example.ui.screens.CharacterSheetModal
import com.example.ui.screens.DspAndEqualizerSheet
import com.example.ui.screens.EventHistorySheet
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SleepTimerSheet
import com.example.ui.screens.SpeedPitchSheet
import com.example.ui.screens.WebCoverLookupSheet
import com.example.ui.theme.FolioAudioTheme

private const val ROUTE_LIBRARY = "library"
private const val ROUTE_PLAYER = "player"
private const val ROUTE_SETTINGS = "settings"

private enum class ActiveSheet {
    NONE, CHAPTERS, SPEED, DSP_EQ, SLEEP, BOOKMARKS, CHARACTERS, HISTORY, CAST, QUEUE, COVER_LOOKUP
}

private data class NavDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN_PLAYER = "com.example.extra.OPEN_PLAYER"
    }

    private var openPlayerSignal by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FolioEngineHolder.ensureInitialized(this)
        if (intent?.getBooleanExtra(EXTRA_OPEN_PLAYER, false) == true) {
            openPlayerSignal++
        }
        enableEdgeToEdge()
        setContent {
            val viewModel: FolioViewModel = viewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()

            FolioAudioTheme(darkTheme = settings.darkTheme) {
                FolioAudioApp(
                    viewModel = viewModel,
                    openPlayerSignal = openPlayerSignal
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false)) {
            openPlayerSignal++
        }
    }

    override fun onStart() {
        super.onStart()
        FolioEngineHolder.ensureInitialized(this)
        FolioEngineHolder.playbackController.connectMediaSession()
    }

    override fun onStop() {
        super.onStop()
        runCatching {
            FolioEngineHolder.playbackController.persistProgressNow()
        }
    }
}

@Composable
private fun FolioAudioApp(
    viewModel: FolioViewModel,
    openPlayerSignal: Int
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val allBooks by viewModel.allBooks.collectAsStateWithLifecycle()
    val filteredBooks by viewModel.filteredBooks.collectAsStateWithLifecycle()
    val folderTreeNodes by viewModel.folderTreeNodes.collectAsStateWithLifecycle()
    val queuedBooks by viewModel.queuedBooks.collectAsStateWithLifecycle()
    val listeningStats by viewModel.listeningStats.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val sleepTimerState by viewModel.sleepTimerState.collectAsStateWithLifecycle()
    val castRoutes by viewModel.castRoutes.collectAsStateWithLifecycle()
    val activeRouteName by viewModel.activeRouteName.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val isSearchVisible by viewModel.isSearchVisible.collectAsStateWithLifecycle()
    val isFolderView by viewModel.isFolderView.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val isScreenLocked by viewModel.isScreenLocked.collectAsStateWithLifecycle()
    val bookmarks by viewModel.activeBookmarks.collectAsStateWithLifecycle()
    val characters by viewModel.activeCharacters.collectAsStateWithLifecycle()
    val events by viewModel.activeEvents.collectAsStateWithLifecycle()
    val webCoverResults by viewModel.webCoverResults.collectAsStateWithLifecycle()
    val isSearchingCovers by viewModel.isSearchingCovers.collectAsStateWithLifecycle()
    val transcodeProgress by viewModel.transcodeProgress.collectAsStateWithLifecycle()
    val aiNotice by viewModel.aiSummaryNotice.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    var activeSheet by remember { mutableStateOf(ActiveSheet.NONE) }
    var coverLookupTargetBook by remember { mutableStateOf<BookEntity?>(null) }

    // Runtime POST_NOTIFICATIONS permission on Android 13+
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            viewModel.showMessage("Enable notification permission in Android Settings to show lock-screen playback controls.")
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(openPlayerSignal) {
        if (openPlayerSignal > 0) {
            navController.navigate(ROUTE_PLAYER) {
                popUpTo(navController.graph.startDestinationId) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    // SAF Directory Tree Picker for Root Audiobook Folders
    val rootFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) viewModel.onRootFolderPicked(uri)
    }

    // SAF Export & Import for Decoupled Local Database / USB Backup
    val backupExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.exportBackupToUri(uri)
    }

    val backupImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importBackupFromUri(uri)
    }

    val navBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStack?.destination?.route ?: ROUTE_LIBRARY

    val destinations = remember {
        listOf(
            NavDestination(ROUTE_LIBRARY, "Library", Icons.Filled.LibraryBooks, Icons.Outlined.LibraryBooks),
            NavDestination(ROUTE_PLAYER, "Player", Icons.Filled.Headphones, Icons.Outlined.Headphones),
            NavDestination(ROUTE_SETTINGS, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings)
        )
    }

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.startDestinationId) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavRail && !isScreenLocked) {
                    Column {
                        if (currentRoute != ROUTE_PLAYER && playbackState.currentBook != null) {
                            MiniPlayerBar(
                                playbackState = playbackState,
                                onOpenPlayer = { navigateTo(ROUTE_PLAYER) },
                                onTogglePlayPause = { viewModel.togglePlayPause() },
                                onShortRewind = { viewModel.shortJump(forward = false) }
                            )
                        }
                        NavigationBar(
                            windowInsets = WindowInsets.navigationBars,
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            destinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = { Text(dest.label) },
                                    modifier = Modifier.testTag("nav_${dest.route}")
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail && !isScreenLocked) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        destinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_LIBRARY
                    ) {
                        composable(ROUTE_LIBRARY) {
                            LibraryScreen(
                                allBooks = allBooks,
                                filteredBooks = filteredBooks,
                                folderTreeNodes = folderTreeNodes,
                                settings = settings,
                                selectedTab = selectedTab,
                                searchQuery = searchQuery,
                                isSearchVisible = isSearchVisible,
                                isFolderView = isFolderView,
                                isScanning = isScanning,
                                activeBookId = playbackState.currentBook?.bookId,
                                queuedCount = queuedBooks.size,
                                onSelectTab = { viewModel.selectTab(it) },
                                onToggleSearch = { viewModel.toggleSearchBar() },
                                onSearchQueryChange = { viewModel.updateSearchQuery(it) },
                                onSortSelected = { viewModel.updateSortOrder(it) },
                                onToggleFolderView = { viewModel.toggleFolderView() },
                                onOpenQueueSheet = { activeSheet = ActiveSheet.QUEUE },
                                onRescan = { viewModel.rescanLibrary() },
                                onPickRootFolder = { rootFolderPicker.launch(null) },
                                onCreateSampleFolder = { viewModel.createSampleAudiobookRoot() },
                                onOpenBook = { bookId ->
                                    viewModel.openBook(bookId, autoPlay = true)
                                    navigateTo(ROUTE_PLAYER)
                                },
                                onToggleQueue = { viewModel.toggleBookInQueue(it) },
                                onMarkStatus = { id, status -> viewModel.markBookStatus(id, status) },
                                onFetchCoverForBook = { book ->
                                    coverLookupTargetBook = book
                                    activeSheet = ActiveSheet.COVER_LOOKUP
                                    viewModel.searchWebCovers("${book.title} ${book.author}")
                                }
                            )
                        }

                        composable(ROUTE_PLAYER) {
                            PlayerScreen(
                                playbackState = playbackState,
                                settings = settings,
                                sleepTimerState = sleepTimerState,
                                activeRouteName = activeRouteName,
                                isScreenLocked = isScreenLocked,
                                bookmarkCount = bookmarks.size,
                                characterCount = characters.size,
                                onTogglePlayPause = { viewModel.togglePlayPause() },
                                onShortJump = { viewModel.shortJump(it) },
                                onLongJump = { viewModel.longJump(it) },
                                onPrevChapter = { viewModel.skipPreviousChapter() },
                                onNextChapter = { viewModel.skipNextChapter() },
                                onSeekTrack = { viewModel.seekToTrackPosition(it) },
                                onOpenChapters = { activeSheet = ActiveSheet.CHAPTERS },
                                onOpenSpeedSheet = { activeSheet = ActiveSheet.SPEED },
                                onOpenSleepSheet = { activeSheet = ActiveSheet.SLEEP },
                                onOpenDspSheet = { activeSheet = ActiveSheet.DSP_EQ },
                                onOpenEqSheet = { activeSheet = ActiveSheet.DSP_EQ },
                                onOpenBookmarks = { activeSheet = ActiveSheet.BOOKMARKS },
                                onOpenCharacters = { activeSheet = ActiveSheet.CHARACTERS },
                                onOpenHistory = { activeSheet = ActiveSheet.HISTORY },
                                onOpenCastSheet = {
                                    viewModel.refreshCastRoutes()
                                    activeSheet = ActiveSheet.CAST
                                },
                                onOpenCoverLookup = {
                                    val book = playbackState.currentBook ?: return@PlayerScreen
                                    coverLookupTargetBook = book
                                    activeSheet = ActiveSheet.COVER_LOOKUP
                                    viewModel.searchWebCovers("${book.title} ${book.author}")
                                },
                                onToggleScreenLock = { viewModel.toggleScreenLock() },
                                onUnlockScreen = { viewModel.unlockScreen() },
                                onNavigateToLibrary = { navigateTo(ROUTE_LIBRARY) }
                            )
                        }

                        composable(ROUTE_SETTINGS) {
                            SettingsScreen(
                                settings = settings,
                                books = allBooks,
                                stats = listeningStats,
                                decoupledDbPath = viewModel.getDecoupledDbPath(),
                                transcodeProgress = transcodeProgress,
                                onAddRootFolder = { rootFolderPicker.launch(null) },
                                onRemoveRootFolder = { viewModel.removeRootFolder(it) },
                                onRescan = { viewModel.rescanLibrary() },
                                onCreateSampleFolder = { viewModel.createSampleAudiobookRoot() },
                                onStartOpusTranscode = { viewModel.startOpusTranscode(it) },
                                onExportBackup = { backupExportLauncher.launch("folio_audio_backup.json") },
                                onImportBackup = { backupImportLauncher.launch(arrayOf("application/json", "*/*")) },
                                onUpdateActionBar = { viewModel.updateActionBarConfig(it) },
                                onUpdateDarkTheme = { viewModel.updateDarkTheme(it) },
                                onUpdateSkipIntervals = { s, l, r -> viewModel.updateSkipIntervals(s, l, r) },
                                onUpdateLayoutPreset = { viewModel.updateLayoutPreset(it) },
                                onUpdateSensors = { shake, face -> viewModel.updateSensorSettings(shake, face) },
                                onUpdateBluetooth = { next, prev -> viewModel.updateBluetoothMapping(next, prev) }
                            )
                        }
                    }
                }
            }
        }
    }

    // --- Modal Bottom Sheets ---
    when (activeSheet) {
        ActiveSheet.CHAPTERS -> ChapterListSheet(
            tracks = playbackState.tracks,
            currentTrackIndex = playbackState.currentTrackIndex,
            onSelectChapter = { viewModel.selectChapter(it) },
            onDismiss = { activeSheet = ActiveSheet.NONE }
        )

        ActiveSheet.SPEED -> SpeedPitchSheet(
            settings = settings,
            onUpdateDsp = { transform -> viewModel.updateDsp(transform) },
            onDismiss = { activeSheet = ActiveSheet.NONE }
        )

        ActiveSheet.DSP_EQ -> DspAndEqualizerSheet(
            settings = settings,
            onUpdateDsp = { transform -> viewModel.updateDsp(transform) },
            onDismiss = { activeSheet = ActiveSheet.NONE }
        )

        ActiveSheet.SLEEP -> SleepTimerSheet(
            sleepState = sleepTimerState,
            settings = settings,
            onStartMinutes = { viewModel.startSleepTimerMinutes(it) },
            onStartEndOfChapter = { viewModel.startSleepEndOfChapter() },
            onCancel = { viewModel.cancelSleepTimer() },
            onToggleSensors = { shake, face -> viewModel.updateSensorSettings(shake, face) },
            onTestShakeReset = { viewModel.testMotionExtend() },
            onDismiss = { activeSheet = ActiveSheet.NONE }
        )

        ActiveSheet.BOOKMARKS -> BookmarksSheet(
            bookmarks = bookmarks,
            currentTimestampLabel = TimeFormatter.formatClock(playbackState.currentTrackPositionMs),
            onAddBookmark = { viewModel.addBookmarkAtCurrentPosition(it) },
            onJumpBookmark = { viewModel.jumpToBookmark(it) },
            onDeleteBookmark = { viewModel.deleteBookmark(it) },
            onDismiss = { activeSheet = ActiveSheet.NONE }
        )

        ActiveSheet.CHARACTERS -> CharacterSheetModal(
            bookTitle = playbackState.currentBook?.title ?: "Current Audiobook",
            characters = characters,
            aiNotice = aiNotice,
            onSaveCharacter = { id, name, role, notes -> viewModel.saveCharacter(id, name, role, notes) },
            onDeleteCharacter = { viewModel.deleteCharacter(it) },
            onGenerateAiSummary = { viewModel.generateAiSummaryForCharacter(it) },
            onDismiss = { activeSheet = ActiveSheet.NONE }
        )

        ActiveSheet.HISTORY -> EventHistorySheet(
            events = events,
            onRevert = { viewModel.revertToEvent(it) },
            onClear = { viewModel.clearEventHistory() },
            onDismiss = { activeSheet = ActiveSheet.NONE }
        )

        ActiveSheet.CAST -> CastRouteSheet(
            routes = castRoutes,
            onSelectRoute = { viewModel.selectCastRoute(it) },
            onOpenSystemCast = { viewModel.openSystemCastPicker() },
            onDismiss = { activeSheet = ActiveSheet.NONE }
        )

        ActiveSheet.QUEUE -> BookQueueSheet(
            queuedBooks = queuedBooks,
            onPlayBook = { id ->
                viewModel.openBook(id, autoPlay = true)
                navigateTo(ROUTE_PLAYER)
            },
            onMoveItem = { from, to -> viewModel.moveQueuedBook(from, to) },
            onRemove = { viewModel.toggleBookInQueue(it) },
            onDismiss = { activeSheet = ActiveSheet.NONE }
        )

        ActiveSheet.COVER_LOOKUP -> {
            val target = coverLookupTargetBook ?: playbackState.currentBook
            if (target != null) {
                WebCoverLookupSheet(
                    targetBook = target,
                    results = webCoverResults,
                    isSearching = isSearchingCovers,
                    onSearch = { viewModel.searchWebCovers(it) },
                    onApplyCover = { book, cover, updateMeta ->
                        viewModel.applyWebCover(book.bookId, cover, updateMeta)
                    },
                    onDismiss = { activeSheet = ActiveSheet.NONE }
                )
            }
        }

        ActiveSheet.NONE -> Unit
    }
}
