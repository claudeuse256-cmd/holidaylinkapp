package org.holidaylink.app.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import org.holidaylink.app.data.AppSettings

/**
 * Small vibrations when something is selected, like WhatsApp and Telegram.
 *
 * Uses the view's own haptic feedback, so the phone's system "touch feedback / vibration on
 * touch" setting is respected, and each phone uses its own tuned patterns. On top of that
 * there is the app's own switch (Settings > Appearance > Vibration on touch).
 *
 * In a composable: `val haptics = rememberHaptics()` then `haptics.longPress()` etc.
 */
class Haptics(private val view: View) {

    private fun go(constant: Int) {
        if (!AppSettings.state.touchVibration) return
        runCatching { view.performHapticFeedback(constant) }
    }

    /** A light tick: tab taps, toggles, picking an option. */
    fun tick() = go(HapticFeedbackConstants.VIRTUAL_KEY)

    /** A crisp click: adding or removing one item from a selection, choosing a reaction. */
    fun select() = go(HapticFeedbackConstants.CONTEXT_CLICK)

    /** A firm buzz: long-press that starts a selection or a recording. */
    fun longPress() = go(HapticFeedbackConstants.LONG_PRESS)

    /** A "done" pulse: recording released, setting applied. */
    fun confirm() = go(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
        else HapticFeedbackConstants.CONTEXT_CLICK
    )

    /** The moment a drag passes its trigger distance (swipe-to-reply). */
    fun threshold() = go(
        if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE
        else HapticFeedbackConstants.CLOCK_TICK
    )
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view) }
}
