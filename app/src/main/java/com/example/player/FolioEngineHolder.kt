package com.example.player

import android.content.Context
import com.example.data.prefs.SettingsRepository
import com.example.data.repository.FolioRepository

/**
 * Process-wide singleton holder unifying MainActivity, FolioMediaLibraryService (lock screen &
 * Android Auto), and FolioAudioWidgetProvider onto a single live playback and repository graph.
 */
object FolioEngineHolder {
    @Volatile private var initialized = false

    lateinit var repository: FolioRepository
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var motionSleepController: MotionSleepController
        private set
    lateinit var castRouteManager: CastRouteManager
        private set
    lateinit var playbackController: PlaybackController
        private set

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appCtx = context.applicationContext
            repository = FolioRepository(appCtx)
            settingsRepository = SettingsRepository(appCtx)
            motionSleepController = MotionSleepController(appCtx)
            castRouteManager = CastRouteManager(appCtx)
            playbackController = PlaybackController(appCtx, repository, motionSleepController, settingsRepository)
            initialized = true
        }
    }
}
