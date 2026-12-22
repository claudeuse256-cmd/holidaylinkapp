package org.holidaylink.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.holidaylink.app.R

/**
 * Content transition played when switching bottom tabs. The nav blob itself always moves;
 * this only decides how the screen content under the header swaps over.
 */
enum class TabAnim(val id: String, val label: String, val blurb: String) {
    SLIDE("slide", "Shared-Axis Slide", "Slides with the direction you move, with a quick cross-fade"),
    RISE("rise", "Fade & Rise", "Calm upward drift with a soft fade — quiet and glassy"),
    ZOOM("zoom", "Spring Zoom", "Pops in with a springy overshoot while the old tab fades"),
    PARALLAX("parallax", "Depth Parallax", "The new tab arrives over the old one with layered depth")
}

/** Guards against a saved id that no longer exists after an update. */
fun tabAnimFromId(id: String?): TabAnim =
    TabAnim.entries.firstOrNull { it.id == id } ?: TabAnim.SLIDE

private val DecelEmphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val AccelEmphasized = CubicBezierEasing(0.4f, 0f, 1f, 1f)
private val SpringOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val Overshoot = CubicBezierEasing(0.34f, 1.45f, 0.5f, 1f)
private val ZoomExit = CubicBezierEasing(0.4f, 0f, 0.8f, 0.6f)

/**
 * Hosts the tab content and replays [style] whenever [current] changes.
 * [order] is the left-to-right tab order, used to pick the travel direction so the content
 * always moves the same way the nav blob does.
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun <T> TabContentSwitcher(
    style: TabAnim,
    current: T,
    order: List<T>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit
) {
    if (!enabled) {
        Box(modifier) { content(current) }
        return
    }
    AnimatedContent(
        targetState = current,
        modifier = modifier,
        transitionSpec = {
            val from = order.indexOf(initialState)
            val to = order.indexOf(targetState)
            tabContentTransform(style, if (to >= from) 1 else -1)
        },
        label = "tabContent"
    ) { state -> content(state) }
}

private fun tabContentTransform(style: TabAnim, dir: Int): ContentTransform = when (style) {
    TabAnim.SLIDE -> ContentTransform(
        targetContentEnter = slideInHorizontally(tween(260, easing = DecelEmphasized)) { full ->
            (dir * full * 0.12f).toInt()
        } + fadeIn(tween(260)),
        initialContentExit = slideOutHorizontally(tween(200, easing = AccelEmphasized)) { full ->
            (-dir * full * 0.09f).toInt()
        } + fadeOut(tween(200)),
        targetContentZIndex = 1f
    )

    TabAnim.RISE -> ContentTransform(
        targetContentEnter = slideInVertically(tween(260, easing = SpringOut)) { full ->
            (full * 0.065f).toInt()
        } + fadeIn(tween(260)) + scaleIn(initialScale = 0.985f, animationSpec = tween(260, easing = SpringOut)),
        initialContentExit = fadeOut(tween(140, easing = LinearOutSlowInEasing)),
        targetContentZIndex = 1f
    )

    TabAnim.ZOOM -> ContentTransform(
        targetContentEnter = scaleIn(initialScale = 0.92f, animationSpec = tween(340, easing = Overshoot)) + fadeIn(tween(200)),
        initialContentExit = scaleOut(targetScale = 1.06f, animationSpec = tween(200, easing = ZoomExit)) + fadeOut(tween(200)),
        targetContentZIndex = 1f
    )

    TabAnim.PARALLAX -> ContentTransform(
        targetContentEnter = slideInHorizontally(tween(320, easing = SpringOut)) { full ->
            (dir * full * 0.10f).toInt()
        } + fadeIn(tween(320)) + scaleIn(initialScale = 0.96f, animationSpec = tween(320, easing = SpringOut)),
        initialContentExit = slideOutHorizontally(tween(260, easing = SpringOut)) { full ->
            (-dir * full * 0.055f).toInt()
        } + fadeOut(tween(260)) + scaleOut(targetScale = 0.97f, animationSpec = tween(260, easing = SpringOut)),
        targetContentZIndex = 1f
    )
}

/**
 * Mini phone used by Settings > Animations. It runs the very same [TabContentSwitcher] the
 * app uses, so tapping the mini tabs (or picking a style, which advances the tab once) shows
 * exactly what switching between Chats, Users and Channels will look like.
 */
@Composable
fun TabAnimPreview(style: TabAnim, enabled: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val labels = listOf("Chats", "Users", "Channels", "Settings")
    val icons = listOf(
        R.drawable.ic_tg_chats,
        R.drawable.ic_tg_users,
        R.drawable.ic_tg_channels,
        R.drawable.ic_tg_settings
    )
    var panel by remember { mutableIntStateOf(0) }
    var lastStyle by remember { mutableStateOf(style) }
    LaunchedEffect(style) {
        if (lastStyle != style) {
            lastStyle = style
            panel = (panel + 1) % labels.size
        }
    }
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceContainerLow)
            .padding(10.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(128.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(scheme.surface)
        ) {
            TabContentSwitcher(
                style = style,
                current = panel,
                order = listOf(0, 1, 2, 3),
                enabled = enabled,
                modifier = Modifier.fillMaxSize()
            ) { PreviewStage(it) }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(scheme.surfaceContainerHigh.copy(alpha = 0.92f))
                .padding(3.dp)
        ) {
            labels.forEachIndexed { i, label ->
                val selected = i == panel
                val tint = if (selected) scheme.primary else scheme.onSurfaceVariant
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (selected) scheme.primary.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable { panel = i }
                        .padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        painterResource(icons[i]),
                        contentDescription = label,
                        tint = tint,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        label,
                        color = tint,
                        fontSize = 9.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private val PREVIEW_GRADIENTS = listOf(
    Color(0xFF22D3EE) to Color(0xFF1D4ED8),
    Color(0xFF7C3AED) to Color(0xFFEC4899),
    Color(0xFF00D9FF) to Color(0xFF7A2CFF),
    Color(0xFFF59E0B) to Color(0xFFEF4444)
)

private fun previewGradient(i: Int): Brush {
    val (a, b) = PREVIEW_GRADIENTS[i % PREVIEW_GRADIENTS.size]
    return Brush.linearGradient(listOf(a, b))
}

@Composable
private fun PreviewStage(panel: Int) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        when (panel % 4) {
            0 -> repeat(3) { i ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(Modifier.size(26.dp).clip(CircleShape).background(previewGradient(i)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            Modifier.fillMaxWidth(if (i == 0) 0.5f else 0.42f).height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(scheme.onSurface.copy(alpha = 0.28f))
                        )
                        Box(
                            Modifier.fillMaxWidth(if (i == 0) 0.8f else 0.62f).height(5.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(scheme.onSurface.copy(alpha = 0.12f))
                        )
                    }
                }
            }

            1 -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) { i ->
                    Column(
                        Modifier.weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(scheme.surfaceContainerHigh)
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(previewGradient(i + 1)))
                        Box(
                            Modifier.fillMaxWidth(0.55f).height(5.dp).clip(RoundedCornerShape(3.dp))
                                .background(scheme.onSurface.copy(alpha = 0.22f))
                        )
                        Box(
                            Modifier.width(24.dp).height(5.dp).clip(RoundedCornerShape(3.dp))
                                .background(scheme.primary.copy(alpha = 0.3f))
                        )
                    }
                }
            }

            2 -> repeat(2) { i ->
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.surfaceContainerHigh)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(previewGradient(i + 2)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            Modifier.fillMaxWidth(0.5f).height(6.dp).clip(RoundedCornerShape(3.dp))
                                .background(scheme.onSurface.copy(alpha = 0.28f))
                        )
                        Box(
                            Modifier.fillMaxWidth(0.72f).height(5.dp).clip(RoundedCornerShape(3.dp))
                                .background(scheme.onSurface.copy(alpha = 0.12f))
                        )
                    }
                }
            }

            else -> repeat(3) { i ->
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(scheme.surfaceContainerHigh)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.fillMaxWidth(0.45f).height(6.dp).clip(RoundedCornerShape(3.dp))
                            .background(scheme.onSurface.copy(alpha = 0.24f))
                    )
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier.width(26.dp).height(14.dp).clip(RoundedCornerShape(7.dp))
                            .background(if (i == 2) scheme.onSurface.copy(alpha = 0.18f) else scheme.primary.copy(alpha = 0.55f))
                    )
                }
            }
        }
    }
}
