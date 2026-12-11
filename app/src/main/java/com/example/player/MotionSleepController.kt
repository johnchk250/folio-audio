package com.example.player

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.data.model.SleepTimerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * Links the Sleep Timer and Instant Pause to the device's real Accelerometer sensor:
 * - Smoothly fades volume out during the final 15 seconds before pausing.
 * - Shaking or firmly tilting resets the sleep timer and resumes playback without unlocking.
 * - Placing the phone face-down triggers an instant pause (when explicitly enabled).
 * - Automatically unregisters the accelerometer when neither playback face-down pause nor
 *   sleep timer monitoring is needed, avoiding battery drain and idle wakeups.
 */
class MotionSleepController(private val context: Context) : SensorEventListener {

    interface Callback {
        fun onSetPlayerVolume(volume: Float)
        fun onSleepTimerExpired()
        fun onShakeResetTimerAndResume()
        fun onFaceDownPause()
        fun isCurrentlyPlaying(): Boolean
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val _state = MutableStateFlow(SleepTimerState())
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    var callback: Callback? = null
    @Volatile var shakeToResetEnabled: Boolean = true
    @Volatile var faceDownPauseEnabled: Boolean = false

    private var timerJob: Job? = null
    private var graceCleanupJob: Job? = null
    private var sensorRegistered = false
    private var lastShakeTimeMs = 0L
    private var faceDownSinceMs = 0L
    private var faceDownTriggered = false
    private var timerExpiredRecentlyAtMs = 0L

    fun syncSensorRegistration(isPlaying: Boolean) {
        val now = System.currentTimeMillis()
        val inShakeGraceWindow =
            timerExpiredRecentlyAtMs > 0L && (now - timerExpiredRecentlyAtMs) < 120_000L
        val needsFaceDown = isPlaying && faceDownPauseEnabled
        val needsShake = shakeToResetEnabled && (_state.value.isActive || inShakeGraceWindow)
        if (needsFaceDown || needsShake) {
            startMonitoringSensors()
        } else {
            stopMonitoringSensors()
        }
    }

    fun startMonitoringSensors() {
        if (!sensorRegistered && accelerometer != null) {
            runCatching {
                sensorManager?.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI)
                sensorRegistered = true
            }
        }
    }

    fun stopMonitoringSensors() {
        if (sensorRegistered) {
            runCatching {
                sensorManager?.unregisterListener(this)
            }
            sensorRegistered = false
            faceDownSinceMs = 0L
            faceDownTriggered = false
        }
    }

    fun startSleepTimer(durationMinutes: Int) {
        val durationMs = durationMinutes * 60_000L
        startSleepTimerMs(durationMs, endOfChapter = false)
    }

    fun startEndOfChapterTimer() {
        timerJob?.cancel()
        graceCleanupJob?.cancel()
        callback?.onSetPlayerVolume(1.0f)
        _state.value = SleepTimerState(
            isActive = true,
            remainingMs = 0L,
            configuredDurationMs = 0L,
            endOfChapterMode = true,
            isFadingOut = false,
            lastMotionEvent = "Will pause at end of current chapter"
        )
        syncSensorRegistration(callback?.isCurrentlyPlaying() == true)
    }

    fun startSleepTimerMs(durationMs: Long, endOfChapter: Boolean = false) {
        timerJob?.cancel()
        graceCleanupJob?.cancel()
        callback?.onSetPlayerVolume(1.0f)
        timerExpiredRecentlyAtMs = 0L

        _state.value = SleepTimerState(
            isActive = true,
            remainingMs = durationMs,
            configuredDurationMs = durationMs,
            endOfChapterMode = endOfChapter,
            isFadingOut = false
        )
        syncSensorRegistration(callback?.isCurrentlyPlaying() == true)

        timerJob = scope.launch {
            var remaining = durationMs
            val fadeWindowMs = 15_000L
            while (remaining > 0L) {
                delay(500L)
                remaining = (remaining - 500L).coerceAtLeast(0L)
                val fading = remaining <= fadeWindowMs
                if (fading) {
                    val vol = (remaining.toFloat() / fadeWindowMs.toFloat()).coerceIn(0.05f, 1f)
                    callback?.onSetPlayerVolume(vol)
                } else {
                    callback?.onSetPlayerVolume(1.0f)
                }
                _state.value = _state.value.copy(
                    remainingMs = remaining,
                    isFadingOut = fading
                )
            }

            // Expired: pause and restore volume for next resume
            timerExpiredRecentlyAtMs = System.currentTimeMillis()
            callback?.onSleepTimerExpired()
            callback?.onSetPlayerVolume(1.0f)
            _state.value = _state.value.copy(
                isActive = false,
                remainingMs = 0L,
                isFadingOut = false,
                lastMotionEvent = "Sleep timer faded out — shake device to extend"
            )
            scheduleGraceWindowCleanup()
        }
    }

    fun onChapterBoundaryReached() {
        if (_state.value.isActive && _state.value.endOfChapterMode) {
            timerExpiredRecentlyAtMs = System.currentTimeMillis()
            callback?.onSleepTimerExpired()
            _state.value = _state.value.copy(
                isActive = false,
                endOfChapterMode = false,
                lastMotionEvent = "Paused at end of chapter"
            )
            scheduleGraceWindowCleanup()
        }
    }

    fun cancelSleepTimer() {
        timerJob?.cancel()
        graceCleanupJob?.cancel()
        timerExpiredRecentlyAtMs = 0L
        callback?.onSetPlayerVolume(1.0f)
        _state.value = SleepTimerState()
        syncSensorRegistration(callback?.isCurrentlyPlaying() == true)
    }

    fun simulateMotionReset() {
        handleShakeReset()
    }

    private fun scheduleGraceWindowCleanup() {
        graceCleanupJob?.cancel()
        graceCleanupJob = scope.launch {
            delay(121_000L)
            timerExpiredRecentlyAtMs = 0L
            syncSensorRegistration(callback?.isCurrentlyPlaying() == true)
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val now = System.currentTimeMillis()

        // 1. Shake / strong tilt detection to extend sleep timer without unlocking
        if (shakeToResetEnabled) {
            val gForce = sqrt((x * x + y * y + z * z).toDouble()).toFloat() / SensorManager.GRAVITY_EARTH
            val canExtend = _state.value.isActive ||
                (timerExpiredRecentlyAtMs > 0L && (now - timerExpiredRecentlyAtMs) < 120_000L && _state.value.configuredDurationMs > 0L)
            if (canExtend && gForce > 1.75f && (now - lastShakeTimeMs) > 2500L) {
                lastShakeTimeMs = now
                handleShakeReset()
            }
        }

        // 2. Face-down instant pause detection (z <= -8.6 m/s^2 sustained for 1.1s)
        if (faceDownPauseEnabled) {
            if (z < -8.6f && kotlin.math.abs(x) < 2.8f && kotlin.math.abs(y) < 2.8f) {
                if (faceDownSinceMs == 0L) {
                    faceDownSinceMs = now
                } else if (!faceDownTriggered && (now - faceDownSinceMs) > 1100L) {
                    faceDownTriggered = true
                    if (callback?.isCurrentlyPlaying() == true) {
                        vibrateGentle()
                        callback?.onFaceDownPause()
                        _state.value = _state.value.copy(
                            lastMotionEvent = "Face-down detected — playback paused"
                        )
                    }
                }
            } else {
                faceDownSinceMs = 0L
                faceDownTriggered = false
            }
        }
    }

    private fun handleShakeReset() {
        val resetDuration = _state.value.configuredDurationMs.takeIf { it > 0L } ?: (15 * 60_000L)
        vibrateGentle()
        startSleepTimerMs(resetDuration)
        callback?.onShakeResetTimerAndResume()
        _state.value = _state.value.copy(
            lastMotionEvent = "Motion detected — timer reset to ${resetDuration / 60_000} min"
        )
    }

    private fun vibrateGentle() {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(60L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(60L)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
