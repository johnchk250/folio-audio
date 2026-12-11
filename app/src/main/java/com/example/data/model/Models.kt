package com.example.data.model

enum class BookStatus(val label: String) {
    NEW("New"),
    STARTED("Started"),
    FINISHED("Finished")
}

enum class LibraryFilterTab(val label: String) {
    ALL("All"),
    NEW("New"),
    STARTED("Started"),
    FINISHED("Finished")
}

enum class LibrarySortOrder(val label: String) {
    RECENT("Recent Activity"),
    TITLE("Title (A-Z)"),
    PATH("Folder Path"),
    DURATION("Duration"),
    DATE_ADDED("Date Added")
}

enum class PlayerLayoutPreset(val label: String, val subtitle: String) {
    CLASSIC_CENTER("Classic Studio", "Balanced cover art with centered dual-tier deck"),
    ONE_HAND_BOTTOM("One-Hand Reach", "Compact header with controls anchored low for thumb reach"),
    COMPACT_FOCUS("Editorial Focus", "Large metadata typography with streamlined transport bar")
}

enum class BluetoothButtonAction(val label: String) {
    SHORT_SKIP("Short Skip"),
    LONG_SKIP("Long Skip"),
    CHAPTER_SKIP("Next / Prev Chapter")
}

enum class EventType(val label: String) {
    PLAY("Played"),
    PAUSE("Paused"),
    SCRUB("Seeked"),
    CHAPTER_SKIP("Chapter Skip"),
    SHORT_SKIP("Short Jump"),
    LONG_SKIP("Long Jump"),
    AUTO_REWIND("Auto-Rewind Resume"),
    SLEEP_EXPIRED("Sleep Timer Ended"),
    FACE_DOWN_PAUSE("Face-Down Pause"),
    REVERTED("History Reverted")
}

data class DspSettings(
    val playbackSpeed: Float = 1.0f,
    val pitch: Float = 1.0f,
    val skipSilence: Boolean = false,
    val volumeBoostDb: Float = 0f, // 0 to 15 dB
    val noiseReduction: Boolean = false,
    val monoMixdown: Boolean = false,
    val eqEnabled: Boolean = false,
    val eqPresetName: String = "Spoken Voice",
    val eqBandsDb: List<Float> = listOf(-1.5f, 1.0f, 3.0f, 2.5f, 0.5f) // 60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz
)

data class ActionBarConfig(
    val showSearch: Boolean = true,
    val showSort: Boolean = true,
    val showQueue: Boolean = true,
    val showRescan: Boolean = true,
    val showFolderViewToggle: Boolean = true
)

data class AppSettings(
    val rootFolderUris: List<String> = emptyList(),
    val actionBarConfig: ActionBarConfig = ActionBarConfig(),
    val sortOrder: LibrarySortOrder = LibrarySortOrder.RECENT,
    val darkTheme: Boolean = true,
    val shortSkipSec: Int = 10,
    val longSkipSec: Int = 60,
    val autoRewindOnResumeSec: Int = 4,
    val playerLayoutPreset: PlayerLayoutPreset = PlayerLayoutPreset.CLASSIC_CENTER,
    val shakeToResetSleep: Boolean = true,
    val faceDownPause: Boolean = false,
    val bluetoothNextAction: BluetoothButtonAction = BluetoothButtonAction.SHORT_SKIP,
    val bluetoothPrevAction: BluetoothButtonAction = BluetoothButtonAction.SHORT_SKIP,
    val dspSettings: DspSettings = DspSettings()
)

data class FolderNode(
    val name: String,
    val fullPath: String,
    val depth: Int,
    val bookId: String? = null,
    val bookCount: Int = 0
)

data class WebCoverResult(
    val title: String,
    val author: String,
    val artworkUrl: String,
    val source: String
)

data class TranscodeProgress(
    val bookId: String,
    val bookTitle: String,
    val currentTrackIndex: Int,
    val totalTracks: Int,
    val percent: Int,
    val originalBytes: Long,
    val encodedBytes: Long,
    val statusMessage: String,
    val isComplete: Boolean = false,
    val error: String? = null
)

data class SleepTimerState(
    val isActive: Boolean = false,
    val remainingMs: Long = 0L,
    val configuredDurationMs: Long = 0L,
    val endOfChapterMode: Boolean = false,
    val isFadingOut: Boolean = false,
    val lastMotionEvent: String? = null
)

data class CastRouteInfo(
    val id: String,
    val name: String,
    val description: String,
    val isWireless: Boolean,
    val isSelected: Boolean
)
