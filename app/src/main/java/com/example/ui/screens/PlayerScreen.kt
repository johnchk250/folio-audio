package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.AppSettings
import com.example.data.model.PlayerLayoutPreset
import com.example.data.model.SleepTimerState
import com.example.player.PlaybackUiState
import com.example.ui.components.BookCoverImage
import com.example.ui.components.TimeFormatter
import com.example.ui.theme.MonoTimestampStyle

@Composable
fun PlayerScreen(
    playbackState: PlaybackUiState,
    settings: AppSettings,
    sleepTimerState: SleepTimerState,
    activeRouteName: String,
    isScreenLocked: Boolean,
    bookmarkCount: Int,
    characterCount: Int,
    onTogglePlayPause: () -> Unit,
    onShortJump: (Boolean) -> Unit,
    onLongJump: (Boolean) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSeekTrack: (Long) -> Unit,
    onOpenChapters: () -> Unit,
    onOpenSpeedSheet: () -> Unit,
    onOpenSleepSheet: () -> Unit,
    onOpenDspSheet: () -> Unit,
    onOpenEqSheet: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenCharacters: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenCastSheet: () -> Unit,
    onOpenCoverLookup: () -> Unit,
    onToggleScreenLock: () -> Unit,
    onUnlockScreen: () -> Unit,
    onNavigateToLibrary: () -> Unit
) {
    val book = playbackState.currentBook
    val primaryColor = MaterialTheme.colorScheme.primary
    val bgColor = MaterialTheme.colorScheme.background

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            primaryColor.copy(alpha = 0.14f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.22f),
                        radius = size.width * 0.85f
                    )
                )
            }
    ) {
        if (book == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Filled.LibraryMusic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "No Audiobook Selected",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Choose any indexed audiobook from your Library to start listening with Studio DSP and chapter controls.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = onNavigateToLibrary,
                    modifier = Modifier.testTag("player_empty_go_library")
                ) {
                    Text("Browse Library")
                }
            }
        } else {
            val scrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top Status Strip (Active DSP badges + Output Route)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = book.series.ifBlank { book.author }.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Chapter ${playbackState.currentTrackIndex + 1} of ${playbackState.tracks.size.coerceAtLeast(1)} • $activeRouteName",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .clickable(onClick = onOpenChapters)
                            .testTag("player_chapters_chip")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                                contentDescription = "Open chapters",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text("Chapters", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Layout Preset Adapts Cover / Controls Placement
                when (settings.playerLayoutPreset) {
                    PlayerLayoutPreset.CLASSIC_CENTER -> {
                        CoverArtworkBlock(
                            coverPath = book.coverPath,
                            title = book.title,
                            sizeFraction = 0.68f,
                            onFetchCover = onOpenCoverLookup
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        BookTitleAndChapterBlock(
                            title = book.title,
                            author = book.author,
                            chapterTitle = playbackState.currentTrack?.displayTitle ?: "Chapter ${playbackState.currentTrackIndex + 1}",
                            onOpenChapters = onOpenChapters
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        SeekAndTimestampSection(playbackState = playbackState, onSeekTrack = onSeekTrack)
                        Spacer(modifier = Modifier.height(16.dp))
                        DualTierTransportDeck(
                            isPlaying = playbackState.isPlaying,
                            shortSkipSec = settings.shortSkipSec,
                            longSkipSec = settings.longSkipSec,
                            onTogglePlayPause = onTogglePlayPause,
                            onShortJump = onShortJump,
                            onLongJump = onLongJump,
                            onPrevChapter = onPrevChapter,
                            onNextChapter = onNextChapter,
                            onLongPressChapter = onOpenChapters
                        )
                    }

                    PlayerLayoutPreset.ONE_HAND_BOTTOM -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 560.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(modifier = Modifier.size(104.dp)) {
                                BookCoverImage(
                                    coverPath = book.coverPath,
                                    contentDescription = book.title,
                                    modifier = Modifier.fillMaxSize(),
                                    cornerRadius = 16.dp
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                        .size(30.dp)
                                        .clickable(onClick = onOpenCoverLookup)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Filled.ImageSearch,
                                            contentDescription = "Fetch cover",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = book.title,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = book.author,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = playbackState.currentTrack?.displayTitle ?: "Chapter ${playbackState.currentTrackIndex + 1}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable(onClick = onOpenChapters)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(26.dp))
                        SeekAndTimestampSection(playbackState = playbackState, onSeekTrack = onSeekTrack)
                        Spacer(modifier = Modifier.height(20.dp))
                        DualTierTransportDeck(
                            isPlaying = playbackState.isPlaying,
                            shortSkipSec = settings.shortSkipSec,
                            longSkipSec = settings.longSkipSec,
                            onTogglePlayPause = onTogglePlayPause,
                            onShortJump = onShortJump,
                            onLongJump = onLongJump,
                            onPrevChapter = onPrevChapter,
                            onNextChapter = onNextChapter,
                            onLongPressChapter = onOpenChapters
                        )
                    }

                    PlayerLayoutPreset.COMPACT_FOCUS -> {
                        BookTitleAndChapterBlock(
                            title = book.title,
                            author = book.author,
                            chapterTitle = playbackState.currentTrack?.displayTitle ?: "Chapter ${playbackState.currentTrackIndex + 1}",
                            onOpenChapters = onOpenChapters
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        CoverArtworkBlock(
                            coverPath = book.coverPath,
                            title = book.title,
                            sizeFraction = 0.54f,
                            onFetchCover = onOpenCoverLookup
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        DualTierTransportDeck(
                            isPlaying = playbackState.isPlaying,
                            shortSkipSec = settings.shortSkipSec,
                            longSkipSec = settings.longSkipSec,
                            onTogglePlayPause = onTogglePlayPause,
                            onShortJump = onShortJump,
                            onLongJump = onLongJump,
                            onPrevChapter = onPrevChapter,
                            onNextChapter = onNextChapter,
                            onLongPressChapter = onOpenChapters
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        SeekAndTimestampSection(playbackState = playbackState, onSeekTrack = onSeekTrack)
                    }
                }

                // Active Sleep Timer / Error Notice Banner
                if (sleepTimerState.isActive || sleepTimerState.lastMotionEvent != null) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 560.dp)
                            .clickable(onClick = onOpenSleepSheet)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Bedtime,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = when {
                                    sleepTimerState.isActive && sleepTimerState.endOfChapterMode -> "Sleep Timer: End of current chapter"
                                    sleepTimerState.isActive -> "Sleep in ${TimeFormatter.formatClock(sleepTimerState.remainingMs)}${if (sleepTimerState.isFadingOut) " • Fading out" else " • Shake to extend"}"
                                    else -> sleepTimerState.lastMotionEvent.orEmpty()
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }

                if (playbackState.errorMessage != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Text(
                            text = playbackState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Quick-Toggle Utility Ribbon
                QuickUtilityRibbon(
                    settings = settings,
                    sleepTimerState = sleepTimerState,
                    bookmarkCount = bookmarkCount,
                    characterCount = characterCount,
                    isScreenLocked = isScreenLocked,
                    onSpeed = onOpenSpeedSheet,
                    onSleep = onOpenSleepSheet,
                    onBoost = onOpenDspSheet,
                    onEq = onOpenEqSheet,
                    onBookmarks = onOpenBookmarks,
                    onCharacters = onOpenCharacters,
                    onHistory = onOpenHistory,
                    onCast = onOpenCastSheet,
                    onScreenLock = onToggleScreenLock
                )

                Spacer(modifier = Modifier.height(28.dp))
            }
        }

        // Pocket Touch Lock Overlay
        AnimatedVisibility(
            visible = isScreenLocked,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.84f))
                    .clickable(enabled = true, onClick = {})
                    .testTag("screen_lock_overlay"),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.padding(32.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(84.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = "Screen locked",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }
                    Text(
                        text = "Touch Lock Active",
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White
                    )
                    Text(
                        text = "Accidental pocket taps are blocked. Long-press the button below to unlock.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.75f),
                        textAlign = TextAlign.Center
                    )
                    @OptIn(ExperimentalFoundationApi::class)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .combinedClickable(
                                onClick = {},
                                onLongClick = onUnlockScreen
                            )
                            .testTag("screen_unlock_hold_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.LockOpen,
                                contentDescription = "Hold to unlock",
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                            Text(
                                text = "Hold to Unlock",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverArtworkBlock(
    coverPath: String?,
    title: String,
    sizeFraction: Float,
    onFetchCover: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth(sizeFraction)
            .widthIn(max = 280.dp)
            .aspectRatio(1f)
    ) {
        BookCoverImage(
            coverPath = coverPath,
            contentDescription = title,
            modifier = Modifier.fillMaxSize(),
            cornerRadius = 22.dp
        )
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color.Black.copy(alpha = 0.65f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp)
                .clickable(onClick = onFetchCover)
                .testTag("player_fetch_cover_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.ImageSearch,
                    contentDescription = "Fetch web cover",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Cover",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun BookTitleAndChapterBlock(
    title: String,
    author: String,
    chapterTitle: String,
    onOpenChapters: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 560.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = author,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(6.dp))
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.clickable(onClick = onOpenChapters)
        ) {
            Text(
                text = chapterTitle,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }
    }
}

@Composable
private fun SeekAndTimestampSection(
    playbackState: PlaybackUiState,
    onSeekTrack: (Long) -> Unit
) {
    val trackDuration = playbackState.currentTrackDurationMs.coerceAtLeast(1L)
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val sliderValue = if (isDragging) {
        dragFraction
    } else {
        (playbackState.currentTrackPositionMs.toFloat() / trackDuration.toFloat()).coerceIn(0f, 1f)
    }

    val displayPosMs = if (isDragging) (dragFraction * trackDuration).toLong() else playbackState.currentTrackPositionMs
    val displayRemMs = (trackDuration - displayPosMs).coerceAtLeast(0L)

    // Live whole-book running timestamp & progress fraction (updates smoothly even while scrubbing chapter)
    val trackDeltaMs = displayPosMs - playbackState.currentTrackPositionMs
    val totalBookDurationMs = playbackState.totalBookDurationMs.coerceAtLeast(1L)
    val liveBookElapsedMs = (playbackState.totalBookElapsedMs + trackDeltaMs).coerceIn(0L, totalBookDurationMs)
    val liveBookRemainingMs = (totalBookDurationMs - liveBookElapsedMs).coerceAtLeast(0L)
    val wholeBookFraction = (liveBookElapsedMs.toFloat() / totalBookDurationMs.toFloat()).coerceIn(0f, 1f)
    val wholeBookPercent = (wholeBookFraction * 100f).toInt()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 560.dp)
    ) {
        // Chapter Scrubbing Seek Bar
        Slider(
            value = sliderValue,
            onValueChange = {
                isDragging = true
                dragFraction = it
            },
            onValueChangeFinished = {
                onSeekTrack((dragFraction * trackDuration).toLong())
                isDragging = false
            },
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("player_seek_slider")
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = TimeFormatter.formatClock(displayPosMs),
                style = MonoTimestampStyle,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "CHAPTER",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "-${TimeFormatter.formatClock(displayRemMs)}",
                style = MonoTimestampStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Thin Whole-Book Progression Bar (Current book running time of total book length)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("whole_book_progress_section"),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${TimeFormatter.formatClock(liveBookElapsedMs)} / ${TimeFormatter.formatClock(totalBookDurationMs)}",
                    style = MonoTimestampStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "$wholeBookPercent% • ${TimeFormatter.formatDurationHuman(liveBookRemainingMs)} left",
                    style = MonoTimestampStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            LinearProgressIndicator(
                progress = { wholeBookFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .testTag("whole_book_progress_bar"),
                color = MaterialTheme.colorScheme.tertiary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DualTierTransportDeck(
    isPlaying: Boolean,
    shortSkipSec: Int,
    longSkipSec: Int,
    onTogglePlayPause: () -> Unit,
    onShortJump: (Boolean) -> Unit,
    onLongJump: (Boolean) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onLongPressChapter: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 560.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Tier 1: Chapter Skip (long-press opens chapter list) + Short Jumps + Play/Pause
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Prev Chapter (Long-press -> Chapter List)
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .combinedClickable(
                        onClick = onPrevChapter,
                        onLongClick = onLongPressChapter
                    )
                    .testTag("player_prev_chapter")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.SkipPrevious,
                        contentDescription = stringResource(R.string.cd_prev_chapter),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            // Short Back Jump
            TransportPillButton(
                icon = Icons.Filled.Replay10,
                label = "-${shortSkipSec}s",
                contentDescription = "Jump back $shortSkipSec seconds",
                onClick = { onShortJump(false) },
                modifier = Modifier.testTag("player_short_back")
            )

            // Primary Play / Pause Button
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onTogglePlayPause)
                    .testTag("player_play_pause")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(R.string.cd_play_pause),
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }

            // Short Forward Jump
            TransportPillButton(
                icon = Icons.Filled.Forward10,
                label = "+${shortSkipSec}s",
                contentDescription = "Jump forward $shortSkipSec seconds",
                onClick = { onShortJump(true) },
                modifier = Modifier.testTag("player_short_forward")
            )

            // Next Chapter (Long-press -> Chapter List)
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .combinedClickable(
                        onClick = onNextChapter,
                        onLongClick = onLongPressChapter
                    )
                    .testTag("player_next_chapter")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.SkipNext,
                        contentDescription = stringResource(R.string.cd_next_chapter),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }

        // Tier 2: Long Time Jumps + Chapter Long-Press Hint
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .clickable { onLongJump(false) }
                    .testTag("player_long_back")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.FastRewind,
                        contentDescription = "Long jump back",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "-${longSkipSec}s",
                        style = MonoTimestampStyle,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Text(
                text = "Hold |< or >| for chapters",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.width(14.dp))

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .clickable { onLongJump(true) }
                    .testTag("player_long_forward")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "+${longSkipSec}s",
                        style = MonoTimestampStyle,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Icon(
                        imageVector = Icons.Filled.FastForward,
                        contentDescription = "Long jump forward",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TransportPillButton(
    icon: ImageVector,
    label: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .size(width = 62.dp, height = 56.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun QuickUtilityRibbon(
    settings: AppSettings,
    sleepTimerState: SleepTimerState,
    bookmarkCount: Int,
    characterCount: Int,
    isScreenLocked: Boolean,
    onSpeed: () -> Unit,
    onSleep: () -> Unit,
    onBoost: () -> Unit,
    onEq: () -> Unit,
    onBookmarks: () -> Unit,
    onCharacters: () -> Unit,
    onHistory: () -> Unit,
    onCast: () -> Unit,
    onScreenLock: () -> Unit
) {
    val dsp = settings.dspSettings
    val speedActive = dsp.playbackSpeed != 1.0f || dsp.skipSilence
    val boostActive = dsp.volumeBoostDb > 0.2f || dsp.noiseReduction || dsp.monoMixdown
    val eqActive = dsp.eqEnabled

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 560.dp)
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                UtilityRibbonButton(
                    icon = Icons.Filled.Speed,
                    label = "%.2fx".format(dsp.playbackSpeed),
                    active = speedActive,
                    onClick = onSpeed,
                    tag = "ribbon_speed"
                )
            }
            item {
                UtilityRibbonButton(
                    icon = Icons.Filled.Bedtime,
                    label = if (sleepTimerState.isActive) {
                        if (sleepTimerState.endOfChapterMode) "Ch End" else "${(sleepTimerState.remainingMs / 60_000L).coerceAtLeast(1)}m"
                    } else "Sleep",
                    active = sleepTimerState.isActive,
                    onClick = onSleep,
                    tag = "ribbon_sleep"
                )
            }
            item {
                UtilityRibbonButton(
                    icon = Icons.Filled.VolumeUp,
                    label = if (boostActive && dsp.volumeBoostDb > 0f) "+${dsp.volumeBoostDb.toInt()}dB" else "Boost",
                    active = boostActive,
                    onClick = onBoost,
                    tag = "ribbon_boost"
                )
            }
            item {
                UtilityRibbonButton(
                    icon = Icons.Filled.Equalizer,
                    label = "EQ",
                    active = eqActive,
                    onClick = onEq,
                    tag = "ribbon_eq"
                )
            }
            item {
                UtilityRibbonButton(
                    icon = Icons.Filled.Bookmark,
                    label = if (bookmarkCount > 0) "Marks ($bookmarkCount)" else "Marks",
                    active = bookmarkCount > 0,
                    onClick = onBookmarks,
                    tag = "ribbon_bookmarks"
                )
            }
            item {
                UtilityRibbonButton(
                    icon = Icons.Filled.Groups,
                    label = if (characterCount > 0) "Cast ($characterCount)" else "Chars",
                    active = characterCount > 0,
                    onClick = onCharacters,
                    tag = "ribbon_characters"
                )
            }
            item {
                UtilityRibbonButton(
                    icon = Icons.Filled.History,
                    label = "History",
                    active = false,
                    onClick = onHistory,
                    tag = "ribbon_history"
                )
            }
            item {
                UtilityRibbonButton(
                    icon = Icons.Filled.Cast,
                    label = "Cast",
                    active = false,
                    onClick = onCast,
                    tag = "ribbon_cast"
                )
            }
            item {
                UtilityRibbonButton(
                    icon = Icons.Filled.Lock,
                    label = "Lock",
                    active = isScreenLocked,
                    onClick = onScreenLock,
                    tag = "ribbon_lock"
                )
            }
        }
    }
}

@Composable
private fun UtilityRibbonButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = if (active) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)) else null,
        modifier = Modifier
            .widthIn(min = 66.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}
