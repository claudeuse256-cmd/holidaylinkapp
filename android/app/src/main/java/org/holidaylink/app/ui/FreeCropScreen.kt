package org.holidaylink.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.holidaylink.app.media.CropRect
import java.io.File
import kotlin.math.abs
import kotlin.math.min

private val CropGreen = Color(0xFF25D366)

/**
 * WhatsApp-style crop: the whole picture is shown with a frame you drag by its corners and edges
 * (or move as a whole). Cancel, rotate and Done sit at the bottom. Returns the kept area as a
 * fraction of the (rotated) picture, or null when nothing was cut.
 */
@Composable
fun FreeCropDialog(
    file: File,
    sourceSize: IntSize,
    rotation: Int,
    initial: CropRect?,
    onCancel: () -> Unit,
    onDone: (CropRect?, Int) -> Unit
) {
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF0B1014)) {
            FreeCropContent(file, sourceSize, rotation, initial, onCancel, onDone)
        }
    }
}

@Composable
private fun FreeCropContent(
    file: File,
    sourceSize: IntSize,
    rotation: Int,
    initial: CropRect?,
    onCancel: () -> Unit,
    onDone: (CropRect?, Int) -> Unit
) {
    var rot by remember { mutableIntStateOf(rotation) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val quarter = rot % 180 != 0
    val rw = (if (quarter) sourceSize.height else sourceSize.width).toFloat().coerceAtLeast(1f)
    val rh = (if (quarter) sourceSize.width else sourceSize.height).toFloat().coerceAtLeast(1f)
    val ready = box.width > 0 && box.height > 0 && sourceSize.width > 0 && sourceSize.height > 0
    val fitRot = if (ready) min(box.width / rw, box.height / rh) else 1f
    val fitPlain = if (ready) min(box.width / sourceSize.width.toFloat(), box.height / sourceSize.height.toFloat()) else 1f
    val imgW = rw * fitRot
    val imgH = rh * fitRot
    val imgRect = Rect((box.width - imgW) / 2f, (box.height - imgH) / 2f, (box.width + imgW) / 2f, (box.height + imgH) / 2f)
    var frame by remember { mutableStateOf(Rect.Zero) }
    var firstLayout by remember { mutableStateOf(true) }
    LaunchedEffect(box.width, box.height, rot) {
        if (ready) {
            val start = initial
            frame = if (firstLayout && start != null && rot == rotation) {
                Rect(
                    imgRect.left + start.left * imgRect.width, imgRect.top + start.top * imgRect.height,
                    imgRect.left + start.right * imgRect.width, imgRect.top + start.bottom * imgRect.height
                )
            } else imgRect
            firstLayout = false
        }
    }
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp).onSizeChanged { box = it }) {
            if (ready) {
                EditorImagePreview(
                    file = file, rotation = rot, scale = if (fitPlain > 0f) fitRot / fitPlain else 1f, offset = Offset.Zero,
                    panZoomEnabled = false, onSourceSize = {}, onTransform = { _, _ -> }
                )
                if (frame.width > 0f) CropFrameLayer(frame, imgRect) { frame = it }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onCancel) { Text("Cancel", color = CropGreen) }
            IconButton(onClick = { rot = (rot + 90) % 360 }) { Icon(Icons.Default.RotateRight, contentDescription = "Rotate", tint = Color.White) }
            TextButton(onClick = {
                if (!ready || imgRect.width <= 0f || imgRect.height <= 0f) {
                    onCancel()
                } else {
                    val l = ((frame.left - imgRect.left) / imgRect.width).coerceIn(0f, 1f)
                    val t = ((frame.top - imgRect.top) / imgRect.height).coerceIn(0f, 1f)
                    val r = ((frame.right - imgRect.left) / imgRect.width).coerceIn(0f, 1f)
                    val b = ((frame.bottom - imgRect.top) / imgRect.height).coerceIn(0f, 1f)
                    val whole = l < 0.004f && t < 0.004f && r > 0.996f && b > 0.996f
                    onDone(if (whole || r <= l || b <= t) null else CropRect(l, t, r, b), rot)
                }
            }) { Text("Done", color = CropGreen) }
        }
    }
}

private fun hitTest(f: Rect, p: Offset, t: Float): Int {
    val nearL = abs(p.x - f.left) < t
    val nearR = abs(p.x - f.right) < t
    val nearT = abs(p.y - f.top) < t
    val nearB = abs(p.y - f.bottom) < t
    val inX = p.x > f.left - t && p.x < f.right + t
    val inY = p.y > f.top - t && p.y < f.bottom + t
    return when {
        nearL && nearT -> 1
        nearR && nearT -> 2
        nearL && nearB -> 3
        nearR && nearB -> 4
        nearT && inX -> 6
        nearB && inX -> 8
        nearL && inY -> 5
        nearR && inY -> 7
        f.contains(p) -> 9
        else -> 0
    }
}

private fun dragFrame(f: Rect, bounds: Rect, mode: Int, d: Offset, minSize: Float): Rect {
    var l = f.left
    var t = f.top
    var r = f.right
    var b = f.bottom
    when (mode) {
        1 -> { l += d.x; t += d.y }
        2 -> { r += d.x; t += d.y }
        3 -> { l += d.x; b += d.y }
        4 -> { r += d.x; b += d.y }
        5 -> l += d.x
        6 -> t += d.y
        7 -> r += d.x
        8 -> b += d.y
        9 -> {
            val w = r - l
            val h = b - t
            val nl = (l + d.x).coerceIn(bounds.left, bounds.right - w)
            val nt = (t + d.y).coerceIn(bounds.top, bounds.bottom - h)
            l = nl; r = nl + w; t = nt; b = nt + h
        }
    }
    if (mode != 9) {
        l = l.coerceIn(bounds.left, r - minSize)
        r = r.coerceIn(l + minSize, bounds.right)
        t = t.coerceIn(bounds.top, b - minSize)
        b = b.coerceIn(t + minSize, bounds.bottom)
    }
    return Rect(l, t, r, b)
}

@Composable
private fun CropFrameLayer(frame: Rect, bounds: Rect, onChange: (Rect) -> Unit) {
    val density = LocalDensity.current
    val touch = with(density) { 40.dp.toPx() }
    val minSize = with(density) { 72.dp.toPx() }
    var mode by remember { mutableIntStateOf(0) }
    val latest by rememberUpdatedState(frame)
    val limits by rememberUpdatedState(bounds)
    val push by rememberUpdatedState(onChange)
    Canvas(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { p -> mode = hitTest(latest, p, touch) },
                onDragEnd = { mode = 0 },
                onDragCancel = { mode = 0 },
                onDrag = { change, drag ->
                    if (mode != 0) {
                        change.consume()
                        push(dragFrame(latest, limits, mode, drag, minSize))
                    }
                }
            )
        }
    ) {
        val dim = Color(0xB3000000)
        drawRect(dim, Offset(0f, 0f), Size(size.width, frame.top))
        drawRect(dim, Offset(0f, frame.bottom), Size(size.width, size.height - frame.bottom))
        drawRect(dim, Offset(0f, frame.top), Size(frame.left, frame.height))
        drawRect(dim, Offset(frame.right, frame.top), Size(size.width - frame.right, frame.height))
        val grid = Color(0x99FFFFFF)
        val thin = 1.dp.toPx()
        for (i in 1..2) {
            val x = frame.left + frame.width * i / 3f
            val y = frame.top + frame.height * i / 3f
            drawLine(grid, Offset(x, frame.top), Offset(x, frame.bottom), thin)
            drawLine(grid, Offset(frame.left, y), Offset(frame.right, y), thin)
        }
        drawRect(Color.White, frame.topLeft, frame.size, style = Stroke(width = 1.5.dp.toPx()))
        val len = 24.dp.toPx()
        val w = 4.dp.toPx()
        val white = Color.White
        drawLine(white, Offset(frame.left, frame.top), Offset(frame.left + len, frame.top), w)
        drawLine(white, Offset(frame.left, frame.top), Offset(frame.left, frame.top + len), w)
        drawLine(white, Offset(frame.right, frame.top), Offset(frame.right - len, frame.top), w)
        drawLine(white, Offset(frame.right, frame.top), Offset(frame.right, frame.top + len), w)
        drawLine(white, Offset(frame.left, frame.bottom), Offset(frame.left + len, frame.bottom), w)
        drawLine(white, Offset(frame.left, frame.bottom), Offset(frame.left, frame.bottom - len), w)
        drawLine(white, Offset(frame.right, frame.bottom), Offset(frame.right - len, frame.bottom), w)
        drawLine(white, Offset(frame.right, frame.bottom), Offset(frame.right, frame.bottom - len), w)
        val cx = frame.center.x
        val cy = frame.center.y
        drawLine(white, Offset(cx - len / 2, frame.top), Offset(cx + len / 2, frame.top), w)
        drawLine(white, Offset(cx - len / 2, frame.bottom), Offset(cx + len / 2, frame.bottom), w)
        drawLine(white, Offset(frame.left, cy - len / 2), Offset(frame.left, cy + len / 2), w)
        drawLine(white, Offset(frame.right, cy - len / 2), Offset(frame.right, cy + len / 2), w)
    }
}
