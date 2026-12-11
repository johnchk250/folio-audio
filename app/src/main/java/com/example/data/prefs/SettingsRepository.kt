package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.ActionBarConfig
import com.example.data.model.AppSettings
import com.example.data.model.BluetoothButtonAction
import com.example.data.model.DspSettings
import com.example.data.model.LibrarySortOrder
import com.example.data.model.PlayerLayoutPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.folioDataStore: DataStore<Preferences> by preferencesDataStore(name = "folio_audio_prefs")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val ROOT_FOLDERS = stringPreferencesKey("root_folders_delimited")
        val SHOW_SEARCH = booleanPreferencesKey("ab_show_search")
        val SHOW_SORT = booleanPreferencesKey("ab_show_sort")
        val SHOW_QUEUE = booleanPreferencesKey("ab_show_queue")
        val SHOW_RESCAN = booleanPreferencesKey("ab_show_rescan")
        val SHOW_FOLDER_VIEW = booleanPreferencesKey("ab_show_folder_view")
        val SORT_ORDER = stringPreferencesKey("sort_order")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val SHORT_SKIP_SEC = intPreferencesKey("short_skip_sec")
        val LONG_SKIP_SEC = intPreferencesKey("long_skip_sec")
        val AUTO_REWIND_SEC = intPreferencesKey("auto_rewind_sec")
        val LAYOUT_PRESET = stringPreferencesKey("player_layout_preset")
        val SHAKE_RESET_SLEEP = booleanPreferencesKey("shake_reset_sleep")
        val FACE_DOWN_PAUSE = booleanPreferencesKey("face_down_pause")
        val BT_NEXT_ACTION = stringPreferencesKey("bt_next_action")
        val BT_PREV_ACTION = stringPreferencesKey("bt_prev_action")
        val DSP_SPEED = floatPreferencesKey("dsp_speed")
        val DSP_PITCH = floatPreferencesKey("dsp_pitch")
        val DSP_SKIP_SILENCE = booleanPreferencesKey("dsp_skip_silence")
        val DSP_VOLUME_BOOST = floatPreferencesKey("dsp_volume_boost")
        val DSP_NOISE_REDUCTION = booleanPreferencesKey("dsp_noise_reduction")
        val DSP_MONO_MIXDOWN = booleanPreferencesKey("dsp_mono_mixdown")
        val DSP_EQ_ENABLED = booleanPreferencesKey("dsp_eq_enabled")
        val DSP_EQ_PRESET = stringPreferencesKey("dsp_eq_preset")
        val DSP_EQ_BANDS = stringPreferencesKey("dsp_eq_bands")
    }

    val settingsFlow: Flow<AppSettings> = context.folioDataStore.data.map { prefs ->
        val rawRoots = prefs[Keys.ROOT_FOLDERS].orEmpty()
        val roots = if (rawRoots.isBlank()) emptyList() else rawRoots.split("||").filter { it.isNotBlank() }

        val bandsRaw = prefs[Keys.DSP_EQ_BANDS]
        val eqBands = bandsRaw?.split(",")?.mapNotNull { it.toFloatOrNull() }
            ?.takeIf { it.size == 5 }
            ?: listOf(-1.5f, 1.0f, 3.0f, 2.5f, 0.5f)

        AppSettings(
            rootFolderUris = roots,
            actionBarConfig = ActionBarConfig(
                showSearch = prefs[Keys.SHOW_SEARCH] ?: true,
                showSort = prefs[Keys.SHOW_SORT] ?: true,
                showQueue = prefs[Keys.SHOW_QUEUE] ?: true,
                showRescan = prefs[Keys.SHOW_RESCAN] ?: true,
                showFolderViewToggle = prefs[Keys.SHOW_FOLDER_VIEW] ?: true
            ),
            sortOrder = prefs[Keys.SORT_ORDER]?.let {
                runCatching { LibrarySortOrder.valueOf(it) }.getOrNull()
            } ?: LibrarySortOrder.RECENT,
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            shortSkipSec = prefs[Keys.SHORT_SKIP_SEC] ?: 10,
            longSkipSec = prefs[Keys.LONG_SKIP_SEC] ?: 60,
            autoRewindOnResumeSec = prefs[Keys.AUTO_REWIND_SEC] ?: 4,
            playerLayoutPreset = prefs[Keys.LAYOUT_PRESET]?.let {
                runCatching { PlayerLayoutPreset.valueOf(it) }.getOrNull()
            } ?: PlayerLayoutPreset.CLASSIC_CENTER,
            shakeToResetSleep = prefs[Keys.SHAKE_RESET_SLEEP] ?: true,
            faceDownPause = prefs[Keys.FACE_DOWN_PAUSE] ?: false,
            bluetoothNextAction = prefs[Keys.BT_NEXT_ACTION]?.let {
                runCatching { BluetoothButtonAction.valueOf(it) }.getOrNull()
            } ?: BluetoothButtonAction.SHORT_SKIP,
            bluetoothPrevAction = prefs[Keys.BT_PREV_ACTION]?.let {
                runCatching { BluetoothButtonAction.valueOf(it) }.getOrNull()
            } ?: BluetoothButtonAction.SHORT_SKIP,
            dspSettings = DspSettings(
                playbackSpeed = prefs[Keys.DSP_SPEED] ?: 1.0f,
                pitch = prefs[Keys.DSP_PITCH] ?: 1.0f,
                skipSilence = prefs[Keys.DSP_SKIP_SILENCE] ?: false,
                volumeBoostDb = prefs[Keys.DSP_VOLUME_BOOST] ?: 0f,
                noiseReduction = prefs[Keys.DSP_NOISE_REDUCTION] ?: false,
                monoMixdown = prefs[Keys.DSP_MONO_MIXDOWN] ?: false,
                eqEnabled = prefs[Keys.DSP_EQ_ENABLED] ?: false,
                eqPresetName = prefs[Keys.DSP_EQ_PRESET] ?: "Spoken Voice",
                eqBandsDb = eqBands
            )
        )
    }

    suspend fun addRootFolder(uri: String) {
        context.folioDataStore.edit { prefs ->
            val existing = prefs[Keys.ROOT_FOLDERS].orEmpty()
                .split("||").filter { it.isNotBlank() }.toMutableList()
            if (!existing.contains(uri)) {
                existing.add(uri)
                prefs[Keys.ROOT_FOLDERS] = existing.joinToString("||")
            }
        }
    }

    suspend fun removeRootFolder(uri: String) {
        context.folioDataStore.edit { prefs ->
            val existing = prefs[Keys.ROOT_FOLDERS].orEmpty()
                .split("||").filter { it.isNotBlank() && it != uri }
            prefs[Keys.ROOT_FOLDERS] = existing.joinToString("||")
        }
    }

    suspend fun updateActionBarConfig(config: ActionBarConfig) {
        context.folioDataStore.edit { prefs ->
            prefs[Keys.SHOW_SEARCH] = config.showSearch
            prefs[Keys.SHOW_SORT] = config.showSort
            prefs[Keys.SHOW_QUEUE] = config.showQueue
            prefs[Keys.SHOW_RESCAN] = config.showRescan
            prefs[Keys.SHOW_FOLDER_VIEW] = config.showFolderViewToggle
        }
    }

    suspend fun updateSortOrder(order: LibrarySortOrder) {
        context.folioDataStore.edit { it[Keys.SORT_ORDER] = order.name }
    }

    suspend fun updateDarkTheme(dark: Boolean) {
        context.folioDataStore.edit { it[Keys.DARK_THEME] = dark }
    }

    suspend fun updateSkipIntervals(shortSec: Int, longSec: Int, autoRewindSec: Int) {
        context.folioDataStore.edit {
            it[Keys.SHORT_SKIP_SEC] = shortSec.coerceIn(5, 60)
            it[Keys.LONG_SKIP_SEC] = longSec.coerceIn(15, 300)
            it[Keys.AUTO_REWIND_SEC] = autoRewindSec.coerceIn(0, 30)
        }
    }

    suspend fun updateLayoutPreset(preset: PlayerLayoutPreset) {
        context.folioDataStore.edit { it[Keys.LAYOUT_PRESET] = preset.name }
    }

    suspend fun updateSensorSettings(shakeToReset: Boolean, faceDownPause: Boolean) {
        context.folioDataStore.edit {
            it[Keys.SHAKE_RESET_SLEEP] = shakeToReset
            it[Keys.FACE_DOWN_PAUSE] = faceDownPause
        }
    }

    suspend fun updateBluetoothMapping(next: BluetoothButtonAction, prev: BluetoothButtonAction) {
        context.folioDataStore.edit {
            it[Keys.BT_NEXT_ACTION] = next.name
            it[Keys.BT_PREV_ACTION] = prev.name
        }
    }

    suspend fun updateDspSettings(dsp: DspSettings) {
        context.folioDataStore.edit {
            it[Keys.DSP_SPEED] = dsp.playbackSpeed.coerceIn(0.5f, 3.0f)
            it[Keys.DSP_PITCH] = dsp.pitch.coerceIn(0.6f, 1.5f)
            it[Keys.DSP_SKIP_SILENCE] = dsp.skipSilence
            it[Keys.DSP_VOLUME_BOOST] = dsp.volumeBoostDb.coerceIn(0f, 15f)
            it[Keys.DSP_NOISE_REDUCTION] = dsp.noiseReduction
            it[Keys.DSP_MONO_MIXDOWN] = dsp.monoMixdown
            it[Keys.DSP_EQ_ENABLED] = dsp.eqEnabled
            it[Keys.DSP_EQ_PRESET] = dsp.eqPresetName
            it[Keys.DSP_EQ_BANDS] = dsp.eqBandsDb.joinToString(",")
        }
    }
}
