
package org.holidaylink.app.ui

import org.holidaylink.app.media.PEN_PALETTE
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddReaction
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RotateLeft
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.holidaylink.app.media.CropRect
import org.holidaylink.app.media.MediaEditor
import org.holidaylink.app.media.PlacedOverlay
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * The screen a picked photo, video or document goes through before it is sent.
 *
 * WhatsApp opens an editor too: you can look at what you picked, frame a real crop, draw
 * (only once you pick the pen), drop text and stickers you can drag and resize, trim a
 * video, add a caption, and only then hit send.
 */
@Composable
fun MediaEditorDialog(
    kind: String,
    file: File,
    fileName: String,
    mimeType: String,
    onCancel: () -> Unit,
    statusMode: Boolean = false,
    onAddMusic: () -> Unit = {},
    onSend: (
        caption: String,
        rotation: Int,
        trimStartMs: Long,
        trimEndMs: Long,
        cropRect: CropRect,
        overlays: List<PlacedOverlay>,
        strokes: List<List<Pair<Float, Float>>>,
        mentionedUserIds: Map<String, String>,
        mentionedGroupIds: Map<String, String>
    ) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var caption by remember { mutableStateOf("") }
    var selectedMentions by remember { mutableStateOf<List<StatusMentionTarget>>(emptyList()) }
    var mentionPicker by remember { mutableStateOf(false) }
    val mentionTargets = if (statusMode) rememberStatusMentionTargets() else emptyList()
    var rotation by remember { mutableIntStateOf(0) }
    var trimStart by remember { mutableLongStateOf(0L) }
    var trimEnd by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    // Live playback position of the preview, drawn as the playhead line on the trim strip.
    var videoPositionMs by remember { mutableLongStateOf(0L) }
    var videoSeekMs by remember { mutableStateOf<Long?>(null) }
    var preparing by remember { mutableStateOf(false) }

    // Editor "tool mode": only one of these is active at a time, and nothing draws or
    // crops until the user explicitly selects the matching tool.
    var tool by remember { mutableStateOf(EditorTool.NONE) }

    // Real crop: a fixed guide frame sits over the preview; the image behind it pans and
    // pinch-zooms while the frame stays put.
    val editorDensity = LocalDensity.current
    var cropApplied by remember { mutableStateOf<CropRect?>(null) }
    var showCropper by remember { mutableStateOf(false) }
    var imageScale by remember { mutableFloatStateOf(1f) }
    var imageOffset by remember { mutableStateOf(Offset.Zero) }
    var sourceSize by remember { mutableStateOf(IntSize.Zero) }
    var previewBoxSize by remember { mutableStateOf(IntSize.Zero) }
    // The frame always matches what will be sent: the whole picture, or the part the person cut out.
    val cropAspectRatio = run {
        if (sourceSize.width <= 0 || sourceSize.height <= 0) {
            if (statusMode) 9f / 16f else 1f
        } else {
            val quarter = rotation % 180 != 0
            val w = (if (quarter) sourceSize.height else sourceSize.width).toFloat()
            val h = (if (quarter) sourceSize.width else sourceSize.height).toFloat()
            val c = cropApplied
            if (c == null) w / h else ((c.right - c.left) * w) / ((c.bottom - c.top) * h)
        }
    }
    fun applyCrop(c: CropRect?) {
        cropApplied = c
        if (c == null || sourceSize.width <= 0 || previewBoxSize.width <= 0) {
            imageScale = 1f
            imageOffset = Offset.Zero
            return
        }
        val boxW = previewBoxSize.width.toFloat()
        val boxH = previewBoxSize.height.toFloat()
        val fit = min(boxW / sourceSize.width, boxH / sourceSize.height)
        val quarter = rotation % 180 != 0
        val baseW = (if (quarter) sourceSize.height else sourceSize.width) * fit
        val aspect = ((c.right - c.left) * (if (quarter) sourceSize.height else sourceSize.width)) /
            ((c.bottom - c.top) * (if (quarter) sourceSize.width else sourceSize.height))
        var guideW = boxW
        var guideH = guideW / aspect
        if (guideH > boxH) {
            guideH = boxH
            guideW = guideH * aspect
        }
        val drawnW = guideW / (c.right - c.left)
        val drawnH = guideH / (c.bottom - c.top)
        imageScale = drawnW / baseW
        imageOffset = Offset(
            (boxW - guideW) / 2f - c.left * drawnW - (boxW - drawnW) / 2f,
            (boxH - guideH) / 2f - c.top * drawnH - (boxH - drawnH) / 2f
        )
    }
    if (showCropper) {
        FreeCropDialog(
            file = file, sourceSize = sourceSize, rotation = rotation, initial = cropApplied,
            onCancel = { showCropper = false },
            onDone = { rect, turned -> showCropper = false; rotation = turned; applyCrop(rect) }
        )
    }

    val strokes = remember { mutableStateListOf<MutableList<Offset>>() }
    val strokeStyles = remember { mutableStateListOf<Pair<Int, Float>>() }
    var penColorIndex by remember { mutableIntStateOf(0) }
    var penSize by remember { mutableFloatStateOf(6f) }
    val overlays = remember { mutableStateListOf<EditableOverlay>() }
    var selectedOverlayId by remember { mutableStateOf<String?>(null) }
    var nextOverlaySeq by remember { mutableIntStateOf(0) }
    var textEditorFor by remember { mutableStateOf<String?>(null) }
    var stickerPicker by remember { mutableStateOf(false) }

    val isImage = kind == "image"
    val isVideo = kind == "video"

    LaunchedEffect(file, isVideo) {
        if (!isVideo) return@LaunchedEffect
        duration = withContext(Dispatchers.IO) { MediaEditor.videoDurationMs(file) }
        if (duration > 0L) trimEnd = duration
    }

    fun addTextOverlay() {
        val id = "text_${nextOverlaySeq++}"
        overlays.add(EditableOverlay(id = id, kind = "text", text = "Tap to edit"))
        selectedOverlayId = id
        textEditorFor = id
    }

    fun addStickerOverlay(ref: String) {
        val id = "sticker_${nextOverlaySeq++}"
        overlays.add(EditableOverlay(id = id, kind = "sticker", stickerRef = ref))
        selectedOverlayId = id
    }

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(scheme.surface)
                .imePadding()
                .navigationBarsPadding()
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(if (statusMode) Color(0xFF080D16) else scheme.surface)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onCancel) {
                    Icon(Icons.Default.Close, "Cancel")
                }
                Text(
                    when {
                        isImage -> "Photo"
                        isVideo -> "Video"
                        else -> "Document"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "Send",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (statusMode) Color(0xFF54D6C8) else scheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(enabled = !preparing) {
                            preparing = true
                            val cropRect = if (cropApplied == null) CropRect() else computeCropRect(
                                sourceSize = sourceSize,
                                previewBoxSize = previewBoxSize,
                                imageScale = imageScale,
                                imageOffset = imageOffset,
                                cropAspectRatio = cropAspectRatio,
                                rotation = rotation
                            )
                            // Drawings and text are placed in the PREVIEW BOX while editing, but the
                            // sent picture is only the crop window inside that box. Convert each
                            // position to the crop window (and the text size to its width), or
                            // everything lands in the wrong place once the picture is cropped.
                            val boxW = previewBoxSize.width.toFloat().coerceAtLeast(1f)
                            val boxH = previewBoxSize.height.toFloat().coerceAtLeast(1f)
                            val guide = guideRect(boxW, boxH, cropAspectRatio)
                            val toGuide = isImage && guide[2] > 1f && guide[3] > 1f
                            val mapX = { nx: Float -> if (toGuide) (nx * boxW - guide[0]) / guide[2] else nx }
                            val mapY = { ny: Float -> if (toGuide) (ny * boxH - guide[1]) / guide[3] else ny }
                            val sizeFactor = if (toGuide) {
                                with(editorDensity) { 24.sp.toPx() } / (guide[2] * 0.075f)
                            } else 1f
                            val finalOverlays = overlays.map {
                                PlacedOverlay(
                                    id = it.id,
                                    kind = it.kind,
                                    text = it.text,
                                    colorArgb = it.colorArgb,
                                    stickerRef = it.stickerRef,
                                    x = mapX(it.x),
                                    y = mapY(it.y),
                                    scale = it.scale * sizeFactor,
                                    rotationDeg = it.rotationDeg
                                )
                            }
                            onSend(
                                caption.trim(),
                                rotation,
                                trimStart,
                                trimEnd,
                                cropRect,
                                finalOverlays,
                                strokes.mapIndexed { i, line ->
                                    val st = strokeStyles.getOrNull(i) ?: (0 to 6f)
                                    listOf((-st.second) to st.first.toFloat()) + line.map { p -> mapX(p.x / 10000f) to mapY(p.y / 10000f) }
                                },
                                selectedMentions.filter { !it.isGroup }.associate { it.id to it.handle },
                                selectedMentions.filter { it.isGroup }.associate { it.id to it.label }
                            )
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            if (statusMode) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF101417))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusEditorTool(Icons.Default.MusicNote, "Music", active = false, onClick = onAddMusic)
                    if (!(statusMode && isVideo)) {
                        StatusEditorTool(Icons.Default.Crop, "Crop", active = tool == EditorTool.CROP) {
                            showCropper = true
                            selectedOverlayId = null
                        }
                    }
                    StatusEditorTool(Icons.Default.AddReaction, "Sticker", active = stickerPicker) {
                        stickerPicker = true
                    }
                    StatusEditorTool(Icons.Default.TextFields, "Text", active = false) {
                        tool = EditorTool.NONE
                        addTextOverlay()
                    }
                    StatusEditorTool(Icons.Default.Edit, "Draw", active = tool == EditorTool.DRAW) {
                        tool = if (tool == EditorTool.DRAW) EditorTool.NONE else EditorTool.DRAW
                        selectedOverlayId = null
                    }
                }
            }

            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(if (statusMode) Color(0xFF05080D) else scheme.surfaceContainerLowest)
                    .onSizeChanged { previewBoxSize = it },
                contentAlignment = Alignment.Center
            ) {
                when {
                    isImage -> {
                        EditorImagePreview(
                            file = file,
                            rotation = rotation,
                            scale = imageScale,
                            offset = imageOffset,
                            panZoomEnabled = tool == EditorTool.CROP,
                            onSourceSize = { sourceSize = it },
                            onTransform = { scaleDelta, panDelta ->
                                imageScale = (imageScale * scaleDelta).coerceIn(1f, 5f)
                                imageOffset = clampPanOffset(imageOffset + panDelta, imageScale, previewBoxSize)
                            }
                        )
                        if (cropApplied != null) {
                            val maskColor = if (statusMode) Color(0xFF05080D) else scheme.surfaceContainerLowest
                            Canvas(Modifier.fillMaxSize()) {
                                val g = guideRect(size.width, size.height, cropAspectRatio)
                                drawRect(maskColor, Offset.Zero, androidx.compose.ui.geometry.Size(size.width, g[1]))
                                drawRect(maskColor, Offset(0f, g[1] + g[3]), androidx.compose.ui.geometry.Size(size.width, size.height - g[1] - g[3]))
                                drawRect(maskColor, Offset(0f, g[1]), androidx.compose.ui.geometry.Size(g[0], g[3]))
                                drawRect(maskColor, Offset(g[0] + g[2], g[1]), androidx.compose.ui.geometry.Size(size.width - g[0] - g[2], g[3]))
                            }
                        }

                        Canvas(Modifier.fillMaxSize().pointerInput(tool) {
                            if (tool == EditorTool.DRAW) detectDragGestures(
                                onDragStart = { point ->
                                    strokeStyles.add(penColorIndex to penSize)
                                    strokes.add(
                                        mutableStateListOf(
                                            Offset(
                                                point.x / size.width * 10000f,
                                                point.y / size.height * 10000f
                                            )
                                        )
                                    )
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    strokes.lastOrNull()?.add(
                                        Offset(
                                            change.position.x / size.width * 10000f,
                                            change.position.y / size.height * 10000f
                                        )
                                    )
                                }
                            )
                        }) {
                            strokes.forEachIndexed { lineIndex, line ->
                                if (line.size >= 2) {
                                    val path = Path().apply {
                                        moveTo(
                                            line.first().x / 10000f * size.width,
                                            line.first().y / 10000f * size.height
                                        )
                                        line.drop(1).forEach {
                                            lineTo(
                                                it.x / 10000f * size.width,
                                                it.y / 10000f * size.height
                                            )
                                        }
                                    }
                                    val st = strokeStyles.getOrNull(lineIndex) ?: (0 to 6f)
                                    drawPath(
                                        path, Color(PEN_PALETTE[st.first.coerceIn(0, PEN_PALETTE.size - 1)]),
                                        style = Stroke(width = st.second.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
                                    )
                                }
                            }
                        }

                        if (tool == EditorTool.CROP) {
                            CropGuideOverlay(aspectRatio = cropAspectRatio)
                        }

                        overlays.forEach { overlay ->
                            key(overlay.id) {
                                DraggableOverlayItem(
                                    overlay = overlay,
                                    selected = selectedOverlayId == overlay.id,
                                    enabled = tool != EditorTool.DRAW && tool != EditorTool.CROP,
                                    onSelect = { selectedOverlayId = overlay.id },
                                    onEditText = { textEditorFor = overlay.id },
                                    onDelete = {
                                        overlays.remove(overlay)
                                        if (selectedOverlayId == overlay.id) selectedOverlayId = null
                                    },
                                    onMove = { dx, dy ->
                                        val boxW = previewBoxSize.width.coerceAtLeast(1)
                                        val boxH = previewBoxSize.height.coerceAtLeast(1)
                                        overlay.x = (overlay.x + dx / boxW).coerceIn(0f, 1f)
                                        overlay.y = (overlay.y + dy / boxH).coerceIn(0f, 1f)
                                    },
                                    onScaleRotate = { scaleDelta, rotDelta ->
                                        overlay.scale = (overlay.scale * scaleDelta).coerceIn(0.3f, 4f)
                                        overlay.rotationDeg += rotDelta
                                    }
                                )
                            }
                        }
                    }
                    isVideo -> {
                        EditorVideoPreview(
                            file = file,
                            trimStartMs = trimStart,
                            trimEndMs = trimEnd,
                            seekRequest = videoSeekMs,
                            onSeekHandled = { videoSeekMs = null },
                            onPosition = { videoPositionMs = it }
                        )

                        Canvas(Modifier.fillMaxSize().pointerInput(tool) {
                            if (tool == EditorTool.DRAW) detectDragGestures(
                                onDragStart = { point ->
                                    strokeStyles.add(penColorIndex to penSize)
                                    strokes.add(
                                        mutableStateListOf(
                                            Offset(
                                                point.x / size.width * 10000f,
                                                point.y / size.height * 10000f
                                            )
                                        )
                                    )
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    strokes.lastOrNull()?.add(
                                        Offset(
                                            change.position.x / size.width * 10000f,
                                            change.position.y / size.height * 10000f
                                        )
                                    )
                                }
                            )
                        }) {
                            strokes.forEachIndexed { lineIndex, line ->
                                if (line.size >= 2) {
                                    val path = Path().apply {
                                        moveTo(
                                            line.first().x / 10000f * size.width,
                                            line.first().y / 10000f * size.height
                                        )
                                        line.drop(1).forEach {
                                            lineTo(
                                                it.x / 10000f * size.width,
                                                it.y / 10000f * size.height
                                            )
                                        }
                                    }
                                    val st = strokeStyles.getOrNull(lineIndex) ?: (0 to 6f)
                                    drawPath(
                                        path, Color(PEN_PALETTE[st.first.coerceIn(0, PEN_PALETTE.size - 1)]),
                                        style = Stroke(width = st.second.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
                                    )
                                }
                            }
                        }

                        overlays.forEach { overlay ->
                            key(overlay.id) {
                                DraggableOverlayItem(
                                    overlay = overlay,
                                    selected = selectedOverlayId == overlay.id,
                                    enabled = tool != EditorTool.DRAW,
                                    onSelect = { selectedOverlayId = overlay.id },
                                    onEditText = { textEditorFor = overlay.id },
                                    onDelete = {
                                        overlays.remove(overlay)
                                        if (selectedOverlayId == overlay.id) selectedOverlayId = null
                                    },
                                    onMove = { dx, dy ->
                                        val boxW = previewBoxSize.width.coerceAtLeast(1)
                                        val boxH = previewBoxSize.height.coerceAtLeast(1)
                                        overlay.x = (overlay.x + dx / boxW).coerceIn(0f, 1f)
                                        overlay.y = (overlay.y + dy / boxH).coerceIn(0f, 1f)
                                    },
                                    onScaleRotate = { scaleDelta, rotDelta ->
                                        overlay.scale = (overlay.scale * scaleDelta).coerceIn(0.3f, 4f)
                                        overlay.rotationDeg += rotDelta
                                    }
                                )
                            }
                        }
                    }
                    else -> EditorDocumentPreview(file, fileName, mimeType)
                }
            }

            if (preparing) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                if (isImage) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTool(Icons.Default.RotateLeft, "Rotate left") {
                            rotation = (rotation + 270) % 360; applyCrop(null)
                        }
                        Spacer(Modifier.width(10.dp))
                        OutlinedTool(Icons.Default.RotateRight, "Rotate right") {
                            rotation = (rotation + 90) % 360; applyCrop(null)
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            if (rotation == 0) "Straight" else "Rotated $rotation°",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }

                if (isVideo && duration > 0L) {
                    Text("Trim the clip", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                    Text(
                        "From ${formatMs(trimStart)} to ${formatMs(trimEnd)} (${formatMs(trimEnd - trimStart)} long)",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    TrimFilmstrip(
                        file = file,
                        durationMs = duration,
                        trimStartMs = trimStart,
                        trimEndMs = trimEnd,
                        playheadMs = videoPositionMs,
                        onSeek = { target ->
                            val clamped = target.coerceIn(trimStart, trimEnd.coerceAtLeast(trimStart))
                            videoPositionMs = clamped
                            videoSeekMs = clamped
                        }
                    ) { start, end ->
                        trimStart = start
                        trimEnd = end
                    }
                    Spacer(Modifier.height(8.dp))
                }

                if (isImage) {
                    if (!statusMode) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedToolLabeled(Icons.Default.Crop, "Crop", active = tool == EditorTool.CROP) {
                                showCropper = true
                            }
                            OutlinedToolLabeled(Icons.Default.Edit, "Draw", active = tool == EditorTool.DRAW) {
                                tool = if (tool == EditorTool.DRAW) EditorTool.NONE else EditorTool.DRAW
                            }
                            OutlinedToolLabeled(Icons.Default.TextFields, "Text", active = false) {
                                tool = EditorTool.NONE
                                addTextOverlay()
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    if (tool == EditorTool.CROP) {
                        Text(
                            "Drag to reposition, pinch to zoom — the frame shows exactly what will be kept.",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant
                        )
                    } else if (tool == EditorTool.DRAW) {
                        Column(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                PEN_PALETTE.forEachIndexed { index, argb ->
                                    Box(
                                        Modifier.size(28.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(argb))
                                            .border(
                                                if (index == penColorIndex) 3.dp else 1.dp,
                                                if (index == penColorIndex) scheme.primary else scheme.outlineVariant,
                                                androidx.compose.foundation.shape.CircleShape
                                            )
                                            .clickable { penColorIndex = index }
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Pen size", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                                androidx.compose.material3.Slider(
                                    value = penSize, onValueChange = { penSize = it }, valueRange = 2f..24f,
                                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                                )
                                Box(Modifier.size(penSize.dp.coerceAtLeast(4.dp)).clip(androidx.compose.foundation.shape.CircleShape).background(Color(PEN_PALETTE[penColorIndex])))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { strokes.removeLastOrNull(); strokeStyles.removeLastOrNull() }) { Text("Undo") }
                                TextButton(onClick = { strokes.clear(); strokeStyles.clear() }) { Text("Clear") }
                            }
                        }
                    } else if (overlays.isNotEmpty()) {
                        Text(
                            "Drag text or stickers to move them, pinch with two fingers to resize.",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }

                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(scheme.surfaceContainerHigh)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    if (caption.isEmpty()) {
                        Text("Add a caption", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
                    }
                    BasicTextField(
                        value = caption,
                        onValueChange = { caption = it },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(scheme.primary),
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (statusMode) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(onClick = { mentionPicker = true }) {
                            Text(
                                if (selectedMentions.isEmpty()) "@ Mention" else "@ Mention (${selectedMentions.size})",
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            "Mentions stay hidden on the status",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                    if (selectedMentions.isNotEmpty()) {
                        androidx.compose.foundation.lazy.LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(selectedMentions, key = { it.key }) { target ->
                                Row(
                                    Modifier
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(scheme.primaryContainer)
                                        .padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        target.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = scheme.onPrimaryContainer
                                    )
                                    IconButton(
                                        onClick = { selectedMentions = selectedMentions.filterNot { it.key == target.key } },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Close,
                                            "Remove mention",
                                            tint = scheme.onPrimaryContainer,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    if (isVideo) "Videos keep their quality — only the chosen part is sent."
                    else if (isImage) "Photos are compressed for a fast send."
                    else "Documents are sent as they are.",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant
        )
            }
        }
    }

    val editingTextId = textEditorFor
    if (editingTextId != null) {
        val overlay = overlays.firstOrNull { it.id == editingTextId }
        if (overlay != null) {
            TextOverlayEditorDialog(
                initialText = overlay.text,
                initialColor = overlay.colorArgb,
                onDismiss = { textEditorFor = null },
                onConfirm = { newText, color ->
                    if (newText.isBlank()) overlays.remove(overlay) else {
                        overlay.text = newText.take(120)
                        overlay.colorArgb = color
                    }
                    textEditorFor = null
                }
            )
        } else {
            textEditorFor = null
        }
    }

    if (mentionPicker) {
        StatusMentionPickerDialog(
            targets = mentionTargets,
            selected = selectedMentions,
            onToggle = { target ->
                selectedMentions = if (selectedMentions.any { it.key == target.key }) {
                    selectedMentions.filterNot { it.key == target.key }
                } else {
                    selectedMentions + target
                }
            },
            onDismiss = { mentionPicker = false }
        )
    }

    if (stickerPicker) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val packs = remember { StickerCatalog.packs(context) }
        var selectedPack by remember { mutableStateOf(packs.firstOrNull()?.id.orEmpty()) }
        val currentPack = packs.firstOrNull { it.id == selectedPack } ?: packs.firstOrNull()

        androidx.compose.material3.AlertDialog(
            onDismissRequest = { stickerPicker = false },
            title = { Text("Animated stickers") },
            text = {
                Column {
                    if (packs.size > 1) {
                        androidx.compose.foundation.lazy.LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(bottom = 8.dp)
                        ) {
                            items(packs, key = { pack -> pack.id }) { pack ->
                                val active = pack.id == currentPack?.id
                                Column(
                                    Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (active) MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                        )
                                        .clickable { selectedPack = pack.id }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    pack.stickers.firstOrNull()?.let { preview ->
                                        AnimatedSticker(
                                            url = preview.ref,
                                            assetPath = preview.assetPath,
                                            resId = preview.resId,
                                            size = 26.dp
                                        )
                                    }
                                    Text(pack.title, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                        }
                    }

                    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                        columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(4),
                        modifier = Modifier.height(300.dp)
                    ) {
                        items(
                            currentPack?.stickers.orEmpty(),
                            key = { sticker -> sticker.ref }
                        ) { sticker ->
                            Column(
                                Modifier.clickable {
                                    addStickerOverlay(sticker.ref)
                                    stickerPicker = false
                                }.padding(4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                AnimatedSticker(
                                    url = sticker.ref,
                                    assetPath = sticker.assetPath,
                                    resId = sticker.resId,
                                    size = 54.dp
                                )
                                Text(
                                    sticker.title,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { stickerPicker = false }) { Text(tr("Done")) }
            }
        )
    }
}

/** Positions this composable so its own visual center sits at pixel ([cx], [cy]) in the parent. */
private fun Modifier.centeredAt(cx: Int, cy: Int): Modifier = this.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        placeable.place(cx - placeable.width / 2, cy - placeable.height / 2)
    }
}

private enum class EditorTool { NONE, CROP, DRAW }

/** A text/sticker overlay while it is still being edited. */
private class EditableOverlay(
    val id: String,
    val kind: String,
    text: String = "",
    colorArgb: Int = android.graphics.Color.WHITE,
    val stickerRef: String? = null,
    x: Float = 0.5f,
    y: Float = 0.5f,
    scale: Float = 1f,
    rotationDeg: Float = 0f
) {
    var text by mutableStateOf(text)
    var colorArgb by mutableIntStateOf(colorArgb)
    var x by mutableFloatStateOf(x)
    var y by mutableFloatStateOf(y)
    var scale by mutableFloatStateOf(scale)
    var rotationDeg by mutableFloatStateOf(rotationDeg)
}

/** The crop window inside the preview box, in box pixels: left, top, width, height. */
private fun guideRect(boxW: Float, boxH: Float, aspect: Float): FloatArray {
    var guideW = boxW
    var guideH = guideW / aspect
    if (guideH > boxH) {
        guideH = boxH
        guideW = guideH * aspect
    }
    return floatArrayOf((boxW - guideW) / 2f, (boxH - guideH) / 2f, guideW, guideH)
}

/** Converts the user's pan/zoom of the source image into a normalized crop rectangle. */
private fun computeCropRect(
    sourceSize: IntSize,
    previewBoxSize: IntSize,
    imageScale: Float,
    imageOffset: Offset,
    cropAspectRatio: Float,
    rotation: Int = 0
): CropRect {
    if (sourceSize.width <= 0 || sourceSize.height <= 0 || previewBoxSize.width <= 0 || previewBoxSize.height <= 0) {
        return CropRect()
    }
    val boxW = previewBoxSize.width.toFloat()
    val boxH = previewBoxSize.height.toFloat()
    var guideW = boxW
    var guideH = guideW / cropAspectRatio
    if (guideH > boxH) {
        guideH = boxH
        guideW = guideH * cropAspectRatio
    }

    val fitScale = min(boxW / sourceSize.width, boxH / sourceSize.height)
    val baseW = sourceSize.width * fitScale
    val baseH = sourceSize.height * fitScale
    // A picture turned a quarter turn occupies width x height swapped on screen, and the crop is
    // taken from the already-rotated picture.
    val quarterTurn = rotation % 180 != 0
    val drawnW = (if (quarterTurn) baseH else baseW) * imageScale
    val drawnH = (if (quarterTurn) baseW else baseH) * imageScale
    val imageLeft = (boxW - drawnW) / 2f + imageOffset.x
    val imageTop = (boxH - drawnH) / 2f + imageOffset.y

    val guideLeft = (boxW - guideW) / 2f
    val guideTop = (boxH - guideH) / 2f

    val left = ((guideLeft - imageLeft) / drawnW).coerceIn(0f, 1f)
    val top = ((guideTop - imageTop) / drawnH).coerceIn(0f, 1f)
    val right = (((guideLeft + guideW) - imageLeft) / drawnW).coerceIn(0f, 1f)
    val bottom = (((guideTop + guideH) - imageTop) / drawnH).coerceIn(0f, 1f)

    if (right <= left || bottom <= top) return CropRect()
    return CropRect(left, top, right, bottom)
}

/** Keeps the panned image from leaving the crop guide empty on any side. */
private fun clampPanOffset(offset: Offset, scale: Float, boxSize: IntSize): Offset {
    if (boxSize.width <= 0 || boxSize.height <= 0) return offset
    val maxX = boxSize.width * (scale - 1f) / 2f + boxSize.width * 0.5f
    val maxY = boxSize.height * (scale - 1f) / 2f + boxSize.height * 0.5f
    return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
}

@Composable
private fun OutlinedTool(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit
){
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, description, tint = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun OutlinedToolLabeled(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (active) scheme.primaryContainer else scheme.surfaceContainerHighest)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, label, modifier = Modifier.size(18.dp), tint = if (active) scheme.onPrimaryContainer else scheme.onSurface)
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (active) scheme.onPrimaryContainer else scheme.onSurface)
    }
}

@Composable
private fun StatusEditorTool(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 5.dp)) {
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(50)).background(if (active) Color(0xFF54D6C8) else Color(0xFF1B2228)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = if (active) Color.Black else Color.White)
        }
        Text(label, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun EditorImagePreview(
    file: File,
    rotation: Int,
    scale: Float,
    offset: Offset,
    panZoomEnabled: Boolean,
    onSourceSize: (IntSize) -> Unit,
    onTransform: (scaleDelta: Float, panDelta: Offset) -> Unit
) {
    val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null, file) {
        value = withContext(Dispatchers.IO) { MediaEditor.preview(file, 1280) }
    }
    val image = bitmap
    if (image != null) {
        LaunchedEffect(image, rotation) {
            onSourceSize(IntSize(image.width, image.height))
        }
        Image(
            bitmap = image.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(panZoomEnabled) {
                    if (panZoomEnabled) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            onTransform(zoom, pan)
                        }
                    }
                }
                .graphicsLayer(
                    rotationZ = rotation.toFloat(),
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y
                )
        )
    } else {
        Text("Preview unavailable", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun CropGuideOverlay(aspectRatio: Float) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()
        var guideW = boxW
        var guideH = guideW / aspectRatio
        if (guideH > boxH) {
            guideH = boxH
            guideW = guideH * aspectRatio
        }
        val density = LocalDensity.current
        val guideWDp = with(density) { guideW.toDp() }
        val guideHDp = with(density) { guideH.toDp() }
        Canvas(Modifier.fillMaxSize()) {
            val left = (size.width - guideW) / 2f
            val top = (size.height - guideH) / 2f
            val dim = Color.Black.copy(alpha = 0.55f)
            drawRect(dim, topLeft = Offset.Zero, size = androidx.compose.ui.geometry.Size(size.width, top))
            drawRect(dim, topLeft = Offset(0f, top + guideH), size = androidx.compose.ui.geometry.Size(size.width, size.height - top - guideH))
            drawRect(dim, topLeft = Offset(0f, top), size = androidx.compose.ui.geometry.Size(left, guideH))
            drawRect(dim, topLeft = Offset(left + guideW, top), size = androidx.compose.ui.geometry.Size(size.width - left - guideW, guideH))
        }
        Box(
            Modifier
                .align(Alignment.Center)
                .size(guideWDp, guideHDp)
                .border(2.dp, Color.White, RoundedCornerShape(2.dp))
        )
    }
}

@Composable
private fun DraggableOverlayItem(
    overlay: EditableOverlay,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onEditText: () -> Unit,
    onDelete: () -> Unit,
    onMove: (dx: Float, dy: Float) -> Unit,
    onScaleRotate: (scaleDelta: Float, rotDelta: Float) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val boxW = constraints.maxWidth
        val boxH = constraints.maxHeight
        val centerX = (overlay.x * boxW).toInt()
        val centerY = (overlay.y * boxH).toInt()

        Box(
            Modifier
                .centeredAt(centerX, centerY)
                .then(
                    if (enabled) Modifier.pointerInput(overlay.id) {
                        detectTapGestures(onPress = { onSelect() }, onTap = { onSelect() })
                    } else Modifier
                )
                .then(
                    // One detector for everything: a finger moves it, two fingers resize and turn it.
                    // (Separate drag and transform detectors fought and the transform one swallowed every drag.)
                    if (enabled) Modifier.pointerInput(overlay.id) {
                        detectTransformGestures { _, pan, zoom, rotationChange ->
                            onMove(pan.x, pan.y)
                            onScaleRotate(zoom, rotationChange)
                        }
                    } else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .graphicsLayer(
                        scaleX = overlay.scale,
                        scaleY = overlay.scale,
                        rotationZ = overlay.rotationDeg
                    )
                    .then(
                        if (selected) Modifier.border(1.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(6.dp)) else Modifier
                    )
                    .padding(6.dp),
                contentAlignment = Alignment.Center
            ) {
                when (overlay.kind) {
                    "sticker" -> AnimatedSticker(
                        url = overlay.stickerRef,
                        assetPath = stickerAssetPath(overlay.stickerRef),
                        size = 96.dp
                    )
                    else -> Text(
                        overlay.text,
                        color = Color(overlay.colorArgb),
                        style = MaterialTheme.typography.headlineSmall,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier
                            .widthIn(max = 260.dp)
                            .then(if (enabled) Modifier.clickable { onEditText() } else Modifier)
                    )
                }
            }
            if (selected && enabled) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset { IntOffset(28, -28) }
                        .size(26.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.6f))
                ) {
                    Icon(Icons.Default.Delete, "Remove", tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
private fun TextOverlayEditorDialog(
    initialText: String,
    initialColor: Int,
    onDismiss: () -> Unit,
    onConfirm: (String, Int) -> Unit
) {
    var value by remember { mutableStateOf(initialText) }
    var color by remember { mutableIntStateOf(initialColor) }
    val colors = listOf(
        android.graphics.Color.WHITE, android.graphics.Color.BLACK,
        -4793483 /* red */, -256 /* yellow */, -16711936 /* green */,
        -16776961 /* blue */, -65536 /* magenta */, -7876885 /* purple */
    )
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { onDismiss() },
        title = { Text("Add text") },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.take(120) },
                    label = { Text("Text on photo") },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Text("Text colour", style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    colors.forEach { argb ->
                        Box(
                            Modifier.size(28.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                .background(Color(argb))
                                .border(
                                    if (color == argb) 3.dp else 1.dp,
                                    if (color == argb) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    androidx.compose.foundation.shape.CircleShape
                                )
                                .clickable { color = argb }
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(value, color) }) { Text(tr("Done")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } }
    )
}

@Composable
private fun EditorVideoPreview(
    file: File,
    trimStartMs: Long,
    trimEndMs: Long,
    seekRequest: Long? = null,
    onSeekHandled: () -> Unit = {},
    onPosition: (Long) -> Unit = {}
) {
    val scheme = MaterialTheme.colorScheme
    var videoView by remember { mutableStateOf<android.widget.VideoView?>(null) }
    var playing by remember { mutableStateOf(false) }
    val startNow = rememberUpdatedState(trimStartMs)
    val endNow = rememberUpdatedState(trimEndMs)
    val seekNow = rememberUpdatedState(seekRequest)
    val seekHandledNow = rememberUpdatedState(onSeekHandled)
    val positionNow = rememberUpdatedState(onPosition)
    val ready = remember { booleanArrayOf(false) }

    DisposableEffect(file) {
        onDispose {
            ready[0] = false
            runCatching { videoView?.stopPlayback() }
        }
    }
    // One loop for the whole preview: dragging the handles only updates these values, so
    // playback is never restarted or paused by a trim change. While playing, the clip loops
    // from the right handle back to the left one; dragging the left handle jumps straight
    // to the new start. Pausing shows the frame at the left handle.
    LaunchedEffect(file) {
        var lastStart = startNow.value
        var holdUntil = 0L
        var handledSeek: Long? = null
        while (true) {
            delay(70)
            runCatching {
                val v = videoView ?: return@runCatching
                if (!ready[0]) return@runCatching
                val start = startNow.value
                val end = endNow.value
                val startMoved = start != lastStart
                lastStart = start
                val now = System.currentTimeMillis()
                val requested = seekNow.value
                if (requested == null) {
                    handledSeek = null
                } else if (requested != handledSeek) {
                    // Tapping the strip jumps there and resumes playback from that frame.
                    handledSeek = requested
                    holdUntil = now + 220L
                    v.seekTo(requested.toInt())
                    positionNow.value(requested)
                    if (!playing) playing = true
                    v.start()
                    seekHandledNow.value()
                    return@runCatching
                }
                if (!playing) {
                    if (startMoved && end > start) v.seekTo(start.toInt())
                    positionNow.value(if (startMoved && end > start) start else v.currentPosition.toLong().coerceAtLeast(0L))
                    return@runCatching
                }
                if (now < holdUntil) return@runCatching
                val pos = v.currentPosition.toLong()
                val total = v.duration.toLong()
                if (end > start && (pos >= end || startMoved)) {
                    v.seekTo(start.toInt())
                    holdUntil = now + 220L
                    positionNow.value(start)
                } else if (pos < start - 250L) {
                    v.seekTo(start.toInt())
                    holdUntil = now + 220L
                    positionNow.value(start)
                } else {
                    positionNow.value(pos.coerceAtLeast(0L))
                }
                if (!v.isPlaying) {
                    // The player can sit paused at the end of the file instead of looping.
                    if (total > 0 && pos >= total - 120L) {
                        v.seekTo(start.toInt())
                        positionNow.value(start)
                    }
                    v.start()
                }
            }
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx ->
                android.widget.VideoView(ctx).apply {
                    setVideoPath(file.absolutePath)
                    setOnPreparedListener { mp ->
                        mp.isLooping = false
                        ready[0] = true
                        val start = startNow.value
                        if (start > 0) seekTo(start.toInt())
                        start()
                        playing = true
                    }
                    setOnCompletionListener {
                        // Reached the end of the file; wrap back to the chosen start while playing.
                        if (playing) {
                            runCatching {
                                seekTo(startNow.value.toInt())
                                start()
                            }
                        }
                    }
                    setOnErrorListener { _, _, _ -> playing = false; true }
                    videoView = this
                }
            },
            update = { v ->
                if (ready[0]) {
                    runCatching {
                        if (playing && !v.isPlaying) v.start()
                        else if (!playing && v.isPlaying) v.pause()
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )
        IconButton(
            onClick = {
                val v = videoView ?: return@IconButton
                if (playing) {
                    runCatching { v.pause() }
                    playing = false
                } else {
                    val start = startNow.value
                    val end = endNow.value
                    runCatching {
                        if (ready[0]) {
                            val pos = v.currentPosition.toLong()
                            // Resume inside the window; from outside it (or at its very end) start at the left handle.
                            if (end > start && (pos < start || pos >= end - 40L)) v.seekTo(start.toInt())
                            v.start()
                        }
                    }
                    playing = true
                }
            },
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(32.dp))
                .background(Color.Black.copy(alpha = 0.45f))
        ) {
            Icon(
                if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                if (playing) "Pause" else "Play",
                tint = Color.White,
                modifier = Modifier.size(30.dp)
            )
        }
        Text(
            file.name,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.BottomStart).padding(12.dp)
        )
    }
}

private const val TRIM_HANDLE_DP = 20f
private const val TRIM_MIN_MS = 500L

private data class TrimState(
    val startMs: Long,
    val endMs: Long,
    val durationMs: Long,
    val onChange: (Long, Long) -> Unit
)

private class TrimDrag {
    var handle: Int = NONE
    var baseStartMs: Long = 0L
    var baseEndMs: Long = 0L
    var totalPx: Float = 0f

    companion object {
        const val NONE = 0
        const val START = 1
        const val END = 2
        const val WINDOW = 3
    }
}

@Composable
private fun TrimFilmstrip(
    file: File,
    durationMs: Long,
    trimStartMs: Long,
    trimEndMs: Long,
    playheadMs: Long = 0L,
    onSeek: (Long) -> Unit = {},
    onChange: (Long, Long) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val frameCount = 8
    val frames by produceState(initialValue = emptyList<android.graphics.Bitmap?>(), file, durationMs) {
        value = withContext(Dispatchers.IO) {
            (0 until frameCount).map { i ->
                runCatching {
                    MediaEditor.videoThumbnail(file, durationMs * i / frameCount)
                }.getOrNull()
            }
        }
    }

    // The drag gestures run inside pointerInput(Unit), which keeps the very first callback
    // alive for the whole lifetime of this composable. Everything they need is therefore read
    // through these holders instead of being captured as plain values.
    val latest by rememberUpdatedState(TrimState(trimStartMs, trimEndMs, durationMs, onChange))
    val drag = remember { TrimDrag() }
    val widthHolder = remember { floatArrayOf(1f) }
    val handlePx = with(density) { TRIM_HANDLE_DP.dp.toPx() }

    fun begin(which: Int) {
        val s = latest
        drag.handle = which
        drag.baseStartMs = s.startMs
        drag.baseEndMs = s.endMs
        drag.totalPx = 0f
    }

    fun apply(deltaPx: Float) {
        val s = latest
        if (s.durationMs <= 0L || drag.handle == TrimDrag.NONE) return
        drag.totalPx += deltaPx
        val trackPx = (widthHolder[0] - handlePx).coerceAtLeast(1f)
        val deltaMs = (drag.totalPx / trackPx * s.durationMs).toLong()
        when (drag.handle) {
            TrimDrag.START -> {
                val maxStart = (drag.baseEndMs - TRIM_MIN_MS).coerceAtLeast(0L)
                val next = (drag.baseStartMs + deltaMs).coerceIn(0L, maxStart)
                if (next != s.startMs) s.onChange(next, s.endMs)
            }
            TrimDrag.END -> {
                val minEnd = (drag.baseStartMs + TRIM_MIN_MS).coerceAtMost(s.durationMs)
                val next = (drag.baseEndMs + deltaMs).coerceIn(minEnd, s.durationMs)
                if (next != s.endMs) s.onChange(s.startMs, next)
            }
            TrimDrag.WINDOW -> {
                val length = drag.baseEndMs - drag.baseStartMs
                val next = (drag.baseStartMs + deltaMs).coerceIn(0L, (s.durationMs - length).coerceAtLeast(0L))
                if (next != s.startMs) s.onChange(next, next + length)
            }
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .onSizeChanged { widthHolder[0] = it.width.toFloat() }
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    val s = latest
                    if (s.durationMs > 0L && size.width > 0) {
                        val frac = (pos.x / size.width.toFloat()).coerceIn(0f, 1f)
                        // Taps in the dimmed areas outside the selection are ignored.
                        val startF = s.startMs.toFloat() / s.durationMs
                        val endF = s.endMs.toFloat() / s.durationMs
                        if (frac >= startF - 0.02f && frac <= endF + 0.02f) {
                            onSeek((frac * s.durationMs).toLong())
                        }
                    }
                }
            }
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val startFraction = if (durationMs > 0L) (trimStartMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
        val endFraction = if (durationMs > 0L) (trimEndMs.toFloat() / durationMs).coerceIn(0f, 1f) else 1f
        val playheadFraction = if (durationMs > 0L) (playheadMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

        Row(Modifier.fillMaxSize()) {
            frames.forEach { bmp ->
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(Modifier.fillMaxSize().background(scheme.surfaceContainerHighest))
                    }
                }
            }
        }

        Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .fillMaxWidth(startFraction)
                .background(Color.Black.copy(alpha = 0.55f))
        )
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .fillMaxWidth(1f - endFraction)
                .background(Color.Black.copy(alpha = 0.55f))
        )

        // Between the two handles: drag to slide the whole selection without changing its length.
        val selLeftPx = startFraction * (widthPx - handlePx) + handlePx
        val selRightPx = endFraction * (widthPx - handlePx)
        val selWidthPx = (selRightPx - selLeftPx).coerceAtLeast(0f)
        if (selWidthPx > 2f && durationMs > 0L) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .offset { IntOffset(selLeftPx.toInt(), 0) }
                    .width(with(density) { selWidthPx.toDp() })
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { begin(TrimDrag.WINDOW) },
                            onDragEnd = { drag.handle = TrimDrag.NONE },
                            onDragCancel = { drag.handle = TrimDrag.NONE },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                apply(dragAmount)
                            }
                        )
                    }
            )
        }

        // Playhead: a white vertical line that follows the preview playback across the strip.
        if (durationMs > 0L) {
            val lineCenterPx = playheadFraction * widthPx
            val backingPx = with(density) { 6.dp.toPx() }
            val linePx = with(density) { 2.5.dp.toPx() }
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .offset {
                        IntOffset((lineCenterPx - backingPx / 2f).coerceIn(0f, (widthPx - backingPx).coerceAtLeast(0f)).toInt(), 0)
                    }
                    .width(6.dp)
                    .background(Color.Black.copy(alpha = 0.4f))
            )
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .offset {
                        IntOffset((lineCenterPx - linePx / 2f).coerceIn(0f, (widthPx - linePx).coerceAtLeast(0f)).toInt(), 0)
                    }
                    .width(2.5.dp)
                    .background(Color.White)
            )
        }

        TrimHandle(
            fraction = startFraction,
            widthPx = widthPx,
            onDragStart = { begin(TrimDrag.START) },
            onDrag = { apply(it) },
            onDragEnd = { drag.handle = TrimDrag.NONE }
        )
        TrimHandle(
            fraction = endFraction,
            widthPx = widthPx,
            onDragStart = { begin(TrimDrag.END) },
            onDrag = { apply(it) },
            onDragEnd = { drag.handle = TrimDrag.NONE }
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.TrimHandle(
    fraction: Float,
    widthPx: Float,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit
) {
    val density = LocalDensity.current
    val handlePx = with(density) { TRIM_HANDLE_DP.dp.toPx() }
    val startCb by rememberUpdatedState(onDragStart)
    val dragCb by rememberUpdatedState(onDrag)
    val endCb by rememberUpdatedState(onDragEnd)
    Box(
        Modifier
            .align(Alignment.CenterStart)
            .fillMaxHeight()
            .width(TRIM_HANDLE_DP.dp)
            .offset { IntOffset((fraction * (widthPx - handlePx)).toInt(), 0) }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { startCb() },
                    onDragEnd = { endCb() },
                    onDragCancel = { endCb() },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dragCb(dragAmount)
                    }
                )
            }
            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
            .border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(2.dp).height(14.dp).background(Color.White.copy(alpha = 0.85f)))
            Spacer(Modifier.width(4.dp))
            Box(Modifier.width(2.dp).height(14.dp).background(Color.White.copy(alpha = 0.85f)))
        }
    }
}

@Composable
private fun EditorDocumentPreview(file: File, fileName: String, mimeType: String) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Description, null, tint = scheme.primary, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(12.dp))
        Text(
            fileName,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "${humanSize(file.length())} • ${mimeType.ifBlank { "file" }}",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant
        )
    }
}

private fun formatMs(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

fun humanSize(bytes: Long): String = when {
    bytes <= 0 -> "0 KB"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
}
