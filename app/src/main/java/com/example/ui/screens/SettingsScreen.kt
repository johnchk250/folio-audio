package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.db.BookEntity
import com.example.data.db.ListeningStatEntity
import com.example.data.model.ActionBarConfig
import com.example.data.model.AppSettings
import com.example.data.model.BluetoothButtonAction
import com.example.data.model.PlayerLayoutPreset
import com.example.data.model.TranscodeProgress
import com.example.ui.components.TimeFormatter
import com.example.ui.theme.MonoTimestampStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    books: List<BookEntity>,
    stats: List<ListeningStatEntity>,
    decoupledDbPath: String,
    transcodeProgress: TranscodeProgress?,
    onAddRootFolder: () -> Unit,
    onRemoveRootFolder: (String) -> Unit,
    onRescan: () -> Unit,
    onCreateSampleFolder: () -> Unit,
    onStartOpusTranscode: (BookEntity) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onUpdateActionBar: (ActionBarConfig) -> Unit,
    onUpdateDarkTheme: (Boolean) -> Unit,
    onUpdateSkipIntervals: (Int, Int, Int) -> Unit,
    onUpdateLayoutPreset: (PlayerLayoutPreset) -> Unit,
    onUpdateSensors: (Boolean, Boolean) -> Unit,
    onUpdateBluetooth: (BluetoothButtonAction, BluetoothButtonAction) -> Unit
) {
    val totalListenedMs = stats.sumOf { it.listenedMs }
    val totalSessions = stats.sumOf { it.sessionsCount }
    val finishedCount = books.count { it.status == "FINISHED" }
    val archivedCount = books.count { it.isAudioArchived }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TopAppBar(
            title = { Text("Settings & Studio", style = MaterialTheme.typography.headlineSmall) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
        )

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Personal Studio Banner & Listening Summary
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(116.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_pro_studio),
                            contentDescription = "Folio Audio Studio",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Black.copy(alpha = 0.25f), Color.Black.copy(alpha = 0.84f))
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Headphones,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Folio Audio • Personal Studio",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White
                                )
                            }
                            Text(
                                text = stringResource(R.string.privacy_pledge),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }

            // 2. Listening Telemetry & Decoupled Local State
            item {
                SettingsSectionCard(
                    icon = Icons.Filled.Backup,
                    title = "Decoupled State & USB Backup"
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        StatMiniPill("Listened", TimeFormatter.formatDurationHuman(totalListenedMs))
                        StatMiniPill("Finished", "$finishedCount books")
                        StatMiniPill("Sessions", "$totalSessions")
                        StatMiniPill("Archived", "$archivedCount")
                    }
                    Text(
                        text = "State folder: $decoupledDbPath",
                        style = MonoTimestampStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Playback positions, bookmarks, character sheets, and statistics remain preserved locally even after deleting heavy audio files.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onExportBackup,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_export_backup")
                        ) {
                            Icon(Icons.Filled.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Export Backup")
                        }
                        OutlinedButton(
                            onClick = onImportBackup,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_import_backup")
                        ) {
                            Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Restore")
                        }
                    }
                }
            }

            // 3. Storage Architecture & Root Folders (.nomedia)
            item {
                SettingsSectionCard(
                    icon = Icons.Filled.FolderOpen,
                    title = "Root Directories & .nomedia Isolation"
                ) {
                    if (settings.rootFolderUris.isEmpty()) {
                        Text(
                            text = "No root folders assigned yet. Every book lives in its own subfolder (e.g. Root › Author › Series › Book).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        settings.rootFolderUris.forEach { uri ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = uri.substringAfterLast("/").ifBlank { uri },
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = ".nomedia active • isolated from Music & Gallery",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                    IconButton(onClick = { onRemoveRootFolder(uri) }) {
                                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove root")
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onAddRootFolder,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_add_root")
                        ) {
                            Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add Root")
                        }
                        OutlinedButton(
                            onClick = onRescan,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Rescan Now")
                        }
                    }
                    OutlinedButton(
                        onClick = onCreateSampleFolder,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Create Sample Audiobook Folder (Real Audio)")
                    }
                }
            }

            // 4. On-Device Opus Transcoder
            item {
                SettingsSectionCard(
                    icon = Icons.Filled.Compress,
                    title = "On-Device Opus Transcoder"
                ) {
                    Text(
                        text = "Compress large audiobook chapters into storage-efficient 48kbps Opus/Ogg audio directly on-device with zero cloud uploads.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (transcodeProgress != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${transcodeProgress.bookTitle}: ${transcodeProgress.statusMessage}",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                LinearProgressIndicator(
                                    progress = { (transcodeProgress.percent / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = "${TimeFormatter.formatBytes(transcodeProgress.originalBytes)} → ${TimeFormatter.formatBytes(transcodeProgress.encodedBytes)}",
                                    style = MonoTimestampStyle,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    val candidates = books.filter { !it.isAudioArchived }.take(5)
                    if (candidates.isEmpty()) {
                        Text(
                            text = "Index an audiobook first to transcode its tracks to Opus.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        candidates.forEach { book ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AudioFile,
                                        contentDescription = null,
                                        tint = if (book.isOpusTranscoded) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column {
                                        Text(book.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = "${TimeFormatter.formatBytes(book.totalSizeBytes)} • ${if (book.isOpusTranscoded) "Opus Compressed" else "Original Audio"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = { onStartOpusTranscode(book) },
                                    enabled = transcodeProgress == null || transcodeProgress.isComplete,
                                    modifier = Modifier.testTag("transcode_btn_${book.bookId}")
                                ) {
                                    Text(if (book.isOpusTranscoded) "Re-encode" else "Compress")
                                }
                            }
                        }
                    }
                }
            }

            // 5. Interface, Theme, Layout Presets & Configurable Action Bar
            item {
                SettingsSectionCard(
                    icon = Icons.Filled.Tune,
                    title = "Interface, Layouts & Action Bar"
                ) {
                    SettingsSwitchRow(
                        title = "Obsidian Atelier Dark Theme",
                        subtitle = "High-contrast dark mode for night listening (disable for Warm Vellum light).",
                        checked = settings.darkTheme,
                        onCheckedChange = onUpdateDarkTheme
                    )

                    HorizontalDivider()
                    Text("Player Button Layout Preset", style = MaterialTheme.typography.titleSmall)
                    PlayerLayoutPreset.entries.forEach { preset ->
                        val selected = settings.playerLayoutPreset == preset
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onUpdateLayoutPreset(preset) }
                                .testTag("layout_preset_${preset.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(preset.label, style = MaterialTheme.typography.titleSmall)
                                    Text(preset.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (selected) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }

                    HorizontalDivider()
                    Text("Configurable Top Action Bar", style = MaterialTheme.typography.titleSmall)
                    val ab = settings.actionBarConfig
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(
                            selected = ab.showSearch,
                            onClick = { onUpdateActionBar(ab.copy(showSearch = !ab.showSearch)) },
                            label = { Text("Search") }
                        )
                        FilterChip(
                            selected = ab.showSort,
                            onClick = { onUpdateActionBar(ab.copy(showSort = !ab.showSort)) },
                            label = { Text("Sort") }
                        )
                        FilterChip(
                            selected = ab.showQueue,
                            onClick = { onUpdateActionBar(ab.copy(showQueue = !ab.showQueue)) },
                            label = { Text("Book Queue") }
                        )
                        FilterChip(
                            selected = ab.showFolderViewToggle,
                            onClick = { onUpdateActionBar(ab.copy(showFolderViewToggle = !ab.showFolderViewToggle)) },
                            label = { Text("Folder Tree") }
                        )
                        FilterChip(
                            selected = ab.showRescan,
                            onClick = { onUpdateActionBar(ab.copy(showRescan = !ab.showRescan)) },
                            label = { Text("Rescan") }
                        )
                    }

                    HorizontalDivider()
                    Text("Dual-Tier Skip Intervals & Auto-Rewind", style = MaterialTheme.typography.titleSmall)
                    Text("Short Skip", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 10, 15, 30).forEach { sec ->
                            FilterChip(
                                selected = settings.shortSkipSec == sec,
                                onClick = { onUpdateSkipIntervals(sec, settings.longSkipSec, settings.autoRewindOnResumeSec) },
                                label = { Text("${sec}s") }
                            )
                        }
                    }
                    Text("Long Skip", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(30, 60, 120, 300).forEach { sec ->
                            FilterChip(
                                selected = settings.longSkipSec == sec,
                                onClick = { onUpdateSkipIntervals(settings.shortSkipSec, sec, settings.autoRewindOnResumeSec) },
                                label = { Text(if (sec >= 60) "${sec / 60}m" else "${sec}s") }
                            )
                        }
                    }
                    Text("Auto-Rewind on Resume (after call / nav prompt)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 3, 5, 10).forEach { sec ->
                            FilterChip(
                                selected = settings.autoRewindOnResumeSec == sec,
                                onClick = { onUpdateSkipIntervals(settings.shortSkipSec, settings.longSkipSec, sec) },
                                label = { Text(if (sec == 0) "Off" else "${sec}s") }
                            )
                        }
                    }
                }
            }

            // 6. Motion Sensors & Bluetooth Headset Hardware Routing
            item {
                SettingsSectionCard(
                    icon = Icons.Filled.BluetoothAudio,
                    title = "Sensors & Bluetooth Headset Routing"
                ) {
                    SettingsSwitchRow(
                        title = "Shake / Tilt Resets Sleep Timer",
                        subtitle = "Extends countdown and resumes playback without unlocking.",
                        checked = settings.shakeToResetSleep,
                        onCheckedChange = { onUpdateSensors(it, settings.faceDownPause) }
                    )
                    SettingsSwitchRow(
                        title = "Face-Down Instant Pause",
                        subtitle = "Pauses audiobook automatically when phone is placed face-down.",
                        checked = settings.faceDownPause,
                        onCheckedChange = { onUpdateSensors(settings.shakeToResetSleep, it) }
                    )
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Filled.Sensors, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("Bluetooth Headset Next / Previous Action", style = MaterialTheme.typography.titleSmall)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BluetoothButtonAction.entries.forEach { action ->
                            FilterChip(
                                selected = settings.bluetoothNextAction == action,
                                onClick = { onUpdateBluetooth(action, action) },
                                label = { Text(action.label) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    icon: ImageVector,
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun StatMiniPill(label: String, value: String) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, style = MonoTimestampStyle, color = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
