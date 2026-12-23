package org.holidaylink.app.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.holidaylink.app.R
import org.holidaylink.app.data.AppSettings
import org.holidaylink.app.net.FirebaseBackend
import org.holidaylink.app.net.MonetiseStore

/**
 * The app icons a user can pick from.
 *
 * Android only lets an app change its launcher icon by switching between `<activity-alias>`
 * entries declared in the manifest, so each choice below maps to one alias and exactly one
 * alias is enabled at a time (the enabled state is kept by the system, which also means the
 * choice survives updates and restarts without any extra storage).
 */
object AppIcons {

    data class Option(
        val id: String,
        val label: String,
        val note: String,
        /** Fully qualified alias class name, as declared in AndroidManifest.xml. */
        val aliasName: String,
        val previewRes: Int,
        /** Premium icons are the ones [canUsePremiumIcons] guards. */
        val premium: Boolean,
        /** Full-bleed artwork is shown zoomed to the launcher's visible area. */
        val fullBleed: Boolean
    )

    private const val NS = "org.holidaylink.app"

    val options: List<Option> = listOf(
        Option("default", "HolidayLink", "The original logo", "$NS.IconDefault", R.drawable.holidaylink_icon, premium = false, fullBleed = false),
        Option("gold", "Gold", "Gold and black", "$NS.IconGold", R.drawable.ic_alt_gold, premium = true, fullBleed = true),
        Option("aurora", "Aurora", "Purple and blue", "$NS.IconAurora", R.drawable.ic_alt_aurora, premium = true, fullBleed = true),
        Option("neon", "Neon", "Glowing neon", "$NS.IconNeon", R.drawable.ic_alt_neon, premium = true, fullBleed = true),
        Option("sunset", "Sunset", "Magenta and orange", "$NS.IconSunset", R.drawable.ic_alt_sunset, premium = true, fullBleed = true),
        Option("emerald", "Emerald", "Green and teal", "$NS.IconEmerald", R.drawable.ic_alt_emerald, premium = true, fullBleed = true)
    )

    /**
     * Premium membership (HolidayLink Premium) gates the gold, aurora and neon icons.
     * [enforcePremium] puts a non-premium user back on the default icon, e.g. after premium ends.
     */
    fun canUsePremiumIcons(): Boolean = MonetiseStore.status.value?.premiumActive() == true

    private fun component(context: Context, option: Option) = ComponentName(context.packageName, option.aliasName)

    private fun isEnabled(context: Context, option: Option): Boolean =
        when (context.packageManager.getComponentEnabledSetting(component(context, option))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
            // "Default" means whatever the manifest says: only the original icon is on.
            else -> option.id == "default"
        }

    fun current(context: Context): Option =
        options.firstOrNull { isEnabled(context, it) } ?: options.first()

    /** Switches the launcher icon. The new alias is enabled first so there is never no icon. */
    fun apply(context: Context, option: Option) {
        val pm = context.packageManager
        pm.setComponentEnabledSetting(
            component(context, option),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )
        options.filter { it.id != option.id }.forEach {
            pm.setComponentEnabledSetting(
                component(context, it),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }

    /** Puts the default icon back when a premium icon is active but premium is not allowed. */
    fun enforcePremium(context: Context) {
        if (canUsePremiumIcons()) return
        if (current(context).premium) runCatching { apply(context, options.first()) }
    }
}

/**
 * Launch splash styles. "default" means the normal cold start; the others show a short branded
 * gradient with the matching app icon before the app appears. All but default are Premium.
 */
object AppSplash {

    data class Style(
        val id: String,
        val label: String,
        val note: String,
        val colors: List<Color>,
        val iconRes: Int,
        val premium: Boolean
    )

    val styles: List<Style> = listOf(
        Style("default", "Default", "Straight into the app", emptyList(), R.drawable.holidaylink_icon, premium = false),
        Style("gold", "Gold", "Gold and black", listOf(Color(0xFF1A1408), Color(0xFF4A3708), Color(0xFF8A6A12)), R.drawable.ic_alt_gold, premium = true),
        Style("aurora", "Aurora", "Purple and blue", listOf(Color(0xFF120B2E), Color(0xFF3B1E8C), Color(0xFF1E4FD8)), R.drawable.ic_alt_aurora, premium = true),
        Style("neon", "Neon", "Glowing neon", listOf(Color(0xFF07070F), Color(0xFF1B0B3A), Color(0xFF0B2A4A)), R.drawable.ic_alt_neon, premium = true),
        Style("sunset", "Sunset", "Magenta and orange", listOf(Color(0xFF3A0B2E), Color(0xFFB0206B), Color(0xFFFF8A3D)), R.drawable.ic_alt_sunset, premium = true),
        Style("emerald", "Emerald", "Green and teal", listOf(Color(0xFF04241C), Color(0xFF0B6B4F), Color(0xFF17A589)), R.drawable.ic_alt_emerald, premium = true)
    )

    fun byId(id: String?): Style = styles.firstOrNull { it.id == id } ?: styles.first()

    fun isPremiumSplash(id: String?): Boolean = byId(id).premium
}

/** Short branded splash drawn over the app at launch when a non-default splash style is chosen. */
@Composable
fun PremiumSplashOverlay() {
    val settings = AppSettings.state
    val style = AppSplash.byId(settings.splashStyle)
    val eligible = style.id != "default" && style.colors.isNotEmpty() &&
        settings.animationsEnabled && !settings.performanceMode
    var visible by remember(style.id) { mutableStateOf(eligible && !style.premium) }
    val fade = remember(style.id) { Animatable(1f) }
    LaunchedEffect(style.id, eligible) {
        if (!eligible) {
            visible = false
            if (style.id != "default") AppSettings.setSplashStyle("default")
            return@LaunchedEffect
        }
        if (style.premium) {
            // The premium status is read from the phone's cache at start; give it a moment.
            var waited = 0
            while (MonetiseStore.status.value == null && waited < 600) {
                delay(50)
                waited += 50
            }
            if (MonetiseStore.status.value?.premiumActive() != true) {
                AppSettings.setSplashStyle("default")
                visible = false
                return@LaunchedEffect
            }
            visible = true
        }
        delay(900)
        fade.animateTo(0f, tween(420))
        visible = false
    }
    if (!visible) return
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = fade.value }
            .background(Brush.verticalGradient(style.colors))
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(style.iconRes),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(132.dp).clip(RoundedCornerShape(34.dp))
        )
        Text(
            "HolidayLink",
            color = Color.White,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp)
        )
    }
}

@Composable
fun AppIconScreen(onBack: () -> Unit, onOpenPremium: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val haptics = rememberHaptics()
    var selected by remember { mutableStateOf(AppIcons.current(context).id) }
    var splashSelected by remember { mutableStateOf(AppSettings.state.splashStyle) }
    val status by MonetiseStore.status.collectAsState()
    val premium = status?.premiumActive() == true

    LaunchedEffect(Unit) {
        val uid = FirebaseBackend.uid.orEmpty()
        if (uid.isNotBlank()) MonetiseStore.refresh(context, uid)
    }

    SettingsScaffold("App icon", onBack, snackbar) {
        Column(Modifier.padding(bottom = 30.dp)) {
            Text(
                "Choose the icon HolidayLink shows on your home screen and app list.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
            AppIcons.options.forEach { option ->
                val locked = option.premium && !premium
                AppIconRow(option, isSelected = selected == option.id, locked = locked) {
                    when {
                        locked -> {
                            haptics.tick()
                            scope.launch {
                                val result = snackbar.showSnackbar(
                                    message = "${option.label} is a premium icon. Get HolidayLink Premium to unlock it.",
                                    actionLabel = "Get Premium",
                                    withDismissAction = true
                                )
                                if (result == SnackbarResult.ActionPerformed) onOpenPremium()
                            }
                        }
                        option.id == selected -> haptics.tick()
                        else -> {
                            val changed = runCatching { AppIcons.apply(context, option) }.isSuccess
                            if (changed) {
                                haptics.confirm()
                                selected = option.id
                                scope.launch {
                                    snackbar.showSnackbar("Icon changed. Your phone may take a few seconds to show it.")
                                }
                            } else {
                                scope.launch { snackbar.showSnackbar("This phone could not change the icon.") }
                            }
                        }
                    }
                }
            }
            Text(
                "Some phones need a few seconds to refresh the icon, and a shortcut already on your " +
                    "home screen can disappear after a change. If that happens, add HolidayLink " +
                    "again from your app list.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
            )
            Text(
                "Splash screen",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            Text(
                "Choose the welcome screen HolidayLink shows for a moment when it opens.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp)
            )
            AppSplash.styles.forEach { style ->
                val locked = style.premium && !premium
                AppSplashRow(style, isSelected = splashSelected == style.id, locked = locked) {
                    when {
                        locked -> {
                            haptics.tick()
                            scope.launch {
                                val result = snackbar.showSnackbar(
                                    message = "${style.label} is a premium splash. Get HolidayLink Premium to unlock it.",
                                    actionLabel = "Get Premium",
                                    withDismissAction = true
                                )
                                if (result == SnackbarResult.ActionPerformed) onOpenPremium()
                            }
                        }
                        splashSelected == style.id -> haptics.tick()
                        else -> {
                            haptics.confirm()
                            AppSettings.setSplashStyle(style.id)
                            splashSelected = style.id
                            scope.launch { snackbar.showSnackbar("Splash screen updated.") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppSplashRow(
    style: AppSplash.Style,
    isSelected: Boolean,
    locked: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(16.dp))
                .then(
                    if (style.colors.isEmpty()) Modifier.background(MaterialTheme.colorScheme.surfaceVariant)
                    else Modifier.background(Brush.verticalGradient(style.colors))
                )
                .border(
                    width = if (isSelected) 2.dp else 0.dp,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    shape = RoundedCornerShape(16.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(style.iconRes),
                contentDescription = style.label,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(34.dp).clip(RoundedCornerShape(9.dp))
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(style.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                if (style.premium) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "PREMIUM",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                style.note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = when {
                locked -> Icons.Default.Lock
                isSelected -> Icons.Default.CheckCircle
                else -> Icons.Default.RadioButtonUnchecked
            },
            contentDescription = null,
            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AppIconRow(
    option: AppIcons.Option,
    isSelected: Boolean,
    locked: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(
                    width = if (isSelected) 2.dp else 0.dp,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(option.previewRes),
                contentDescription = option.label,
                contentScale = ContentScale.Fit,
                modifier = if (option.fullBleed) {
                    // The artwork is drawn for the launcher's full 108dp layer, of which only the
                    // middle two thirds shows; zoom in so the preview matches the real icon.
                    Modifier.fillMaxSize().graphicsLayer(scaleX = 1.5f, scaleY = 1.5f)
                } else {
                    Modifier.fillMaxSize().padding(8.dp)
                }
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(option.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                if (option.premium) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "PREMIUM",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                option.note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = when {
                locked -> Icons.Default.Lock
                isSelected -> Icons.Default.CheckCircle
                else -> Icons.Default.RadioButtonUnchecked
            },
            contentDescription = null,
            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
