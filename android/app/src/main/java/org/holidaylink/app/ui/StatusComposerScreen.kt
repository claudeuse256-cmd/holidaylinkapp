
package org.holidaylink.app.ui

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Send

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue

import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect

import org.holidaylink.app.media.MediaPicker
import org.holidaylink.app.net.Api
import org.holidaylink.app.net.FirestoreChat
import org.holidaylink.app.net.FirebaseBackend
import org.holidaylink.app.net.User
import org.holidaylink.app.voice.VoiceRecorder

import java.io.File

data class GalleryItem(
    val uri: Uri,
    val isVideo: Boolean,
    val dateAddedSec: Long,
    val durationMs: Long = 0L
)

internal data class StatusMentionTarget(
    val key: String,          // "user:<id>" or "group:<chatId>"
    val id: String,           // user id or chat id
    val label: String,        // display name
    val handle: String,       // token used for matching/removal
    val isGroup: Boolean,
    val avatarUrl: String? = null,
    val subtitle: String = ""
)

/** People and groups from recent chats that can be @mentioned from any status editor. */
@Composable
internal fun rememberStatusMentionTargets(): List<StatusMentionTarget> {
    var targets by remember { mutableStateOf<List<StatusMentionTarget>>(emptyList()) }
    LaunchedEffect(Unit) {
        val uid = FirebaseBackend.uid.orEmpty()
        if (uid.isBlank()) return@LaunchedEffect
        runCatching {
            FirestoreChat.chatsFlow(uid).collect { rows ->
                val directIds = rows.filter { !it.isGroup }.mapNotNull { it.peerId }.distinct()
                val people = FirestoreChat.resolvePeers(directIds).values.map { person ->
                    val handle = person.username.takeIf { it.isNotBlank() } ?: person.id
                    StatusMentionTarget(
                        key = "user:${person.id}",
                        id = person.id,
                        label = person.displayName.ifBlank { handle },
                        handle = handle,
                        isGroup = false,
                        avatarUrl = person.avatarUrl,
                        subtitle = if (person.username.isNotBlank()) "@${person.username}" else "HolidayLink contact"
                    )
                }
                val groups = rows.filter { it.isGroup }.map { chat ->
                    val name = chat.title.ifBlank { "Group" }
                    val handle = name.replace(Regex("[^A-Za-z0-9_]"), "").take(24).ifBlank { chat.id.take(8) }
                    StatusMentionTarget(
                        key = "group:${chat.id}",
                        id = chat.id,
                        label = name,
                        handle = handle,
                        isGroup = true,
                        avatarUrl = chat.photo,
                        subtitle = when {
                            chat.isCommunity -> "Community"
                            chat.isBroadcast -> "Broadcast"
                            else -> "Group"
                        }
                    )
                }
                targets = (people + groups)
                    .distinctBy { it.key }
                    .sortedWith(compareBy({ !it.isGroup }, { it.label.lowercase() }))
            }
        }
    }
    return targets
}

/** Searchable people/group mention picker shared by the text, photo and video status editors. */
@Composable
internal fun StatusMentionPickerDialog(
    targets: List<StatusMentionTarget>,
    selected: List<StatusMentionTarget>,
    onToggle: (StatusMentionTarget) -> Unit,
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mention people or groups") },
        text = {
            Column {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Search people or groups") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                val matches = targets.filter {
                    search.isBlank() ||
                        it.label.contains(search, true) ||
                        it.handle.contains(search.trimStart('@'), true) ||
                        it.subtitle.contains(search, true)
                }
                if (matches.isEmpty()) {
                    Text(
                        "No chats found. Start a chat or join a group first.",
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.height(280.dp)) {
                        items(matches, key = { it.key }) { target ->
                            val added = selected.any { it.key == target.key }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggle(target) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Avatar(name = target.label, photo = target.avatarUrl, size = 38.dp)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(target.label, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        if (target.isGroup) target.subtitle else target.subtitle.ifBlank { "HolidayLink contact" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (added) {
                                    Text("Added", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

private fun queryRecentMedia(context: Context, limit: Int = 4000): List<GalleryItem> {
    val resolver = context.contentResolver
    val items = mutableListOf<GalleryItem>()

    val imageProjection = arrayOf(
        MediaStore.Images.Media._ID,
        MediaStore.Images.Media.DATE_ADDED
    )

    runCatching {
        resolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            imageProjection,
            null,
            null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)

            while (cursor.moveToNext() && items.size < limit) {
                val id = cursor.getLong(idCol)
                val date = cursor.getLong(dateCol)
                val uri = ContentUris.withAppendedId(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    id
                )
                items.add(GalleryItem(uri, false, date))
            }
        }
    }

    val videoProjection = arrayOf(
        MediaStore.Video.Media._ID,
        MediaStore.Video.Media.DATE_ADDED,
        MediaStore.Video.Media.DURATION
    )

    runCatching {
        resolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            videoProjection,
            null,
            null,
            "${MediaStore.Video.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)

            while (cursor.moveToNext() && items.size < limit * 2) {
                val id = cursor.getLong(idCol)
                val date = cursor.getLong(dateCol)
                val durationMs = cursor.getLong(durationCol)
                val uri = ContentUris.withAppendedId(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    id
                )
                items.add(GalleryItem(uri, true, date, durationMs))
            }
        }
    }

    return items.sortedByDescending { it.dateAddedSec }.take(limit)
}

private fun loadThumbnail(context: Context, item: GalleryItem): Bitmap? = runCatching {
    val resolver = context.contentResolver

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        resolver.loadThumbnail(
            item.uri,
            android.util.Size(240, 240),
            null
        )
    } else {
        val id = ContentUris.parseId(item.uri)

        if (item.isVideo) {
            @Suppress("DEPRECATION")
            MediaStore.Video.Thumbnails.getThumbnail(
                resolver,
                id,
                MediaStore.Video.Thumbnails.MINI_KIND,
                null
            )
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Images.Thumbnails.getThumbnail(
                resolver,
                id,
                MediaStore.Images.Thumbnails.MINI_KIND,
                null
            )
        }
    }
}.getOrNull()

@Composable
fun StatusGalleryPicker(
    onBack: () -> Unit,
    onPickCamera: () -> Unit,
    onPickMedia: (uri: Uri, isVideo: Boolean) -> Unit,
    onWriteTextStatus: () -> Unit
) {
    val context = LocalContext.current

    var granted by remember {
        mutableStateOf(hasMediaGalleryPermission(context))
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        granted = result.values.all { it } || hasMediaGalleryPermission(context)
    }

    LaunchedEffect(Unit) {
        if (!granted) {
            permissionLauncher.launch(mediaGalleryPermissions())
        }
    }

    val items by produceState(
        initialValue = emptyList<GalleryItem>(),
        granted
    ) {
        value = if (granted) {
            withContext(Dispatchers.IO) {
                queryRecentMedia(context)
            }
        } else {
            emptyList()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF070B10))
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    "Back",
                    tint = Color.White
                )
            }

            Text(
                "My status",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.weight(1f)
            )

            TextButton(onClick = onWriteTextStatus) {
                Text("Aa Text", color = Color.White)
            }
        }

        when {
            !granted -> {
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.PhotoLibrary,
                            null,
                            tint = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(48.dp)
                        )

                        Spacer(Modifier.height(10.dp))

                        Text(
                            "Allow photo and video access to post from your gallery.",
                            color = Color.White.copy(alpha = 0.85f)
                        )

                        Spacer(Modifier.height(10.dp))

                        Button(
                            onClick = {
                                permissionLauncher.launch(mediaGalleryPermissions())
                            }
                        ) {
                            Text("Allow access")
                        }
                    }
                }
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(2.dp)
                ) {
                    item {
                        Box(
                            Modifier
                                .padding(2.dp)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable { onPickCamera() },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Default.CameraAlt,
                                    "Camera",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp)
                                )

                                Spacer(Modifier.height(4.dp))

                                Text(
                                    "Camera",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }

                    items(
                        items = items,
                        key = { it.uri.toString() }
                    ) { media ->
                        GalleryThumbnail(
                            media = media,
                            onClick = {
                                onPickMedia(media.uri, media.isVideo)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryThumbnail(
    media: GalleryItem,
    onClick: () -> Unit
) {
    val context = LocalContext.current

    val bitmap by produceState<Bitmap?>(
        initialValue = null,
        media.uri
    ) {
        value = withContext(Dispatchers.IO) {
            loadThumbnail(context, media)
        }
    }

    Box(
        Modifier
            .padding(2.dp)
            .aspectRatio(1f)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick)
    ) {
        val bmp = bitmap

        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (media.isVideo) {
            // Length of the video in the corner, like WhatsApp's gallery.
            val seconds = (media.durationMs / 1000).coerceAtLeast(0)
            Text(
                "%d:%02d".format(seconds / 60, seconds % 60),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
            Icon(
                Icons.Default.PlayCircle,
                "Video",
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(18.dp)
            )
        }
    }
}

@Composable
fun StatusTextComposerPage(
    api: Api,
    onDismiss: () -> Unit,
    onPosted: () -> Unit,
    initialText: String = ""
){
    var text by remember { mutableStateOf(initialText.take(280)) }
    var posting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    var voiceRecording by remember { mutableStateOf(false) }
    var voiceRecorder by remember { mutableStateOf<VoiceRecorder?>(null) }
    var voiceMs by remember { mutableLongStateOf(0L) }
    var voiceBlob by remember { mutableStateOf<String?>(null) }
    // Premium clips longer than 60s do not fit in a Firestore document; kept on disk until uploaded.
    var voiceFile by remember { mutableStateOf<File?>(null) }

    val voiceHandler = remember { Handler(Looper.getMainLooper()) }

    var musicUri by remember { mutableStateOf<Uri?>(null) }
    var musicName by remember { mutableStateOf("") }

    var mentionPicker by remember { mutableStateOf(false) }
    var mentionSearch by remember { mutableStateOf("") }
    var mentionTargets by remember { mutableStateOf<List<StatusMentionTarget>>(emptyList()) }
    var selectedMentions by remember { mutableStateOf<List<StatusMentionTarget>>(emptyList()) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun addMention(target: StatusMentionTarget, replaceQuery: String? = null) {
        if (selectedMentions.none { it.key == target.key }) {
            selectedMentions = selectedMentions + target
        }
        if (replaceQuery != null) {
            // Remove the typed "@query" token from the body; the chip is the mention (WhatsApp style).
            text = (text.dropLast(replaceQuery.length + 1)).trimEnd().let { if (it.isBlank()) "" else "$it " }.take(280)
        }
    }

    LaunchedEffect(Unit) {
        val uid = FirebaseBackend.uid.orEmpty()
        if (uid.isNotBlank()) {
            runCatching {
                FirestoreChat.chatsFlow(uid).collect { rows ->
                    val directIds = rows.filter { !it.isGroup }.mapNotNull { it.peerId }.distinct()
                    val people = FirestoreChat.resolvePeers(directIds).values.map { person ->
                        val handle = person.username.takeIf { it.isNotBlank() } ?: person.id
                        StatusMentionTarget(
                            key = "user:${person.id}",
                            id = person.id,
                            label = person.displayName.ifBlank { handle },
                            handle = handle,
                            isGroup = false,
                            avatarUrl = person.avatarUrl,
                            subtitle = if (person.username.isNotBlank()) "@${person.username}" else "HolidayLink contact"
                        )
                    }
                    val groups = rows.filter { it.isGroup }.map { chat ->
                        val name = chat.title.ifBlank { "Group" }
                        val handle = name.replace(Regex("[^A-Za-z0-9_]"), "").take(24).ifBlank { chat.id.take(8) }
                        StatusMentionTarget(
                            key = "group:${chat.id}",
                            id = chat.id,
                            label = name,
                            handle = handle,
                            isGroup = true,
                            avatarUrl = chat.photo,
                            subtitle = when {
                                chat.isCommunity -> "Community"
                                chat.isBroadcast -> "Broadcast"
                                else -> "Group"
                            }
                        )
                    }
                    mentionTargets = (people + groups)
                        .distinctBy { it.key }
                        .sortedWith(compareBy({ !it.isGroup }, { it.label.lowercase() }))
                }
            }
        }
    }

    val musicPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            musicUri = uri
            musicName = MediaPicker.inspect(context, uri).name ?: "Audio track"
        }
    }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { grantedMic ->
        if (grantedMic) {
            voiceRecording = true
        } else {
            error = "Microphone permission is needed for voice statuses."
        }
    }

    LaunchedEffect(voiceRecording) {
        if (voiceRecording) {
            val premium = org.holidaylink.app.net.MonetiseStore.status.value?.premiumActive() == true
            voiceRecorder = VoiceRecorder(context, if (premium) 300_000L else 60_000L)

            if (voiceRecorder?.start() == true) {
                voiceMs = 0L

                voiceHandler.post(object : Runnable {
                    override fun run() {
                        if (voiceRecording) {
                            voiceMs += 1_000
                            voiceHandler.postDelayed(this, 1_000)
                        }
                    }
                })
            } else {
                voiceRecording = false
                error = "Microphone unavailable."
            }
        } else {
            voiceHandler.removeCallbacksAndMessages(null)

            val clip = voiceRecorder?.stop()
            voiceRecorder = null

            clip?.let {
                val maxVoiceMs = if (org.holidaylink.app.net.MonetiseStore.status.value?.premiumActive() == true) 300_000L else 60_000L
                if (it.durationMs > maxVoiceMs) {
                    error = "Voice status too long (max ${maxVoiceMs / 1000} seconds)."
                    runCatching { it.file.delete() }
                } else {
                    voiceMs = it.durationMs
                    error = ""
                    if (it.durationMs > 60_000L) {
                        voiceBlob = null
                        runCatching { voiceFile?.delete() }
                        voiceFile = it.file
                    } else {
                        val bytes = it.file.readBytes()
                        voiceBlob = android.util.Base64.encodeToString(
                            bytes,
                            android.util.Base64.NO_WRAP
                        )
                        runCatching { voiceFile?.delete() }
                        voiceFile = null
                        runCatching { it.file.delete() }
                    }
                }
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .imePadding()
            .navigationBarsPadding()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, "Cancel")
            }

            Text(
                "Text status",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )

            IconButton(
                enabled = (text.isNotBlank() || voiceBlob != null || voiceFile != null) &&
                        !posting && !voiceRecording,
                onClick = {
                    if (posting) return@IconButton

                    posting = true
                    error = ""

                    scope.launch {
                        runCatching {
                            postFirestoreStatus(
                                context = context,
                                text = text.trim(),
                                mediaDataUrl = voiceBlob,
                                mediaUri = null,
                                mediaKind = if (voiceBlob != null || voiceFile != null) "voice" else "text",
                                fileName = "",
                                voiceDurationMs = voiceMs,
                                voiceFile = voiceFile,
                                mentionedUserIds = selectedMentions.filter { !it.isGroup }.associate { it.id to it.handle },
                                mentionedGroupIds = selectedMentions.filter { it.isGroup }.associate { it.id to it.label },
                                musicUri = musicUri
                            )
                        }.onSuccess {
                            runCatching { voiceFile?.delete() }
                            voiceFile = null
                            onPosted()
                        }.onFailure {
                            posting = false
                            error = "We couldn't post that status. Check your internet."
                        }
                    }
                }
            ) {
                if (posting) {
                    CircularProgressIndicator(
                        Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(Icons.Default.Send, "Post")
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(280) },
                label = { Text("What's happening?") },
                minLines = 4,
                supportingText = { Text("${text.length}/280") },
                modifier = Modifier.fillMaxWidth()
            )

            // Typing "@" suggests people and groups; picking one adds a chip (body stays clean).
            val mentionQuery = Regex("(?:^|\\s)@([^\\s@]{0,32})$").find(text)?.groupValues?.get(1)
            if (mentionQuery != null) {
                val suggestions = mentionTargets.filter { target ->
                    mentionQuery.isEmpty() ||
                        target.label.contains(mentionQuery, ignoreCase = true) ||
                        target.handle.contains(mentionQuery, ignoreCase = true)
                }.take(10)
                if (suggestions.isNotEmpty()) {
                    androidx.compose.foundation.lazy.LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                    ) {
                        items(suggestions, key = { it.key }) { target ->
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .clickable { addMention(target, replaceQuery = mentionQuery) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Avatar(name = target.label, photo = target.avatarUrl, size = 24.dp)
                                Spacer(Modifier.width(6.dp))
                                Column {
                                    Text(target.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                                    if (target.isGroup) {
                                        Text(target.subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (selectedMentions.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("Mentioned", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    items(selectedMentions, key = { it.key }) { target ->
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                target.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            IconButton(onClick = { selectedMentions = selectedMentions.filterNot { it.key == target.key } }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Default.Close, "Remove", tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = {
                        mentionPicker = true
                        mentionSearch = ""
                    }
                ) {
                    Text("@ Mention")
                }

                TextButton(
                    onClick = {
                        musicPicker.launch(arrayOf("audio/*"))
                    }
                ) {
                    Text(if (musicUri == null) "Add music" else "Change music")
                }

                TextButton(
                    onClick = {
                        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            voiceRecording = !voiceRecording
                        } else {
                            micPermission.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                ) {
                    Icon(Icons.Default.Mic, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))

                    Text(
                        if (voiceRecording) "Stop (${formatSeconds(voiceMs)})"
                        else if (voiceBlob != null || voiceFile != null) "Re-record voice"
                        else "Add voice"
                    )
                }
            }

            if (musicName.isNotBlank()) {
                Text(
                    musicName,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            if (error.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }

    if (mentionPicker) {
        AlertDialog(
            onDismissRequest = { mentionPicker = false },
            title = { Text("Mention people or groups") },
            text = {
                Column {
                    OutlinedTextField(
                        value = mentionSearch,
                        onValueChange = { mentionSearch = it },
                        label = { Text("Search people or groups") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))

                    val matches = mentionTargets.filter {
                        mentionSearch.isBlank() ||
                                it.label.contains(mentionSearch, true) ||
                                it.handle.contains(mentionSearch.trimStart('@'), true) ||
                                it.subtitle.contains(mentionSearch, true)
                    }

                    if (matches.isEmpty()) {
                        Text(
                            "No chats found. Start a chat or join a group first.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(
                            Modifier.height(280.dp)
                        ) {
                            items(
                                matches,
                                key = { it.key }
                            ) { target ->
                                val selected = selectedMentions.any { it.key == target.key }
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (selected) {
                                                selectedMentions = selectedMentions.filterNot { it.key == target.key }
                                            } else {
                                                addMention(target)
                                            }
                                        }
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Avatar(
                                        name = target.label,
                                        photo = target.avatarUrl,
                                        size = 38.dp
                                    )

                                    Spacer(Modifier.width(10.dp))

                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            target.label,
                                            fontWeight = FontWeight.SemiBold
                                        )

                                        Text(
                                            if (target.isGroup) target.subtitle else (if (target.subtitle.isNotBlank()) target.subtitle else "HolidayLink contact"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (selected) {
                                        Text("Added", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { mentionPicker = false }) {
                    Text("Done")
                }
            }
        )
    }
}

private fun formatSeconds(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}
