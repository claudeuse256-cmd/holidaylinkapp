package org.holidaylink.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import org.holidaylink.app.data.AppSettings

/** Biometric-only gate. No PIN or device-credential fallback is offered. */
@Composable
fun AppLockGate(content: @Composable () -> Unit) {
    val activity = LocalContext.current.findActivity() as? FragmentActivity
    val settings = AppSettings.state
    var unlocked by remember { mutableStateOf(false) }
    var prompted by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var lockedAt by remember { mutableStateOf(0L) }
    val enabled = settings.appLockEnabled && settings.biometricLockEnabled
    val timeoutMs = settings.appLockTimeoutMs
    val ready = remember(activity, enabled) {
        activity?.let { BiometricManager.from(it).canAuthenticate(BIOMETRIC_WEAK) == BIOMETRIC_SUCCESS } == true
    }
    DisposableEffect(activity, enabled) {
        val lifecycle = activity?.lifecycle ?: return@DisposableEffect onDispose { }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && enabled) {
                lockedAt = System.currentTimeMillis()
                if (timeoutMs <= 0L) { unlocked = false; prompted = false }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(lockedAt, timeoutMs, enabled) {
        if (!enabled || timeoutMs <= 0L || lockedAt <= 0L) return@LaunchedEffect
        val remaining = timeoutMs - (System.currentTimeMillis() - lockedAt)
        if (remaining > 0L) delay(remaining)
        unlocked = false
        prompted = false
    }
    LaunchedEffect(enabled, ready, unlocked, prompted) {
        val host = activity ?: return@LaunchedEffect
        if (enabled && ready && !unlocked && !prompted) {
            prompted = true
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock HolidayLink")
                .setSubtitle("Use your fingerprint or face")
                .setAllowedAuthenticators(BIOMETRIC_WEAK)
                .setNegativeButtonText("Cancel")
                .build()
            BiometricPrompt(host, ContextCompat.getMainExecutor(host), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { unlocked = true; lockedAt = 0L; error = "" }
                override fun onAuthenticationError(code: Int, message: CharSequence) {
                    if (code != BiometricPrompt.ERROR_USER_CANCELED && code != BiometricPrompt.ERROR_NEGATIVE_BUTTON) error = "Biometric verification failed. Try again."
                }
            }).authenticate(info)
        }
    }
    // Recents privacy: with app lock on, the preview the phone keeps for the recent-apps
    // screen is a blurred picture of what was on screen instead of the real content. The
    // blur cover goes over the window the moment the app is paused (before the system takes
    // the thumbnail) and is lifted on resume, so it never shows in the foreground.
    DisposableEffect(activity, enabled) {
        val host = activity
        if (host == null || !enabled) return@DisposableEffect onDispose { }
        val lifecycle = host.lifecycle
        var cover: ImageView? = null
        fun lift() {
            val view = cover ?: return
            cover = null
            runCatching { (view.parent as? ViewGroup)?.removeView(view) }
        }
        fun lay() {
            lift()
            // Rotations and theme switches recreate the activity; a cover on the dying window
            // is pointless and could flash over the new one.
            if (host.isChangingConfigurations) return
            val parent = host.findViewById<ViewGroup>(android.R.id.content) ?: return
            val decor = host.window?.decorView ?: return
            val image = ImageView(host).apply {
                scaleType = ImageView.ScaleType.FIT_XY
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val blurred = runCatching { blurForRecents(decor) }.getOrNull()
            if (blurred != null) {
                image.setImageBitmap(blurred)
                (image.drawable as? BitmapDrawable)?.setFilterBitmap(true)
            } else {
                // Never leave the real content exposed if the snapshot could not be drawn.
                image.setBackgroundColor(android.graphics.Color.rgb(24, 24, 27))
            }
            parent.addView(
                image,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
            cover = image
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> lay()
                Lifecycle.Event.ON_RESUME -> lift()
                Lifecycle.Event.ON_DESTROY -> lift()
                else -> { }
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            lift()
        }
    }
    if (!enabled || unlocked) { content(); return }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(14.dp))
            Text("HolidayLink is locked", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(if (ready) "Verify with fingerprint or face to continue." else "Biometric authentication is unavailable. Disable app lock from device settings or restore biometric access.", textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(18.dp))
            Button(onClick = { prompted = false; error = "" }, enabled = ready) {
                Icon(Icons.Default.Fingerprint, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Try biometric unlock")
            }
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

/** Renders the screen small, blurs it, and paints it back large as the recents preview. */
private fun blurForRecents(view: View): Bitmap {
    val w = view.width
    val h = view.height
    require(w > 0 && h > 0)
    val smallW = (w / 12f).toInt().coerceAtLeast(1)
    val smallH = (h / 12f).toInt().coerceAtLeast(1)
    val small = Bitmap.createBitmap(smallW, smallH, Bitmap.Config.ARGB_8888)
    val smallCanvas = Canvas(small)
    // An opaque base so nothing behind the cover can ever show through transparent insets.
    val base = runCatching {
        val tv = android.util.TypedValue()
        view.context.theme.resolveAttribute(android.R.attr.colorBackground, tv, true)
        tv.data
    }.getOrDefault(android.graphics.Color.rgb(24, 24, 27))
    smallCanvas.drawColor(base)
    smallCanvas.scale(smallW.toFloat() / w, smallH.toFloat() / h)
    view.draw(smallCanvas)
    boxBlur(small, radius = 3, passes = 3)
    val outW = (w / 2).coerceAtLeast(1)
    val outH = (h / 2).coerceAtLeast(1)
    val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    val outCanvas = Canvas(out)
    outCanvas.drawBitmap(small, null, Rect(0, 0, outW, outH), Paint(Paint.FILTER_BITMAP_FLAG))
    outCanvas.drawColor(android.graphics.Color.argb(46, 0, 0, 0))
    small.recycle()
    return out
}

/** Small three-pass box blur; cheap because it runs on the tiny downscaled bitmap. */
private fun boxBlur(bitmap: Bitmap, radius: Int, passes: Int) {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0 || radius <= 0) return
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    val temp = IntArray(w * h)
    val span = radius * 2 + 1
    repeat(passes) {
        for (y in 0 until h) {
            for (x in 0 until w) {
                var a = 0; var r = 0; var g = 0; var b = 0
                for (k in -radius..radius) {
                    val p = pixels[y * w + (x + k).coerceIn(0, w - 1)]
                    a += (p ushr 24) and 0xff
                    r += (p shr 16) and 0xff
                    g += (p shr 8) and 0xff
                    b += p and 0xff
                }
                temp[y * w + x] = ((a / span) shl 24) or ((r / span) shl 16) or ((g / span) shl 8) or (b / span)
            }
        }
        for (y in 0 until h) {
            for (x in 0 until w) {
                var a = 0; var r = 0; var g = 0; var b = 0
                for (k in -radius..radius) {
                    val p = temp[(y + k).coerceIn(0, h - 1) * w + x]
                    a += (p ushr 24) and 0xff
                    r += (p shr 16) and 0xff
                    g += (p shr 8) and 0xff
                    b += p and 0xff
                }
                pixels[y * w + x] = ((a / span) shl 24) or ((r / span) shl 16) or ((g / span) shl 8) or (b / span)
            }
        }
    }
    bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
}
