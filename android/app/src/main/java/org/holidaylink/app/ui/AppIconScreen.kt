package org.holidaylink.app.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.holidaylink.app.R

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
        Option("neon", "Neon", "Glowing neon", "$NS.IconNeon", R.drawable.ic_alt_neon, premium = true, fullBleed = true)
    )

    /**
     * PREMIUM GATE — the one place to change when premium services launch.
     *
     * Everybody may use every icon for now. Later, return the user's real premium status here
     * (for example a flag read from their account) and the premium icons will show a lock and
     * refuse to apply for everyone else. [enforcePremium] puts a non-premium user back on the
     * default icon, e.g. after a subscription ends.
     */
    fun canUsePremiumIcons(): Boolean = true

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

@Composable
fun AppIconScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val haptics = rememberHaptics()
    var selected by remember { mutableStateOf(AppIcons.current(context).id) }

    SettingsScaffold("App icon", onBack, snackbar) {
        Column(Modifier.padding(bottom = 30.dp)) {
            Text(
                "Choose the icon HolidayLink shows on your home screen and app list.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
            AppIcons.options.forEach { option ->
                val locked = option.premium && !AppIcons.canUsePremiumIcons()
                AppIconRow(option, isSelected = selected == option.id, locked = locked) {
                    when {
                        locked -> {
                            haptics.tick()
                            scope.launch { snackbar.showSnackbar("${option.label} is a premium icon.") }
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
        }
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
