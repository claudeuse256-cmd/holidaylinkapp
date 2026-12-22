package org.holidaylink.app.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.StopScreenShare
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.holidaylink.app.net.CallManager
import org.holidaylink.app.net.CallSounds
import org.holidaylink.app.net.User
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import kotlin.math.roundToInt

/**
 * WhatsApp-style call surface: full-bleed remote video (or avatar for audio), a small
 * self-preview during video calls, an incoming Answer/Decline ring, mute, speaker,
 * camera toggle, an end button and a running duration once connected.
 */
@Composable
fun CallScreen(
    manager: CallManager,
    user: User,
    callId: String,
    kind: String,
    incoming: Boolean,
    onClose: () -> Unit,
    onMinimize: () -> Unit = {},
    /** Answered straight from the notification's "Answer" button: pick up as soon as this opens. */
    startAnswered: Boolean = false
) {
    // Renderers sample the camera/decoder textures, so they have to live in the same EGL
    // share group as the capturer and codecs — a private EglBase here rendered black frames.
    // The fallback keeps audio-only and early-start cases safe.
    val sharedEglContext = remember { manager.eglContext }
    val ownEgl = remember { if (sharedEglContext == null) EglBase.create() else null }
    val eglContext = sharedEglContext ?: ownEgl!!.eglBaseContext
    val context = LocalContext.current
    // Two separate facts, deliberately not one variable. `signal` is what Firestore says about
    // the call (ringing, accepted, ended); `link` is whether WebRTC has a working media path.
    // The old code collapsed them and set "connected" the instant Answer was tapped, so a call
    // with no audio and a black screen still read as a live call with a running timer.
    var signal by remember { mutableStateOf(if (incoming) "ringing" else "calling") }
    var link by remember { mutableStateOf(manager.linkState) }
    var muted by remember { mutableStateOf(false) }
    var speaker by remember { mutableStateOf(kind == "video") }
    var camera by remember { mutableStateOf(true) }
    var sharing by remember { mutableStateOf(false) }
    val shareScope = androidx.compose.runtime.rememberCoroutineScope()
    // Android asks the user to confirm before anything on the screen can be captured. Only
    // after a "Start now" does the call service switch to its screen-capture type and capture begin.
    val screenPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == android.app.Activity.RESULT_OK && data != null) {
            org.holidaylink.app.call.CallService.start(context, callId, user.displayName, kind, screen = true)
            shareScope.launch {
                var waited = 0
                while (!org.holidaylink.app.call.CallService.projectionReady && waited < 2500) {
                    delay(100)
                    waited += 100
                }
                if (!manager.startScreenShare(data)) {
                    android.widget.Toast.makeText(context, "Couldn't start screen sharing", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    var remoteTrack by remember { mutableStateOf<VideoTrack?>(null) }
    var localTrack by remember { mutableStateOf<VideoTrack?>(null) }
    var remoteView by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    var localView by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    var answered by remember { mutableStateOf(!incoming) }
    var seconds by remember { mutableIntStateOf(0) }
    var permissionNote by remember { mutableStateOf("") }
    var mirrorSelf by remember { mutableStateOf(manager.cameraFrontFacing) }
    val haptics = rememberHaptics()

    val state = when {
        signal == "declined" || signal == "ended" || signal == "missed" -> signal
        link == "failed" || signal == "failed" -> "failed"
        link == "connected" -> "connected"
        signal == "accepted" -> "connecting"
        else -> signal
    }

    var acceptStarted by remember { mutableStateOf(false) }
    val callPermissions = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.all { it }) {
            answered = true
            manager.accept(callId, kind)
        } else {
            acceptStarted = false
            permissionNote = "Allow the microphone${if (kind == "video") " and camera" else ""} in Settings to answer calls."
        }
    }
    val beginAccept: () -> Unit = {
        if (!acceptStarted) {
            acceptStarted = true
            // Answering must ask for the microphone (and camera) too: without it the callee
            // joins silently and hears nothing.
            val needed = buildList {
                add(android.Manifest.permission.RECORD_AUDIO)
                if (kind == "video") add(android.Manifest.permission.CAMERA)
            }.filter {
                androidx.core.content.ContextCompat.checkSelfPermission(context, it) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            }
            if (needed.isEmpty()) {
                answered = true
                manager.accept(callId, kind)
            } else {
                callPermissions.launch(needed.toTypedArray())
            }
        }
    }
    LaunchedEffect(incoming, startAnswered) {
        if (incoming && startAnswered && !answered) beginAccept()
    }

    DisposableEffect(Unit) {
        // Remember whatever handler the app had before this screen took over. When the user
        // minimises the call, this screen leaves the composition but the call keeps running;
        // restoring the app-level handler lets it clear the call when the other side hangs up
        // instead of leaving a dead "Return to call" bar on screen.
        val previousOnState = manager.onState
        val previousOnLink = manager.onLink
        val previousOnRemote = manager.onRemote
        val previousOnLocal = manager.onLocal
        manager.onState = { signal = it }
        manager.onLink = { link = it }
        link = manager.linkState
        manager.onRemote = { track ->
            remoteTrack = track
            val t = track
            val v = remoteView
            if (t != null && v != null) runCatching { t.addSink(v) }
        }
        manager.onLocal = { track ->
            val v = localView
            val old = localTrack
            // Swapping camera <-> screen: stop drawing the old track in this view first.
            if (v != null && old != null && old !== track) runCatching { old.removeSink(v) }
            localTrack = track
            if (track != null && v != null) runCatching { track.addSink(v) }
        }
        manager.onScreenShare = { sharing = it }
        sharing = manager.isScreenSharing
        // The caller's peer (and camera track) is created before this screen composes, so
        // the callbacks above would miss it: pull the current tracks now that they are wired.
        manager.currentLocalTrack?.let { localTrack = it }
        manager.currentRemoteTrack?.let { remoteTrack = it }
        manager.setSpeaker(speaker)
        onDispose {
            manager.onState = previousOnState
            manager.onLink = previousOnLink
            manager.onRemote = previousOnRemote
            manager.onLocal = previousOnLocal
            manager.onScreenShare = null
            remoteView?.let { v -> runCatching { remoteTrack?.removeSink(v) }; runCatching { v.release() } }
            localView?.let { v -> runCatching { localTrack?.removeSink(v) }; runCatching { v.release() } }
            runCatching { ownEgl?.release() }
        }
    }

    // Attach each track as soon as both the track and its renderer exist: whichever of the
    // two arrives first, the other one's arrival re-runs this and wires them together.
    LaunchedEffect(remoteTrack, remoteView) {
        val t = remoteTrack
        val v = remoteView
        if (t != null && v != null) runCatching { t.addSink(v) }
    }
    LaunchedEffect(sharing, localView, mirrorSelf) {
        runCatching { localView?.setMirror(!sharing && mirrorSelf) }
    }
    LaunchedEffect(localTrack, localView) {
        val t = localTrack
        val v = localView
        if (t != null && v != null) runCatching { t.addSink(v) }
    }

    // The duration counts real talk time: it starts when media actually flows, not the moment
    // Answer is tapped, otherwise a call that never connected still shows a running clock.
    LaunchedEffect(state) {
        if (state == "connected") {
            while (true) {
                delay(1000)
                seconds++
            }
        }
    }

    // The other side hung up / declined: close this screen shortly after.
    LaunchedEffect(state) {
        if (state == "ended" || state == "declined" || state == "missed" || state == "failed") {
            delay(1200)
            onClose()
        }
    }

    // The phone being called gets the phone's own ringtone; the caller gets a ringback
    // tone so it is obvious the call is going out.
    var soundMode by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(incoming, answered, state) {
        val mode = when {
            incoming && !answered -> "ringtone"
            !incoming && (state == "calling" || state == "ringing") -> "ringback"
            else -> null
        }
        if (mode != soundMode) {
            soundMode = mode
            when (mode) {
                "ringtone" -> CallSounds.startIncoming(context)
                "ringback" -> CallSounds.startRingback()
                else -> CallSounds.stop()
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { CallSounds.stop() }
    }

    // While the other side has not picked up yet, the caller sees their own camera full
    // screen, exactly like WhatsApp, instead of a black rectangle.
    val selfViewFullScreen = kind == "video" && !incoming && remoteTrack == null

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (kind == "video") {
            if (remoteTrack != null) {
                AndroidView(
                    factory = { ctx ->
                        SurfaceViewRenderer(ctx).apply {
                            init(eglContext, null)
                            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                            setEnableHardwareScaler(true)
                            setMirror(false)
                            remoteView = this
                            runCatching { remoteTrack?.addSink(this) }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
            AndroidView(
                factory = { ctx ->
                    SurfaceViewRenderer(ctx).apply {
                        init(eglContext, null)
                        // Both views are SurfaceViews and the one created last is drawn on top.
                        // The other person's video is created AFTER this one (when they pick up),
                        // so without the overlay flag it covered the caller's own picture and
                        // they stopped seeing themselves.
                        setZOrderMediaOverlay(true)
                        setMirror(true)
                        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                        setEnableHardwareScaler(true)
                        // Attach straight away: waiting for the LaunchedEffect below left the
                        // caller staring at a black screen while the other phone was ringing.
                        runCatching { localTrack?.addSink(this) }
                        localView = this
                    }
                },
                modifier = if (selfViewFullScreen) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                        .size(width = 108.dp, height = 150.dp)
                        .clip(RoundedCornerShape(12.dp))
                }
            )
        }

        Column(
            Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(36.dp))
            // While the caller sees their own camera full-screen (WhatsApp-style self view),
            // the avatar would just cover the video — so it is only drawn when there is no
            // live self view to show (audio calls, and video calls before/without video).
            if (!selfViewFullScreen && (kind != "video" || state == "ringing" || !answered || (remoteTrack == null && incoming))) {
                Avatar(name = user.displayName, photo = user.avatarUrl, size = 100.dp)
            }
            Spacer(Modifier.height(18.dp))
            Text(
                user.displayName,
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                statusLabel(state, incoming, answered, seconds, kind),
                color = Color.LightGray,
                style = MaterialTheme.typography.bodyMedium
            )
            if (permissionNote.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    permissionNote,
                    color = Color(0xFFFFB4AB),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 28.dp)
                )
            }
            Spacer(Modifier.weight(1f))

            if (incoming && !answered) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(44.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircleAction(Color(0xFFD32F2F), Icons.Default.CallEnd, "Decline") {
                        manager.decline(callId)
                        onClose()
                    }
                    CircleAction(Color(0xFF16A34A), Icons.Default.Call, "Answer") {
                        beginAccept()
                    }
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(
                        if (kind == "video") 6.dp else 16.dp,
                        Alignment.CenterHorizontally
                    ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledIconButton(onClick = { muted = !muted; manager.toggleMute(muted); haptics.tick() }) {
                        Icon(
                            if (muted) Icons.Default.MicOff else Icons.Default.Mic,
                            if (muted) "Unmute" else "Mute",
                            tint = Color.White
                        )
                    }
                    FilledIconButton(onClick = { speaker = !speaker; manager.setSpeaker(speaker); haptics.tick() }) {
                        Icon(
                            if (speaker) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                            "Speaker",
                            tint = Color.White
                        )
                    }
                    if (kind == "video") {
                        FilledIconButton(onClick = { camera = !camera; manager.toggleCamera(camera); haptics.tick() }) {
                            Icon(
                                if (camera) Icons.Default.Videocam else Icons.Default.VideocamOff,
                                "Camera",
                                tint = Color.White
                            )
                        }
                        // Front <-> back without reconnecting; the self-preview mirror follows the lens.
                        FilledIconButton(
                            onClick = {
                                if (manager.switchCamera()) {
                                    mirrorSelf = manager.cameraFrontFacing
                                    haptics.tick()
                                }
                            },
                            enabled = camera && !sharing
                        ) {
                            Icon(
                                Icons.Default.Cameraswitch,
                                "Switch camera",
                                tint = if (camera && !sharing) Color.White else Color.White.copy(alpha = 0.4f)
                            )
                        }
                        FilledIconButton(onClick = {
                            if (sharing) {
                                manager.stopScreenShare()
                            } else {
                                val projection = context.getSystemService(android.content.Context.MEDIA_PROJECTION_SERVICE)
                                    as? android.media.projection.MediaProjectionManager
                                if (projection != null) screenPermission.launch(projection.createScreenCaptureIntent())
                            }
                        }) {
                            Icon(
                                if (sharing) Icons.Default.StopScreenShare else Icons.Default.ScreenShare,
                                if (sharing) "Stop sharing screen" else "Share screen",
                                tint = Color.White
                            )
                        }
                    }
                    FloatingActionButton(
                        onClick = { manager.end(); onClose() },
                        containerColor = Color(0xFFD32F2F)
                    ) { Icon(Icons.Default.CallEnd, "End", tint = Color.White) }
                }
            }
            Spacer(Modifier.height(28.dp))
        }

        // Minimising keeps the call and its audio alive while the user reads a chat or checks
        // something else — the same "shrink, don't hang up" behaviour as WhatsApp.
        if (answered && state != "ended" && state != "declined" &&
            state != "missed" && state != "failed"
        ) {
            FilledIconButton(
                onClick = onMinimize,
                modifier = Modifier.align(Alignment.TopStart).padding(16.dp)
            ) {
                Icon(Icons.Default.PictureInPictureAlt, "Minimise call", tint = Color.White)
            }
        }
    }
}

@Composable
private fun CircleAction(color: Color, icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(66.dp).clip(CircleShape).background(color),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.material3.IconButton(onClick = onClick) {
            Icon(icon, label, tint = Color.White, modifier = Modifier.size(30.dp))
        }
    }
}

private fun statusLabel(
    state: String,
    incoming: Boolean,
    answered: Boolean,
    seconds: Int,
    kind: String
): String = when (state) {
    // "Ringing" is the caller's side (the other phone is ringing); on the callee's side
    // it is the incoming call itself.
    "ringing" -> if (incoming && !answered) {
        if (kind == "video") "Incoming video call" else "Incoming audio call"
    } else {
        "Ringing…"
    }
    "calling" -> "Calling…"
    "accepted", "connected" ->
        if (seconds > 0) "%d:%02d".format(seconds / 60, seconds % 60) else "Connected"
    "connecting" -> "Connecting…"
    "declined" -> "Declined"
    "missed" -> "Missed"
    "ended" -> "Call ended"
    // Reached when ICE never found a path between the two phones. Saying "Call failed" without
    // a reason left people assuming the app was broken rather than the network blocking it.
    "failed" -> if (answered) "Couldn't connect — check your network" else "Call failed"
    else -> state.replaceFirstChar { it.uppercase() }
}

/**
 * The floating bubble shown after minimising a call. It sits above the normal app UI,
 * can be dragged anywhere and snaps to the nearest side when released, shows the live
 * call timer and mute state, reopens the full call on tap and hangs up from its red corner.
 */
@Composable
fun MinimizedCallBubble(
    manager: CallManager,
    user: User,
    kind: String,
    onOpen: () -> Unit,
    onEnd: () -> Unit
) {
    val density = LocalDensity.current
    val bubbleW = with(density) { 82.dp.toPx() }
    val bubbleH = with(density) { 98.dp.toPx() }
    val edge = with(density) { 10.dp.toPx() }
    val topGap = with(density) { 16.dp.toPx() }
    val endZone = with(density) { 26.dp.toPx() }

    var posX by remember { mutableFloatStateOf(0f) }
    var posY by remember { mutableFloatStateOf(0f) }
    var placed by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(manager.elapsedSeconds()) }
    var muted by remember { mutableStateOf(manager.muted) }
    // Gestures outlive a frame: always call the newest callbacks.
    val openCb by rememberUpdatedState(onOpen)
    val endCb by rememberUpdatedState(onEnd)

    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            seconds = manager.elapsedSeconds()
            muted = manager.muted
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val containerW = constraints.maxWidth.toFloat()
        val containerH = constraints.maxHeight.toFloat()
        val xMin = edge
        val xMax = (containerW - bubbleW - edge).coerceAtLeast(xMin)
        val yMin = topGap
        val yMax = (containerH - bubbleH - edge).coerceAtLeast(yMin)

        // First layout: park it on the trailing side, just under the status bar. After a
        // rotation or keyboard change, pull it back inside the new bounds.
        LaunchedEffect(containerW, containerH) {
            if (!placed) {
                placed = true
                posX = xMax
                posY = yMin
            } else {
                posX = posX.coerceIn(xMin, xMax)
                posY = posY.coerceIn(yMin, yMax)
            }
        }

        if (placed) {
            val animated by animateIntOffsetAsState(
                targetValue = IntOffset(posX.roundToInt(), posY.roundToInt()),
                animationSpec = if (dragging) snap() else spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                    visibilityThreshold = IntOffset(1, 1)
                )
            )
            Box(
                Modifier
                    .offset { IntOffset(animated.x, animated.y) }
                    .size(82.dp, 98.dp)
                    .pointerInput(containerW, containerH) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val onEndCorner = down.position.x >= size.width - endZone &&
                                down.position.y <= endZone
                            var moved = 0f
                            var isDragging = false
                            var released = false
                            while (!released) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null) {
                                    released = true
                                    break
                                }
                                if (!change.pressed) {
                                    released = true
                                    if (!isDragging) {
                                        if (onEndCorner) endCb() else openCb()
                                    } else {
                                        // Snap to whichever side is closer.
                                        val centre = posX + bubbleW / 2f
                                        posX = if (centre < containerW / 2f) xMin else xMax
                                        posY = posY.coerceIn(yMin, yMax)
                                        dragging = false
                                    }
                                } else {
                                    val delta = change.position - change.previousPosition
                                    moved += delta.getDistance()
                                    if (!isDragging && moved > viewConfiguration.touchSlop) {
                                        isDragging = true
                                        dragging = true
                                    }
                                    if (isDragging) {
                                        change.consume()
                                        posX = (posX + delta.x).coerceIn(xMin, xMax)
                                        posY = (posY + delta.y).coerceIn(yMin, yMax)
                                    }
                                }
                            }
                            if (isDragging) dragging = false
                        }
                    }
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            if (kind == "video") Brush.linearGradient(
                                listOf(Color(0xFF312E81), Color(0xFF1D4ED8), Color(0xFF0EA5E9))
                            ) else Brush.linearGradient(
                                listOf(Color(0xFF1D4ED8), Color(0xFF1E3A8A))
                            )
                        )
                        .border(2.dp, Color.White.copy(alpha = 0.92f), RoundedCornerShape(20.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(Color(0xFF0EA5E9)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                user.displayName.trim().take(1).uppercase().ifBlank { "?" },
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "%d:%02d".format(seconds / 60, seconds % 60),
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(Color(0x66020817))
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
                // Mute state, top-left.
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .offset(x = (-6).dp, y = (-6).dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF111827))
                        .border(1.5.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (muted) Icons.Default.MicOff else Icons.Default.Mic,
                        contentDescription = if (muted) "Muted" else "Microphone on",
                        tint = Color.White,
                        modifier = Modifier.size(11.dp)
                    )
                }
                // Hang up, top-right. Tapping this corner of the bubble ends the call.
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 6.dp, y = (-6).dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFE11D48))
                        .border(1.5.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.CallEnd,
                        contentDescription = "End call",
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
    }
}
