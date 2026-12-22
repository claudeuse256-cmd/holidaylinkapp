package org.holidaylink.app.ui

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import org.holidaylink.app.data.AppSettings

/**
 * Vibrations for taps, recordings and the status strip.
 *
 * Small taps use the view's own haptic feedback (tuned by each phone). The bigger moments
 * (holding record, locking, sending, cancel, status strip collapsing) drive the vibration
 * motor directly with an explicit strength, because the system "long press" pulse is often
 * barely noticeable. Everything still obeys Settings > Vibration on touch.
 */
class Haptics(private val view: View) {

    private val vibrator: Vibrator? by lazy(LazyThreadSafetyMode.NONE) {
        runCatching {
            val context = view.context
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }.getOrNull()
    }

    private fun go(constant: Int) {
        if (!AppSettings.state.touchVibration) return
        runCatching { view.performHapticFeedback(constant) }
    }

    /** Drives the motor with an explicit pattern/amplitude; falls back to the system haptic on failure. */
    private fun buzz(timings: LongArray, amplitudes: IntArray) {
        if (!AppSettings.state.touchVibration) return
        val v = vibrator
        if (v != null && v.hasVibrator()) {
            val ok = runCatching {
                v.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
            }.isSuccess
            if (ok) return
        }
        go(HapticFeedbackConstants.LONG_PRESS)
    }

    /** A light tick: tab taps, toggles, picking an option. */
    fun tick() = go(HapticFeedbackConstants.VIRTUAL_KEY)

    /** A crisp click: adding or removing one item from a selection, choosing a reaction. */
    fun select() = go(HapticFeedbackConstants.CONTEXT_CLICK)

    /** A firm buzz: long-press that starts a selection. */
    fun longPress() = go(HapticFeedbackConstants.LONG_PRESS)

    /** A "done" pulse: setting applied. */
    fun confirm() = go(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
        else HapticFeedbackConstants.CONTEXT_CLICK
    )

    /** The moment a drag passes its trigger distance (swipe-to-reply). */
    fun threshold() = go(
        if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE
        else HapticFeedbackConstants.CLOCK_TICK
    )

    /** Strong double pulse the instant the finger presses the record button. */
    fun recordStart() = buzz(longArrayOf(0, 45, 55, 80), intArrayOf(0, 255, 0, 230))

    /** Firm thump when the recording locks hands-free or is sent. */
    fun recordLock() = buzz(longArrayOf(0, 70), intArrayOf(0, 255))

    /** Quick double knock when the recording is cancelled. */
    fun recordCancel() = buzz(longArrayOf(0, 35, 45, 35), intArrayOf(0, 200, 0, 200))

    /** Medium tick as the status strip slides up under the header. */
    fun collapse() = buzz(longArrayOf(0, 28), intArrayOf(0, 180))

    /** Softer double tick as the status strip comes back down. */
    fun expand() = buzz(longArrayOf(0, 18, 34, 24), intArrayOf(0, 120, 0, 170))
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view) }
}
