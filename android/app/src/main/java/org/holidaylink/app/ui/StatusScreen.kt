package org.holidaylink.app.ui

import org.holidaylink.app.net.ServerClock
import androidx.compose.runtime.produceState
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Share
import androidx.compose.ui.focus.onFocusChanged
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import android.media.MediaPlayer
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.tasks.await
import com.google.firebase.storage.FirebaseStorage
import java.io.File
import org.holidaylink.app.data.StatusSeen
import org.holidaylink.app.media.MediaPicker
import org.holidaylink.app.media.MediaEditor
import org.holidaylink.app.net.Api
import org.holidaylink.app.net.safeTimestamp
import org.holidaylink.app.net.DeviceCache
import org.holidaylink.app.net.FirebaseBackend
import org.holidaylink.app.net.FirestoreChat
import org.holidaylink.app.net.MediaCache
import org.holidaylink.app.net.Imgbb
import org.holidaylink.app.net.ApiException
import org.holidaylink.app.net.Cloudinary
import org.holidaylink.app.net.FirestorePrefs
import org.holidaylink.app.net.Me
import org.holidaylink.app.net.PrivacySettings
import org.holidaylink.app.net.StatusAudience
import org.holidaylink.app.net.StatusUpdate
import org.holidaylink.app.net.User
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.flow.first

/** A photo or video picked from the in-app gallery grid, waiting to go through the editor. */
private data class PendingStatusMedia(val file: File, val kind: String)

/** One person's active updates, for the WhatsApp-style list. */
private data class StatusPerson(
    val userId: String,
    val name: String,
    val avatar: String?,
    val updates: List<StatusUpdate>,
    val allSeen: Boolean
)

/** Epoch millis of an ISO instant, 0 when missing — stable sort key for "latest first". */
private fun isoMillis(iso: String): Long =
    runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrDefault(0L)

/** "Today, 7:12 AM" / "Yesterday, 10:03 PM" / "24 Nov, 9:15 AM". */
private fun statusTimeLabel(iso: String): String {
    val instant = runCatching { java.time.Instant.parse(iso) }.getOrNull() ?: return iso.take(16)
    val zone = java.time.ZoneId.systemDefault()
    val moment = instant.atZone(zone)
    val today = java.time.LocalDate.now(zone)
    val clock = java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.getDefault())
    return when (moment.toLocalDate()) {
        today -> "Today, ${moment.format(clock)}"
        today.minusDays(1) -> "Yesterday, ${moment.format(clock)}"
        else -> moment.format(java.time.format.DateTimeFormatter.ofPattern("d MMM, h:mm a", java.util.Locale.getDefault()))
    }
}

@Composable
private fun StatusSectionTitle(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
    )
}

/** Avatar with a ring made of one arc per update, name, and when the latest one was posted. */
@Composable
private fun StatusPersonRow(person: StatusPerson, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(58.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(58.dp).segmentedStatusRing(person.userId).padding(5.dp), contentAlignment = Alignment.Center) {
                Avatar(name = person.name, photo = person.avatar, size = 48.dp)
            }
            if (PremiumLooks.ringColors(PremiumLooks.ringOf(person.userId)) != null &&
                StatusRings.of(person.userId) == StatusRings.Ring.SEEN
            ) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF8E99A8))
                        .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Check, "Seen", tint = Color.White, modifier = Modifier.size(11.dp))
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(person.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(
                statusTimeLabel(person.updates.last().createdAt),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Status updates: text, photo and video updates that disappear from the feed after 24 hours.
 *
 * Visibility is decided by the server from the "Who can see my status updates" rule in Privacy.
 * The audience is therefore not re-implemented here; this screen only reads what the server sends.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatusScreen(
    api: Api,
    me: Me?,
    startWithComposer: Boolean = false,
    onBack: () -> Unit = {},
    /** Open a direct chat with the status author when someone replies to a status. */
    onReply: ((StatusUpdate) -> Unit)? = null,
    /** Open this person's status straight away (tapping their picture in a chat). */
    initialUserId: String? = null,
    /** Open this exact update straight away (tapping a status mention in a chat). */
    initialStatusId: String? = null,
    /** Something shared from another app: opens straight in the editor / text box. */
    sharedUri: android.net.Uri? = null,
    sharedIsVideo: Boolean = false,
    sharedText: String? = null
) {
    var statuses by remember { mutableStateOf(DeviceCache.memory<List<StatusUpdate>>("statuses") ?: emptyList()) }
    var loading by remember { mutableStateOf(statuses.isEmpty()) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    // "Add status" is a dedicated full-screen page (gallery grid + editor), never the old
    // cramped dialog. Viewing any status — another person's, or one you already posted —
    // always opens the full-screen StatusViewer directly instead.
    var addStatusOpen by remember(startWithComposer) { mutableStateOf(startWithComposer) }
    var textComposerOpen by remember { mutableStateOf(false) }
    var pendingEdit by remember { mutableStateOf<PendingStatusMedia?>(null) }
    var statusMusicUri by remember { mutableStateOf<Uri?>(null) }
    val musicPicker = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        statusMusicUri = uri
    }
    // Which person's reel entry the list is currently filtered to; null shows everyone.
    var selectedUserId by remember { mutableStateOf<String?>(null) }
    var viewCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var viewersFor by remember { mutableStateOf<StatusUpdate?>(null) }
    var confirmDelete by remember { mutableStateOf<StatusUpdate?>(null) }
    // Who can see my status updates (Public by default, Friends only, Friends except...).
    var statusAudienceOpen by remember { mutableStateOf(false) }
    var statusPrivacy by remember { mutableStateOf<PrivacySettings?>(null) }
    var privacyFriends by remember { mutableStateOf<List<User>>(emptyList()) }
    // Full-screen WhatsApp-style viewer.
    var viewerReels by remember { mutableStateOf<List<List<StatusUpdate>>>(emptyList()) }
    var viewerStart by remember { mutableIntStateOf(0) }
    var viewerMine by remember { mutableStateOf(false) }
    var viewerOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // Watched ids live on the phone, so the reel keeps its "seen" look while offline.
    var seenIds by remember { mutableStateOf(StatusSeen.ids(context)) }
    val scope = rememberCoroutineScope()

    // Public updates reach everyone on HolidayLink (except people the author excluded).
    // Friends-only updates (and legacy ones without an audience) stay within people you chat with.
    var chatUsers by remember { mutableStateOf<Set<String>>(emptySet()) }
    var chatUsersLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val uid = FirebaseBackend.uid.orEmpty()
        runCatching {
            FirestoreChat.chatsFlow(uid).collect { rows ->
                chatUsers = rows.filter { !it.isGroup }.mapNotNull { it.peerId }.toSet() + uid + PublicStatus.officialIds
                chatUsersLoaded = true
            }
        }
    }

    LaunchedEffect(Unit) {
        runCatching { FirestorePrefs.loadPrivacy() }.onSuccess { statusPrivacy = it }
    }

    LaunchedEffect(statusAudienceOpen) {
        if (!statusAudienceOpen) return@LaunchedEffect
        runCatching { FirestorePrefs.loadPrivacy() }.onSuccess { statusPrivacy = it }
        runCatching {
            val uid = FirebaseBackend.uid.orEmpty()
            val rows = FirestoreChat.chatsFlow(uid).first()
            val ids = rows.filter { !it.isGroup }.mapNotNull { it.peerId }.distinct()
            val resolved = FirestoreChat.resolvePeers(ids)
            privacyFriends = ids.mapNotNull { resolved[it] }.sortedBy { it.displayName.lowercase() }
        }
    }

    suspend fun refreshViews(ids: List<String>) {
        val counts = mutableMapOf<String, Int>()
        ids.forEach { id ->
            counts[id] = runCatching {
                FirebaseBackend.db.collection("statuses").document(id)
                    .collection("status_views").get().await().size()
            }.getOrDefault(0)
        }
        viewCounts = counts
    }

    suspend fun recordViews(list: List<StatusUpdate>) {
        val uid = FirebaseBackend.uid.orEmpty()
        list.filter { it.userId != uid }.forEach { s ->
            runCatching {
                FirebaseBackend.db.collection("statuses").document(s.id)
                    .collection("status_views").document(uid)
                    .set(mapOf("viewedAt" to ServerClock.now())).await()
            }
        }
    }

    // Keep the green / grey rings around profile pictures in step with what is on this screen.
    LaunchedEffect(statuses, seenIds) {
        StatusRings.update(context, statuses.groupBy { it.userId }.mapValues { entry -> entry.value.map { it.id } })
    }

    // A status that finished uploading (even after this screen was closed and reopened).
    LaunchedEffect(StatusUploads.completed) {
        if (StatusUploads.completed > 0) reload++
    }

    LaunchedEffect(reload) {
        if (reload > 0) refreshing = true
        val fresh = DeviceCache.load("statuses", { source -> loadFirestoreStatuses(source) }) { data ->
            statuses = data
            error = ""
            loading = false
        }
        if (fresh == null && statuses.isEmpty()) {
            error = "We couldn't load status updates. Check your internet."
        }
        runCatching { refreshViews(statuses.map { it.id }) }
        runCatching { recordViews(statuses) }
        loading = false
        refreshing = false
    }

    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000)
            runCatching {
                val fresh = loadFirestoreStatuses()
                // A tick that was waiting offline succeeds the instant the network comes back,
                // and would otherwise swap in a brand-new (but content-identical) list right at
                // that moment — Compose then sees a changed `statuses` reference and the whole
                // feed visibly "reloads". Only touch state when something actually changed, so
                // reconnecting is silent, the way it is while nothing happened at all.
                if (fresh != statuses) {
                    statuses = fresh
                    DeviceCache.put("statuses", fresh)
                    refreshViews(fresh.map { it.id })
                }
            }
        }
    }

    val selected = selectedUserId
    val visible = statuses.filter { s ->
        val uid = me?.id
        val excluded = uid != null && uid in s.excludedUserIds
        when {
            s.userId == uid -> true
            s.userId in PublicStatus.officialIds -> true
            s.audience == StatusAudience.PUBLIC.wire || s.audience == "everyone" -> !excluded
            s.audience == StatusAudience.FRIENDS_EXCEPT.wire -> s.userId in chatUsers && !excluded
            else -> s.userId in chatUsers
        }
    }
    val mine = visible.filter { it.userId == me?.id && (selected == null || selected == it.userId) }
    val others = visible.filter { it.userId != me?.id && (selected == null || selected == it.userId) }

    // ------------------------------------------------------------ WhatsApp-style status page
    var showAllViewed by remember { mutableStateOf(false) }
    // Latest status first, both inside one person's reel and across people.
    val people = remember(others, seenIds) {
        others.groupBy { it.userId }.map { (userId, list) ->
            val sorted = list.sortedByDescending { isoMillis(it.createdAt) }
            StatusPerson(
                userId = userId,
                name = sorted.first().userName,
                avatar = sorted.first().avatarUrl,
                updates = sorted,
                allSeen = sorted.all { it.id in seenIds }
            )
        }.sortedByDescending { isoMillis(it.updates.firstOrNull()?.createdAt.orEmpty()) }
    }
    val unseenPeople = people.filter { !it.allSeen }
    val seenPeople = people.filter { it.allSeen }

    // Opens the full-screen reel for one person, starting on the tapped update. When their
    // last status finishes, the viewer rolls straight into the next person's reel (unseen
    // people first, then already-viewed ones), the way WhatsApp status does.
    val openViewer: (StatusUpdate) -> Unit = { tapped ->
        val person = visible.filter { it.userId == tapped.userId }.sortedByDescending { isoMillis(it.createdAt) }
        viewerReels = if (tapped.userId == me?.id) {
            listOf(person)
        } else {
            val ordered = (unseenPeople + seenPeople).map { it.updates }
            val at = ordered.indexOfFirst { it.firstOrNull()?.userId == tapped.userId }
            if (at >= 0) listOf(person) + ordered.drop(at + 1).filter { it.isNotEmpty() }
            else listOf(person)
        }
        viewerStart = person.indexOfFirst { it.id == tapped.id }.coerceAtLeast(0)
        viewerMine = tapped.userId == me?.id
        viewerOpen = true
    }

    // Shared from another app (gallery, files, TikTok...): go straight to the editor or text box.
    LaunchedEffect(sharedUri, sharedText) {
        if (sharedUri != null) {
            val local = withContext(Dispatchers.IO) {
                val target = File(context.cacheDir, "status_share_${System.currentTimeMillis()}." + if (sharedIsVideo) "mp4" else "jpg")
                runCatching {
                    context.contentResolver.openInputStream(sharedUri)?.use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                target.takeIf { it.exists() && it.length() > 0L }
            }
            if (local != null) pendingEdit = PendingStatusMedia(file = local, kind = if (sharedIsVideo) "video" else "image")
            else error = "That file couldn't be opened."
        } else if (!sharedText.isNullOrBlank()) {
            textComposerOpen = true
        }
    }

    // Arrived by tapping someone's picture: play their status at once, starting on the first
    // one you have not seen, and go back to where you came from when it is closed.
    var autoOpened by remember(initialUserId) { mutableStateOf(false) }
    LaunchedEffect(statuses, initialUserId) {
        if (initialUserId != null && !autoOpened) {
            val theirs = visible.filter { it.userId == initialUserId }.sortedByDescending { isoMillis(it.createdAt) }
            if (theirs.isNotEmpty()) {
                autoOpened = true
                openViewer(theirs.firstOrNull { it.id !in seenIds } ?: theirs.first())
            }
        }
    }

    // Arrived from a status mention in a chat: open that exact update once it is loaded.
    var autoOpenedStatus by remember(initialStatusId) { mutableStateOf(false) }
    var statusMissingToast by remember(initialStatusId) { mutableStateOf(false) }
    LaunchedEffect(statuses, loading, chatUsersLoaded, initialStatusId) {
        val wanted = initialStatusId ?: return@LaunchedEffect
        if (autoOpenedStatus || loading || !chatUsersLoaded) return@LaunchedEffect
        val target = visible.firstOrNull { it.id == wanted }
        autoOpenedStatus = true
        if (target != null) {
            openViewer(target)
        } else if (!statusMissingToast) {
            statusMissingToast = true
            android.widget.Toast.makeText(context, "This status is no longer available.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    var myUpdatesOpen by remember { mutableStateOf(false) }
    val mySorted = remember(mine) { mine.sortedByDescending { isoMillis(it.createdAt) } }

    // Camera tile: a real photo straight from the camera, then the same editor as any picture.
    var cameraFile by remember { mutableStateOf<File?>(null) }
    val cameraLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.TakePicture()
    ) { ok ->
        val file = cameraFile
        cameraFile = null
        if (ok && file != null && file.length() > 0L) {
            pendingEdit = PendingStatusMedia(file = file, kind = "image")
        } else if (file != null) {
            runCatching { file.delete() }
        }
    }
    fun launchStatusCamera() {
        runCatching {
            val dir = File(context.cacheDir, "camera").apply { mkdirs() }
            val file = File(dir, "status-cam-${System.currentTimeMillis()}.jpg")
            val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            cameraFile = file
            cameraLauncher.launch(uri)
        }.onFailure { android.widget.Toast.makeText(context, "The camera could not be opened", android.widget.Toast.LENGTH_SHORT).show() }
    }
    val cameraPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchStatusCamera()
        else android.widget.Toast.makeText(context, "Allow the camera to take a status photo", android.widget.Toast.LENGTH_SHORT).show()
    }
    val startCamera = {
        if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) launchStatusCamera() else cameraPermission.launch(android.Manifest.permission.CAMERA)
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 4.dp, top = 4.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // This page is always pushed on top of the chats, so it always gets a way back.
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                }
                Text(
                    tr("Status"),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (loading) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                RefreshButton { reload++ }
            }

            StatusUploadBanner()

            when {
                loading && statuses.isEmpty() -> LoadingState(label = "Loading status…")
                error.isNotBlank() && statuses.isEmpty() -> ErrorState(error) { reload++ }

                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 190.dp)) {
                    // ---- My status
                    item(key = "my-status") {
                        Column {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (mySorted.isNotEmpty()) openViewer(mySorted.first()) else addStatusOpen = true
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(58.dp), contentAlignment = Alignment.BottomEnd) {
                                Box(
                                    Modifier
                                        .size(58.dp)
                                        .then(if (mySorted.isNotEmpty()) Modifier.segmentedStatusRing(me?.id) else Modifier)
                                        .padding(if (mySorted.isNotEmpty()) 5.dp else 0.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Avatar(
                                        name = me?.displayName ?: "Me",
                                        photo = mySorted.firstOrNull()?.avatarUrl ?: me?.avatarUrl,
                                        size = if (mySorted.isNotEmpty()) 48.dp else 58.dp
                                    )
                                }
                                Box(
                                    Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF25D366))
                                        .border(2.dp, MaterialTheme.colorScheme.background, CircleShape)
                                        .clickable { addStatusOpen = true },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Add, "Add status", tint = Color.White, modifier = Modifier.size(15.dp))
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text("My status", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (mySorted.isNotEmpty()) statusTimeLabel(mySorted.first().createdAt)
                                    else "Tap to add status update",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (mySorted.isNotEmpty()) {
                                IconButton(onClick = { myUpdatesOpen = true }) {
                                    Icon(Icons.Default.MoreVert, "My updates")
                                }
                            }
                        }
                        // Audience pill: shows who can see my updates and opens the privacy sheet.
                        val audience = statusPrivacy?.status ?: StatusAudience.PUBLIC
                        val excludedCount = statusPrivacy?.statusExclude?.size ?: 0
                        val pillText = when {
                            audience == StatusAudience.FRIENDS_EXCEPT && excludedCount > 0 -> "Friends except $excludedCount"
                            else -> audience.label
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(start = 88.dp, end = 16.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .clickable { statusAudienceOpen = true }
                                    .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    when (audience) {
                                        StatusAudience.PUBLIC -> Icons.Default.Public
                                        StatusAudience.FRIENDS -> Icons.Default.Groups
                                        StatusAudience.FRIENDS_EXCEPT -> Icons.Default.Lock
                                    },
                                    null,
                                    modifier = Modifier.size(13.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    "$pillText · ${audience.detail}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    Icons.Default.KeyboardArrowDown,
                                    null,
                                    modifier = Modifier.size(15.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        }
                    }

                    // ---- Recent updates (new)
                    if (unseenPeople.isNotEmpty()) {
                        item(key = "recent-title") { StatusSectionTitle("Recent updates") }
                        items(unseenPeople, key = { "recent-" + it.userId }) { person ->
                            StatusPersonRow(person) {
                                openViewer(person.updates.firstOrNull { it.id !in seenIds } ?: person.updates.first())
                            }
                        }
                    }

                    // ---- Viewed updates
                    if (seenPeople.isNotEmpty()) {
                        item(key = "viewed-title") { StatusSectionTitle("Viewed updates") }
                        val shownSeen = if (showAllViewed || seenPeople.size <= 4) seenPeople else seenPeople.take(4)
                        items(shownSeen, key = { "viewed-" + it.userId }) { person ->
                            StatusPersonRow(person) { openViewer(person.updates.first()) }
                        }
                        if (!showAllViewed && seenPeople.size > 4) {
                            item(key = "viewed-more") {
                                Row(
                                    Modifier.fillMaxWidth().clickable { showAllViewed = true }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(58.dp))
                                    Text("View ${seenPeople.size - 4} more", style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                    }

                    if (people.isEmpty()) {
                        item(key = "no-updates") {
                            Text(
                                "No recent updates. When your contacts share a status it appears here.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp)
                            )
                        }
                    }
                }
            }
        }

        // Pencil = text status, camera = photo/video status, like WhatsApp.
        Column(
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 18.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            androidx.compose.material3.SmallFloatingActionButton(onClick = { textComposerOpen = true }) {
                Icon(Icons.Default.Edit, "Text status")
            }
            androidx.compose.material3.FloatingActionButton(
                onClick = { addStatusOpen = true },
                containerColor = Color(0xFF25D366),
                contentColor = Color.White
            ) {
                Icon(Icons.Default.CameraAlt, "Add status")
            }
        }
    }

    // My updates: every status you posted, with views, and a way to delete.
    if (myUpdatesOpen) {
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { myUpdatesOpen = false }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text(
                    "My status updates",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                mySorted.forEach { update ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { myUpdatesOpen = false; openViewer(update) }
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(48.dp).clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            val thumb = update.mediaUrl
                            if (update.kind == "image" && !thumb.isNullOrBlank()) {
                                RemoteImage(url = thumb, modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                            } else {
                                Icon(
                                    when (update.kind) {
                                        "video" -> Icons.Default.PlayArrow
                                        "voice" -> Icons.Default.Mic
                                        else -> Icons.Default.Edit
                                    },
                                    null
                                )
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                statusDisplayBody(update).takeIf { it.isNotBlank() } ?: when (update.kind) {
                                    "video" -> "Video"
                                    "image" -> "Photo"
                                    "voice" -> "Voice"
                                    else -> "Status"
                                },
                                maxLines = 1,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                statusTimeLabel(update.createdAt) + " · " + (viewCounts[update.id] ?: 0) + " views",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { viewersFor = update }) { Icon(Icons.Default.Visibility, "Viewers") }
                        IconButton(onClick = { myUpdatesOpen = false; confirmDelete = update }) { Icon(Icons.Default.Delete, "Delete") }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- Add status (full screen)
    //
    // WhatsApp-style flow: a full-screen gallery grid (camera tile + recent photos/videos)
    // is the only way in; picking a thumbnail (or the camera) goes straight to the editor.
    // The old cramped AlertDialog composer is gone entirely.
    if (addStatusOpen) {
        Dialog(onDismissRequest = { addStatusOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            StatusGalleryPicker(
                onBack = { addStatusOpen = false },
                onPickCamera = {
                    addStatusOpen = false
                    startCamera()
                },
                onPickMedia = { uri, isVideo ->
                    addStatusOpen = false
                    scope.launch {
                        val local = withContext(Dispatchers.IO) {
                            val ext = if (isVideo) "mp4" else "jpg"
                            val target = File(context.cacheDir, "status_pick_${System.currentTimeMillis()}.$ext")
                            runCatching {
                                context.contentResolver.openInputStream(uri)?.use { input ->
                                    target.outputStream().use { output -> input.copyTo(output) }
                                }
                            }
                            target.takeIf { it.exists() && it.length() > 0L }
                        }
                        if (local != null) {
                            pendingEdit = PendingStatusMedia(file = local, kind = if (isVideo) "video" else "image")
                        } else {
                            error = "That photo or video couldn't be opened."
                        }
                    }
                },
                onWriteTextStatus = {
                    addStatusOpen = false
                    textComposerOpen = true
                }
            )
        }
    }

    if (textComposerOpen) {
        Dialog(onDismissRequest = { textComposerOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            StatusTextComposerPage(
                initialText = sharedText.orEmpty(),
                api = api,
                onDismiss = { textComposerOpen = false },
                onPosted = {
                    textComposerOpen = false
                    reload++
                }
            )
        }
    }

    val editing = pendingEdit
    if (editing != null) {
        MediaEditorDialog(
            kind = editing.kind,
            file = editing.file,
            fileName = editing.file.name,
            mimeType = if (editing.kind == "video") "video/mp4" else "image/jpeg",
            statusMode = true,
            onAddMusic = { musicPicker.launch("audio/*") },
            onCancel = {
                runCatching { editing.file.delete() }
                pendingEdit = null
                statusMusicUri = null
            },
            onSend = { caption, rotation, trimStart, trimEnd, cropRect, overlays, strokes, mentionedUserIds, mentionedGroupIds ->
                pendingEdit = null
                val stickerIds = overlays.filter { it.kind == "sticker" }.mapNotNull { it.stickerRef }
                val appContext = context.applicationContext
                val source = editing.file
                val isVideo = editing.kind == "video"
                // The card appears at once with a progress bar and keeps running even if this
                // screen is closed; the status list refreshes by itself when it finishes.
                StatusUploads.start(kind = if (isVideo) "video" else "image", preview = source, cleanup = source) { onProgress ->
                    if (isVideo) {
                        postFirestoreStatus(
                            context = appContext,
                            text = caption,
                            mediaDataUrl = null,
                            mediaUri = Uri.fromFile(source),
                            mediaKind = "video",
                            fileName = source.name,
                            mentionedUserIds = mentionedUserIds,
                            mentionedGroupIds = mentionedGroupIds,
                            editedVideoFile = source,
                            trimStartMs = trimStart,
                            trimEndMs = trimEnd,
                            stickerIds = stickerIds,
                            musicUri = statusMusicUri,
                            onProgress = onProgress
                        )
                        statusMusicUri = null
                    } else {
                        val rendered = withContext(Dispatchers.IO) {
                            MediaEditor.applyPhotoEdits(source, rotation, cropRect, overlays, strokes)
                        } ?: source
                        val bytes = withContext(Dispatchers.IO) { rendered.readBytes() }
                        val dataUrl = "data:image/jpeg;base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                        if (rendered != source) runCatching { rendered.delete() }
                        postFirestoreStatus(
                            context = appContext,
                            text = caption,
                            mediaDataUrl = dataUrl,
                            mediaUri = null,
                            mediaKind = "image",
                            fileName = source.name,
                            mentionedUserIds = mentionedUserIds,
                            mentionedGroupIds = mentionedGroupIds,
                            stickerIds = stickerIds,
                            onProgress = onProgress
                        )
                    }
                }
            }
        )
    }

    val doomed = confirmDelete
    if (doomed != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete this update?") },
            text = { Text("It disappears for everyone immediately, before the 24 hours are up.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    scope.launch {
                        runCatching {
                            FirebaseBackend.db.collection("statuses").document(doomed.id).delete().await()
                        }.onSuccess { reload++ }
                    }
                }) { Text(tr("Delete"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(tr("Keep")) } }
        )
    }

    if (viewerOpen && viewerReels.isNotEmpty()) {
        StatusViewer(
            reels = viewerReels,
            startIndex = viewerStart,
            mine = viewerMine,
            viewCounts = viewCounts,
            onSeen = { id ->
                if (id !in seenIds) {
                    StatusSeen.markAll(context, listOf(id))
                    seenIds = seenIds + id
                    StatusRings.recompute(context)
                }
            },
            onDelete = { confirmDelete = it },
            onViewers = { viewersFor = it },
            onDismiss = {
                viewerOpen = false
                if (autoOpened || autoOpenedStatus) onBack()
            },
            onReply = { status -> onReply?.invoke(status) },
            onReshared = { reload++ },
            onOpenOriginal = { originalId ->
                val target = statuses.firstOrNull { it.id == originalId }?.takeIf { s -> visible.any { it.id == s.id } }
                if (target != null) {
                    openViewer(target)
                } else {
                    android.widget.Toast.makeText(
                        context,
                        "The original status is no longer available.",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
        )
    }

    // Composed after the viewer so its own window sits on top of the full-screen reel.
    viewersFor?.let { StatusViewersSheet(status = it, onDismiss = { viewersFor = null }) }

    if (statusAudienceOpen) {
        StatusAudienceSheet(
            initial = statusPrivacy,
            friends = privacyFriends,
            onDismiss = { statusAudienceOpen = false },
            onSave = { chosen, excluded ->
                statusAudienceOpen = false
                val base = statusPrivacy ?: PrivacySettings()
                val next = base.copy(status = chosen, statusExclude = excluded)
                statusPrivacy = next
                scope.launch {
                    runCatching { FirestorePrefs.savePrivacy(next) }
                        .onFailure {
                            android.widget.Toast.makeText(context, "Couldn't save that setting. Check your internet.", android.widget.Toast.LENGTH_SHORT).show()
                        }
                }
            }
        )
    }
}

@Composable
private fun StatusRow(
	    status: StatusUpdate,
	    mine: Boolean,
	    viewCount: Int,
	    onOpen: () -> Unit,
	    onDelete: () -> Unit,
	    onViewers: () -> Unit,
	    onReply: (() -> Unit)? = null
	) {
	    Row(
	        Modifier
	            .fillMaxWidth()
	            .clickable { onOpen() }
	            .padding(horizontal = 16.dp, vertical = 8.dp),
	        verticalAlignment = Alignment.Top
	    ) {
	        Avatar(name = status.userName, photo = status.avatarUrl, size = 46.dp, statusUserId = status.userId)
	        Spacer(Modifier.width(14.dp))
	        Column(Modifier.weight(1f)) {
	            Row(verticalAlignment = Alignment.CenterVertically) {
	                Text(
	                    status.userName,
	                    style = MaterialTheme.typography.bodyLarge,
	                    fontWeight = FontWeight.SemiBold,
	                    maxLines = 1,
	                    overflow = TextOverflow.Ellipsis,
	                    modifier = Modifier.weight(1f)
	                )
	                if (mine) {
	                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
	                        Icon(
	                            Icons.Default.Delete,
	                            "Delete this update",
	                            tint = MaterialTheme.colorScheme.error,
	                            modifier = Modifier.size(18.dp)
	                        )
	                    }
	                }
	            }
	            Text(
	                friendlyWhen(status.createdAt),
	                style = MaterialTheme.typography.labelSmall,
	                color = MaterialTheme.colorScheme.onSurfaceVariant
	            )
	            val displayBody = statusDisplayBody(status)
	            if (displayBody.isNotBlank()) {
	                Spacer(Modifier.height(4.dp))
	                Text(displayBody, style = MaterialTheme.typography.bodyMedium)
	            }
	            if (!status.resharedFromName.isNullOrBlank()) {
	                Spacer(Modifier.height(4.dp))
	                Text(
	                    "Reshared from ${status.resharedFromName}",
	                    style = MaterialTheme.typography.labelSmall,
	                    color = MaterialTheme.colorScheme.primary
	                )
	            }
	            if (!status.mediaUrl.isNullOrBlank() && status.kind != "voice") {
	                Spacer(Modifier.height(8.dp))
	                if (status.kind == "video") {
	                    Row(
	                        Modifier.fillMaxWidth(0.7f).height(88.dp).clip(MaterialTheme.shapes.medium)
	                            .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(14.dp),
	                        verticalAlignment = Alignment.CenterVertically
	                    ) {
	                        Icon(Icons.Default.VideoLibrary, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
	                        Spacer(Modifier.width(10.dp)); Text("Video status · tap to play", style = MaterialTheme.typography.bodyMedium)
	                    }
	                } else if (status.kind == "file") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth(0.7f)
                            .height(56.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { onOpen() }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
	                        Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
	                        Spacer(Modifier.width(10.dp))
	                        Column {
	                            Text("File status · tap to download", style = MaterialTheme.typography.bodyMedium)
	                            Text(status.body?.takeIf { it.isNotBlank() } ?: "File", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
	                        }
	                    }
	                } else {
	                    RemoteImage(
	                        url = status.mediaUrl,
	                        modifier = Modifier.fillMaxWidth(0.7f).height(190.dp).clip(MaterialTheme.shapes.medium)
	                    )
	                }
	            }
	            if (status.kind == "voice" && (status.audioBlob != null || !status.mediaUrl.isNullOrBlank())) {
	                Spacer(Modifier.height(8.dp))
	                StatusVoice(blob = status.audioBlob, url = status.mediaUrl, durationMs = status.durationMs)
	            }
            if (mine) {
                Spacer(Modifier.height(4.dp))
                Text(
                    if (viewCount > 0) "Seen by $viewCount — tap to see who" else "Not seen yet",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(enabled = viewCount > 0) { onViewers() }
                )
            } else if (onReply != null && status.userId !in PublicStatus.officialIds) {
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = onReply) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Message, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(4.dp))
                        Text(tr("Reply"), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
	        }
	    }
	}

	/** Plays a voice status from its base64 blob or, for long Premium clips, its URL. Tapping the bar seeks without pausing. */
	@Composable
	private fun StatusVoice(
	    blob: String?,
	    url: String? = null,
	    durationMs: Long,
	    onProgress: (Float) -> Unit = {},
	    onEnded: () -> Unit = {}
	) {
	    val key = blob ?: url.orEmpty()
	    var playing by remember(key) { mutableStateOf(false) }
	    var prepared by remember(key) { mutableStateOf(false) }
	    val wantPlay = remember(key) { booleanArrayOf(false) }
	    var position by remember(key) { mutableLongStateOf(0L) }
	    var total by remember(key) { mutableLongStateOf(durationMs.coerceAtLeast(0L)) }
	    val player = remember(key) { MediaPlayer() }
	    val context = LocalContext.current
	    val file = remember(key) {
	        blob?.let {
	            val bytes = android.util.Base64.decode(it, android.util.Base64.DEFAULT)
	            File(context.cacheDir, "status_${System.currentTimeMillis()}.m4a").apply { writeBytes(bytes) }
	        }
	    }
	    val progressNow = rememberUpdatedState(onProgress)
	    val endedNow = rememberUpdatedState(onEnded)
	    DisposableEffect(player) {
	        onDispose {
	            wantPlay[0] = false
	            runCatching { player.reset() }
	            runCatching { player.release() }
	            runCatching { file?.delete() }
	        }
	    }
	    LaunchedEffect(playing) {
	        while (playing) {
	            kotlinx.coroutines.delay(100)
	            runCatching {
	                if (!player.isPlaying) return@runCatching
	                position = player.currentPosition.toLong()
	                val d = player.duration.takeIf { it > 0 }?.toLong() ?: total
	                if (d > 0L) progressNow.value((position.toFloat() / d).coerceIn(0f, 1f))
	            }
	        }
	    }
	    fun seekToMs(ms: Long) {
	        val d = total
	        val target = if (d > 0L) ms.coerceIn(0L, d - 1L) else ms.coerceAtLeast(0L)
	        position = target
	        progressNow.value(if (d > 0L) (target.toFloat() / d).coerceIn(0f, 1f) else 0f)
	        // Seeking never pauses: a playing clip continues from the tapped spot.
	        if (prepared) runCatching { player.seekTo(target.toInt()) }
	    }
	    Row(
	        Modifier
	            .fillMaxWidth(0.7f)
	            .height(56.dp)
	            .clip(RoundedCornerShape(24.dp))
	            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
	            .padding(horizontal = 8.dp, vertical = 6.dp),
	        verticalAlignment = Alignment.CenterVertically
	    ) {
	        IconButton(onClick = {
	            if (playing) {
	                wantPlay[0] = false
	                runCatching { if (prepared && player.isPlaying) player.pause() }
	                playing = false
	            } else {
	                wantPlay[0] = true
	                runCatching {
	                    if (!prepared) {
	                        player.reset()
	                        player.setAudioAttributes(
	                            android.media.AudioAttributes.Builder()
	                                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
	                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
	                                .build()
	                        )
	                        player.setDataSource(file?.absolutePath ?: url.orEmpty())
	                        player.setOnPreparedListener { mp ->
	                            prepared = true
	                            val d = runCatching { mp.duration }.getOrDefault(0)
	                            if (d > 0) total = d.toLong()
	                            if (wantPlay[0]) {
	                                if (position > 0L) runCatching { mp.seekTo(position.toInt()) }
	                                runCatching { mp.start() }
	                                playing = true
	                            } else {
	                                playing = false
	                            }
	                        }
	                        player.setOnCompletionListener { mp ->
	                            wantPlay[0] = false
	                            playing = false
	                            position = 0L
	                            runCatching { mp.seekTo(0) }
	                            progressNow.value(0f)
	                            endedNow.value()
	                        }
	                        player.setOnErrorListener { _, _, _ ->
	                            wantPlay[0] = false
	                            playing = false
	                            prepared = false
	                            true
	                        }
	                        player.prepareAsync()
	                        playing = true
	                    } else {
	                        val d = player.duration.takeIf { it > 0 }?.toLong() ?: total
	                        if (position <= 0L || (d > 0L && position >= d)) {
	                            runCatching { player.seekTo(0) }
	                            position = 0L
	                        } else {
	                            runCatching { player.seekTo(position.toInt()) }
	                        }
	                        player.start()
	                        playing = true
	                    }
	                }.onFailure {
	                    wantPlay[0] = false
	                    prepared = false
	                    playing = false
	                }
	            }
	        }) {
	            Icon(
	                if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
	                if (playing) "Pause" else "Play voice status",
	                Modifier.size(26.dp),
	                tint = MaterialTheme.colorScheme.primary
	            )
	        }
	        Spacer(Modifier.width(8.dp))
	        Column(Modifier.weight(1f)) {
	            Text(
	                if (playing) "Voice · ${formatDuration(position)} / ${formatDuration(total)}" else "Voice · ${formatDuration(total)}",
	                style = MaterialTheme.typography.bodyMedium,
	                color = MaterialTheme.colorScheme.onSurface,
	                maxLines = 1
	            )
	            Spacer(Modifier.height(6.dp))
	            Box(
	                Modifier
	                    .fillMaxWidth()
	                    .height(16.dp)
	                    .pointerInput(key) {
	                        detectTapGestures { offset ->
	                            val d = total
	                            if (d > 0L) seekToMs(((offset.x / size.width.toFloat()).coerceIn(0f, 1f) * d).toLong())
	                        }
	                    },
	                contentAlignment = Alignment.Center
	            ) {
	                Box(
	                    Modifier
	                        .fillMaxWidth()
	                        .height(3.dp)
	                        .clip(RoundedCornerShape(2.dp))
	                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f))
	                ) {
	                    val frac = if (total > 0L) (position.toFloat() / total).coerceIn(0f, 1f) else 0f
	                    if (frac > 0f) {
	                        Box(
	                            Modifier
	                                .fillMaxWidth(frac)
	                                .fillMaxHeight()
	                                .background(MaterialTheme.colorScheme.primary)
	                        )
	                    }
	                }
	            }
	        }
	    }
	}

private data class StatusViewerInfo(
    val id: String,
    val name: String,
    val avatar: String?,
    val viewedAt: Long
)

/**
 * WhatsApp-style viewers sheet for my own status: starts as a small peek at the bottom so the
 * status stays visible behind it, and tapping the header expands it (tap again to shrink).
 * Tapping the dimmed area outside closes it.
 */
@Composable
private fun StatusViewersSheet(status: StatusUpdate, onDismiss: () -> Unit) {
    var viewers by remember(status.id) { mutableStateOf<List<StatusViewerInfo>>(emptyList()) }
    var loading by remember(status.id) { mutableStateOf(true) }
    var expanded by remember(status.id) { mutableStateOf(false) }
    LaunchedEffect(status.id) {
        viewers = runCatching {
            val rows = FirebaseBackend.db.collection("statuses").document(status.id)
                .collection("status_views").get().await().documents
            val ids = rows.map { it.id }.filter { it.isNotBlank() }.distinct()
            val resolved = runCatching { FirestoreChat.resolvePeers(ids) }.getOrDefault(emptyMap())
            rows.mapNotNull { v ->
                val id = v.id
                if (id.isBlank()) return@mapNotNull null
                val peer = resolved[id]
                val profile = if (peer == null) runCatching { FirebaseBackend.loadProfile(id) }.getOrNull() else null
                val name = peer?.displayName?.takeIf { it.isNotBlank() }
                    ?: profile?.name?.takeIf { it.isNotBlank() }
                    ?: "HolidayLink user"
                val avatar = peer?.avatarUrl ?: profile?.profilePic
                StatusViewerInfo(
                    id = id,
                    name = name,
                    avatar = avatar,
                    viewedAt = v.safeTimestamp("viewedAt")?.toDate()?.time
                        ?: v.safeTimestamp("viewedAt")?.seconds?.times(1000L) ?: 0L
                )
            }.sortedByDescending { it.viewedAt }
        }.getOrDefault(emptyList())
        loading = false
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val sheetFraction by animateFloatAsState(
            targetValue = if (expanded) 0.82f else 0.36f,
            animationSpec = tween(220),
            label = "viewersSheet"
        )
        Box(Modifier.fillMaxSize()) {
            // Dimmed area outside the sheet: tap to close.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(onClick = onDismiss)
            )
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(sheetFraction)
                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .navigationBarsPadding()
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { expanded = !expanded }
                        .padding(top = 10.dp, bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier
                            .width(38.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.outlineVariant)
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (loading) "Seen by..." else if (viewers.isEmpty()) "No views yet" else "Seen by ${viewers.size}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                if (expanded) "Tap to shrink" else "Tap to expand",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            if (expanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                            if (expanded) "Shrink" else "Expand",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    )
                }
                when {
                    loading -> Box(
                        Modifier.fillMaxWidth().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }

                    viewers.isEmpty() -> Box(
                        Modifier.fillMaxWidth().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Nobody has opened this update yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    else -> LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 14.dp)) {
                        items(viewers, key = { it.id }) { viewer ->
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Avatar(name = viewer.name, photo = viewer.avatar, size = 42.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        viewer.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        if (viewer.viewedAt > 0L) statusTimeLabel(java.time.Instant.ofEpochMilli(viewer.viewedAt).toString()) else "Viewed",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    Icons.Default.Visibility,
                                    null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Choose who can see my status updates. "Friends except..." reveals a friend checklist inline. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatusAudienceSheet(
    initial: PrivacySettings?,
    friends: List<User>,
    onDismiss: () -> Unit,
    onSave: (StatusAudience, List<String>) -> Unit
) {
    val base = initial ?: PrivacySettings()
    var choice by remember(initial) { mutableStateOf(base.status) }
    var excluded by remember(initial) { mutableStateOf(base.statusExclude.toSet()) }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 26.dp)) {
            Text("Who can see my status updates", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(
                "Applies to statuses you post from now on.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            StatusAudience.entries.forEach { option ->
                val selected = choice == option
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { choice = option }
                        .padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.material3.RadioButton(selected = selected, onClick = { choice = option })
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                option.label,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            )
                            if (option == StatusAudience.PUBLIC) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Default",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Text(
                            option.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (choice == StatusAudience.FRIENDS_EXCEPT) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Friends who can't see (${excluded.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(2.dp))
                if (friends.isEmpty()) {
                    Text(
                        "You have no friends to exclude yet. Start a chat first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 230.dp)) {
                        items(friends, key = { it.id }) { person ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable { excluded = if (person.id in excluded) excluded - person.id else excluded + person.id }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                androidx.compose.material3.Checkbox(
                                    checked = person.id in excluded,
                                    onCheckedChange = { checked -> excluded = if (checked) excluded + person.id else excluded - person.id }
                                )
                                Avatar(name = person.displayName, photo = person.avatarUrl, size = 34.dp)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    person.displayName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            androidx.compose.material3.Button(
                onClick = {
                    onSave(
                        choice,
                        if (choice == StatusAudience.FRIENDS_EXCEPT) excluded.toList() else base.statusExclude
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp)
            ) { Text("Done", fontWeight = FontWeight.SemiBold) }
        }
    }
}


/** Firestore statuses: same docs as the website (24h expiry, imgbb photos). */
/** Names/photos of status authors, kept for the process so a refresh does not re-read each profile. */
private val statusAuthorCache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String?>>()

/** Optional call-to-action attached to a status (e.g. official HolidayLink posts). */
private data class StatusCta(val label: String, val url: String, val kind: String)
private val statusCtaCache = java.util.concurrent.ConcurrentHashMap<String, StatusCta>()

private fun documentCta(doc: com.google.firebase.firestore.DocumentSnapshot): StatusCta? {
    val label = doc.getString("ctaLabel")?.trim().orEmpty()
    val url = doc.getString("ctaUrl")?.trim().orEmpty()
    if (label.isBlank() || url.isBlank()) return null
    val kind = doc.getString("ctaKind")?.trim()?.lowercase().takeIf {
        it in setOf("link", "open_chat", "join_group", "open_profile")
    } ?: "link"
    return StatusCta(label = label, url = url, kind = kind)
}

private suspend fun loadFirestoreStatuses(
    source: com.google.firebase.firestore.Source = com.google.firebase.firestore.Source.DEFAULT
): List<StatusUpdate> {
    val now = ServerClock.now()
    val snap = FirebaseBackend.db.collection("statuses")
        .whereGreaterThan("expiresAt", now)
        .orderBy("expiresAt", com.google.firebase.firestore.Query.Direction.DESCENDING)
        .limit(200).get(source).await()
    val docs = snap.documents.sortedByDescending {
        it.safeTimestamp("createdAt")?.toDate()?.time ?: it.safeTimestamp("expiresAt")?.toDate()?.time ?: 0L
    }
    val authors = mutableMapOf<String, Pair<String, String?>>()
    // Every author we do not know yet is looked up together (cache first), not one at a time.
    val unknownAuthors = docs.mapNotNull { it.getString("userId") }
        .filter { it.isNotBlank() && statusAuthorCache[it] == null }.distinct()
    if (unknownAuthors.isNotEmpty()) {
        runCatching { FirestoreChat.resolvePeers(unknownAuthors) }.getOrNull()?.forEach { (id, person) ->
            statusAuthorCache[id] = (person.displayName.takeIf { it.isNotBlank() } ?: "HolidayLink user") to person.avatarUrl
        }
    }
    return docs.mapNotNull { d ->
        val userId = d.getString("userId").orEmpty()
        if (userId.isBlank()) return@mapNotNull null
        val author = authors.getOrPut(userId) {
            statusAuthorCache[userId] ?: run {
                val p = runCatching { FirebaseBackend.loadProfile(userId) }.getOrNull()
                val found = (p?.name?.takeIf { it.isNotBlank() } ?: "HolidayLink user") to p?.profilePic
                if (p != null) statusAuthorCache[userId] = found
                found
            }
        }
        documentCta(d)?.let { statusCtaCache[d.id] = it } ?: statusCtaCache.remove(d.id)
        StatusUpdate(
            id = d.id,
            userId = userId,
            userName = author.first,
            avatarUrl = author.second,
            kind = d.getString("kind")?.takeIf { it in setOf("text", "image", "video", "voice", "file") }
                ?: if (d.getString("mediaUrl").isNullOrBlank() && d.getString("imageUrl").isNullOrBlank()) "text" else "image",
            body = d.getString("body") ?: d.getString("caption"),
            mediaUrl = d.getString("mediaUrl") ?: d.getString("imageUrl"),
            audioBlob = d.getString("audioBlob"),
            durationMs = d.getLong("durationMs") ?: 0L,
            mentions = (d.get("mentions") as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
            mentionUserIds = (d.get("mentionUserIds") as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
            mentionHandles = (d.get("mentionHandles") as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
            mentionGroupIds = (d.get("mentionGroupIds") as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
            mentionGroupNames = (d.get("mentionGroupNames") as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
            stickerIds = (d.get("stickerIds") as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
            musicUrl = d.getString("musicUrl"),
            // Official posts are public; older statuses without an audience stay friends-only.
            audience = d.getString("audience")
                ?: if (d.getBoolean("official") == true || userId in PublicStatus.officialIds) "public" else "contacts",
            excludedUserIds = (d.get("excludedUserIds") as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
            resharedFromUid = d.getString("resharedFromUid"),
            resharedFromName = d.getString("resharedFromName"),
            resharedFromStatusId = d.getString("resharedFromStatusId"),
            createdAt = (d.safeTimestamp("createdAt")?.toDate()?.toInstant()?.toString()).orEmpty(),
            viewerCount = 0,
            seenByMe = false
        )
    }
}

/** Post text/photo/video/file/voice status with 24-hour expiry. */
internal suspend fun postFirestoreStatus(
    context: android.content.Context,
    text: String,
    mediaDataUrl: String?,
    mediaUri: Uri?,
    mediaKind: String,
    fileName: String,
    voiceDurationMs: Long = 0L,
    /** Long (Premium) voice clip that gets uploaded instead of stored as a document blob. */
    voiceFile: File? = null,
    mentionedUserIds: Map<String, String> = emptyMap(),
    mentionedGroupIds: Map<String, String> = emptyMap(),
    editedVideoFile: File? = null,
    trimStartMs: Long = 0L,
    trimEndMs: Long = 0L,
    stickerIds: List<String> = emptyList(),
    musicUri: Uri? = null,
    /** 0..100 while the picture/video is uploading, so the UI can draw a progress bar. */
    onProgress: (Int) -> Unit = {}
) {
    val uid = FirebaseBackend.uid ?: throw ApiException("Sign in again first.")
    var mediaUrl: String? = null
    var audioBlob: String? = null
    var durationMs: Long = 0
    var finalText = text
    // Voice note: the base64 blob lives on the document, plays offline, no mediaUrl.
    if (mediaKind == "voice" && mediaDataUrl != null) {
        audioBlob = mediaDataUrl
        durationMs = voiceDurationMs
    } else if (mediaKind == "voice" && voiceFile != null) {
        // A clip longer than a minute (Premium) would blow past the 1 MiB document limit as
        // base64, so it is uploaded and streamed from its URL instead.
        durationMs = voiceDurationMs
        mediaUrl = runCatching {
            Cloudinary.uploadFile(context, voiceFile, voiceFile.name, "audio/mp4", onProgress)
        }.getOrElse { first ->
            runCatching {
                val ref = FirebaseStorage.getInstance().reference
                    .child("statuses/$uid/voice_${System.currentTimeMillis()}.m4a")
                ref.putFile(Uri.fromFile(voiceFile)).await()
                ref.downloadUrl.await().toString()
            }.getOrElse {
                throw (first as? ApiException)
                    ?: ApiException("The voice status couldn't be uploaded. Check your internet and try again.")
            }
        }
    } else if (mediaKind == "file" && mediaUri != null) {
        val file = MediaPicker.inspect(context, mediaUri)
        if (file.sizeBytes > MediaPicker.attachmentLimitBytes()) throw ApiException("That file is too large (max ${MediaPicker.attachmentLimitLabel()}).")
        val bytes = context.contentResolver.openInputStream(mediaUri)?.use { it.readBytes() }
            ?: throw ApiException("That file couldn't be read.")
        val name = fileName.ifBlank { file.name ?: "File" }
        val mime = file.mimeType.ifBlank { "application/octet-stream" }
        mediaUrl = runCatching { Cloudinary.upload(context, bytes, name, mime) }
            .getOrElse {
                val ref = FirebaseStorage.getInstance().reference
                    .child("statuses/$uid/${System.currentTimeMillis()}")
                ref.putBytes(bytes).await()
                ref.downloadUrl.await().toString()
            }
        if (finalText.isBlank()) finalText = name
    } else if (mediaKind == "video" && mediaUri != null) {
        // When the caller already has a local file (editedVideoFile — e.g. the gallery-grid
        // "Add status" flow, which copies the picked video to cacheDir before editing), reading
        // size/name through the content resolver is unreliable for a file:// URI and is also
        // redundant: inspect the file directly instead of round-tripping through MediaPicker.
        val pickedName: String?
        val pickedSizeBytes: Long
        if (editedVideoFile != null) {
            pickedName = editedVideoFile.name
            pickedSizeBytes = editedVideoFile.length()
        } else {
            val picked = MediaPicker.inspect(context, mediaUri)
            pickedName = picked.name
            pickedSizeBytes = picked.sizeBytes
        }
        if (pickedSizeBytes > 30L * 1024 * 1024) throw ApiException("Status videos must be 30 MB or smaller.")
        val source = editedVideoFile ?: withContext(Dispatchers.IO) {
            File(context.cacheDir, "status_source_${System.currentTimeMillis()}.mp4").also { target ->
                context.contentResolver.openInputStream(mediaUri)?.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
            }
        }
        val uploadFile = if (trimEndMs > trimStartMs && (trimStartMs > 0L || trimEndMs < MediaEditor.videoDurationMs(source))) {
            val trimmed = File(context.cacheDir, "status_trim_${System.currentTimeMillis()}.mp4")
            MediaEditor.trimVideo(context, source, trimStartMs, trimEndMs, trimmed)
                ?: throw ApiException("This video format couldn't be trimmed. Try another video.")
        } else source
        if (uploadFile.length() > 30L * 1024 * 1024) throw ApiException("Edited status videos must be 30 MB or smaller.")
        val bytes = withContext(Dispatchers.IO) { uploadFile.readBytes() }
        val name = pickedName ?: "status.mp4"
        val mime = "video/mp4"
        mediaUrl = runCatching { Cloudinary.upload(context, bytes, name, mime, onProgress) }
            .getOrElse { first ->
                // The server/Cloudinary route failed: try Firebase Storage, and if that fails
                // too say so plainly instead of posting a status without its video.
                runCatching {
                    val ref = FirebaseStorage.getInstance().reference
                        .child("statuses/$uid/${System.currentTimeMillis()}.mp4")
                    ref.putFile(Uri.fromFile(uploadFile)).addOnProgressListener { task ->
                        val total = task.totalByteCount
                        if (total > 0) onProgress(((task.bytesTransferred * 100) / total).toInt())
                    }.await()
                    ref.downloadUrl.await().toString()
                }.getOrElse {
                    throw (first as? ApiException)
                        ?: ApiException("The video couldn't be uploaded. Check your internet and try again.")
                }
            }
        if (uploadFile != source) runCatching { uploadFile.delete() }
        if (editedVideoFile == null) runCatching { source.delete() }
    }
    if (!mediaDataUrl.isNullOrBlank() && mediaDataUrl.startsWith("data:") && mediaKind != "voice") {
        val base64 = mediaDataUrl.substringAfter(",", "")
        if (base64.isBlank()) throw ApiException("That photo couldn't be read.")
        val bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
        mediaUrl = Imgbb.uploadJpeg(bytes, onProgress)
    }
    var musicUrl: String? = null
    if (musicUri != null) {
        val musicInfo = MediaPicker.inspect(context, musicUri)
        if (musicInfo.sizeBytes > 20L * 1024 * 1024) throw ApiException("Status music must be 20 MB or smaller.")
        val ref = FirebaseStorage.getInstance().reference.child("statuses/$uid/music_${System.currentTimeMillis()}")
        ref.putFile(musicUri).await()
        musicUrl = ref.downloadUrl.await().toString()
    }
    val now = ServerClock.now()
    // @usernames mentioned in the body are stored so viewers can tap them.
    val mentions = org.holidaylink.app.net.StatusMentionParser.handles(finalText)
    // Anyone typed as @name (in a text status OR a photo/video caption) is looked up by
    // username, so mentioning works the same everywhere and not only through the picker.
    val allMentionIds: Map<String, String> = run {
        val result = LinkedHashMap<String, String>(mentionedUserIds)
        val known = result.values.map { it.lowercase() }.toSet()
        mentions.filter { it.lowercase() !in known }.take(10).forEach { handle ->
            val found = runCatching {
                val users = FirebaseBackend.db.collection("users")
                users.whereEqualTo("username", handle).limit(1).get().await().documents.firstOrNull()
                    ?: users.whereEqualTo("username", handle.lowercase()).limit(1).get().await().documents.firstOrNull()
            }.getOrNull()
            if (found != null && found.id != uid) result[found.id] = handle
        }
        result
    }
    val allGroupMentions: Map<String, String> = LinkedHashMap(mentionedGroupIds)
    // The audience is captured on the update itself so every viewer can enforce it.
    val privacy = runCatching { FirestorePrefs.loadPrivacy() }.getOrNull() ?: PrivacySettings()
    val audience = privacy.status
    val excludedIds = if (audience == StatusAudience.FRIENDS_EXCEPT) privacy.statusExclude else emptyList()
    val statusRef = FirebaseBackend.db.collection("statuses").document()
    statusRef.set(
        mapOf(
            "userId" to uid,
            "kind" to when {
                mediaKind == "voice" -> "voice"
                mediaKind == "file" -> "file"
                mediaUrl == null -> "text"
                mediaKind == "video" -> "video"
                else -> "image"
            },
            "body" to finalText,
            "mediaUrl" to mediaUrl,
            "audioBlob" to audioBlob,
            "durationMs" to durationMs,
            "mentions" to mentions,
            "mentionUserIds" to allMentionIds.keys.toList(),
            "mentionHandles" to allMentionIds.values.toList(),
            "mentionGroupIds" to allGroupMentions.keys.toList(),
            "mentionGroupNames" to allGroupMentions.values.toList(),
            "stickerIds" to stickerIds,
            "musicUrl" to musicUrl,
            "audience" to audience.wire,
            "excludedUserIds" to excludedIds,
            "createdAt" to now,
            "expiresAt" to com.google.firebase.Timestamp(now.seconds + 24 * 3600, 0)
        )
    ).await()

    // Deliver each mention into the recipient's direct chat and notification inbox.
    val senderName = FirebaseBackend.loadProfile(uid)?.name?.ifBlank { "Someone" } ?: "Someone"
    val notified = HashSet<String>()
    allMentionIds.forEach { (recipientId, handle) ->
        if (recipientId == uid || !notified.add(recipientId)) return@forEach
        runCatching {
            val chatId = FirestoreChat.startDirect(recipientId)
            val messageId = FirestoreChat.send(
                chatId = chatId,
                text = "$senderName mentioned you in their status: ${finalText.take(180).ifBlank { "(photo/video status)" }}",
                kind = "text",
                replyToId = statusRef.id,
                replyToBody = finalText.take(120).ifBlank { "Photo or video status" },
                replyToName = "Status mention"
            )
            FirebaseBackend.db.collection("chats").document(chatId)
                .collection("messages").document(messageId)
                .update("statusId", statusRef.id, "statusMention", true, "mentionedUsername", handle).await()
            FirebaseBackend.db.collection("notifications").add(
                mapOf(
                    "userId" to recipientId,
                    "type" to "status_mention",
                    "title" to "You were mentioned",
                    "message" to "$senderName mentioned you in a status",
                    "read" to false,
                    "timestamp" to now,
                    "conversationId" to chatId,
                    "senderId" to uid,
                    "data" to mapOf("statusId" to statusRef.id, "conversationId" to chatId, "senderId" to uid)
                )
            ).await()
        }
    }

    // Group mentions: notify group members (and post a chat message in the group).
    allGroupMentions.forEach { (groupChatId, groupName) ->
        runCatching {
            val chatDoc = FirebaseBackend.db.collection("chats").document(groupChatId).get().await()
            val members = ((chatDoc.get("members") as? List<*>) ?: (chatDoc.get("users") as? List<*>))
                ?.mapNotNull { it as? String }.orEmpty()
            // Post one mention message in the group chat so it's visible in context.
            runCatching {
                val msgId = FirestoreChat.send(
                    chatId = groupChatId,
                    text = "$senderName mentioned this group in their status: ${finalText.take(160).ifBlank { "(photo/video status)" }}",
                    kind = "text",
                    replyToId = statusRef.id,
                    replyToBody = finalText.take(120).ifBlank { "Photo or video status" },
                    replyToName = "Status mention"
                )
                FirebaseBackend.db.collection("chats").document(groupChatId)
                    .collection("messages").document(msgId)
                    .update("statusId", statusRef.id, "statusMention", true, "mentionedGroup", groupName).await()
            }
            // Notify members (except sender). Limit to avoid huge fanout.
            members.filter { it.isNotBlank() && it != uid && notified.add(it) }.take(200).forEach { memberId ->
                runCatching {
                    FirebaseBackend.db.collection("notifications").add(
                        mapOf(
                            "userId" to memberId,
                            "type" to "status_mention",
                            "title" to "Group mentioned in a status",
                            "message" to "$senderName mentioned ${groupName.ifBlank { "a group" }} in a status",
                            "read" to false,
                            "timestamp" to now,
                            "conversationId" to groupChatId,
                            "senderId" to uid,
                            "data" to mapOf("statusId" to statusRef.id, "conversationId" to groupChatId, "senderId" to uid, "isGroup" to true)
                        )
                    ).await()
                }
            }
        }
    }
}

/** Posts a fresh 24-hour copy of someone else's update with visible attribution. */
internal suspend fun reshareFirestoreStatus(
    original: StatusUpdate
): String {
    val uid = FirebaseBackend.uid ?: throw ApiException("Sign in again first.")
    val now = ServerClock.now()
    val privacy = runCatching { FirestorePrefs.loadPrivacy() }.getOrNull() ?: PrivacySettings()
    val audience = privacy.status
    val excludedIds = if (audience == StatusAudience.FRIENDS_EXCEPT) privacy.statusExclude else emptyList()
    val body = statusDisplayBody(original)
    val statusRef = FirebaseBackend.db.collection("statuses").document()
    statusRef.set(
        mapOf(
            "userId" to uid,
            "kind" to original.kind,
            "body" to body,
            "mediaUrl" to original.mediaUrl,
            "audioBlob" to original.audioBlob,
            "durationMs" to original.durationMs,
            "mentions" to emptyList<String>(),
            "mentionUserIds" to emptyList<String>(),
            "mentionHandles" to emptyList<String>(),
            "mentionGroupIds" to emptyList<String>(),
            "mentionGroupNames" to emptyList<String>(),
            "stickerIds" to original.stickerIds,
            "musicUrl" to original.musicUrl,
            "audience" to audience.wire,
            "excludedUserIds" to excludedIds,
            "resharedFromUid" to original.userId,
            "resharedFromName" to original.userName,
            "resharedFromStatusId" to original.id,
            "createdAt" to now,
            "expiresAt" to com.google.firebase.Timestamp(now.seconds + 24 * 3600, 0)
        )
    ).await()
    return statusRef.id
}

/** Horizontal strip of people who have a status, shown above the list. */
@Composable
private fun StatusReel(
    statuses: List<StatusUpdate>,
    currentUserId: String?,
    selectedId: String?,
    seenIds: Set<String>,
    onPick: (StatusUpdate) -> Unit
) {
    val grouped = remember(statuses, currentUserId) {
        statuses
            .sortedWith(
                compareByDescending<StatusUpdate> { it.userId == currentUserId }
                    .thenByDescending { it.createdAt }
            )
            .distinctBy { it.userId }
    }
    // A person counts as "unseen" while any of their updates has not been watched yet.
    val unseenUsers = remember(statuses, seenIds, currentUserId) {
        statuses.filter { it.id !in seenIds && it.userId != currentUserId }
            .mapTo(HashSet()) { it.userId }
    }
    if (grouped.isEmpty()) return

    LazyRow(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(grouped, key = { it.userId }) { latest ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(66.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onPick(latest) }
                    .padding(vertical = 4.dp)
            ) {
                Box(
                    Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                        // Bright ring = something not watched yet, faded ring = already seen,
                        // thicker ring = the person currently being viewed.
                        .then(
                            when {
                                selectedId == latest.userId -> Modifier.border(
                                    2.5.dp,
                                    MaterialTheme.colorScheme.primary,
                                    CircleShape
                                )
                                latest.userId in unseenUsers -> Modifier.border(
                                    2.dp,
                                    MaterialTheme.colorScheme.primary,
                                    CircleShape
                                )
                                else -> Modifier.border(
                                    2.dp,
                                    MaterialTheme.colorScheme.outlineVariant,
                                    CircleShape
                                )
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Avatar(name = latest.userName, photo = latest.avatarUrl, size = 54.dp)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    latest.userName.substringBefore(' '),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun statusDisplayBody(status: StatusUpdate): String {
    var body = status.body.orEmpty()
    // Mentions are never shown on the status; older versions left raw @handles in the body.
    val tokens = (status.mentionHandles + status.mentions).filter { it.isNotBlank() }.distinct()
    tokens.forEach { h ->
        body = body.replace(Regex("(^|\\s)@" + Regex.escape(h) + "(?=\\s|$)", RegexOption.IGNORE_CASE), " ")
    }
    return body.replace(Regex("\\s{2,}"), " ").trim()
}

// ------------------------------------------------------------------ full-screen reel

/**
 * WhatsApp-style status viewer: full-screen portrait, segmented progress bars, auto-advance
 * (tap right / tap left to step, hold to pause), header with avatar + time, delete for your
 * own updates and a "Seen by" footer.
 */
@Composable
private fun StatusViewer(
    /** One reel per person, in play order; the first reel is the person who was tapped. */
    reels: List<List<StatusUpdate>>,
    startIndex: Int,
    mine: Boolean,
    viewCounts: Map<String, Int>,
    onSeen: (String) -> Unit,
    onDelete: (StatusUpdate) -> Unit,
    onViewers: (StatusUpdate) -> Unit,
    onDismiss: () -> Unit,
    onReply: ((StatusUpdate) -> Unit)? = null,
    onReshared: () -> Unit = {},
    onOpenOriginal: (String) -> Unit = {}
) {
    var reelIndex by remember(reels) { mutableIntStateOf(0) }
    var index by remember(reels) {
        mutableIntStateOf(startIndex.coerceIn(0, reels.firstOrNull()?.lastIndex ?: 0))
    }
    var progress by remember { mutableFloatStateOf(0f) }
    var paused by remember { mutableStateOf(false) }
    var videoPlayer by remember { mutableStateOf<VideoView?>(null) }
    val updates = reels[reelIndex.coerceIn(0, reels.lastIndex)]
    val current = updates[index.coerceIn(0, updates.lastIndex)]
    var shareOpen by remember(current.id) { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Status videos are kept on the phone once watched, so replaying one offline still works.
    var videoFile by remember(current.id) {
        mutableStateOf(
            current.mediaUrl
                ?.takeIf { current.kind == "video" && it.isNotBlank() }
                ?.let { MediaCache.cached(context, it, "mp4") }
        )
    }
    var videoFailed by remember(current.id) { mutableStateOf(false) }

    LaunchedEffect(current.id) {
        onSeen(current.id)
    }

    LaunchedEffect(current.id) {
        val url = current.mediaUrl
        if (current.kind != "video" || url.isNullOrBlank() || videoFile != null) return@LaunchedEffect
        // Playback streams from the URL; this copy is what makes it available offline later.
        MediaCache.fetch(context, url, "mp4")?.let { videoFile = it }
    }

    fun stepForward() {
        if (index < updates.lastIndex) {
            index++
            progress = 0f
        } else if (reelIndex < reels.lastIndex) {
            // This person's reel is done: continue straight into the next person's statuses.
            reelIndex++
            index = 0
            progress = 0f
        } else {
            onDismiss()
        }
    }

    LaunchedEffect(reelIndex, index, paused, shareOpen, current.kind, videoFailed) {
        if (paused || shareOpen) {
            videoPlayer?.pause()
            return@LaunchedEffect
        }
        if (current.kind == "video") {
            // Video status progress follows actual playback; do not skip a video after the
            // five-second image timer. VideoView's completion callback advances the reel.
            if (videoFailed) return@LaunchedEffect
            while (true) {
                kotlinx.coroutines.delay(80)
                val player = videoPlayer ?: continue
                val duration = player.duration
                if (duration > 0) progress = (player.currentPosition.toFloat() / duration).coerceIn(0f, 1f)
            }
        } else if (current.kind == "voice" && (current.audioBlob != null || !current.mediaUrl.isNullOrBlank())) {
            // Voice status progress follows the clip itself; it waits for the listener and
            // advances when playback finishes, instead of skipping after five seconds.
            return@LaunchedEffect
        } else {
            while (progress < 1f) {
                kotlinx.coroutines.delay(80)
                progress = (progress + 0.016f).coerceAtMost(1f)
            }
            stepForward()
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (!current.mediaUrl.isNullOrBlank() && current.kind == "video") {
                key(current.id) {
                    AndroidView(
                        factory = { ctx -> VideoView(ctx).apply {
                            videoPlayer = this
                            val local = videoFile
                            if (local != null) setVideoPath(local.absolutePath)
                            else setVideoURI(Uri.parse(current.mediaUrl))
                            setOnPreparedListener { if (paused) pause() else start() }
                            setOnCompletionListener { stepForward() }
                            // Streaming can fail with no connection; keep the reel usable.
                            setOnErrorListener { _, _, _ -> videoFailed = true; true }
                        } },
                        modifier = Modifier.fillMaxSize()
                    )
                    if (videoFailed) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "This video isn't available offline yet.",
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(32.dp)
                            )
                        }
                    }
                }
            } else if (!current.mediaUrl.isNullOrBlank() && current.kind == "file") {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Description, null, Modifier.size(48.dp), tint = Color.White.copy(alpha = 0.8f))
                        Spacer(Modifier.height(10.dp))
                        Text("File status · tap to download", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(10.dp))
                        IconButton(onClick = {
                            current.mediaUrl?.let { url ->
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }
                            }
                        }) {
                            Icon(Icons.Default.FileDownload, null, Modifier.size(32.dp), tint = Color.White)
                        }
                    }
                }
            } else if (!current.mediaUrl.isNullOrBlank() && current.kind != "voice") {
                RemoteImage(url = current.mediaUrl, modifier = Modifier.fillMaxSize())
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(statusGradientColor(index), statusGradientColor(index + 2))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val displayBody = statusDisplayBody(current)
                        if (displayBody.isNotBlank()) {
                            Text(
                                linkify(displayBody, Color(0xFF8CD7FF)),
                                color = Color.White,
                                style = MaterialTheme.typography.headlineSmall,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(36.dp).widthIn(max = 280.dp)
                            )
                        }
                        if (displayBody.contains("http://", ignoreCase = true) || displayBody.contains("https://", ignoreCase = true)) {
                            Box(Modifier.padding(horizontal = 20.dp).widthIn(max = 320.dp)) {
                                LinkPreviewCard(displayBody)
                            }
                        }
                        val textCta = statusCtaCache[current.id]
                        if (textCta != null) {
                            Spacer(Modifier.height(12.dp))
                            StatusCtaButton(cta = textCta)
                        }
                    }
                }
            }

            if (current.stickerIds.isNotEmpty()) {
                Column(
                    Modifier.align(Alignment.Center).padding(horizontal = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    current.stickerIds.take(4).forEach { stickerId ->
                        run { val ref = statusStickerRef(stickerId); AnimatedSticker(url = ref, assetPath = stickerAssetPath(ref), size = 104.dp) }
                    }
                }
            }

            // Tap right two-thirds = next, left third = back; press and hold = pause.
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(reelIndex, index) {
                        detectTapGestures(
                            onPress = {
                                paused = true
                                tryAwaitRelease()
                                paused = false
                            },
                            onTap = { offset ->
                                if (offset.x < size.width * 0.3f) {
                                    if (index > 0) {
                                        index--
                                    } else if (reelIndex > 0) {
                                        reelIndex--
                                        index = reels[reelIndex].lastIndex.coerceAtLeast(0)
                                    }
                                    progress = 0f
                                } else {
                                    stepForward()
                                }
                            }
                        )
                    }
            )

            // Voice statuses are drawn above the tap layer so the play button and seek bar
            // receive taps instead of the overlay underneath.
            val voiceBlob = current.audioBlob
            if (current.kind == "voice" && (voiceBlob != null || !current.mediaUrl.isNullOrBlank())) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    key(current.id) {
                        StatusVoice(
                            blob = voiceBlob,
                            url = current.mediaUrl,
                            durationMs = current.durationMs,
                            onProgress = { fraction -> progress = fraction },
                            onEnded = { stepForward() }
                        )
                    }
                }
            }

            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    updates.forEachIndexed { i, _ ->
                        val frac = when {
                            i < index -> 1f
                            i == index -> progress
                            else -> 0f
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color.White.copy(alpha = 0.35f))
                        ) {
                            if (frac > 0f) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(frac)
                                        .fillMaxHeight()
                                        .background(Color.White)
                                )
                            }
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            "Back",
                            tint = Color.White
                        )
                    }
                    Avatar(name = current.userName, photo = current.avatarUrl, size = 36.dp)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            current.userName,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            friendlyWhen(current.createdAt),
                            color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    if (mine) {
                        IconButton(onClick = { onDelete(current) }) {
                            Icon(Icons.Default.Delete, "Delete", tint = Color.White)
                        }
                    }
                    IconButton(onClick = { shareOpen = true }) {
                        Icon(Icons.Default.Share, "Share status", tint = Color.White)
                    }
                }

                if (!current.resharedFromName.isNullOrBlank()) {
                    Row(
                        Modifier
                            .padding(start = 16.dp, top = 2.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.45f))
                            .clickable(enabled = !current.resharedFromStatusId.isNullOrBlank()) {
                                current.resharedFromStatusId?.let(onOpenOriginal)
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Share, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Reshared from ${current.resharedFromName}",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                val caption = statusDisplayBody(current)
                if (!current.mediaUrl.isNullOrBlank() && caption.isNotBlank()) {
                    Text(
                        linkify(caption, Color(0xFF8CD7FF)),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                    )
                }
                // For media/voice/file statuses show preview+CTA here (text-only statuses render them in the centered block).
                val isTextOnlyStatus = current.mediaUrl.isNullOrBlank() && !(current.kind == "voice" && current.audioBlob != null)
                if (!isTextOnlyStatus) {
                    if (caption.isNotBlank() && (caption.contains("http://", true) || caption.contains("https://", true))) {
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            LinkPreviewCard(caption)
                        }
                    }
                    val currentCta = statusCtaCache[current.id]
                    if (currentCta != null) {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), contentAlignment = Alignment.CenterStart) {
                            StatusCtaButton(cta = currentCta)
                        }
                    }
                }

                current.musicUrl?.let { url ->
                    StatusMusicControl(url = url)
                }

                if (mine) {
                    val count = viewCounts[current.id] ?: 0
                    // How many people liked this status (the heart on their side).
                    val likes by produceState(0, current.id) {
                        value = runCatching {
                            FirebaseBackend.db.collection("statuses").document(current.id)
                                .collection("status_reactions").whereEqualTo("emoji", "❤️")
                                .get().await().size()
                        }.getOrDefault(0)
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.5f))
                                .clickable { onViewers(current) }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Visibility,
                                null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (count > 0) "Seen by $count" else "No views yet",
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (likes > 0) {
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.5f))
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "❤ $likes",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                } else if (onReply != null && current.userId !in PublicStatus.officialIds) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf("❤️", "😂", "😮", "😢", "🙏", "🔥").forEach { reaction ->
                            TextButton(onClick = {
                                val uid = FirebaseBackend.uid.orEmpty()
                                if (uid.isNotBlank()) {
                                    scope.launch {
                                        runCatching {
                                            FirebaseBackend.db.collection("statuses").document(current.id)
                                                .collection("status_reactions").document(uid)
                                                .set(mapOf("userId" to uid, "emoji" to reaction, "createdAt" to ServerClock.now())).await()
                                            val chatId = FirestoreChat.startDirect(current.userId)
                                            FirestoreChat.send(
                                                chatId = chatId,
                                                text = "Reacted $reaction to your status",
                                                kind = "text",
                                                replyToId = current.id,
                                                replyToBody = current.body?.take(100) ?: "Photo or video status",
                                                replyToName = "Status reaction"
                                            )
                                            FirebaseBackend.db.collection("notifications").add(
                                                mapOf("userId" to current.userId, "type" to "status_reaction", "title" to "Status reaction", "message" to "Someone reacted $reaction to your status", "read" to false, "timestamp" to ServerClock.now(), "conversationId" to chatId, "senderId" to uid, "data" to mapOf("statusId" to current.id, "conversationId" to chatId, "senderId" to uid))
                                            ).await()
                                        }
                                    }
                                }
                            }) { Text(reaction, fontSize = 21.sp) }
                        }
                    }
                    // A real reply box, like WhatsApp: type, send, and it lands in your chat with
                    // this person quoting the status. The status pauses while you type.
                    var replyText by remember(current.id) { mutableStateOf("") }
                    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Like button, on the LEFT of the reply box.
                        var liked by remember(current.id) { mutableStateOf(false) }
                        LaunchedEffect(current.id) {
                            val me = FirebaseBackend.uid ?: return@LaunchedEffect
                            liked = runCatching {
                                FirebaseBackend.db.collection("statuses").document(current.id)
                                    .collection("status_reactions").document(me).get().await()
                                    .getString("emoji") == "❤️"
                            }.getOrDefault(false)
                        }
                        IconButton(
                            onClick = {
                                val me = FirebaseBackend.uid.orEmpty()
                                if (me.isBlank()) return@IconButton
                                val nowLiked = !liked
                                liked = nowLiked
                                scope.launch {
                                    runCatching {
                                        val ref = FirebaseBackend.db.collection("statuses").document(current.id)
                                            .collection("status_reactions").document(me)
                                        if (nowLiked) {
                                            ref.set(mapOf("userId" to me, "emoji" to "❤️", "createdAt" to ServerClock.now())).await()
                                            val chatId = FirestoreChat.startDirect(current.userId)
                                            FirestoreChat.send(
                                                chatId = chatId,
                                                text = "Liked your status ❤️",
                                                kind = "text",
                                                replyToId = current.id,
                                                replyToBody = current.body?.take(100) ?: "Photo or video status",
                                                replyToName = "Status like"
                                            )
                                            FirebaseBackend.db.collection("notifications").add(
                                                mapOf(
                                                    "userId" to current.userId, "type" to "status_reaction",
                                                    "title" to "Status liked", "message" to "Someone liked your status",
                                                    "read" to false, "timestamp" to ServerClock.now(),
                                                    "conversationId" to chatId, "senderId" to me,
                                                    "data" to mapOf("statusId" to current.id, "conversationId" to chatId, "senderId" to me)
                                                )
                                            ).await()
                                        } else {
                                            ref.delete().await()
                                        }
                                    }.onFailure { liked = !nowLiked }
                                }
                            }
                        ) {
                            Icon(
                                if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                if (liked) "Unlike" else "Like",
                                tint = if (liked) Color(0xFFFF4D6D) else Color.White
                            )
                        }
                        androidx.compose.material3.OutlinedTextField(
                            value = replyText,
                            onValueChange = { replyText = it },
                            modifier = Modifier.weight(1f).onFocusChanged { paused = it.isFocused },
                            placeholder = { Text("Reply to ${current.userName}…", color = Color.White.copy(alpha = 0.65f)) },
                            singleLine = true,
                            shape = RoundedCornerShape(28.dp),
                            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Color.White,
                                unfocusedBorderColor = Color.White.copy(alpha = 0.55f),
                                cursorColor = Color.White,
                                focusedContainerColor = Color.Black.copy(alpha = 0.35f),
                                unfocusedContainerColor = Color.Black.copy(alpha = 0.35f)
                            )
                        )
                        IconButton(
                            enabled = replyText.isNotBlank(),
                            onClick = {
                                val text = replyText.trim()
                                if (text.isEmpty()) return@IconButton
                                replyText = ""
                                focusManager.clearFocus()
                                scope.launch {
                                    runCatching {
                                        val chatId = FirestoreChat.startDirect(current.userId)
                                        FirestoreChat.send(
                                            chatId = chatId,
                                            text = text,
                                            kind = "text",
                                            replyToId = current.id,
                                            replyToBody = current.body?.take(100) ?: "Photo or video status",
                                            replyToName = "Status reply"
                                        )
                                    }.onSuccess {
                                        android.widget.Toast.makeText(context, "Reply sent", android.widget.Toast.LENGTH_SHORT).show()
                                    }.onFailure {
                                        android.widget.Toast.makeText(context, "Couldn't send the reply", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                "Send reply",
                                tint = if (replyText.isBlank()) Color.White.copy(alpha = 0.4f) else Color.White
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.height(22.dp))
                }
            }
        }
    }

    if (shareOpen) {
        StatusShareSheet(
            status = current,
            canReshare = !mine && current.userId !in PublicStatus.officialIds,
            onDismiss = { shareOpen = false },
            onReshare = {
                shareOpen = false
                scope.launch {
                    runCatching { reshareFirestoreStatus(current) }
                        .onSuccess {
                            android.widget.Toast.makeText(context, "Reshared to your status", android.widget.Toast.LENGTH_SHORT).show()
                            onReshared()
                        }
                        .onFailure {
                            android.widget.Toast.makeText(context, "Couldn't reshare that status", android.widget.Toast.LENGTH_SHORT).show()
                        }
                }
            },
            onSendToChat = { chatId ->
                shareOpen = false
                scope.launch {
                    runCatching {
                        FirestoreChat.send(
                            chatId = chatId,
                            text = "Shared a status",
                            kind = "text",
                            replyToId = current.id,
                            replyToBody = statusDisplayBody(current).take(100).ifBlank { "Photo or video status" },
                            replyToName = "Shared status"
                        )
                    }.onSuccess {
                        android.widget.Toast.makeText(context, "Sent in chat", android.widget.Toast.LENGTH_SHORT).show()
                    }.onFailure {
                        android.widget.Toast.makeText(context, "Couldn't send that status", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    }
}

private data class StatusShareChat(
    val id: String,
    val title: String,
    val isGroup: Boolean,
    val avatar: String?
)

@Composable
private fun StatusShareSheet(
    status: StatusUpdate,
    canReshare: Boolean,
    onDismiss: () -> Unit,
    onReshare: () -> Unit,
    onSendToChat: (String) -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val uid = FirebaseBackend.uid.orEmpty()
    var chats by remember(status.id) { mutableStateOf<List<StatusShareChat>>(emptyList()) }
    var loadingChats by remember(status.id) { mutableStateOf(true) }
    LaunchedEffect(uid, status.id) {
        if (uid.isBlank()) {
            loadingChats = false
            return@LaunchedEffect
        }
        chats = runCatching {
            val rows = FirestoreChat.chatsFlow(uid).first()
            val directIds = rows.filter { !it.isGroup }.mapNotNull { it.peerId }.distinct()
            val peers = runCatching { FirestoreChat.resolvePeers(directIds) }.getOrDefault(emptyMap())
            rows.mapNotNull { row ->
                if (row.isGroup) {
                    StatusShareChat(row.id, row.title.ifBlank { "Group" }, true, row.photo)
                } else {
                    row.peerId?.let { pid ->
                        val p = peers[pid]
                        StatusShareChat(
                            id = row.id,
                            title = p?.displayName?.takeIf { it.isNotBlank() } ?: "HolidayLink user",
                            isGroup = false,
                            avatar = p?.avatarUrl
                        )
                    }
                }
            }.distinctBy { it.id }.take(30)
        }.getOrDefault(emptyList())
        loadingChats = false
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(onClick = onDismiss)
            )
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .heightIn(max = 580.dp)
                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .background(scheme.surface)
                    .navigationBarsPadding()
            ) {
                Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .width(38.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(scheme.outlineVariant)
                    )
                }
                Text(
                    "Share status",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 12.dp)
                ) {
                    if (canReshare) {
                        StatusShareAction(
                            title = "Reshare to my status",
                            subtitle = "Posts it for 24 hours with \"Reshared from ${status.userName}\"",
                            icon = Icons.Default.Share,
                            onClick = onReshare
                        )
                    }
                    StatusShareAction(
                        title = "Share outside HolidayLink",
                        subtitle = "Send the caption or media link to another app",
                        icon = Icons.Default.Share,
                        onClick = {
                            val body = statusDisplayBody(status)
                            val link = status.mediaUrl?.takeIf { it.isNotBlank() }
                            val shareText = listOfNotNull(body.takeIf { it.isNotBlank() }, link)
                                .joinToString("\n")
                                .ifBlank { "Shared from HolidayLink" }
                            runCatching {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                context.startActivity(Intent.createChooser(send, "Share status"))
                            }
                            onDismiss()
                        }
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Send in chat",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                    )
                    when {
                        loadingChats -> Row(
                            Modifier.fillMaxWidth().padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("Loading chats...", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }

                        chats.isEmpty() -> Text(
                            "No chats yet. Start a chat first.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                        )

                        else -> chats.forEach { chat ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onSendToChat(chat.id) }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Avatar(name = chat.title, photo = chat.avatar, size = 38.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        chat.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        if (chat.isGroup) "Group" else "Direct chat",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = scheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusShareAction(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(scheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = scheme.primary, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun StatusCtaButton(cta: StatusCta) {
    val context = LocalContext.current
    androidx.compose.material3.Button(
        onClick = {
            val url = cta.url.trim()
            if (url.isBlank()) return@Button
            // link / join_group / open_chat / open_profile: open the https URL.
            // App links (https://holidaylink.org/...) route into the app when supported.
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
        },
        shape = RoundedCornerShape(24.dp),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
            containerColor = Color(0xFF1D9E7A),
            contentColor = Color.White
        )
    ) {
        Text(cta.label, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StatusMusicControl(url: String) {
    var player by remember(url) { mutableStateOf<MediaPlayer?>(null) }
    var ready by remember(url) { mutableStateOf(false) }
    var playing by remember(url) { mutableStateOf(false) }
    DisposableEffect(url) {
        val mediaPlayer = MediaPlayer()
        player = mediaPlayer
        mediaPlayer.setOnPreparedListener { ready = true }
        mediaPlayer.setOnCompletionListener { playing = false; runCatching { it.seekTo(0) } }
        runCatching { mediaPlayer.setDataSource(url); mediaPlayer.prepareAsync() }
        onDispose { runCatching { mediaPlayer.release() }; player = null }
    }
    TextButton(enabled = ready, onClick = {
        val p = player ?: return@TextButton
        runCatching { if (playing) p.pause() else p.start() }
        playing = !playing
    }) {
        Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = Color.White)
        Spacer(Modifier.width(6.dp))
        Text(if (playing) "Pause music" else "Play music", color = Color.White)
    }
}

private fun formatMs(ms: Long): String {
    val seconds = (ms.coerceAtLeast(0L) / 1000L)
    return "%d:%02d".format(seconds / 60L, seconds % 60L)
}

private fun statusGradientColor(i: Int): Color {
    val palette = listOf(
        Color(0xFF075E54), Color(0xFF128C7E), Color(0xFF1E88E5),
        Color(0xFF6A1B9A), Color(0xFF00897B), Color(0xFF3949AB)
    )
    return palette[i.mod(palette.size)]
}

private fun statusStickerRef(idOrRef: String): String {
    return when {
        idOrRef.startsWith("hlsticker://") -> idOrRef
        idOrRef.startsWith("pack:") -> {
            val rest = idOrRef.removePrefix("pack:")
            val parts = rest.split(":", limit = 2)
            if (parts.size == 2) "hlsticker://pack/${parts[0]}/${parts[1]}" else "hlsticker://$idOrRef"
        }
        idOrRef.contains('/') -> "hlsticker://$idOrRef"
        else -> "hlsticker://$idOrRef"
    }
}
