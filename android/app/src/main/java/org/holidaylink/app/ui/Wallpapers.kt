package org.holidaylink.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import org.holidaylink.app.data.AppSettings
import org.holidaylink.app.net.MonetiseStore
import kotlin.math.cos
import kotlin.math.sin

/**
 * The chat backgrounds a user can pick from.
 *
 * Telegram's gallery is the model here: a soft two-tone wash with a quiet repeating doodle
 * printed over it, not a loud rainbow gradient. Every preset works in light and dark themes
 * because the pattern ink flips with the base colour, and everything is vector-drawn so it
 * costs nothing and never needs downloading.
 */
enum class WallpaperStyle { GRADIENT, DOODLE, PAPER_DOODLE, TILES, DOTS, RINGS, DIAGONAL, GRID, SPARKLE, WAVES }

data class WallpaperPreset(
    val id: String,
    val label: String,
    val colors: List<Color>,
    val style: WallpaperStyle = WallpaperStyle.DOODLE,
    /** Telegram-style living background: the wash slowly drifts instead of sitting still. */
    val animated: Boolean = false,
    /** Wash used instead of [colors] while the app is in dark theme (paper backgrounds flip to charcoal). */
    val darkColors: List<Color>? = null,
    /** Premium backgrounds unlock with HolidayLink Premium. */
    val premium: Boolean = false
)

val WallpaperPresets: List<WallpaperPreset> = listOf(
    // WhatsApp / Telegram style note-paper: a plain warm sheet covered in small outlined doodles.
    WallpaperPreset(
        "default", "Doodle",
        listOf(Color(0xFFF5F1E8), Color(0xFFEDE6D9), Color(0xFFF7F3EC), Color(0xFFE8E0D2)),
        WallpaperStyle.PAPER_DOODLE,
        darkColors = listOf(Color(0xFF10181F), Color(0xFF0B141A), Color(0xFF0E1A22), Color(0xFF0A1217))
    ),
    WallpaperPreset(
        "classic", "Classic",
        listOf(Color(0xFFDBDDBB), Color(0xFF6BA587), Color(0xFFD5D88D), Color(0xFF88B884)),
        WallpaperStyle.DOODLE,
        animated = true
    ),
    // ---- Premium backgrounds (locked unless HolidayLink Premium is active)
    WallpaperPreset(
        "royal", "Royal",
        listOf(Color(0xFF1A1150), Color(0xFF3A1C71), Color(0xFF2A1B6E), Color(0xFF120C3A)),
        WallpaperStyle.RINGS,
        animated = true,
        premium = true
    ),
    WallpaperPreset(
        "sunset_wave", "Sunset",
        listOf(Color(0xFFFF9966), Color(0xFFFF5E62), Color(0xFFFFC371), Color(0xFFE94E77)),
        WallpaperStyle.WAVES,
        animated = true,
        premium = true
    ),
    WallpaperPreset(
        "emerald", "Emerald",
        listOf(Color(0xFF0B3D2E), Color(0xFF145A45), Color(0xFF1B7A5A), Color(0xFF0E4A38)),
        WallpaperStyle.DOTS,
        premium = true
    ),
    WallpaperPreset(
        "midnight", "Starry",
        listOf(Color(0xFF0B1026), Color(0xFF1B2350), Color(0xFF10183A), Color(0xFF070B1C)),
        WallpaperStyle.SPARKLE,
        animated = true,
        premium = true
    ),
    WallpaperPreset(
        "rose", "Rose",
        listOf(Color(0xFFFCE4EC), Color(0xFFF8BBD0), Color(0xFFFCE4EC), Color(0xFFF3C4D3)),
        WallpaperStyle.DIAGONAL,
        darkColors = listOf(Color(0xFF2A121B), Color(0xFF3B1A27), Color(0xFF2A121B), Color(0xFF22101A)),
        premium = true
    )
)

/** The id of the built-in background that means "the default design". */
const val WALLPAPER_DEFAULT = "default"

/** Looks a preset up by id, falling back to the default background. */
fun wallpaperPreset(id: String?): WallpaperPreset =
    WallpaperPresets.firstOrNull { it.id == id } ?: WallpaperPresets.first()

/** True when [id] is one of the Premium-only backgrounds. */
fun isPremiumWallpaper(id: String?): Boolean = WallpaperPresets.firstOrNull { it.id == id }?.premium == true

private fun WallpaperPreset.colorsFor(dark: Boolean): List<Color> =
    if (dark && darkColors != null) darkColors else colors

/** True when the preset's wash is light, so the pattern ink should be dark. */
private fun WallpaperPreset.isLight(dark: Boolean = false): Boolean = colorsFor(dark).first().luminance() > 0.45f

/**
 * Paints a preset: a soft wash plus the pattern that gives it its character.
 * Kept as vector drawing so it costs nothing and never needs downloading.
 *
 * Telegram-style "living" presets ([WallpaperPreset.animated]) slowly drift: the wash
 * rotates through its hues while two soft glow blobs glide across the screen. Everything
 * is a handful of cheap canvas draws per frame, and the picker swatches opt out via
 * `animate = false` so a wall of thumbnails doesn't spin on its own.
 */
@Composable
fun WallpaperBackdrop(presetId: String, modifier: Modifier = Modifier, animate: Boolean = true) {
    val preset = wallpaperPreset(presetId)
    val phase = if (animate && preset.animated) {
        val transition = rememberInfiniteTransition(label = "wallpaper")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 14_000, easing = LinearEasing)),
            label = "wallpaper-phase"
        ).value
    } else {
        0f
    }
    // Resolved outside the draw lambda: MaterialTheme is composable-only state.
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.45f
    val colors = preset.colorsFor(darkTheme)
    val light = preset.isLight(darkTheme)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        // The gradient's endpoints sweep a slow circle, so the colours keep moving.
        val angle = phase * (2f * Math.PI).toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val reach = maxOf(w, h) * 0.75f
        val start = Offset(cx + cos(angle) * reach, cy + sin(angle) * reach)
        val end = Offset(cx - cos(angle) * reach, cy - sin(angle) * reach)
        drawRect(Brush.linearGradient(colors, start, end))
        if (phase != 0f) {
            // Two drifting glow blobs for depth (the "animated wallpapers" feel).
            val glow = colors[1]
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(glow.copy(alpha = 0.30f), glow.copy(alpha = 0f)),
                    center = Offset(cx + cos(angle) * w * 0.4f, cy + sin(angle * 1.3f) * h * 0.4f),
                    radius = maxOf(w, h) * 0.5f
                ),
                radius = maxOf(w, h) * 0.5f,
                center = Offset(cx + cos(angle) * w * 0.4f, cy + sin(angle * 1.3f) * h * 0.4f)
            )
            val glow2 = colors[colors.size - 1]
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(glow2.copy(alpha = 0.24f), glow2.copy(alpha = 0f)),
                    center = Offset(cx - cos(angle * 0.7f) * w * 0.45f, cy - sin(angle) * h * 0.45f),
                    radius = maxOf(w, h) * 0.45f
                ),
                radius = maxOf(w, h) * 0.45f,
                center = Offset(cx - cos(angle * 0.7f) * w * 0.45f, cy - sin(angle) * h * 0.45f)
            )
        }
        // Light washes take dark ink, dark washes take white ink, both at doodle strength.
        val ink = if (light) Color(0xFF526B78).copy(alpha = 0.075f) else Color.White.copy(alpha = 0.085f)
        when (preset.style) {
            WallpaperStyle.PAPER_DOODLE -> {
                // WhatsApp / Telegram studio-doodle sheet: a crowded paper of outlined icons
                // with tiny filler marks (dots, rings, plus, sparkles) tucked into the gaps,
                // the way WhatsApp's default doodle wall fills every square. Sizes are in dp
                // so the sheet looks the same on every screen density.
                val paperInk = if (light) Color(0xFF4A4237).copy(alpha = 0.18f) else Color.White.copy(alpha = 0.09f)
                val cell = 36.dp.toPx()
                val rSmall = 4.2.dp.toPx()
                val rMedium = 6.4.dp.toPx()
                val rLarge = 8.8.dp.toPx()
                val rExtra = 11.5.dp.toPx()
                val jitter = cell * 0.06f
                var row = 0
                var y = cell * 0.5f
                while (y < h + cell) {
                    var x = if (row % 2 == 0) cell * 0.42f else cell * 0.92f
                    var col = 0
                    while (x < w + cell) {
                        // Hashed per cell: 32 motifs, four sizes (small → extra large), a
                        // quarter upright and the rest tilted up to 50°, plus a small random
                        // nudge so no two rows line up like a grid.
                        val hash = paperHash(row, col)
                        val jx = ((hash ushr 17) % 5 - 2) * jitter
                        val jy = ((hash ushr 20) % 5 - 2) * jitter
                        val motif = Math.floorMod(hash, PAPER_MOTIF_COUNT)
                        val radius = when ((hash ushr 8) % 10) {
                            0, 1, 2 -> rSmall
                            3, 4, 5, 6 -> rMedium
                            7, 8 -> rLarge
                            else -> rExtra
                        }
                        val rotation = when ((hash ushr 12) % 12) {
                            0, 1, 2 -> 0f
                            3 -> 20f
                            4 -> -20f
                            5 -> 35f
                            6 -> -35f
                            7 -> 50f
                            8 -> -50f
                            9 -> 10f
                            10 -> -10f
                            else -> 28f
                        }
                        paperMotif(Offset(x + jx, y + jy), radius, motif, paperInk, rotation)
                        if ((hash ushr 24) % 9 != 0) {
                            val fillerRadius = (1.0f + ((hash ushr 22) % 5) * 0.22f).dp.toPx()
                            paperFiller(
                                Offset(x + cell * 0.5f + jx * 0.5f, y + cell * 0.5f + jy * 0.5f),
                                fillerRadius, (hash ushr 26) % PAPER_FILLER_COUNT, paperInk
                            )
                        }
                        x += cell
                        col++
                    }
                    y += cell
                    row++
                }
            }
            WallpaperStyle.DOODLE -> {
                // Small, spaced line-art doodles like a messaging-app wallpaper.
                // Keep motifs around 8–12dp on a typical phone instead of oversized shapes.
                val cell = 82f
                var row = 0
                var y = cell * 0.50f
                while (y < h + cell) {
                    var x = if (row % 2 == 0) cell * 0.35f else cell * 0.85f
                    var col = 0
                    while (x < w + cell) {
                        doodleMotif(Offset(x, y), 11.5f, row * 7 + col, ink)
                        x += cell
                        col++
                    }
                    y += cell
                    row++
                }
            }
            WallpaperStyle.TILES -> {
                val cell = 64f
                var row = 0
                var y = 0f
                while (y < h + cell) {
                    var x = if (row % 2 == 0) 0f else -cell / 2
                    while (x < w + cell) {
                        drawRoundRect(
                            color = ink,
                            topLeft = Offset(x + 3f, y + 3f),
                            size = Size(cell - 6f, cell - 6f),
                            cornerRadius = CornerRadius(cell * 0.22f)
                        )
                        x += cell
                    }
                    y += cell
                    row++
                }
            }
            WallpaperStyle.DOTS -> {
                val step = 46f
                var y = step / 2
                while (y < h) {
                    var x = step / 2
                    while (x < w) {
                        drawCircle(ink, radius = 2.6f, center = Offset(x, y))
                        x += step
                    }
                    y += step
                }
            }
            WallpaperStyle.RINGS -> {
                val step = 120f
                var y = step / 3
                while (y < h) {
                    var x = step / 3
                    while (x < w) {
                        drawCircle(ink, radius = step / 3, center = Offset(x, y), style = Stroke(width = 2.2f))
                        x += step
                    }
                    y += step
                }
            }
            WallpaperStyle.DIAGONAL -> {
                val step = 34f
                var i = -h
                while (i < w + h) {
                    drawLine(ink, Offset(i, h), Offset(i + h, 0f), strokeWidth = 6f)
                    i += step
                }
            }
            WallpaperStyle.GRID -> {
                val step = 54f
                var x = 0f
                while (x < w) {
                    drawLine(ink, Offset(x, 0f), Offset(x, h), strokeWidth = 1.2f)
                    x += step
                }
                var y = 0f
                while (y < h) {
                    drawLine(ink, Offset(0f, y), Offset(w, y), strokeWidth = 1.2f)
                    y += step
                }
            }
            WallpaperStyle.SPARKLE -> {
                val step = 78f
                var y = step / 2
                var row = 0
                while (y < h) {
                    var x = if (row % 2 == 0) step / 2 else step
                    while (x < w) {
                        drawCircle(ink, radius = 2.4f, center = Offset(x, y))
                        x += step
                    }
                    y += step
                    row++
                }
            }
            WallpaperStyle.WAVES -> {
                val step = 70f
                var y = step
                while (y < h + step) {
                    drawArc(
                        ink,
                        startAngle = 200f,
                        sweepAngle = 140f,
                        useCenter = false,
                        topLeft = Offset(-step / 2, y - step / 2),
                        size = Size(step, step),
                        style = Stroke(width = 2.2f)
                    )
                    y += step
                }
            }
            WallpaperStyle.GRADIENT -> Unit
        }
    }
}

/**
 * One doodle stamp: a ring, a plus, a diamond, a star, a crescent or a triangle, picked
 * from [index] so neighbouring cells never repeat the same shape.
 */
private fun DrawScope.doodleMotif(center: Offset, radius: Float, index: Int, ink: Color, stroke: Float = 1.35f) {
    when (index % 8) {
        0 -> {
            // Tiny speech bubble.
            val left = center.x - radius
            val top = center.y - radius * 0.68f
            drawRoundRect(ink, Offset(left, top), Size(radius * 1.8f, radius * 1.25f),
                CornerRadius(radius * 0.28f), style = Stroke(stroke))
            val tail = Path().apply {
                moveTo(center.x - radius * 0.35f, center.y + radius * 0.55f)
                lineTo(center.x - radius * 0.62f, center.y + radius * 0.95f)
                lineTo(center.x + radius * 0.05f, center.y + radius * 0.55f)
            }
            drawPath(tail, ink, style = Stroke(stroke))
        }
        1 -> {
            // Heart outline.
            val path = Path().apply {
                moveTo(center.x, center.y + radius * 0.85f)
                cubicTo(center.x - radius * 1.7f, center.y - radius * 0.15f,
                    center.x - radius * 0.7f, center.y - radius * 1.35f, center.x, center.y - radius * 0.45f)
                cubicTo(center.x + radius * 0.7f, center.y - radius * 1.35f,
                    center.x + radius * 1.7f, center.y - radius * 0.15f, center.x, center.y + radius * 0.85f)
            }
            drawPath(path, ink, style = Stroke(stroke))
        }
        2 -> {
            // Paper plane.
            val path = Path().apply {
                moveTo(center.x - radius, center.y - radius * 0.45f)
                lineTo(center.x + radius, center.y - radius)
                lineTo(center.x + radius * 0.2f, center.y + radius)
                lineTo(center.x - radius * 0.05f, center.y + radius * 0.12f)
                close()
                moveTo(center.x - radius * 0.05f, center.y + radius * 0.12f)
                lineTo(center.x + radius, center.y - radius)
            }
            drawPath(path, ink, style = Stroke(stroke))
        }
        3 -> {
            // Smiley face.
            drawCircle(ink, radius * 0.9f, center, style = Stroke(stroke))
            drawCircle(ink, 0.75f, Offset(center.x - radius * 0.3f, center.y - radius * 0.15f))
            drawCircle(ink, 0.75f, Offset(center.x + radius * 0.3f, center.y - radius * 0.15f))
            drawArc(ink, 15f, 150f, false,
                Offset(center.x - radius * 0.42f, center.y - radius * 0.05f),
                Size(radius * 0.84f, radius * 0.7f), style = Stroke(stroke))
        }
        4 -> {
            // Little four-point sparkle.
            val path = Path().apply {
                moveTo(center.x, center.y - radius)
                quadraticTo(center.x + radius * 0.12f, center.y - radius * 0.12f, center.x + radius, center.y)
                quadraticTo(center.x + radius * 0.12f, center.y + radius * 0.12f, center.x, center.y + radius)
                quadraticTo(center.x - radius * 0.12f, center.y + radius * 0.12f, center.x - radius, center.y)
                quadraticTo(center.x - radius * 0.12f, center.y - radius * 0.12f, center.x, center.y - radius)
            }
            drawPath(path, ink, style = Stroke(stroke))
        }
        5 -> {
            // Music note.
            drawLine(ink, Offset(center.x + radius * 0.45f, center.y - radius),
                Offset(center.x + radius * 0.45f, center.y + radius * 0.45f), stroke)
            drawLine(ink, Offset(center.x - radius * 0.25f, center.y - radius * 0.72f),
                Offset(center.x + radius * 0.45f, center.y - radius), stroke)
            drawOval(ink, Offset(center.x - radius * 0.9f, center.y + radius * 0.2f),
                Size(radius * 0.9f, radius * 0.58f), style = Stroke(stroke))
        }
        6 -> {
            // Tiny planet.
            drawCircle(ink, radius * 0.55f, center, style = Stroke(stroke))
            drawOval(ink, Offset(center.x - radius * 1.25f, center.y - radius * 0.35f),
                Size(radius * 2.5f, radius * 0.7f), style = Stroke(stroke))
        }
        else -> {
            // Small sparkle dots.
            drawCircle(ink, radius * 0.22f, center)
            drawCircle(ink, radius * 0.12f, Offset(center.x + radius * 1.1f, center.y - radius * 0.65f))
        }
    }
}

/** Number of stamps in the [WallpaperStyle.PAPER_DOODLE] sheet. */
private const val PAPER_MOTIF_COUNT = 32

/** Tiny marks tucked between the paper icons so no gap looks empty. */
private const val PAPER_FILLER_COUNT = 10

/** Stable 2D hash (same mixing as Murmur) so each paper cell gets its own stamp, size and tilt. */
private fun paperHash(row: Int, col: Int): Int {
    var h = row * 374761393 + col * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    return h xor (h ushr 16)
}

/**
 * The doodle sheet behind [WallpaperStyle.PAPER_DOODLE]: thirty-two small everyday icons
 * (speech bubble, heart, plane, smiley, sparkle, music, planet, dots, coffee, star, camera,
 * pencil, padlock, clock, leaf, gift, book, sun, cloud, key, lightning, flower, bell, map
 * pin, moon, house, balloon, umbrella, flame, ice cream, tree, rocket). [rotation] tilts the
 * stamp, in degrees, so many icons sit diagonally on the paper.
 */
private fun DrawScope.paperMotif(center: Offset, radius: Float, index: Int, ink: Color, rotation: Float) {
    rotate(degrees = rotation, pivot = center) {
        paperStamp(center, radius, index % PAPER_MOTIF_COUNT, ink)
    }
}

private fun DrawScope.paperStamp(center: Offset, radius: Float, motif: Int, ink: Color) {
    val stroke = radius * 0.135f
    if (motif < 8) {
        doodleMotif(center, radius, motif, ink, stroke)
        return
    }
    when (motif) {
        8 -> {
            // Coffee cup with steam.
            val left = center.x - radius * 0.7f
            val top = center.y - radius * 0.3f
            val cupW = radius * 1.2f
            val cupH = radius * 1.05f
            drawRoundRect(ink, Offset(left, top), Size(cupW, cupH), CornerRadius(radius * 0.24f), style = Stroke(stroke))
            drawArc(ink, -75f, 150f, false, Offset(left + cupW - radius * 0.12f, top + radius * 0.18f),
                Size(radius * 0.62f, radius * 0.56f), style = Stroke(stroke))
            drawLine(ink, Offset(left - radius * 0.18f, top + cupH + radius * 0.22f),
                Offset(left + cupW + radius * 0.22f, top + cupH + radius * 0.22f), stroke, StrokeCap.Round)
            drawLine(ink, Offset(center.x - radius * 0.28f, top - radius * 0.2f),
                Offset(center.x - radius * 0.28f, top - radius * 0.62f), stroke, StrokeCap.Round)
            drawLine(ink, Offset(center.x + radius * 0.06f, top - radius * 0.2f),
                Offset(center.x + radius * 0.06f, top - radius * 0.62f), stroke, StrokeCap.Round)
        }
        9 -> {
            // Five-point star.
            val path = Path()
            for (i in 0 until 10) {
                val rr = if (i % 2 == 0) radius else radius * 0.46f
                val a = (-90f + i * 36f) * 0.017453292f
                val px = center.x + cos(a) * rr
                val py = center.y + sin(a) * rr
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
            drawPath(path, ink, style = Stroke(stroke))
        }
        10 -> {
            // Camera.
            val left = center.x - radius
            val top = center.y - radius * 0.56f
            drawRoundRect(ink, Offset(left, top), Size(radius * 2f, radius * 1.36f), CornerRadius(radius * 0.26f), style = Stroke(stroke))
            drawCircle(ink, radius * 0.36f, Offset(center.x, center.y + radius * 0.12f), style = Stroke(stroke))
            drawLine(ink, Offset(center.x - radius * 0.42f, top), Offset(center.x - radius * 0.22f, top - radius * 0.28f), stroke, StrokeCap.Round)
            drawLine(ink, Offset(center.x - radius * 0.22f, top - radius * 0.28f), Offset(center.x + radius * 0.22f, top - radius * 0.28f), stroke, StrokeCap.Round)
            drawLine(ink, Offset(center.x + radius * 0.22f, top - radius * 0.28f), Offset(center.x + radius * 0.42f, top), stroke, StrokeCap.Round)
        }
        11 -> {
            // Pencil leaning to the top-right.
            val k = 0.7071f * radius
            fun p(along: Float, across: Float) = Offset(center.x + k * (along + across), center.y + k * (across - along))
            val path = Path()
            val tip = p(-1.1f, 0f)
            path.moveTo(tip.x, tip.y)
            val a = p(-0.62f, 0.34f); path.lineTo(a.x, a.y)
            val b = p(0.72f, 0.34f); path.lineTo(b.x, b.y)
            val c = p(0.98f, 0f); path.lineTo(c.x, c.y)
            val d = p(0.72f, -0.34f); path.lineTo(d.x, d.y)
            val e = p(-0.62f, -0.34f); path.lineTo(e.x, e.y)
            path.close()
            drawPath(path, ink, style = Stroke(stroke))
            drawLine(ink, a, e, stroke, StrokeCap.Round)
            drawLine(ink, b, d, stroke, StrokeCap.Round)
        }
        12 -> {
            // Padlock.
            val left = center.x - radius * 0.75f
            val top = center.y - radius * 0.05f
            drawRoundRect(ink, Offset(left, top), Size(radius * 1.5f, radius * 1.02f), CornerRadius(radius * 0.22f), style = Stroke(stroke))
            val shLeft = center.x - radius * 0.44f
            val shTop = center.y - radius * 0.86f
            drawArc(ink, 180f, 180f, false, Offset(shLeft, shTop), Size(radius * 0.88f, radius * 0.88f), style = Stroke(stroke))
            drawLine(ink, Offset(shLeft, shTop + radius * 0.44f), Offset(shLeft, top + radius * 0.05f), stroke, StrokeCap.Round)
            drawLine(ink, Offset(shLeft + radius * 0.88f, shTop + radius * 0.44f), Offset(shLeft + radius * 0.88f, top + radius * 0.05f), stroke, StrokeCap.Round)
            drawCircle(ink, radius * 0.13f, Offset(center.x, top + radius * 0.51f))
        }
        13 -> {
            // Clock.
            drawCircle(ink, radius * 0.92f, center, style = Stroke(stroke))
            drawLine(ink, center, Offset(center.x, center.y - radius * 0.5f), stroke, StrokeCap.Round)
            drawLine(ink, center, Offset(center.x + radius * 0.36f, center.y + radius * 0.18f), stroke, StrokeCap.Round)
        }
        14 -> {
            // Leaf with a centre vein.
            val path = Path().apply {
                moveTo(center.x - radius * 0.85f, center.y + radius * 0.85f)
                quadraticTo(center.x - radius * 0.95f, center.y - radius * 0.7f, center.x + radius * 0.85f, center.y - radius * 0.85f)
                quadraticTo(center.x + radius * 0.75f, center.y + radius * 0.8f, center.x - radius * 0.85f, center.y + radius * 0.85f)
                close()
            }
            drawPath(path, ink, style = Stroke(stroke))
            drawLine(ink, Offset(center.x - radius * 0.85f, center.y + radius * 0.85f),
                Offset(center.x + radius * 0.32f, center.y - radius * 0.32f), stroke, StrokeCap.Round)
        }
        15 -> {
            // Wrapped gift.
            val boxW = radius * 1.55f
            val boxH = radius * 0.98f
            val left = center.x - boxW / 2f
            val top = center.y - radius * 0.12f
            drawRoundRect(ink, Offset(left, top), Size(boxW, boxH), CornerRadius(radius * 0.14f), style = Stroke(stroke))
            drawRoundRect(ink, Offset(center.x - radius * 0.93f, top - radius * 0.34f), Size(radius * 1.86f, radius * 0.34f),
                CornerRadius(radius * 0.12f), style = Stroke(stroke))
            drawLine(ink, Offset(center.x, top - radius * 0.34f), Offset(center.x, top + boxH), stroke, StrokeCap.Round)
            drawCircle(ink, radius * 0.25f, Offset(center.x - radius * 0.27f, top - radius * 0.54f), style = Stroke(stroke))
            drawCircle(ink, radius * 0.25f, Offset(center.x + radius * 0.27f, top - radius * 0.54f), style = Stroke(stroke))
        }
        16 -> {
            // Open book.
            val half = radius * 0.9f
            drawLine(ink, Offset(center.x, center.y - radius * 0.6f), Offset(center.x, center.y + radius * 0.75f), stroke, StrokeCap.Round)
            val leftPage = Path().apply {
                moveTo(center.x - radius * 0.1f, center.y - radius * 0.6f)
                quadraticTo(center.x - radius * 0.55f, center.y - radius * 0.9f, center.x - half, center.y - radius * 0.62f)
                lineTo(center.x - half, center.y + radius * 0.66f)
                quadraticTo(center.x - radius * 0.55f, center.y + radius * 0.42f, center.x - radius * 0.1f, center.y + radius * 0.75f)
            }
            drawPath(leftPage, ink, style = Stroke(stroke))
            val rightPage = Path().apply {
                moveTo(center.x + radius * 0.1f, center.y - radius * 0.6f)
                quadraticTo(center.x + radius * 0.55f, center.y - radius * 0.9f, center.x + half, center.y - radius * 0.62f)
                lineTo(center.x + half, center.y + radius * 0.66f)
                quadraticTo(center.x + radius * 0.55f, center.y + radius * 0.42f, center.x + radius * 0.1f, center.y + radius * 0.75f)
            }
            drawPath(rightPage, ink, style = Stroke(stroke))
        }
        17 -> {
            // Sun.
            drawCircle(ink, radius * 0.45f, center, style = Stroke(stroke))
            for (i in 0 until 8) {
                val a = i * 45f * 0.017453292f
                val dirX = cos(a)
                val dirY = sin(a)
                drawLine(ink, Offset(center.x + dirX * radius * 0.72f, center.y + dirY * radius * 0.72f),
                    Offset(center.x + dirX * radius * 1.08f, center.y + dirY * radius * 1.08f), stroke, StrokeCap.Round)
            }
        }
        18 -> {
            // Cloud.
            val path = Path().apply {
                moveTo(center.x - radius * 0.72f, center.y + radius * 0.5f)
                lineTo(center.x + radius * 0.65f, center.y + radius * 0.5f)
                cubicTo(center.x + radius * 1.15f, center.y + radius * 0.5f, center.x + radius * 1.15f, center.y - radius * 0.18f,
                    center.x + radius * 0.68f, center.y - radius * 0.18f)
                cubicTo(center.x + radius * 0.62f, center.y - radius * 0.95f, center.x - radius * 0.42f, center.y - radius * 0.95f,
                    center.x - radius * 0.48f, center.y - radius * 0.3f)
                cubicTo(center.x - radius * 1.05f, center.y - radius * 0.3f, center.x - radius * 1.1f, center.y + radius * 0.5f,
                    center.x - radius * 0.72f, center.y + radius * 0.5f)
                close()
            }
            drawPath(path, ink, style = Stroke(stroke))
        }
        19 -> {
            // Key.
            drawCircle(ink, radius * 0.4f, Offset(center.x - radius * 0.55f, center.y), style = Stroke(stroke))
            drawLine(ink, Offset(center.x - radius * 0.15f, center.y), Offset(center.x + radius * 0.95f, center.y), stroke, StrokeCap.Round)
            drawLine(ink, Offset(center.x + radius * 0.62f, center.y), Offset(center.x + radius * 0.62f, center.y + radius * 0.36f), stroke, StrokeCap.Round)
            drawLine(ink, Offset(center.x + radius * 0.92f, center.y), Offset(center.x + radius * 0.92f, center.y + radius * 0.3f), stroke, StrokeCap.Round)
        }
        20 -> {
            // Lightning bolt.
            val path = Path().apply {
                moveTo(center.x + radius * 0.15f, center.y - radius)
                lineTo(center.x - radius * 0.55f, center.y + radius * 0.12f)
                lineTo(center.x - radius * 0.02f, center.y + radius * 0.12f)
                lineTo(center.x - radius * 0.2f, center.y + radius)
                lineTo(center.x + radius * 0.55f, center.y - radius * 0.12f)
                lineTo(center.x + radius * 0.04f, center.y - radius * 0.12f)
                close()
            }
            drawPath(path, ink, style = Stroke(stroke))
        }
        21 -> {
            // Flower.
            drawCircle(ink, radius * 0.24f, center, style = Stroke(stroke))
            for (i in 0 until 5) {
                val a = (i * 72f - 90f) * 0.017453292f
                drawCircle(ink, radius * 0.27f, Offset(center.x + cos(a) * radius * 0.55f, center.y + sin(a) * radius * 0.55f), style = Stroke(stroke))
            }
        }
        22 -> {
            // Bell.
            val body = Path().apply {
                moveTo(center.x - radius * 0.72f, center.y + radius * 0.45f)
                quadraticTo(center.x - radius * 0.42f, center.y + radius * 0.15f, center.x - radius * 0.42f, center.y - radius * 0.05f)
                cubicTo(center.x - radius * 0.42f, center.y - radius * 0.95f, center.x + radius * 0.42f, center.y - radius * 0.95f,
                    center.x + radius * 0.42f, center.y - radius * 0.05f)
                quadraticTo(center.x + radius * 0.42f, center.y + radius * 0.15f, center.x + radius * 0.72f, center.y + radius * 0.45f)
                close()
            }
            drawPath(body, ink, style = Stroke(stroke))
            drawArc(ink, 15f, 150f, false, Offset(center.x - radius * 0.2f, center.y + radius * 0.52f),
                Size(radius * 0.4f, radius * 0.32f), style = Stroke(stroke))
            drawLine(ink, Offset(center.x, center.y - radius * 0.86f), Offset(center.x, center.y - radius * 0.98f), stroke, StrokeCap.Round)
        }
        23 -> {
            // Map pin.
            val path = Path().apply {
                moveTo(center.x, center.y + radius)
                cubicTo(center.x - radius * 0.62f, center.y + radius * 0.32f, center.x - radius * 0.8f, center.y + radius * 0.04f,
                    center.x - radius * 0.8f, center.y - radius * 0.24f)
                cubicTo(center.x - radius * 0.8f, center.y - radius * 1.45f, center.x + radius * 0.8f, center.y - radius * 1.45f,
                    center.x + radius * 0.8f, center.y - radius * 0.24f)
                cubicTo(center.x + radius * 0.8f, center.y + radius * 0.04f, center.x + radius * 0.62f, center.y + radius * 0.32f,
                    center.x, center.y + radius)
                close()
            }
            drawPath(path, ink, style = Stroke(stroke))
            drawCircle(ink, radius * 0.28f, Offset(center.x, center.y - radius * 0.24f), style = Stroke(stroke))
        }
        24 -> {
            // Crescent moon.
            val path = Path().apply {
                moveTo(center.x + radius * 0.5f, center.y - radius * 0.85f)
                cubicTo(center.x - radius * 0.2f, center.y - radius * 0.9f, center.x - radius, center.y - radius * 0.5f,
                    center.x - radius, center.y)
                cubicTo(center.x - radius, center.y + radius * 0.5f, center.x - radius * 0.2f, center.y + radius * 0.9f,
                    center.x + radius * 0.5f, center.y + radius * 0.85f)
                cubicTo(center.x, center.y + radius * 0.6f, center.x - radius * 0.25f, center.y + radius * 0.3f,
                    center.x - radius * 0.25f, center.y)
                cubicTo(center.x - radius * 0.25f, center.y - radius * 0.3f, center.x, center.y - radius * 0.6f,
                    center.x + radius * 0.5f, center.y - radius * 0.85f)
                close()
            }
            drawPath(path, ink, style = Stroke(stroke))
        }
        25 -> {
            // House.
            drawLine(ink, Offset(center.x - radius * 0.9f, center.y + radius * 0.02f),
                Offset(center.x, center.y - radius * 0.82f), stroke, StrokeCap.Round)
            drawLine(ink, Offset(center.x, center.y - radius * 0.82f),
                Offset(center.x + radius * 0.9f, center.y + radius * 0.02f), stroke, StrokeCap.Round)
            val walls = Path().apply {
                moveTo(center.x - radius * 0.66f, center.y + radius * 0.02f)
                lineTo(center.x - radius * 0.66f, center.y + radius * 0.82f)
                lineTo(center.x + radius * 0.66f, center.y + radius * 0.82f)
                lineTo(center.x + radius * 0.66f, center.y + radius * 0.02f)
            }
            drawPath(walls, ink, style = Stroke(stroke))
            val door = Path().apply {
                moveTo(center.x - radius * 0.18f, center.y + radius * 0.82f)
                lineTo(center.x - radius * 0.18f, center.y + radius * 0.32f)
                lineTo(center.x + radius * 0.18f, center.y + radius * 0.32f)
                lineTo(center.x + radius * 0.18f, center.y + radius * 0.82f)
            }
            drawPath(door, ink, style = Stroke(stroke))
        }
        26 -> {
            // Balloon.
            drawOval(ink, Offset(center.x - radius * 0.62f, center.y - radius), Size(radius * 1.24f, radius * 1.46f), style = Stroke(stroke))
            val knot = Path().apply {
                moveTo(center.x - radius * 0.12f, center.y + radius * 0.46f)
                lineTo(center.x, center.y + radius * 0.64f)
                lineTo(center.x + radius * 0.12f, center.y + radius * 0.46f)
            }
            drawPath(knot, ink, style = Stroke(stroke))
            val string = Path().apply {
                moveTo(center.x, center.y + radius * 0.64f)
                quadraticTo(center.x + radius * 0.22f, center.y + radius * 0.8f, center.x, center.y + radius)
            }
            drawPath(string, ink, style = Stroke(stroke))
        }
        27 -> {
            // Umbrella.
            val dome = Path().apply {
                moveTo(center.x - radius * 0.95f, center.y + radius * 0.05f)
                cubicTo(center.x - radius * 0.9f, center.y - radius * 0.75f, center.x + radius * 0.9f, center.y - radius * 0.75f,
                    center.x + radius * 0.95f, center.y + radius * 0.05f)
                close()
            }
            drawPath(dome, ink, style = Stroke(stroke))
            val pole = Path().apply {
                moveTo(center.x, center.y - radius * 0.55f)
                lineTo(center.x, center.y + radius * 0.62f)
                cubicTo(center.x, center.y + radius * 0.95f, center.x + radius * 0.44f, center.y + radius * 0.95f,
                    center.x + radius * 0.44f, center.y + radius * 0.62f)
            }
            drawPath(pole, ink, style = Stroke(stroke))
        }
        28 -> {
            // Flame.
            val outer = Path().apply {
                moveTo(center.x, center.y - radius)
                cubicTo(center.x + radius * 0.3f, center.y - radius * 0.5f, center.x + radius * 0.75f, center.y - radius * 0.3f,
                    center.x + radius * 0.75f, center.y + radius * 0.2f)
                cubicTo(center.x + radius * 0.75f, center.y + radius * 0.68f, center.x + radius * 0.4f, center.y + radius,
                    center.x, center.y + radius)
                cubicTo(center.x - radius * 0.4f, center.y + radius, center.x - radius * 0.75f, center.y + radius * 0.68f,
                    center.x - radius * 0.75f, center.y + radius * 0.2f)
                cubicTo(center.x - radius * 0.75f, center.y - radius * 0.15f, center.x - radius * 0.5f, center.y - radius * 0.35f,
                    center.x - radius * 0.42f, center.y - radius * 0.55f)
                cubicTo(center.x - radius * 0.25f, center.y - radius * 0.35f, center.x - radius * 0.1f, center.y - radius * 0.5f,
                    center.x, center.y - radius)
                close()
            }
            drawPath(outer, ink, style = Stroke(stroke))
            val inner = Path().apply {
                moveTo(center.x, center.y + radius * 0.12f)
                cubicTo(center.x + radius * 0.2f, center.y + radius * 0.38f, center.x + radius * 0.34f, center.y + radius * 0.5f,
                    center.x + radius * 0.34f, center.y + radius * 0.66f)
                cubicTo(center.x + radius * 0.34f, center.y + radius * 0.86f, center.x + radius * 0.18f, center.y + radius * 0.96f,
                    center.x, center.y + radius * 0.96f)
                cubicTo(center.x - radius * 0.18f, center.y + radius * 0.96f, center.x - radius * 0.34f, center.y + radius * 0.86f,
                    center.x - radius * 0.34f, center.y + radius * 0.66f)
                cubicTo(center.x - radius * 0.34f, center.y + radius * 0.5f, center.x - radius * 0.16f, center.y + radius * 0.42f,
                    center.x, center.y + radius * 0.12f)
                close()
            }
            drawPath(inner, ink, style = Stroke(stroke))
        }
        29 -> {
            // Ice cream cone.
            val scoop = Path().apply {
                moveTo(center.x - radius * 0.55f, center.y + radius * 0.05f)
                cubicTo(center.x - radius * 0.78f, center.y - radius * 0.8f, center.x + radius * 0.78f, center.y - radius * 0.8f,
                    center.x + radius * 0.55f, center.y + radius * 0.05f)
                close()
            }
            drawPath(scoop, ink, style = Stroke(stroke))
            val cone = Path().apply {
                moveTo(center.x - radius * 0.55f, center.y + radius * 0.05f)
                lineTo(center.x, center.y + radius)
                lineTo(center.x + radius * 0.55f, center.y + radius * 0.05f)
            }
            drawPath(cone, ink, style = Stroke(stroke))
            drawLine(ink, Offset(center.x - radius * 0.3f, center.y + radius * 0.42f),
                Offset(center.x + radius * 0.12f, center.y + radius * 0.42f), stroke, StrokeCap.Round)
            drawLine(ink, Offset(center.x - radius * 0.16f, center.y + radius * 0.7f),
                Offset(center.x + radius * 0.16f, center.y + radius * 0.7f), stroke, StrokeCap.Round)
        }
        30 -> {
            // Pine tree.
            val path = Path().apply {
                moveTo(center.x, center.y - radius * 0.95f)
                lineTo(center.x - radius * 0.6f, center.y - radius * 0.2f)
                lineTo(center.x - radius * 0.25f, center.y - radius * 0.2f)
                lineTo(center.x - radius * 0.75f, center.y + radius * 0.35f)
                lineTo(center.x - radius * 0.12f, center.y + radius * 0.35f)
                lineTo(center.x - radius * 0.12f, center.y + radius * 0.85f)
                lineTo(center.x + radius * 0.12f, center.y + radius * 0.85f)
                lineTo(center.x + radius * 0.12f, center.y + radius * 0.35f)
                lineTo(center.x + radius * 0.75f, center.y + radius * 0.35f)
                lineTo(center.x + radius * 0.25f, center.y - radius * 0.2f)
                lineTo(center.x + radius * 0.6f, center.y - radius * 0.2f)
                close()
            }
            drawPath(path, ink, style = Stroke(stroke))
        }
        31 -> {
            // Rocket.
            val body = Path().apply {
                moveTo(center.x, center.y - radius)
                cubicTo(center.x + radius * 0.45f, center.y - radius * 0.62f, center.x + radius * 0.5f, center.y - radius * 0.05f,
                    center.x + radius * 0.5f, center.y + radius * 0.35f)
                lineTo(center.x - radius * 0.5f, center.y + radius * 0.35f)
                cubicTo(center.x - radius * 0.5f, center.y - radius * 0.05f, center.x - radius * 0.45f, center.y - radius * 0.62f,
                    center.x, center.y - radius)
                close()
            }
            drawPath(body, ink, style = Stroke(stroke))
            drawCircle(ink, radius * 0.18f, Offset(center.x, center.y - radius * 0.3f), style = Stroke(stroke))
            val fins = Path().apply {
                moveTo(center.x - radius * 0.5f, center.y + radius * 0.05f)
                lineTo(center.x - radius * 0.78f, center.y + radius * 0.42f)
                lineTo(center.x - radius * 0.5f, center.y + radius * 0.35f)
                moveTo(center.x + radius * 0.5f, center.y + radius * 0.05f)
                lineTo(center.x + radius * 0.78f, center.y + radius * 0.42f)
                lineTo(center.x + radius * 0.5f, center.y + radius * 0.35f)
            }
            drawPath(fins, ink, style = Stroke(stroke))
            val flame = Path().apply {
                moveTo(center.x - radius * 0.22f, center.y + radius * 0.35f)
                quadraticTo(center.x - radius * 0.1f, center.y + radius * 0.95f, center.x, center.y + radius * 0.95f)
                quadraticTo(center.x + radius * 0.1f, center.y + radius * 0.95f, center.x + radius * 0.22f, center.y + radius * 0.35f)
            }
            drawPath(flame, ink, style = Stroke(stroke))
        }
        else -> Unit
    }
}

/**
 * Tiny gap fillers for [WallpaperStyle.PAPER_DOODLE]: dot, ring, plus, sparkle, mini heart,
 * triangle, squiggle, crescent, double dot and diamond, picked by [kind].
 */
private fun DrawScope.paperFiller(center: Offset, radius: Float, kind: Int, ink: Color) {
    val stroke = radius * 0.34f
    when (kind % PAPER_FILLER_COUNT) {
        0 -> drawCircle(ink, radius * 0.55f, center)
        1 -> drawCircle(ink, radius, center, style = Stroke(stroke))
        2 -> {
            drawLine(ink, Offset(center.x, center.y - radius), Offset(center.x, center.y + radius), stroke, StrokeCap.Round)
            drawLine(ink, Offset(center.x - radius, center.y), Offset(center.x + radius, center.y), stroke, StrokeCap.Round)
        }
        3 -> {
            val path = Path().apply {
                moveTo(center.x, center.y - radius)
                quadraticTo(center.x + radius * 0.15f, center.y - radius * 0.15f, center.x + radius, center.y)
                quadraticTo(center.x + radius * 0.15f, center.y + radius * 0.15f, center.x, center.y + radius)
                quadraticTo(center.x - radius * 0.15f, center.y + radius * 0.15f, center.x - radius, center.y)
                quadraticTo(center.x - radius * 0.15f, center.y - radius * 0.15f, center.x, center.y - radius)
                close()
            }
            drawPath(path, ink, style = Stroke(stroke))
        }
        4 -> {
            val path = Path().apply {
                moveTo(center.x, center.y + radius * 0.8f)
                cubicTo(center.x - radius * 1.3f, center.y - radius * 0.1f, center.x - radius * 0.5f, center.y - radius * 1.1f,
                    center.x, center.y - radius * 0.35f)
                cubicTo(center.x + radius * 0.5f, center.y - radius * 1.1f, center.x + radius * 1.3f, center.y - radius * 0.1f,
                    center.x, center.y + radius * 0.8f)
                close()
            }
            drawPath(path, ink, style = Stroke(stroke))
        }
        5 -> {
            val path = Path().apply {
                moveTo(center.x, center.y - radius * 0.95f)
                lineTo(center.x + radius * 0.9f, center.y + radius * 0.75f)
                lineTo(center.x - radius * 0.9f, center.y + radius * 0.75f)
                close()
            }
            drawPath(path, ink, style = Stroke(stroke))
        }
        6 -> {
            val path = Path().apply {
                moveTo(center.x - radius * 1.2f, center.y + radius * 0.1f)
                cubicTo(center.x - radius * 0.6f, center.y - radius * 0.7f, center.x - radius * 0.2f, center.y + radius * 0.8f,
                    center.x + radius * 0.3f, center.y)
                cubicTo(center.x + radius * 0.6f, center.y - radius * 0.5f, center.x + radius * 0.9f, center.y - radius * 0.3f,
                    center.x + radius * 1.2f, center.y + radius * 0.1f)
            }
            drawPath(path, ink, style = Stroke(stroke))
        }
        7 -> {
            val path = Path().apply {
                moveTo(center.x + radius * 0.4f, center.y - radius * 0.85f)
                cubicTo(center.x - radius * 0.3f, center.y - radius * 0.9f, center.x - radius * 0.95f, center.y - radius * 0.5f,
                    center.x - radius * 0.95f, center.y)
                cubicTo(center.x - radius * 0.95f, center.y + radius * 0.5f, center.x - radius * 0.3f, center.y + radius * 0.9f,
                    center.x + radius * 0.4f, center.y + radius * 0.85f)
                cubicTo(center.x - radius * 0.1f, center.y + radius * 0.6f, center.x - radius * 0.3f, center.y + radius * 0.3f,
                    center.x - radius * 0.3f, center.y)
                cubicTo(center.x - radius * 0.3f, center.y - radius * 0.3f, center.x - radius * 0.1f, center.y - radius * 0.6f,
                    center.x + radius * 0.4f, center.y - radius * 0.85f)
                close()
            }
            drawPath(path, ink, style = Stroke(stroke))
        }
        8 -> {
            drawCircle(ink, radius * 0.42f, Offset(center.x - radius * 0.45f, center.y))
            drawCircle(ink, radius * 0.32f, Offset(center.x + radius * 0.45f, center.y + radius * 0.25f))
        }
        else -> {
            val path = Path().apply {
                moveTo(center.x, center.y - radius)
                lineTo(center.x + radius * 0.7f, center.y)
                lineTo(center.x, center.y + radius)
                lineTo(center.x - radius * 0.7f, center.y)
                close()
            }
            drawPath(path, ink, style = Stroke(stroke))
        }
    }
}

/** A small square preview of a preset, used in the pickers. */
@Composable
fun WallpaperSwatch(
    preset: WallpaperPreset,
    selected: Boolean,
    locked: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.45f
    val light = preset.isLight(dark)
    Box(
        modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(16.dp))
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable { onClick() }
    ) {
        WallpaperBackdrop(preset.id, Modifier.fillMaxSize(), animate = false)
        if (locked) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Lock,
                    contentDescription = "Premium background",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
        if (selected) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        // The caption has to stay readable on both a pale and a near-black wash.
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(5.dp)
                .clip(RoundedCornerShape(50))
                .background(
                    if (light) Color.White.copy(alpha = 0.65f)
                    else Color.Black.copy(alpha = 0.35f)
                )
                .padding(horizontal = 7.dp, vertical = 2.dp)
        ) {
            Text(
                preset.label,
                style = MaterialTheme.typography.labelSmall,
                color = if (light) Color(0xFF1F2933) else Color.White
            )
        }
    }
}

/**
 * The wallpaper picker used from Settings (default for the whole app) and from a chat's
 * info page (this conversation only).
 *
 * Nothing is applied until "Set background" is pressed: tapping a design only updates the
 * live preview, so the user can see it with sample messages and dial the brightness down
 * before committing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WallpaperSheet(
    current: String,
    title: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
    onOpenPremium: () -> Unit = {},
    extra: (@Composable () -> Unit)? = null
) {
    var preview by remember(current) { mutableStateOf(current) }
    val brightness = AppSettings.state.wallpaperBrightness
    val status by MonetiseStore.status.collectAsState()
    val premium = status?.premiumActive() == true
    var lockedPreset by remember { mutableStateOf<WallpaperPreset?>(null) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Pick a background and see it first. It stays on this phone only.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))

            WallpaperPreview(preset = preview, brightness = brightness)

            Spacer(Modifier.height(14.dp))
            Text(
                "Brightness",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.DarkMode,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = brightness,
                    onValueChange = { AppSettings.setWallpaperBrightness(it) },
                    valueRange = 0.35f..1f,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                )
                Icon(
                    Icons.Default.LightMode,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                "Lower brightness darkens the background so messages stay readable.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(12.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                modifier = Modifier.fillMaxWidth().height(260.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(WallpaperPresets, key = { it.id }) { preset ->
                    val locked = preset.premium && !premium
                    WallpaperSwatch(
                        preset,
                        selected = preset.id == preview && !locked,
                        locked = locked
                    ) {
                        if (locked) lockedPreset = preset else preview = preset.id
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text(tr("Cancel"))
                }
                val previewLocked = isPremiumWallpaper(preview) && !premium
                Button(
                    onClick = {
                        if (previewLocked) {
                            lockedPreset = wallpaperPreset(preview)
                        } else {
                            onPick(preview); onDismiss()
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Set background") }
            }
            if (lockedPreset != null) {
                val locked = lockedPreset!!
                PremiumLockDialog(
                    title = "${locked.label} is a Premium background",
                    body = "Premium chat backgrounds are part of HolidayLink Premium. Get Premium to unlock them.",
                    onDismiss = { lockedPreset = null },
                    onOpenPremium = { lockedPreset = null; onDismiss(); onOpenPremium() }
                )
            }
            if (extra != null) {
                Spacer(Modifier.height(10.dp))
                extra()
            }
        }
    }
}

/**
 * The "here is what your chats will look like" card: real artwork, the brightness dim on top,
 * and a couple of fake bubbles plus a composer so the contrast can be judged before applying.
 */
@Composable
fun WallpaperPreview(preset: String, brightness: Float, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(190.dp)
            .clip(RoundedCornerShape(18.dp))
    ) {
        WallpaperBackdrop(preset, Modifier.fillMaxSize())
        val dim = (1f - brightness).coerceIn(0f, 0.65f)
        if (dim > 0.01f) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
        }
        Column(
            Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PreviewBubble(text = "Hey! Are we still on for Friday?", mine = false)
            PreviewBubble(text = "Yes, 6pm at the usual place.", mine = true)
            PreviewBubble(text = "Perfect, see you there.", mine = false)
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.White.copy(alpha = 0.75f))
                    .padding(horizontal = 14.dp, vertical = 9.dp)
            ) {
                Text(
                    "Message",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF6B7280)
                )
            }
        }
    }
}

@Composable
private fun PreviewBubble(text: String, mine: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Box(
            Modifier.widthIn(max = 220.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 16.dp, topEnd = 16.dp,
                        bottomStart = if (mine) 16.dp else 4.dp,
                        bottomEnd = if (mine) 4.dp else 16.dp
                    )
                )
                .background(if (mine) Color(0xFFEEFFDE) else Color.White)
                .padding(horizontal = 12.dp, vertical = 7.dp)
        ) {
            Text(text, style = MaterialTheme.typography.bodySmall, color = Color(0xFF1F2937))
        }
    }
}
