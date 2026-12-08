package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.db.TrackEntity
import com.example.data.model.AppSettings
import com.example.data.model.CastRouteInfo
import com.example.data.model.DspSettings
import com.example.data.model.SleepTimerState
import com.example.player.AudioDspController
import com.example.ui.components.TimeFormatter
import com.example.ui.theme.MonoLargeTimerStyle
import com.example.ui.theme.MonoTimestampStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChapterListSheet(
    tracks: List<TrackEntity>,
    currentTrackIndex: Int,
    onSelectChapter: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = "Chapters (${tracks.size})",
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(tracks) { idx, track ->
                    val active = idx == currentTrackIndex
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectChapter(idx)
                                onDismiss()
                            }
                            .testTag("chapter_item_$idx")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "%02d".format(idx + 1),
                                style = MonoTimestampStyle,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.displayTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${track.fileName} • ${TimeFormatter.formatBytes(track.fileSizeBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (active) {
                                Icon(
                                    imageVector = Icons.Filled.GraphicEq,
                                    contentDescription = "Playing",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = TimeFormatter.formatClock(track.durationMs),
                                style = MonoTimestampStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SpeedPitchSheet(
    settings: AppSettings,
    onUpdateDsp: ((DspSettings) -> DspSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val dsp = settings.dspSettings
    val speedPresets = listOf(0.8f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f)

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Speed, Pitch & Silence Trim", style = MaterialTheme.typography.headlineSmall)

            // Playback Speed
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Playback Speed", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "%.2fx".format(dsp.playbackSpeed),
                    style = MonoTimestampStyle,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = dsp.playbackSpeed,
                onValueChange = { v ->
                    val stepped = (kotlin.math.round(v * 20f) / 20f).coerceIn(0.5f, 3.0f)
                    onUpdateDsp { it.copy(playbackSpeed = stepped) }
                },
                valueRange = 0.5f..3.0f
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                speedPresets.forEach { preset ->
                    FilterChip(
                        selected = kotlin.math.abs(dsp.playbackSpeed - preset) < 0.03f,
                        onClick = {
                            onUpdateDsp { it.copy(playbackSpeed = preset) }
                        },
                        label = { Text("${preset}x") }
                    )
                }
            }

            HorizontalDivider()

            // Pitch Shift
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Pitch Correction / Shift", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "%.2fx".format(dsp.pitch),
                    style = MonoTimestampStyle,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = dsp.pitch,
                onValueChange = { v ->
                    val stepped = (kotlin.math.round(v * 20f) / 20f).coerceIn(0.6f, 1.5f)
                    onUpdateDsp { it.copy(pitch = stepped) }
                },
                valueRange = 0.6f..1.5f
            )

            // Silence Skipping Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Automatic Silence Trimming", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Compresses awkward pauses between sentences without altering voice cadence.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = dsp.skipSilence,
                    onCheckedChange = { enabled ->
                        onUpdateDsp { it.copy(skipSilence = enabled) }
                    }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DspAndEqualizerSheet(
    settings: AppSettings,
    onUpdateDsp: ((DspSettings) -> DspSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val dsp = settings.dspSettings

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Audio DSP & Equalizer", style = MaterialTheme.typography.headlineSmall)

            // Volume Boost Pre-Amp
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Pre-Amp Volume Boost", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "+%.1f dB".format(dsp.volumeBoostDb),
                    style = MonoTimestampStyle,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = dsp.volumeBoostDb,
                onValueChange = { v ->
                    onUpdateDsp { it.copy(volumeBoostDb = v) }
                },
                valueRange = 0f..15f
            )

            // Noise Reduction & Mono Output
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Background Noise Reduction", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Applies vocal high-pass filter and soft noise floor gate.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = dsp.noiseReduction,
                    onCheckedChange = { enabled ->
                        onUpdateDsp { it.copy(noiseReduction = enabled) }
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Mono Output Mixdown", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Sums stereo channels evenly for single-earbud listening.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = dsp.monoMixdown,
                    onCheckedChange = { enabled ->
                        onUpdateDsp { it.copy(monoMixdown = enabled) }
                    }
                )
            }

            HorizontalDivider()

            // Multi-Band Equalizer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("5-Band Equalizer", style = MaterialTheme.typography.titleMedium)
                Switch(
                    checked = dsp.eqEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateDsp { it.copy(eqEnabled = enabled) }
                    }
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AudioDspController.EQ_PRESETS.forEach { (presetName, bands) ->
                    FilterChip(
                        selected = dsp.eqPresetName == presetName && dsp.eqEnabled,
                        onClick = {
                            onUpdateDsp { it.copy(eqEnabled = true, eqPresetName = presetName, eqBandsDb = bands) }
                        },
                        label = { Text(presetName) }
                    )
                }
            }

            AudioDspController.BAND_LABELS.forEachIndexed { idx, freqLabel ->
                val bandVal = dsp.eqBandsDb.getOrElse(idx) { 0f }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = freqLabel,
                        style = MonoTimestampStyle,
                        modifier = Modifier.size(width = 58.dp, height = 20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = bandVal,
                        onValueChange = { v ->
                            val updated = dsp.eqBandsDb.toMutableList()
                            while (updated.size <= idx) updated.add(0f)
                            updated[idx] = v
                            onUpdateDsp { it.copy(eqEnabled = true, eqPresetName = "Custom", eqBandsDb = updated) }
                        },
                        valueRange = -10f..10f,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "%+.0f".format(bandVal),
                        style = MonoTimestampStyle,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SleepTimerSheet(
    sleepState: SleepTimerState,
    settings: AppSettings,
    onStartMinutes: (Int) -> Unit,
    onStartEndOfChapter: () -> Unit,
    onCancel: () -> Unit,
    onToggleSensors: (Boolean, Boolean) -> Unit,
    onTestShakeReset: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.Bedtime, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                Text("Motion Sleep Timer", style = MaterialTheme.typography.headlineSmall)
            }

            if (sleepState.isActive) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (sleepState.endOfChapterMode) "End of Chapter" else TimeFormatter.formatClock(sleepState.remainingMs),
                            style = MonoLargeTimerStyle,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = if (sleepState.isFadingOut) "Audio fading out smoothly..." else "Shake or tilt device anytime to reset timer",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = onTestShakeReset) {
                                Text("Reset Now")
                            }
                            Button(onClick = onCancel) {
                                Text("Stop Timer")
                            }
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(5, 15, 30, 45, 60, 90).forEach { mins ->
                    FilterChip(
                        selected = false,
                        onClick = { onStartMinutes(mins) },
                        label = { Text("$mins min") }
                    )
                }
                FilterChip(
                    selected = sleepState.endOfChapterMode,
                    onClick = onStartEndOfChapter,
                    label = { Text("End of Chapter") }
                )
            }

            HorizontalDivider()

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.Sensors, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Accelerometer Motion Controls", style = MaterialTheme.typography.titleSmall)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Shake / Tilt to Reset Sleep Timer", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        text = "Restarts timer & resumes audio without unlocking screen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.shakeToResetSleep,
                    onCheckedChange = { onToggleSensors(it, settings.faceDownPause) }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Face-Down Instant Pause", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        text = "Automatically pauses audiobook when placed face-down.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.faceDownPause,
                    onCheckedChange = { onToggleSensors(settings.shakeToResetSleep, it) }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastRouteSheet(
    routes: List<CastRouteInfo>,
    onSelectRoute: (String) -> Unit,
    onOpenSystemCast: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.Cast, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Wireless Speaker & TV Casting", style = MaterialTheme.typography.headlineSmall)
            }
            Text(
                text = "Select an available audio output or launch Android's system Cast / Media Output switcher.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            routes.forEach { route ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (route.isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = if (route.isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectRoute(route.id) }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (route.isWireless) Icons.Filled.Speaker else Icons.Filled.PhoneAndroid,
                            contentDescription = null,
                            tint = if (route.isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(route.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                route.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (route.isSelected) {
                            Icon(Icons.Filled.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            Button(
                onClick = onOpenSystemCast,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Open System Cast & Output Switcher")
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
