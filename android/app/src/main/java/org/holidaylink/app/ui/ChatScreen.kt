package org.holidaylink.app.ui

import java.io.File

import org.holidaylink.app.net.ServerClock
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.view.WindowManager
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Forward
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardVoice
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.fragment.app.FragmentActivity
import com.google.firebase.Timestamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.holidaylink.app.data.AppSettings
import org.holidaylink.app.data.AutoDownload
import org.holidaylink.app.media.MediaEditor
import org.holidaylink.app.media.MediaPicker
import org.holidaylink.app.net.Api
import org.holidaylink.app.net.ApiException
import org.holidaylink.app.net.AiBot
import org.holidaylink.app.net.AppPresence
import org.holidaylink.app.net.ChatItem
import org.holidaylink.app.net.Cloudinary
import org.holidaylink.app.net.DeviceCache
import org.holidaylink.app.net.FirebaseBackend
import org.holidaylink.app.net.FirestoreBots
import org.holidaylink.app.net.FirestoreChat
import org.holidaylink.app.net.Imgbb
import org.holidaylink.app.net.MediaCache
import org.holidaylink.app.net.MonetiseStore
import org.holidaylink.app.net.Message
import org.holidaylink.app.net.Notifier
import org.holidaylink.app.net.StudyBuddy
import org.holidaylink.app.net.User
import org.holidaylink.app.net.StatusUpdate
import org.holidaylink.app.voice.VoiceRecorder
import org.holidaylink.app.ui.AnimatedSticker
import org.holidaylink.app.ui.StickerCatalog
import org.holidaylink.app.ui.StickerItem
import org.holidaylink.app.net.ChatSounds
import androidx.compose.ui.graphics.graphicsLayer
import org.holidaylink.app.net.FirestoreGroups
import org.holidaylink.app.net.userMessage
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.material.icons.filled.Schedule
import org.holidaylink.app.ui.stickerAssetPath
import java.util.UUID

/**
 * Conversation screen on Firestore (same docs as the website room).
 * Realtime messages, text + reply/edit/delete, photo (imgbb) / video /
 * voice / document (Firebase Storage), view-once + FLAG_SECURE viewer,
 * self-destruct timers, read ticks, @ai/@bot send-on-behalf.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    api: Api,
    chat: ChatItem,
    currentUserId: String,
    onBack: () -> Unit,
    onOpenProfile: (User) -> Unit,
    onOpenGroupInfo: (ChatItem) -> Unit,
    onStartCall: (User, String) -> Unit,
    initialStatusReply: StatusUpdate? = null,
    onOpenStatus: (String) -> Unit = {},
    onOpenPremium: () -> Unit = {},
    /** Tapping a "mentioned you in their status" card opens that status in the viewer. */
    onOpenStatusMention: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    // Start the list AT the newest message (from the copy of the thread kept this session)
    // instead of at the top and then scrolling down in front of the user.
    val cachedCountAtOpen = remember(chat.id) {
        DeviceCache.memory<List<FirestoreChat.ChatMessage>>("messages.${chat.id}")?.size ?: 0
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (cachedCountAtOpen - 1).coerceAtLeast(0))
    // False only until the very first jump to the newest message has happened (nothing cached).
    var positioned by remember(chat.id) { mutableStateOf(cachedCountAtOpen > 0) }
    // True when the newest message is already on screen; drives the "jump to latest" button.
    val atBottom by remember { derivedStateOf { !listState.canScrollForward } }
    val uid = currentUserId.ifBlank { FirestoreChat.myUid() }

    var draft by remember { mutableStateOf("") }
    var replyingTo by remember(initialStatusReply?.id) {
        mutableStateOf(
            initialStatusReply?.let { status ->
                FirestoreChat.ChatMessage(
                    id = status.id,
                    senderId = status.userId,
                    text = status.body?.takeIf { it.isNotBlank() } ?: "Photo or video status",
                    type = "status",
                    createdAt = ServerClock.now(),
                    read = true,
                    imageUrl = status.mediaUrl,
                    fileUrl = null,
                    fileName = null,
                    durationMs = null,
                    viewOnce = false,
                    expiresAt = null,
                    replyToName = "${status.userName}'s status"
                )
            }
        )
    }
    var editingId by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    // Messages that are on their way out. They appear the moment send is tapped and keep
    // showing what is happening (upload %, sending, failed + retry).
    val outbox: List<OutgoingItem> = OutboxStore.items(chat.id)
    // The "edit before sending" screen for a picked photo, video or document.
    var editorFor by remember { mutableStateOf<EditorSource?>(null) }
    var error by remember { mutableStateOf("") }
    var peerUser by remember { mutableStateOf(chat.peer) }
    var peerOnline by remember { mutableStateOf<Boolean?>(null) }
    // Whether the other person is writing right now. Both sides have to allow typing
    // indicators — the same rule the read receipts follow — otherwise the switch in
    // Settings would only ever work in one direction.
    val typingAllowed = AppSettings.state.typingIndicators && (peerUser?.typingIndicators ?: true)
    var typingUserIds by remember(chat.id) { mutableStateOf<List<String>>(emptyList()) }
    val peerTyping = typingUserIds.isNotEmpty()
    var typingUserNames by remember(chat.id) { mutableStateOf<Map<String, String>>(emptyMap()) }

    var sheetFor by remember { mutableStateOf<FirestoreChat.ChatMessage?>(null) }
    var showAttach by remember { mutableStateOf(false) }
    var showStickers by remember { mutableStateOf(false) }
    val favouriteStickers by MonetiseStore.favourites.collectAsState()
    LaunchedEffect(uid) {
        if (uid.isNotBlank()) MonetiseStore.refreshFavourites(context, uid)
    }
    var viewOnceSend by remember { mutableStateOf(false) }
    var selfDestructSecs by remember { mutableLongStateOf(0L) }
    var viewOnceTarget by remember { mutableStateOf<FirestoreChat.ChatMessage?>(null) }
    var photoUrl by remember { mutableStateOf<String?>(null) }
    var reportTarget by remember { mutableStateOf<FirestoreChat.ChatMessage?>(null) }
    var infoFor by remember { mutableStateOf<FirestoreChat.ChatMessage?>(null) }
    var searching by remember(chat.id) { mutableStateOf(false) }
    var query by remember(chat.id) { mutableStateOf("") }
    var forwardMsg by remember { mutableStateOf<FirestoreChat.ChatMessage?>(null) }
    var forwardChats by remember { mutableStateOf<List<FirestoreChat.ChatRow>>(emptyList()) }
    var forwardNames by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var aiBots by remember { mutableStateOf<List<FirestoreBots.StudyBot>>(emptyList()) }
    var aiSending by remember { mutableStateOf(false) }
    // Bodies just sent but not yet echoed back by Firestore: single grey tick.
    var pendingTexts by remember { mutableStateOf<List<String>>(emptyList()) }
    // Index of the first unread incoming message, captured once so we can draw the
    // WhatsApp-style "Unread messages" line even after markRead flips the flags.
    var unreadAnchor by remember(chat.id) { mutableStateOf(-1) }

    var recorder by remember { mutableStateOf<VoiceRecorder?>(null) }
    val recording = recorder != null
    var recordingMs by remember { mutableStateOf(0L) }
    var amplitude by remember { mutableIntStateOf(0) }
    var recLocked by remember { mutableStateOf(false) }
    var recPaused by remember { mutableStateOf(false) }
    var voiceListenOnce by remember { mutableStateOf(false) }
    var holding by remember { mutableStateOf(false) }
    /** 0..1 progress of sliding the mic button left towards cancelling (drives the hint). */
    var recordDrag by remember { mutableFloatStateOf(0f) }
    /** 0..1 progress of dragging the mic button up towards the 57dp lock distance. */
    var lockDrag by remember { mutableFloatStateOf(0f) }

    val title = peerUser?.displayName?.takeIf { it.isNotBlank() }
        ?: chat.peer?.displayName?.takeIf { it.isNotBlank() }
        ?: chat.title?.takeIf { it.isNotBlank() }
        ?: if (chat.kind == "direct") "Contact" else "Group"

    // Coming back into a conversation used to start from an empty list, so the screen flashed
    // "no messages" for a beat before Firestore replayed the thread. The last copy seen in this
    // session seeds the list instead and the live snapshot replaces it silently.
    val cachedMessages = remember(chat.id) {
        DeviceCache.memory<List<FirestoreChat.ChatMessage>>("messages.${chat.id}") ?: emptyList()
    }
    val rawMessages by remember(chat.id) { FirestoreChat.messagesFlow(chat.id) }
        .collectAsState(initial = cachedMessages)
    LaunchedEffect(rawMessages) {
        if (rawMessages.isNotEmpty()) DeviceCache.put("messages.${chat.id}", rawMessages)
    }
    // "Delete for me" keeps the row on this device but strips its content, so the thread
    // still reads in order with "This message was deleted" in the gap. On the server the
    // message is untouched and everyone else still sees it, exactly like WhatsApp.
    val hiddenMessages = AppSettings.state.hiddenMessages
    val messages = remember(rawMessages, hiddenMessages) {
        if (hiddenMessages.isEmpty()) rawMessages
        else rawMessages.map { message ->
            if (hiddenMessages["${chat.id}/${message.id}"] == true) {
                message.copy(
                    deleted = true,
                    text = "",
                    imageUrl = null,
                    fileUrl = null,
                    audioBlob = null,
                    reactions = emptyMap()
                )
            } else message
        }
    }
    // Server copies of the messages that are still travelling. They are hidden while the
    // local bubble stands in for them, so a message is never shown twice.
    val hiddenServerIds = remember(outbox, messages, uid) {
        val ids = mutableSetOf<String>()
        val mine = messages.filter { it.senderId == uid }
        outbox.forEach { item ->
            item.serverId?.let { ids.add(it) }
            if (item.stage == OutgoingStage.UPLOADING || item.stage == OutgoingStage.SENDING) {
                mine.filter { m ->
                    m.text == item.text &&
                        (item.kind == "text" || m.fileName == item.fileName)
                }.forEach { ids.add(it.id) }
            }
        }
        ids
    }
    val shownMessages = remember(messages, hiddenServerIds) { messages.filter { it.id !in hiddenServerIds } }

    // Fetch every attachment once, the moment the conversation opens, and keep the file on
    // disk. Scrolling back — or reopening the chat — reads the cache instead of downloading
    // again; a replaced upload gets a new URL, so only real updates are fetched.
    LaunchedEffect(chat.id, messages.size) {
        val settings = AppSettings.state
        val photos = downloadsAllowed(settings.autoDownloadPhotos, context)
        val videos = downloadsAllowed(settings.autoDownloadVideos, context)
        val documents = downloadsAllowed(settings.autoDownloadDocuments, context)
        val urls = messages.mapNotNull { message ->
            when {
                message.imageUrl != null && message.type != "sticker" && photos -> message.imageUrl
                message.fileUrl != null && (if (message.type == "video") videos else documents) -> message.fileUrl
                else -> null
            }
        }
        if (urls.isNotEmpty()) MediaCache.prefetch(context, urls)
    }

    LaunchedEffect(chat.id) {
        runCatching { FirestoreChat.purgeExpired(chat.id) }
        peerUser = chat.peer
        var pid = chat.peer?.id?.takeIf { it.isNotBlank() && !it.startsWith("00000000") }
        if (pid == null && chat.kind == "direct") {
            // Header must never read "Group" for a 1-1 chat: recover the peer
            // from the conversation members instead.
            pid = runCatching {
                FirebaseBackend.db.collection("chats").document(chat.id).get().await()
                    .let { doc -> ((doc.get("users") as? List<String>) ?: emptyList()).firstOrNull { it != uid } }
            }.getOrNull()
        }
        if (pid != null) {
            runCatching { FirestoreChat.resolvePeer(pid) }.onSuccess {
                peerUser = it
                peerOnline = FirebaseBackend.isTrulyOnline(
                    it.online,
                    it.lastSeen?.let { iso -> runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrNull() }
                )
            }
        }
        runCatching { aiBots = FirestoreBots.list() }
    }

    // Presence is a claim that goes stale: while this conversation stays open, re-check who is
    // actually on the other end instead of showing the state from the moment it was opened.
    LaunchedEffect(chat.id) {
        while (true) {
            delay(45_000)
            val pid = peerUser?.id?.takeIf { it.isNotBlank() && !it.startsWith("00000000") } ?: continue
            runCatching { FirestoreChat.resolvePeer(pid) }.onSuccess {
                peerUser = it
                peerOnline = it.online
            }
        }
    }

    // Live presence: refresh the moment the other person's document changes instead of waiting for a timer.
    LaunchedEffect(peerUser?.id) {
        val pid = peerUser?.id?.takeIf { it.isNotBlank() && !it.startsWith("00000000") } ?: return@LaunchedEffect
        peerDocChanges(pid).collect {
            runCatching { FirestoreChat.resolvePeer(pid) }.onSuccess {
                peerUser = it
                peerOnline = it.online
            }
        }
    }

    LaunchedEffect(chat.id, typingAllowed, chat.kind) {
        if (!typingAllowed) {
            typingUserIds = emptyList()
            return@LaunchedEffect
        }
        runCatching {
            if (chat.kind != "direct") {
                FirestoreChat.typingUsersFlow(chat.id).collect { typingUserIds = it }
            } else {
                FirestoreChat.typingFlow(chat.id).collect {
                    typingUserIds = if (it) listOf(chat.peer?.id?.takeIf { id -> id.isNotBlank() } ?: "__direct_peer__")
                    else emptyList()
                }
            }
        }
    }

    LaunchedEffect(chat.id, typingUserIds) {
        val missing = typingUserIds.filter { it != "__direct_peer__" && it !in typingUserNames }
        if (missing.isNotEmpty()) {
            val resolved = runCatching { FirestoreChat.resolvePeers(missing) }.getOrDefault(emptyMap())
            typingUserNames = typingUserNames + missing.associateWith { id ->
                resolved[id]?.displayName?.takeIf { it.isNotBlank() }
                    ?: SenderNameCache.names[id]?.takeIf { it.isNotBlank() }
                    ?: "Someone"
            }
        }
    }

    val typingLabel = remember(typingUserIds, typingUserNames, chat.kind) {
        val names = typingUserIds.map { typingUserNames[it] ?: SenderNameCache.names[it] ?: "Someone" }
        when {
            names.isEmpty() -> ""
            chat.kind == "direct" -> "typing…" 
            names.size == 1 -> "${names[0]} is typing…"
            names.size == 2 -> "${names[0]} and ${names[1]} are typing…"
            else -> "${names.size} people are typing…"
        }
    }

    // Saying "I am typing" without flooding Firestore: one write every few seconds while keys
    // are being pressed, then one more to stop. The marker also expires on the other phone by
    // age, so a killed app cannot leave somebody staring at a permanent "typing…".
    var typingMarked by remember(chat.id) { mutableStateOf(false) }
    var lastTypingWrite by remember(chat.id) { mutableLongStateOf(0L) }
    LaunchedEffect(draft) {
        if (!AppSettings.state.typingIndicators) return@LaunchedEffect
        if (draft.isBlank()) {
            if (typingMarked) {
                typingMarked = false
                runCatching { FirestoreChat.setTyping(chat.id, false) }
            }
            return@LaunchedEffect
        }
        val now = System.currentTimeMillis()
        if (!typingMarked || now - lastTypingWrite >= 3_000) {
            typingMarked = true
            lastTypingWrite = now
            runCatching { FirestoreChat.setTyping(chat.id, true) }
        }
        delay(5_000)
        typingMarked = false
        runCatching { FirestoreChat.setTyping(chat.id, false) }
    }
    DisposableEffect(chat.id) {
        onDispose {
            if (typingMarked) {
                val id = chat.id
                scope.launch { runCatching { FirestoreChat.setTyping(id, false) } }
            }
        }
    }

    // Bring the typing bubble into view, but only for somebody already reading the newest
    // message: yanking a person back down while they scroll through history is worse than
    // leaving the bubble just off screen.
    LaunchedEffect(peerTyping) {
        if (peerTyping && atBottom) {
            listState.animateScrollToItem(shownMessages.size + outbox.size)
        }
    }

    LaunchedEffect(messages, outbox.size) {
        // The typing bubble is a real list item, so the newest row is one further down when
        // it is on screen.
        val total = shownMessages.size + outbox.size + (if (peerTyping) 1 else 0)
        if (total > 0) {
            if (!positioned) {
                // First time on screen: jump, never animate.
                listState.scrollToItem(total - 1)
                positioned = true
            } else {
                listState.animateScrollToItem(total - 1)
            }
        }
        if (messages.isNotEmpty()) {
            if (pendingTexts.isNotEmpty()) {
                val echoed = messages.filter { it.senderId == uid }.map { it.text }.toSet()
                pendingTexts = pendingTexts.filter { it !in echoed }
            }
            // The conversation is on screen, so its alert goes away — even when the alert
            // itself was never tapped.
            Notifier.clearChat(context, chat.id)
            // Remember where the unread block starts before markRead clears the flags.
            if (unreadAnchor < 0) {
                unreadAnchor = messages.indexOfFirst { it.senderId != uid && !it.read }
            }
            if (messages.any { it.senderId != uid && !it.read }) {
                runCatching {
                    FirestoreChat.markRead(
                        chat.id,
                        sendReceipts = AppSettings.state.readReceipts &&
                            (peerUser?.readReceipts ?: true)
                    )
                }
            }
            // Receiving these on this device flips the sender's single tick to a double tick.
            if (messages.any { it.senderId != uid && !it.delivered }) {
                runCatching { FirestoreChat.markDelivered(chat.id) }
            }
        }
    }

    // Opening AND leaving a conversation both count everything as read. The write runs on the
    // app-wide scope: a screen scope is cancelled as you leave, which used to drop it and
    // bring the unread badge back in the chat list.
    androidx.compose.runtime.DisposableEffect(chat.id) {
        OutboxStore.launch {
            runCatching {
                FirestoreChat.markRead(chat.id, AppSettings.state.readReceipts && (peerUser?.readReceipts ?: true))
            }
        }
        onDispose {
            val receipts = AppSettings.state.readReceipts && (peerUser?.readReceipts ?: true)
            OutboxStore.launch { runCatching { FirestoreChat.markRead(chat.id, receipts) } }
        }
    }

    // Groups show who wrote each message, with the admin / custom tag next to the name.
    val isGroupChat = chat.kind != "direct"
    val groupFlow = remember(chat.id) {
        if (isGroupChat) FirestoreGroups.groupFlow(chat.id) else kotlinx.coroutines.flow.flowOf(null)
    }
    val groupInfo by groupFlow.collectAsState(initial = null)
    if (isGroupChat) {
        LaunchedEffect(chat.id, rawMessages.size) {
            val missing = rawMessages.map { it.senderId }.distinct()
                .filter { it != uid && it !in SenderNameCache.names }
            if (missing.isNotEmpty()) {
                val found = runCatching { FirestoreChat.resolvePeers(missing) }.getOrDefault(emptyMap())
                missing.forEach { id ->
                    val person = found[id]
                    if (person != null) SenderNameCache.users[id] = person
                    SenderNameCache.names[id] = person?.displayName?.takeIf { it.isNotBlank() } ?: "Member"
                }
            }
        }
    }

    // The message you jumped to (by tapping a reply quote or a search hit) glows for a moment.
    var highlightId by remember(chat.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(highlightId) {
        if (highlightId != null) {
            delay(1800)
            highlightId = null
        }
    }
    val messagesById = remember(rawMessages) { rawMessages.associateBy { it.id } }

    // A soft sound for a message that arrives while this conversation is open, like WhatsApp.
    var heardIds by remember(chat.id) { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(rawMessages) {
        if (rawMessages.isEmpty()) return@LaunchedEffect
        val before = heardIds
        heardIds = rawMessages.map { it.id }.toSet()
        // The first load is history, not news.
        if (before == null) return@LaunchedEffect
        val now = org.holidaylink.app.net.ServerClock.nowMs() / 1000
        val fresh = rawMessages.any { m ->
            m.id !in before && m.senderId != uid && m.type != "call" && !m.pending &&
                (m.createdAt?.seconds ?: now) >= now - 30
        }
        if (fresh) ChatSounds.playReceive(context)
    }

    // Opening the keyboard shrinks the message list. Keep the newest message in view instead
    // of leaving it hidden behind the keyboard and the input.
    val imeVisible = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    LaunchedEffect(imeVisible) {
        if (!imeVisible) return@LaunchedEffect
        repeat(2) {
            delay(180)
            val total = shownMessages.size + outbox.size + (if (peerTyping) 1 else 0)
            if (total > 0) listState.scrollToItem(total - 1)
        }
    }

    // When the stored message finally arrives, the local bubble has done its job.
    LaunchedEffect(messages, outbox) {
        val ids = messages.map { it.id }.toSet()
        val done = outbox.filter { it.serverId != null && it.serverId in ids }.map { it.localId }
        if (done.isNotEmpty()) OutboxStore.removeAll(chat.id, done)
    }

    // Reading a conversation marks it as read: the tray alert disappears, and a message
    // that arrives while we are looking at it does not buzz at all.
    DisposableEffect(chat.id) {
        AppPresence.openChatId = chat.id
        Notifier.clearChat(context, chat.id)
        onDispose {
            if (AppPresence.openChatId == chat.id) AppPresence.openChatId = null
        }
    }

    // The "Unread messages" line is transient, exactly like WhatsApp.
    LaunchedEffect(unreadAnchor) {
        if (unreadAnchor >= 0) {
            delay(6000)
            unreadAnchor = -1
        }
    }

    // Load the chat list when the user starts forwarding a message.
    LaunchedEffect(forwardMsg) {
        if (forwardMsg != null && forwardChats.isEmpty()) {
            runCatching {
                val rows = FirestoreChat.chatsFlow(uid).first()
                forwardChats = rows
                forwardNames = rows.mapNotNull { r ->
                    r.peerId?.let { pid ->
                        pid to runCatching { FirestoreChat.resolvePeer(pid).displayName }.getOrDefault("Contact")
                    }
                }.toMap()
            }
        }
    }

    fun parseMention(text: String): Triple<String, String?, String>? {
        val match = Regex("@([A-Za-z0-9_]{2,32})\\s+([^\\n]+)").find(text) ?: return null
        val handle = match.groupValues[1].lowercase()
        val instruction = match.groupValues[2].trim()
        if (instruction.isEmpty()) return null
        if (handle == "ai") return Triple("@ai", null, instruction)
        val bot = aiBots.firstOrNull { it.username.lowercase() == handle } ?: return null
        return Triple("@${bot.username}", bot.id, instruction)
    }

    /** Applies a change to one outgoing message (kept in the app-wide outbox). */
    fun updateOutgoing(localId: String, block: (OutgoingItem) -> OutgoingItem) {
        OutboxStore.update(chat.id, localId, block)
    }

    /**
     * Writes a text message to Firestore. The write is queued on the phone straight away, so
     * the message shows in the list at once and, with no internet, waits there (with a clock)
     * and is sent when the connection returns. Only a message the server actually refuses
     * ends up as a "not sent" bubble with a retry button.
     */
    fun deliverText(localId: String, body: String, replyToId: String?, replyToBody: String?) {
        val chatId = chat.id
        OutboxStore.launch {
            try {
                FirestoreChat.send(
                    chatId = chatId,
                    text = body,
                    kind = "text",
                    ttlSeconds = 0,
                    replyToId = replyToId,
                    replyToBody = replyToBody,
                    replyToName = null,
                    // The "sent" sound only plays once the server has the message.
                    onConfirmed = { ChatSounds.playSend(appContext) }
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                OutboxStore.add(
                    chatId,
                    OutgoingItem(
                        localId = localId,
                        kind = "text",
                        text = body,
                        stage = OutgoingStage.FAILED,
                        error = "Not sent — tap to retry",
                        replyToId = replyToId,
                        replyToBody = replyToBody
                    )
                )
            }
        }
    }

    fun send() {
        val body = draft.trim()
        if (body.isEmpty()) return
        val editId = editingId
        val reply = replyingTo
        if (editId != null) {
            // Editing an existing message: the change lands in place.
            draft = ""
            editingId = null
            replyingTo = null
            sending = true
            scope.launch {
                try {
                    FirestoreChat.editMessage(chat.id, editId, body)
                } catch (e: Exception) {
                    snackbar.showSnackbar("Could not edit the message.")
                } finally {
                    sending = false
                }
            }
            return
        }
        // The message is written at once and shows in the list straight away (with a clock
        // until the server confirms it). Offline it stays queued and goes out when the
        // connection returns, even if the app is closed in between.
        draft = ""
        replyingTo = null
        deliverText(
            UUID.randomUUID().toString(),
            body,
            reply?.id,
            reply?.let(::replyPreviewOf)
        )
    }

    /** Copies the picked file into the app cache so the editor and the retry both work. */
    fun copyToCache(context: Context, uri: Uri, kind: String): EditorSource? {
        return try {
            val picked = MediaPicker.inspect(context, uri)
            val name = picked.name ?: if (kind == "video") "Video" else if (kind == "image") "Photo" else "File"
            val mime = picked.mimeType.ifBlank { Cloudinary.mimeOf(name) }
            val ext = name.substringAfterLast('.', "").takeIf { it.isNotBlank() }
                ?: when (kind) {
                    "video" -> "mp4"
                    "image" -> "jpg"
                    else -> "bin"
                }
            val dir = java.io.File(context.cacheDir, "pending").apply { mkdirs() }
            val file = java.io.File(dir, "p-${System.currentTimeMillis()}.$ext")
            context.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            EditorSource(kind = kind, file = file, fileName = name, mimeType = mime)
        } catch (_: Exception) {
            null
        }
    }

    /** Puts a picked file into the editor instead of sending it straight away. */
    fun openEditor(uri: Uri, kind: String) {
        scope.launch {
            val source = withContext(kotlinx.coroutines.Dispatchers.IO) {
                copyToCache(context, uri, kind)
            }
            if (source == null) {
                snackbar.showSnackbar("That file couldn't be read.")
            } else {
                editorFor = source
            }
        }
    }

    /** Adds the edited attachment to the outbox and starts sending it. */
    fun enqueueMedia(source: EditorSource, caption: String, rotation: Int, trimStart: Long, trimEnd: Long) {
        val once = viewOnceSend && (source.kind == "image" || source.kind == "video")
        val ttl = selfDestructSecs
        val item = OutgoingItem(
            localId = UUID.randomUUID().toString(),
            // "document" is called "file" everywhere else in the app.
            kind = if (source.kind == "document") "file" else source.kind,
            text = caption,
            fileName = source.fileName,
            localPath = source.file.absolutePath,
            mimeType = source.mimeType,
            stage = OutgoingStage.UPLOADING,
            rotation = rotation,
            trimStartMs = trimStart,
            trimEndMs = trimEnd,
            viewOnce = once,
            ttlSeconds = ttl
        )
        OutboxStore.add(chat.id, item)
        OutboxStore.deliver(chat.id, item)
    }

    /** Tries the failed message once more. */
    fun retryOutgoing(item: OutgoingItem) {
        if (item.kind == "text") {
            OutboxStore.remove(chat.id, item.localId)
            deliverText(item.localId, item.text, item.replyToId, item.replyToBody)
            return
        }
        OutboxStore.retry(chat.id, item)
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { openEditor(it, "image") }
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { openEditor(it, "video") }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { openEditor(it, "document") }
    }

    // In-app camera: writes the shot into cacheDir/camera and hands the FileProvider URI
    // to the system camera activity, then sends it through the normal photo path.
    var pendingCamera by remember { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (ok && uri != null) openEditor(uri, "image")
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            pendingCamera = true
        } else {
            scope.launch { snackbar.showSnackbar("Allow camera access to take a photo.") }
        }
    }
    LaunchedEffect(pendingCamera) {
        if (!pendingCamera) return@LaunchedEffect
        pendingCamera = false
        runCatching {
            val dir = java.io.File(context.cacheDir, "camera").apply { mkdirs() }
            val file = java.io.File(dir, "cam-${System.currentTimeMillis()}.jpg")
            val uri = androidx.core.content.FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", file
            )
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        }.onFailure {
            scope.launch { snackbar.showSnackbar("The camera could not be opened on this device.") }
        }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val instance = VoiceRecorder(context)
            if (instance.start()) {
                recorder = instance
                recordingMs = 0L
                amplitude = 0
                recLocked = true
                recPaused = false
                holding = false
                recordDrag = 0f
                lockDrag = 0f
            } else {
                scope.launch { snackbar.showSnackbar("The microphone is unavailable right now.") }
            }
        }
    }

    fun beginRecording(locked: Boolean) {
        if (recorder != null) return
        if (hasMicPermission(context)) {
            val instance = VoiceRecorder(context)
            if (instance.start()) {
                recorder = instance
                recordingMs = 0L
                amplitude = 0
                recLocked = locked
                recPaused = false
                recordDrag = 0f
                lockDrag = 0f
            } else {
                scope.launch { snackbar.showSnackbar("The microphone is unavailable right now.") }
            }
        } else {
            micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
        }
    }

    fun finishRecording(sendIt: Boolean) {
        val active = recorder ?: return
        recorder = null
        recLocked = false
        recPaused = false
        amplitude = 0
        recordDrag = 0f
        lockDrag = 0f
        val clip = active.stop()
        // Telegram drops anything below 0.7s as "too short" instead of sending a blip.
        if (clip == null || (sendIt && clip.durationMs < 700L)) {
            clip?.file?.delete()
            if (sendIt) scope.launch { snackbar.showSnackbar("Voice message too short — hold to record") }
            return
        }
        if (!sendIt) {
            runCatching { clip.file.delete() }
            return
        }
        val reply = replyingTo
        uploading = true
        scope.launch {
            try {
                val bytes = clip.file.readBytes()
                if (bytes.size > 900_000) throw ApiException("Voice note too long (60s max).")
                val blob = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                FirestoreChat.send(
                    chat.id, "",
                    fileName = "Voice message (${formatDuration(clip.durationMs)})",
                    kind = "voice",
                    durationMs = clip.durationMs,
                    audioBlob = blob,
                    waveform = clip.waveform,
                    viewOnce = voiceListenOnce,
                    ttlSeconds = selfDestructSecs,
                    replyToId = reply?.id,
                    replyToBody = reply?.let(::replyPreviewOf),
                    onConfirmed = { ChatSounds.playSend(appContext) }
                )
                replyingTo = null
            } catch (e: Exception) {
                snackbar.showSnackbar(e.userMessage("Voice message not sent. Check your connection and try again."))
            } finally {
                uploading = false
                runCatching { clip.file.delete() }
            }
        }
    }

    LaunchedEffect(recorder != null) {
        while (recorder != null) {
            delay(45)
            val active = recorder ?: break
            if (!active.paused) {
                active.sample()
                amplitude = active.amplitude()
                recordingMs = active.elapsedMs()
            }
            if (active.isOvertime()) {
                finishRecording(sendIt = true)
                break
            }
        }
    }

    val blockedPeerId = peerUser?.id?.takeIf { it.isNotBlank() }
    val isBlocked = blockedPeerId != null && AppSettings.isUserBlocked(blockedPeerId)
    val officialPeerId = (peerUser?.id ?: chat.peer?.id ?: "").trim()
    val officialPeerUsername = (peerUser?.username ?: chat.peer?.username ?: "").trim().lowercase()
    val isOfficialNoReply = (chat.kind == "direct") && (
        officialPeerId == "official_holidaylink" ||
        officialPeerId == "official_holidaylink-developers" ||
        officialPeerUsername == "holidaylink" ||
        officialPeerUsername == "holidaylink_developers"
    )
    val isHolidayLinkBots = officialPeerId == "bot_botfather" || officialPeerUsername == "botfather" || officialPeerUsername == "holidaylink_bots"

    Box(Modifier.fillMaxSize()) {
        // One continuous background: the wallpaper now also runs behind the composer and the
        // top bar instead of stopping where the message list ends.
        ChatWallpaper(
            uri = AppSettings.state.chatWallpaper,
            solid = AppSettings.state.chatWallpaperSolid,
            preset = AppSettings.wallpaperPresetFor(chat.id),
            modifier = Modifier.matchParentSize()
        )
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            if (searching) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                    navigationIcon = {
                        IconButton(onClick = { searching = false; query = "" }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close search")
                        }
                    },
                    title = {
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner ->
                                if (query.isEmpty()) {
                                    Text("Search in chat", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                inner()
                            }
                        )
                    }
                )
            } else {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = {
                    Row(
                        Modifier.clickable {
                            if (chat.kind != "direct") onOpenGroupInfo(chat) else peerUser?.let(onOpenProfile)
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Avatar(
                            name = title,
                            photo = peerUser?.avatarUrl ?: chat.peer?.avatarUrl ?: groupInfo?.photo ?: chat.groupPhoto,
                            size = 38.dp,
                            statusUserId = chat.peer?.id,
                            // Someone with a status: their picture opens it, like WhatsApp.
                            onClick = {
                                val peerId = chat.peer?.id
                                if (chat.kind == "direct" && peerId != null && StatusRings.of(peerId) != StatusRings.Ring.NONE) {
                                    onOpenStatus(peerId)
                                } else if (chat.kind != "direct") {
                                    onOpenGroupInfo(chat)
                                } else {
                                    peerUser?.let(onOpenProfile)
                                }
                            }
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                NameText(
                                    uid = chat.peer?.id,
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                VerifiedMark(chat.peer?.id)
                                PremiumMark(chat.peer?.id)
                            }
                            if (peerTyping) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        typingLabel,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    TypingDots(
                                        color = MaterialTheme.colorScheme.primary,
                                        dotSize = 4.dp
                                    )
                                }
                            } else {
                                Text(
                                    text = when {
                                        peerOnline == true -> "online"
                                        peerUser?.lastSeen != null -> "last seen ${friendlyWhen(peerUser?.lastSeen)}"
                                        else -> peerUser?.username?.let { "@$it" } ?: chat.peer?.username?.let { "@$it" } ?: "HolidayLink"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { searching = true }) { Icon(Icons.Default.Search, "Search") }
                    peerUser?.let { peer ->
                        IconButton(onClick = { onStartCall(peer, "audio") }) {
                            Icon(Icons.Default.Call, "Voice call")
                        }
                        IconButton(onClick = { onStartCall(peer, "video") }) {
                            Icon(Icons.Default.Videocam, "Video call")
                        }
                    }
                }
            )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            val mention = remember(draft, aiBots) { parseMention(draft) }
            var groupMentionMembers by remember(chat.id) { mutableStateOf<List<org.holidaylink.app.net.User>>(emptyList()) }
            LaunchedEffect(chat.id, (chat.kind == "group")) {
                if (!(chat.kind == "group")) { groupMentionMembers = emptyList(); return@LaunchedEffect }
                val ids = runCatching { FirestoreChat.chatMembers(chat.id) }.getOrDefault(emptyList())
                    .filter { it.isNotBlank() && it != FirestoreChat.myUid() }
                groupMentionMembers = runCatching { FirestoreChat.resolvePeers(ids).values.toList() }.getOrDefault(emptyList())
            }
            val groupMentionQuery = remember(draft, (chat.kind == "group")) {
                if (!(chat.kind == "group")) null else Regex("(^|\\s)@([A-Za-z0-9_ ]{0,32})$").find(draft)?.groupValues?.getOrNull(2)
            }
            val groupMentionMatches = remember(groupMentionQuery, groupMentionMembers) {
                val q = groupMentionQuery?.trim()?.lowercase() ?: return@remember emptyList()
                groupMentionMembers.filter {
                    val name = it.displayName.lowercase()
                    val handle = it.username.lowercase()
                    q.isBlank() || name.contains(q) || handle.contains(q.removePrefix("@"))
                }.take(6)
            }
            val density = androidx.compose.ui.platform.LocalDensity.current
            // Keyboard and 3-button navigation never stack: use whichever is taller so the
            // composer sits above both the keyboard and the system navigation bar.
            val bottomInset = maxOf(
                WindowInsets.ime.getBottom(density),
                WindowInsets.navigationBars.getBottom(density)
            )
            Column(Modifier.padding(bottom = with(density) { bottomInset.toDp() })) {
                if ((chat.kind == "group") && groupMentionQuery != null && groupMentionMatches.isNotEmpty() && !recording && !sending) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 2.dp) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            groupMentionMatches.forEach { member ->
                                val label = member.displayName.ifBlank { "@${member.username}" }
                                val handle = member.username.ifBlank { member.displayName.replace(" ", "") }
                                Row(
                                    Modifier.fillMaxWidth().clickable {
                                        val newDraft = draft.replace(Regex("(^|\\s)@([A-Za-z0-9_ ]{0,32})$"), "$1@${handle} ")
                                        draft = newDraft
                                    }.padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(32.dp)) {
                                        Box(contentAlignment = Alignment.Center) { Text(label.take(1).uppercase(), style = MaterialTheme.typography.labelMedium) }
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(label, style = MaterialTheme.typography.bodyMedium)
                                        if (member.username.isNotBlank()) Text("@${member.username}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
                if (isBlocked && blockedPeerId != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "You blocked this contact. Unblock to keep chatting.",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = { AppSettings.setUserBlocked(blockedPeerId, false) }) {
                            Text(tr("Unblock"))
                        }
                    }
                } else if (isOfficialNoReply) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "This is an official HolidayLink account. You can message HolidayLink Bots for help.",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                if (mention != null && !sending && !aiSending) {
                    val (handle, botId, instruction) = mention
                    Row(
                        Modifier.fillMaxWidth()
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .clickable {
                                aiSending = true
                                scope.launch {
                                    try {
                                        val text = aiAnswerText(context, uid, instruction, botId)
                                        if (text.isBlank()) {
                                            snackbar.showSnackbar("HolidayLink AI couldn't answer.")
                                        } else {
                                            FirestoreChat.send(chat.id, text, kind = "text")
                                            draft = ""
                                            snackbar.showSnackbar("Sent via $handle")
                                        }
                                    } catch (e: Exception) {
                                        snackbar.showSnackbar("HolidayLink AI couldn't answer.")
                                    }
                                    aiSending = false
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.AutoAwesome, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Send via $handle",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                ComposerLinkPreview(draft)
                BotCommandBar(chat.peer?.id) { draft = it }
                ChatComposer(
                    draft = draft,
                    onDraftChange = { draft = it },
                    editingId = editingId,
                    replyPreview = replyingTo?.let { replyPreviewOf(it).take(80) },
                    onCancelReply = { replyingTo = null; editingId = null; draft = "" },
                    sending = sending || uploading,
                    recording = recording,
                    recordingMs = recordingMs,
                    amplitude = amplitude,
                    recordDrag = recordDrag,
                    lockDrag = lockDrag,
                    recLocked = recLocked,
                    recPaused = recorder?.paused == true,
                    listenOnce = voiceListenOnce,
                    onListenOnceChange = { voiceListenOnce = it },
                    onAttach = { showAttach = true },
                    onStickers = { showStickers = true },
                    onSend = { send() },
                    onPressStart = {
                        beginRecording(locked = false)
                        holding = recorder != null
                    },
                    onReleaseHold = {
                        recordDrag = 0f
                        lockDrag = 0f
                        if (holding && recorder != null && !recLocked) {
                            holding = false
                            finishRecording(sendIt = true)
                        } else {
                            holding = false
                        }
                    },
                    onSlideLock = {
                        if (recorder != null && !recLocked) {
                            recLocked = true
                            holding = false
                            recordDrag = 0f
                            lockDrag = 0f
                        }
                    },
                    onSlideCancel = {
                        recordDrag = 0f
                        lockDrag = 0f
                        if (recorder != null && !recLocked) {
                            holding = false
                            finishRecording(sendIt = false)
                        }
                    },
                    onRecordDrag = { recordDrag = it },
                    onLockDrag = { lockDrag = it },
                    onStopRecording = { finishRecording(sendIt = true) },
                    onCancelRecording = { finishRecording(sendIt = false) },
                    onTogglePause = {
                        recorder?.let {
                            if (it.setPaused(!it.paused)) recPaused = it.paused
                        }
                    }
                )
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
            if (searching && query.isNotBlank()) {
                ChatSearchResults(
                    messages = messages,
                    query = query,
                    myUid = uid,
                    peerLabel = title,
                    onPick = { id ->
                        searching = false
                        query = ""
                        val i = messages.indexOfFirst { it.id == id }
                        if (i >= 0) {
                            highlightId = id
                            scope.launch { listState.animateScrollToItem(i) }
                        }
                    }
                )
                return@Column
            }
            if (error.isNotBlank() && messages.isEmpty()) {
                ErrorState(error) { error = "" }
                return@Column
            }
            if (messages.isEmpty() && outbox.isEmpty()) {
                Box(Modifier.fillMaxSize()) {
                    EmptyConversation(title = title)
                    ConversationStarter(peerId = chat.peer?.id) { ref ->
                        scope.launch { runCatching { FirestoreChat.send(chat.id, "", kind = "sticker", imageUrl = ref, onConfirmed = { ChatSounds.playSend(appContext) }) } }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    // Hidden for the single frame before the first jump to the newest message.
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (positioned) 1f else 0f },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(shownMessages, key = { _, m -> m.id }) { index, message ->
                        val day = dayOf(message)
                        val prevDay = if (index > 0) dayOf(shownMessages[index - 1]) else null
                        val flash by androidx.compose.animation.animateColorAsState(
                            if (highlightId == message.id) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                            else androidx.compose.ui.graphics.Color.Transparent,
                            androidx.compose.animation.core.tween(450),
                            label = "messageFlash"
                        )
                        Column(Modifier.fillMaxWidth().background(flash)) {
                            if (day != null && day != prevDay) {
                            DateSeparator(dayLabel(day))
                        }
                        if (index == unreadAnchor) {
                            UnreadDivider()
                        }
                        FsMessageBubble(
                            message = message,
                            mine = message.senderId == uid,
                            myUid = uid,
                            // Blue ticks need both people to allow them; a group has no single
                            // peer to ask, so only the local switch applies there.
                            receipts = AppSettings.state.readReceipts &&
                                (peerUser?.readReceipts ?: true),
                            starred = AppSettings.isMessageStarred(chat.id, message.id),
                            pending = message.senderId == uid && !message.read && message.text in pendingTexts,
                            senderName = if (isGroupChat && message.senderId != uid) {
                                SenderNameCache.names[message.senderId] ?: "…"
                            } else null,
                            senderPhoto = if (isGroupChat && message.senderId != uid) {
                                SenderNameCache.users[message.senderId]?.avatarUrl
                            } else null,
                            onSenderClick = if (isGroupChat && message.senderId != uid) {
                                { SenderNameCache.users[message.senderId]?.let(onOpenProfile) }
                            } else null,
                            senderTag = if (isGroupChat && message.senderId != uid) {
                                groupInfo?.let { info ->
                                    info.memberTags[message.senderId]
                                        ?: if (info.isAdmin(message.senderId)) "Admin" else null
                                }
                            } else null,
                            onLongPress = { sheetFor = message },
                            onOpenImage = { photoUrl = it },
                            replyText = message.replyToId?.let { messagesById[it] }?.let(::replyPreviewOf),
                            onJumpTo = { targetId ->
                                val i = shownMessages.indexOfFirst { it.id == targetId }
                                if (i >= 0) {
                                    highlightId = targetId
                                    scope.launch { listState.animateScrollToItem(i) }
                                }
                            },
                            onOpenStatusMention = onOpenStatusMention,
                            onReact = { emoji ->
                                val reacted = message.reactions[emoji]?.contains(uid) == true
                                scope.launch {
                                    runCatching { FirestoreChat.react(chat.id, message.id, emoji, !reacted) }
                                        .onFailure { snackbar.showSnackbar("Couldn't react") }
                                }
                            },
                            onOpenViewOnce = { target ->
                                if (target.senderId == uid) {
                                    scope.launch { snackbar.showSnackbar("View-once: the recipient opens it one time.") }
                                } else {
                                    viewOnceTarget = target
                                }
                            },
                            onSwipeReply = {
                                editingId = null
                                replyingTo = message
                            }
                        )
                        }
                    }
                    // Messages that are still travelling: they show the upload progress and
                    // a retry button when something went wrong.
                    items(outbox, key = { it.localId }) { item ->
                        OutgoingBubble(
                            item = item,
                            onRetry = { retryOutgoing(item) },
                            onDiscard = { OutboxStore.remove(chat.id, item.localId) }
                        )
                    }
                    // WhatsApp's typing bubble: three moving dots in an incoming bubble at the
                    // very bottom, so the reply reads as being written rather than just announced.
                    if (peerTyping) {
                        item(key = "typing-bubble") { TypingBubble() }
                    }
                }
            }
        }
            // WhatsApp/Telegram-style: only shows when you have scrolled away from the newest.
            if (!atBottom && (messages.isNotEmpty() || outbox.isNotEmpty())) {
                SmallFloatingActionButton(
                    onClick = {
                        val total = shownMessages.size + outbox.size + (if (peerTyping) 1 else 0)
                        if (total > 0) scope.launch { listState.animateScrollToItem(total - 1) }
                    },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 14.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.primary
                ) { Icon(Icons.Default.KeyboardArrowDown, "Scroll to latest") }
            }
        }
    }
    }

    photoUrl?.let { url -> PhotoViewer(url = url, onDismiss = { photoUrl = null }) }

    // Everything the user picks goes through the editor first, exactly like WhatsApp.
    val editor = editorFor
    if (editor != null) {
        MediaEditorDialog(
            kind = editor.kind,
            file = editor.file,
            fileName = editor.fileName,
            mimeType = editor.mimeType,
            onCancel = { editorFor = null },
            onSend = { caption, rotation, trimStart, trimEnd, cropRect, overlays, strokes, _, _ ->
                editorFor = null
                scope.launch {
                    val hasEdits = editor.kind == "image" &&
                        (rotation != 0 || !cropRect.isIdentity() || overlays.isNotEmpty() || strokes.isNotEmpty())
                    val editedSource = if (hasEdits) {
                        val rendered = withContext(Dispatchers.IO) {
                            MediaEditor.applyPhotoEdits(editor.file, rotation, cropRect, overlays, strokes)
                        }
                        if (rendered != null) editor.copy(file = rendered) else {
                            snackbar.showSnackbar("Some photo edits could not be applied; sending the original photo instead.")
                            editor
                        }
                    } else editor
                    enqueueMedia(editedSource, caption, if (editedSource === editor) rotation else 0, trimStart, trimEnd)
                }
            }
        )
    }

    // ---------------------------------------------------------------- sheets

    val sheetMsg = sheetFor
    if (sheetMsg != null) {
        val mine = sheetMsg.senderId == uid
        // Nothing to react to, copy or forward on a deleted row or a call log entry.
        val placeholder = sheetMsg.deleted || sheetMsg.type == "call"
        // WhatsApp rule: text messages editable within 2 minutes of sending.
        val editable = mine && sheetMsg.type == "text" && runCatching {
            val created = sheetMsg.createdAt?.seconds ?: 0
            (org.holidaylink.app.net.ServerClock.nowMs() / 1000 - created) < 120
        }.getOrDefault(false)
        ModalBottomSheet(
            onDismissRequest = { sheetFor = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 8.dp)) {
                if (placeholder) {
                    SheetAction("Message info", Icons.Default.Info, {
                        infoFor = sheetMsg
                        sheetFor = null
                    })
                } else {
                // Quick reactions (WhatsApp/Telegram). Tapping again removes your reaction.
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("👍", "❤️", "😂", "😮", "😢", "🙏").forEach { emoji ->
                        val reacted = sheetMsg.reactions[emoji]?.contains(uid) == true
                        Text(
                            emoji,
                            modifier = Modifier
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .background(
                                    if (reacted) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                    else Color.Transparent
                                )
                                .clickable {
                                    scope.launch {
                                        runCatching { FirestoreChat.react(chat.id, sheetMsg.id, emoji, !reacted) }
                                            .onFailure { snackbar.showSnackbar("Couldn't react") }
                                    }
                                    sheetFor = null
                                }
                                .padding(8.dp),
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                }
                if (!mine) {
                    SheetAction("Reply", Icons.Default.Reply, {
                        replyingTo = sheetMsg
                        sheetFor = null
                    })
                } else {
                    SheetAction("Reply", Icons.Default.Reply, {
                        replyingTo = sheetMsg
                        sheetFor = null
                    })
                    if (editable) {
                        SheetAction("Edit", Icons.Default.Edit, {
                            editingId = sheetMsg.id
                            draft = sheetMsg.text
                            sheetFor = null
                        })
                    }
                    SheetAction("Delete for everyone", Icons.Default.Delete, {
                        scope.launch {
                            // The row survives with its content stripped, so both phones show
                            // "This message was deleted" where it used to be.
                            runCatching { FirestoreChat.markDeleted(chat.id, sheetMsg.id) }
                                .onFailure { snackbar.showSnackbar("Couldn't delete that message") }
                        }
                        sheetFor = null
                    })
                }
                SheetAction("Forward", Icons.Default.Forward, {
                    forwardMsg = sheetMsg
                    sheetFor = null
                })
                val stickerRef = sheetMsg.imageUrl.orEmpty()
                val stickerMessage = sheetMsg.type == "sticker" && stickerRef.isNotBlank()
                if (stickerMessage) {
                    val inFavourites = favouriteStickers.contains(stickerRef)
                    SheetAction(
                        if (inFavourites) "Remove from Favourites" else "Add to Favourites",
                        if (inFavourites) Icons.Default.Star else Icons.Default.StarBorder
                    ) {
                        sheetFor = null
                        scope.launch {
                            val added = MonetiseStore.toggleFavourite(context, uid, stickerRef)
                            snackbar.showSnackbar(if (added) "Added to Favourites" else "Removed from Favourites")
                        }
                    }
                }
                val starredMsg = AppSettings.isMessageStarred(chat.id, sheetMsg.id)
                SheetAction(if (starredMsg) "Unstar message" else "Star message", if (starredMsg) Icons.Default.Star else Icons.Default.StarBorder) {
                    AppSettings.setMessageStarred(chat.id, sheetMsg.id, !starredMsg)
                    sheetFor = null
                }
                SheetAction("Copy text", Icons.Default.ContentCopy, {
                    copyToClipboard(context, sheetMsg.text)
                    sheetFor = null
                })
                SheetAction("Delete for me", Icons.Default.VisibilityOff, {
                    AppSettings.setMessageHidden(chat.id, sheetMsg.id, true)
                    sheetFor = null
                    scope.launch { snackbar.showSnackbar("Deleted for you") }
                })
                SheetAction("Message info", Icons.Default.Info, {
                    infoFor = sheetMsg
                    sheetFor = null
                })
                if (!mine) {
                    SheetAction("Report", Icons.Default.Flag, {
                        reportTarget = sheetMsg
                        sheetFor = null
                    })
                }
                }
            }
        }
    }

    val fwd = forwardMsg
    if (fwd != null) {
        ModalBottomSheet(
            onDismissRequest = { forwardMsg = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
                Text(
                    "Forward to…",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 4.dp)
                )
                if (forwardChats.isEmpty()) {
                    Text(
                        "Loading your chats…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 8.dp)
                    )
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                        items(forwardChats, key = { it.id }) { row ->
                            val label = forwardNames[row.peerId]
                                ?: row.title.ifBlank {
                                    if (row.isGroup || row.isBroadcast || row.isCommunity) "Group" else "Contact"
                                }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        scope.launch {
                                            runCatching {
                                                FirestoreChat.send(
                                                    chatId = row.id,
                                                    text = fwd.text,
                                                    imageUrl = fwd.imageUrl,
                                                    fileUrl = fwd.fileUrl,
                                                    fileName = fwd.fileName,
                                                    kind = fwd.type,
                                                    durationMs = fwd.durationMs,
                                                    audioBlob = fwd.audioBlob,
                                                    waveform = fwd.waveform
                                                )
                                            }.onSuccess { snackbar.showSnackbar("Forwarded") }
                                                .onFailure { snackbar.showSnackbar("Couldn't forward") }
                                        }
                                        forwardMsg = null
                                    }
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Avatar(
                                    name = label,
                                    photo = null,
                                    online = false,
                                    size = 40.dp
                                )
                                Spacer(Modifier.width(14.dp))
                                Text(
                                    label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAttach) {
        ModalBottomSheet(
            onDismissRequest = { showAttach = false },
            sheetState = rememberModalBottomSheetState()
        ) {
            AttachSheet(
                viewOnce = viewOnceSend,
                onViewOnceChange = { viewOnceSend = it },
                selfDestructSecs = selfDestructSecs,
                onSelfDestructChange = { selfDestructSecs = it },
                onImage = {
                    showAttach = false
                    imagePicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onVideo = {
                    showAttach = false
                    videoPicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                },
                onDocument = {
                    showAttach = false
                    filePicker.launch(arrayOf("*/*"))
                },
                onCamera = {
                    showAttach = false
                    if (hasCameraPermission(context)) {
                        pendingCamera = true
                    } else {
                        cameraPermission.launch(Manifest.permission.CAMERA)
                    }
                }
            )
        }
    }

    if (showStickers) {
        EmojiStickerSheet(
            onDismiss = { showStickers = false },
            // Emoji go into the message box and the sheet stays open for the next one.
            onEmoji = { emoji -> draft += emoji },
            onSticker = { stickerRef ->
                showStickers = false
                        scope.launch {
                    runCatching { FirestoreChat.send(chat.id, "", kind = "sticker", imageUrl = stickerRef, onConfirmed = { ChatSounds.playSend(appContext) }) }
                        .onFailure { snackbar.showSnackbar("Sticker not sent. Check your connection and try again.") }
                }
            },
            onCustomSticker = { file ->
                showStickers = false
                        scope.launch {
                    runCatching {
                        val url = CustomStickers.urlFor(file)
                        FirestoreChat.send(chat.id, "", kind = "sticker", imageUrl = url, onConfirmed = { ChatSounds.playSend(appContext) })
                    }.onFailure {
                        snackbar.showSnackbar(it.userMessage("Sticker not sent. Check your connection and try again."))
                    }
                }
            },
            onOpenPremium = onOpenPremium
        )
    }

    val onceTarget = viewOnceTarget
    if (onceTarget != null) {
        SecureViewOnceDialog(
            imageUrl = onceTarget.imageUrl,
            fileUrl = onceTarget.fileUrl,
            audioBlob = onceTarget.audioBlob,
            audioWaveform = onceTarget.waveform,
            audioId = onceTarget.id,
            onClose = {
                viewOnceTarget = null
                scope.launch {
                    val storagePath = onceTarget.fileUrl?.let { urlToStoragePath(it) }
                    runCatching { FirestoreChat.consumeViewOnce(chat.id, onceTarget, storagePath) }
                }
            }
        )
    }

    val reportMsg = reportTarget
    if (reportMsg != null) {
        ReportDialog(
            onDismiss = { reportTarget = null },
            onSubmit = { reason ->
                reportTarget = null
                scope.launch {
                    runCatching {
                        FirebaseBackend.db.collection("reports").add(
                            mapOf(
                                "reporterId" to uid,
                                "chatId" to chat.id,
                                "messageId" to reportMsg.id,
                                "senderId" to reportMsg.senderId,
                                "reason" to reason,
                                "createdAt" to ServerClock.now()
                            )
                        ).await()
                    }.onSuccess { snackbar.showSnackbar("Thanks — the report was sent for review.") }
                        .onFailure { snackbar.showSnackbar("We couldn't send that report.") }
                }
            }
        )
    }

    val info = infoFor
    if (info != null) {
        MessageInfoDialog(
            chatId = chat.id,
            message = info,
            myUid = uid,
            receipts = AppSettings.state.readReceipts && (peerUser?.readReceipts ?: true)
        ) { infoFor = null }
    }
}

/** Resolve an @ai/@bot instruction into sendable text (Study Buddy brain). */
private suspend fun aiAnswerText(context: Context, uid: String, instruction: String, botId: String?): String {
    val action = StudyBuddy.ask(context, uid, instruction)
    return when (action) {
        is StudyBuddy.AiAction.Reply -> action.text
        is StudyBuddy.AiAction.SendMessage -> action.text
        is StudyBuddy.AiAction.Clarify -> action.text
        else -> ""
    }.let { text ->
        // Bot persona instructions apply when a bot was mentioned.
        if (!botId.isNullOrBlank() && text.isBlank()) "" else text
    }
}

private fun urlToStoragePath(url: String): String? {
    // https://firebasestorage.googleapis.com/.../o/<encoded-path>?alt=media
    return runCatching {
        val after = url.substringAfter("/o/", "")
        if (after.isBlank()) null else java.net.URLDecoder.decode(after.substringBefore("?"), "UTF-8")
    }.getOrNull()
}

/** In-chat search results (tap a hit to jump to it in the conversation). */
@Composable
private fun ChatSearchResults(
    messages: List<FirestoreChat.ChatMessage>,
    query: String,
    myUid: String,
    peerLabel: String,
    onPick: (String) -> Unit
) {
    val found = remember(messages, query) {
        val q = query.trim()
        if (q.isEmpty()) emptyList()
        else messages.filter { it.text.contains(q, ignoreCase = true) }
    }
    if (found.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No messages found", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(found, key = { it.id }) { msg ->
            Column(
                Modifier.fillMaxWidth()
                    .clickable { onPick(msg.id) }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    if (msg.senderId == myUid) "You" else peerLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    msg.text.ifBlank { "[attachment]" },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** WhatsApp-style message info: status, time, edit marker and reactions. */
@Composable
private fun MessageInfoDialog(
    chatId: String,
    message: FirestoreChat.ChatMessage,
    myUid: String,
    receipts: Boolean = true,
    onDismiss: () -> Unit
) {
    val mine = message.senderId == myUid
    val sentText = message.createdAt?.let { ts ->
        runCatching {
            android.text.format.DateFormat.format("MMM d, yyyy • h:mm a", ts.toDate()).toString()
        }.getOrNull()
    } ?: "—"
    val status = when {
        !mine -> "Received"
        // With read receipts off on either side the tick stays grey, so this dialog must not
        // leak the one thing the conversation has deliberately hidden.
        message.read && receipts -> "Read"
        message.read || message.delivered -> "Delivered"
        else -> "Sent"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Close")) } },
        title = { Text("Message info") },
        text = {
            Column {
                Text("Status: $status", style = MaterialTheme.typography.bodyMedium)
                Text("Sent: $sentText", style = MaterialTheme.typography.bodyMedium)
                if (message.edited) Text("Edited", style = MaterialTheme.typography.bodyMedium)
                if (message.reactions.isNotEmpty()) {
                    Text(
                        "Reactions: " + message.reactions.keys.joinToString(" "),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Text(
                    "ID: $chatId/${message.id}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}

// ------------------------------------------------------------------ bubbles

/** WhatsApp-style status mention card: the mention lands in the chat, nothing shows in the status. */
@Composable
private fun ChatStatusMentionCard(
    message: FirestoreChat.ChatMessage,
    mine: Boolean,
    onOpen: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val group = message.mentionedGroup?.takeIf { it.isNotBlank() }
    val title = when {
        mine && group != null -> "You mentioned $group in your status"
        mine -> "You mentioned them in your status"
        group != null -> "Mentioned $group in their status"
        else -> "Mentioned you in their status"
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(primary.copy(alpha = 0.12f))
            .clickable(onClick = onOpen)
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(primary.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Campaign, null, tint = primary, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val preview = message.replyToBody?.takeIf { it.isNotBlank() }
                if (preview != null) {
                    Text(
                        preview,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(primary)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Visibility, null, tint = Color.White, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                "View status",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun FsMessageBubble(
    message: FirestoreChat.ChatMessage,
    mine: Boolean,
    myUid: String,
    starred: Boolean,
    pending: Boolean,
    onLongPress: () -> Unit,
    onOpenImage: (String) -> Unit,
    onReact: (String) -> Unit,
    onJumpTo: (String) -> Unit,
    onOpenStatusMention: (String) -> Unit = {},
    onOpenViewOnce: (FirestoreChat.ChatMessage) -> Unit,
    onSwipeReply: () -> Unit = {},
    receipts: Boolean = true,
    /** Group chats: who wrote this (null in direct chats and for your own messages). */
    senderName: String? = null,
    senderTag: String? = null,
    /** Group chats: the sender's small picture, and what tapping their name/picture does. */
    senderPhoto: String? = null,
    onSenderClick: (() -> Unit)? = null,
    /** Live description of the message this one replies to (overrides the stored text). */
    replyText: String? = null
) {
    // Bubble colours follow the chat theme picked in Settings › Appearance.
    val (bubbleColor, textColor) = ChatThemes.bubbleColors(ChatThemes.byId(AppSettings.state.chatTheme), mine)
    // The full-screen in-app video player, opened by tapping a video bubble.
    var playingVideo by remember { mutableStateOf<java.io.File?>(null) }

    // A message deleted for everyone and a call log entry carry no content of their own,
    // so they get a plain pill and cannot be replied to or swiped.
    if (message.deleted || message.type == "call") {
        SystemBubble(message = message, mine = mine)
        return
    }

    // Swipe a message into the empty side of the row to reply, like Telegram: right for
    // messages you received, left for your own. Only horizontal drags are taken, so
    // scrolling the conversation up and down still works.
    var dragX by remember(message.id) { mutableFloatStateOf(0f) }
    val haptics = rememberHaptics()
    var swipeArmed by remember(message.id) { mutableStateOf(false) }
    val triggerPx = with(androidx.compose.ui.platform.LocalDensity.current) { 54.dp.toPx() }
    // Own bubbles sit against the right edge, so they can only travel left without leaving
    // the screen; received bubbles sit against the left edge and travel right.
    val travel = if (mine) -triggerPx * 1.5f..0f else 0f..triggerPx * 1.5f

    Box(Modifier.fillMaxWidth()) {
        if (kotlin.math.abs(dragX) > 4f) {
            Icon(
                Icons.Default.Reply,
                contentDescription = "Swipe to reply",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                    alpha = (kotlin.math.abs(dragX) / triggerPx).coerceIn(0.15f, 1f)
                ),
                modifier = Modifier
                    .align(if (mine) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(horizontal = 8.dp)
                    .size(20.dp)
            )
        }
        Column(
            Modifier.fillMaxWidth().padding(vertical = 1.dp)
                .offset { androidx.compose.ui.unit.IntOffset(dragX.toInt(), 0) }
                .pointerInput(message.id) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (kotlin.math.abs(dragX) >= triggerPx) onSwipeReply()
                            dragX = 0f
                            swipeArmed = false
                        },
                        onDragCancel = { dragX = 0f; swipeArmed = false },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            dragX = (dragX + amount).coerceIn(travel.start, travel.endInclusive)
                            // One buzz at the moment the swipe becomes "reply", like Telegram.
                            val past = kotlin.math.abs(dragX) >= triggerPx
                            if (past && !swipeArmed) haptics.threshold()
                            swipeArmed = past
                        }
                    )
                },
            horizontalAlignment = if (mine) Alignment.End else Alignment.Start
        ) {
        val isStickerMessage = message.type == "sticker" && !message.imageUrl.isNullOrBlank()
        val isStatusMention = message.statusMention && !message.statusId.isNullOrBlank()
        Box(
            Modifier
                .widthIn(max = 300.dp)
                .then(
                    if (isStickerMessage) Modifier
                    else Modifier
                        .clip(
                            RoundedCornerShape(
                                topStart = 16.dp, topEnd = 16.dp,
                                bottomStart = if (mine) 16.dp else 4.dp,
                                bottomEnd = if (mine) 4.dp else 16.dp
                            )
                        )
                        .background(bubbleColor)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
                .combinedClickable(
                    onClick = {
                        if (isStickerMessage) {
                            haptics.select()
                            onLongPress()
                        }
                    },
                    onLongClick = { haptics.longPress(); onLongPress() }
                )
        ) {
            Column {
                if (senderName != null) {
                    Row(
                        Modifier
                            .padding(bottom = 2.dp)
                            .then(if (onSenderClick != null) Modifier.clickable { onSenderClick() } else Modifier),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Very small picture before the name, like WhatsApp groups.
                        Avatar(name = senderName, photo = senderPhoto, size = 18.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            senderName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = senderColor(message.senderId),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (!senderTag.isNullOrBlank()) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                senderTag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                if (message.replyToBody != null && !isStatusMention) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 6.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                            .clickable { message.replyToId?.let(onJumpTo) }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Column {
                            message.replyToName?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                replyText?.takeIf { it.isNotBlank() } ?: message.replyToBody,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (message.viewOnce && (message.imageUrl != null || message.fileUrl != null || message.audioBlob != null)) {
                    ViewOnceRow(mine = mine, onOpen = { onOpenViewOnce(message) })
                } else if (message.type == "sticker" && !message.imageUrl.isNullOrBlank()) {
                    val stickerUrl = message.imageUrl.orEmpty()
                    // Uploaded Lottie stickers (admin packs) are served from the sticker file route.
                    val isLottieFile = stickerUrl.contains("/monetise/stickers/file/")
                    if (stickerUrl.startsWith("http") && !isLottieFile && !stickerUrl.substringBefore('?').endsWith(".json", true)) {
                        // A sticker the sender made from a picture.
                        RemoteImage(
                            url = stickerUrl,
                            modifier = Modifier.size(164.dp).padding(2.dp),
                            preserveAspect = true
                        )
                    } else {
                        AnimatedSticker(
                            url = message.imageUrl,
                            assetPath = stickerAssetPath(message.imageUrl),
                            size = 164.dp,
                            modifier = Modifier.padding(2.dp)
                        )
                    }
                } else if (message.audioBlob != null) {
                    BlobVoicePlayer(
                        messageId = message.id,
                        blob = message.audioBlob,
                        name = message.fileName ?: "Voice message (${formatDuration(message.durationMs ?: 0L)})",
                        waveform = message.waveform
                    )
                    Spacer(Modifier.height(6.dp))
                    if (message.text.isNotBlank()) {
                        Text(linkify(message.text, if (mine) textColor else MaterialTheme.colorScheme.primary), style = MaterialTheme.typography.bodyMedium, color = textColor)
                    }
                } else {
                    message.imageUrl?.let { url ->
                        RemoteImage(
                            url = url,
                            modifier = Modifier.widthIn(max = 260.dp).heightIn(max = 320.dp)
                                .clip(RoundedCornerShape(12.dp))
                                // combinedClickable: a plain clickable swallowed the long
                                // press, so the delete/reply menu could never open on a picture.
                                .combinedClickable(onClick = { onOpenImage(url) }, onLongClick = { haptics.longPress(); onLongPress() }),
                            preserveAspect = true
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    message.fileUrl?.let { url ->
                        if (message.type == "video") {
                            // WhatsApp-style video: a thumbnail with a play button that
                            // opens the in-app full-screen player (no other app needed).
                            VideoBubble(
                                url = url,
                                name = message.fileName ?: "Video",
                                onOpen = { file -> playingVideo = file }
                            )
                        } else if (isAudioFileName(message.fileName)) {
                            // Songs/recordings picked from storage play right here in the chat
                            // instead of being handed to a browser.
                            VoicePlayer(url, message.fileName ?: "Audio", hearKey = message.id)
                        } else {
                            FsFileRow(
                                name = message.fileName ?: "File",
                                kind = message.type,
                                url = url
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    if (isStatusMention) {
                        ChatStatusMentionCard(
                            message = message,
                            mine = mine,
                            onOpen = { message.statusId?.let(onOpenStatusMention) }
                        )
                    } else {
                        if (message.text.isNotBlank()) {
                            Text(linkify(message.text, if (mine) textColor else MaterialTheme.colorScheme.primary), style = MaterialTheme.typography.bodyMedium, color = textColor)
                        }
                        BotButtons(message.markup, myUid, message.senderId, message.id)
                        LinkPreviewCard(message.text)
                    }
                }
            }
        }
        if (message.reactions.isNotEmpty()) {
            Row(
                Modifier.padding(top = 2.dp, start = 2.dp, end = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                message.reactions.forEach { (emoji, uids) ->
                    val mineReacted = uids.contains(myUid)
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (mineReacted) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                            .clickable { haptics.select(); onReact(emoji) }
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(emoji, style = MaterialTheme.typography.labelMedium)
                        if (uids.size > 1) {
                            Spacer(Modifier.width(3.dp))
                            Text(
                                "${uids.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
        Row(Modifier.padding(horizontal = 6.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
            if (starred) {
                Icon(
                    Icons.Default.Star,
                    "Starred",
                    Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                clockOf(message.createdAt?.toDate()?.toInstant()?.toString()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (message.edited) {
                Spacer(Modifier.width(4.dp))
                Text(
                    "edited",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                )
            }
            if (message.expiresAt != null) {
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Default.Timer, "Self-destructs", Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (mine) {
                Spacer(Modifier.width(4.dp))
                // Sent (single grey) → delivered (double grey) → read (double blue).
                // `delivered` is set by the recipient's device, so a freshly sent message
                // stays on a single tick until it actually arrives — not immediately.
                StatusTick(
                    when {
                        message.pending -> "pending"
                        message.read -> "read"
                        message.delivered -> "delivered"
                        else -> "sent"
                    },
                    receipts
                )
            }
        }
        }
    }
    playingVideo?.let { file ->
        VideoPlayerDialog(file = file, onDismiss = { playingVideo = null })
    }
}

/**
 * The rows that stand in for content that is gone or was never a message: "This message was
 * deleted" after a delete-for-everyone, and the call log (missed, declined or the length of
 * a call that was picked up). Both stay in the thread so it still reads in order.
 */
@Composable
private fun SystemBubble(message: FirestoreChat.ChatMessage, mine: Boolean) {
    val deleted = message.deleted
    val video = message.callKind == "video"
    val seconds = message.callSeconds ?: 0
    val label = when {
        deleted -> "This message was deleted"
        message.callStatus == "missed" -> if (video) "Missed video call" else "Missed voice call"
        message.callStatus == "declined" -> if (video) "Declined video call" else "Declined voice call"
        message.callStatus == "failed" -> if (video) "Video call didn't connect" else "Voice call didn't connect"
        seconds > 0 -> if (video) "Video call · ${formatDuration(seconds * 1000)}"
        else "Voice call · ${formatDuration(seconds * 1000)}"
        else -> if (video) "Video call" else "Voice call"
    }
    val tint = when {
        deleted -> MaterialTheme.colorScheme.onSurfaceVariant
        message.callStatus == "missed" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 1.dp),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start
    ) {
        Row(
            Modifier.widthIn(max = 300.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f))
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (deleted) Icons.Default.Block else if (video) Icons.Default.Videocam else Icons.Default.Call,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                fontStyle = if (deleted) FontStyle.Italic else FontStyle.Normal,
                color = if (deleted) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.width(8.dp))
            Text(
                clockOf(message.createdAt?.toDate()?.toInstant()?.toString()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun FsFileRow(name: String, kind: String, url: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val extension = if (kind == "video") "mp4" else "bin"
    var busy by remember(url) { mutableStateOf(false) }
    var cached by remember(url) { mutableStateOf(MediaCache.cached(context, url, extension) != null) }
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
            .clickable {
                if (busy) return@clickable
                busy = true
                scope.launch {
                    // Downloaded once, then opened from the app cache every time after.
                    val file = MediaCache.fetch(context, url, extension)
                    busy = false
                    cached = file != null && file.exists()
                    if (file == null) {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))
                                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                        return@launch
                    }
                    runCatching {
                        val uri = androidx.core.content.FileProvider.getUriForFile(
                            context, "${context.packageName}.fileprovider", file
                        )
                        context.startActivity(
                            android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, if (kind == "video") "video/*" else mimeForFile(name))
                                addFlags(
                                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                        android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                                )
                            }
                        )
                    }
                }
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                Icons.Default.Description,
                null,
                Modifier.size(22.dp),
                tint = if (cached) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

/** MIME used when handing a cached document to another app. */
private fun mimeForFile(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "pdf" -> "application/pdf"
    "doc" -> "application/msword"
    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    "xls" -> "application/vnd.ms-excel"
    "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    "ppt" -> "application/vnd.ms-powerpoint"
    "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    "txt" -> "text/plain"
    "zip" -> "application/zip"
    "mp4" -> "video/mp4"
    "3gp" -> "video/3gpp"
    "mkv" -> "video/x-matroska"
    "mp3" -> "audio/mpeg"
    "m4a" -> "audio/mp4"
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    else -> "*/*"
}

/**
 * A video message, WhatsApp-style: the first frame as the thumbnail with a play button
 * over it. Tapping opens the in-app full-screen player — the file is downloaded once and
 * then replayed straight from the app cache, no other app involved.
 */
@Composable
private fun VideoBubble(url: String, name: String, onOpen: (java.io.File) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(url) { mutableStateOf(false) }
    var thumb by remember(url) { mutableStateOf<android.graphics.Bitmap?>(null) }

    LaunchedEffect(url) {
        // A cached file gets its real first frame; otherwise the dark placeholder shows
        // until the first tap downloads it (and the thumb then appears for replays).
        val cached = MediaCache.cached(context, url, "mp4") ?: return@LaunchedEffect
        thumb = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = android.media.MediaMetadataRetriever()
                retriever.setDataSource(cached.absolutePath)
                val frame = retriever.getFrameAtTime(0)
                retriever.release()
                frame
            }.getOrNull()
        }
    }

    Box(
        Modifier.width(220.dp).height(150.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black)
            .clickable {
                if (busy) return@clickable
                val alreadyCached = MediaCache.cached(context, url, "mp4")
                if (alreadyCached != null) {
                    onOpen(alreadyCached)
                } else {
                    busy = true
                    scope.launch {
                        val file = MediaCache.fetch(context, url, "mp4")
                        busy = false
                        if (file != null) {
                            // First frame for the bubble now that it lives on this phone.
                            thumb = withContext(Dispatchers.IO) {
                                runCatching {
                                    val retriever = android.media.MediaMetadataRetriever()
                                    retriever.setDataSource(file.absolutePath)
                                    val frame = retriever.getFrameAtTime(0)
                                    retriever.release()
                                    frame
                                }.getOrNull()
                            }
                            onOpen(file)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        thumb?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(23.dp))
                .background(Color.Black.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
            } else {
                Icon(Icons.Default.PlayArrow, "Play video", tint = Color.White, modifier = Modifier.size(28.dp))
            }
        }
    }
}

/**
 * The in-app video viewer: full-screen playback with the platform's own controls
 * (play/pause, seek, fullscreen) plus a close button — same feel as opening a video
 * inside WhatsApp instead of bouncing out to another player app.
 */
@Composable
private fun VideoPlayerDialog(file: java.io.File, onDismiss: () -> Unit) {
    var videoView by remember { mutableStateOf<android.widget.VideoView?>(null) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableIntStateOf(0) }
    var duration by remember { mutableIntStateOf(0) }
    var controlsVisible by remember { mutableStateOf(true) }
    val saveToGallery = rememberSaveToGallery()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                factory = { ctx ->
                    android.widget.VideoView(ctx).apply {
                        setVideoPath(file.absolutePath)
                        setOnPreparedListener { mp ->
                            mp.isLooping = false
                            duration = mp.duration
                            start()
                            playing = true
                        }
                        setOnCompletionListener { playing = false }
                        videoView = this
                    }
                },
                update = { view ->
                    if (playing && !view.isPlaying) view.start()
                    else if (!playing && view.isPlaying) view.pause()
                },
                modifier = Modifier.fillMaxSize().clickable { controlsVisible = !controlsVisible }
            )
            // Track playback progress for the scrubber.
            LaunchedEffect(playing) {
                while (playing) {
                    delay(250)
                    runCatching {
                        val v = videoView ?: return@runCatching
                        if (v.isPlaying) {
                            position = v.currentPosition
                            duration = v.duration
                        }
                    }
                }
            }
            if (controlsVisible) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                ) {
                    Icon(Icons.Default.Close, "Close", tint = Color.White, modifier = Modifier.size(28.dp))
                }
                IconButton(
                    onClick = { saveToGallery(null, file) },
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
                ) {
                    Icon(Icons.Default.Download, "Save to gallery", tint = Color.White, modifier = Modifier.size(28.dp))
                }
                IconButton(
                    onClick = {
                        val v = videoView ?: return@IconButton
                        if (v.isPlaying) { v.pause(); playing = false } else { v.start(); playing = true }
                    },
                    modifier = Modifier.align(Alignment.Center).size(64.dp)
                        .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(32.dp))
                ) {
                    Icon(
                        if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        if (playing) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(36.dp)
                    )
                }
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        formatDuration(position.toLong()),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                    val total = duration.coerceAtLeast(1)
                    Slider(
                        value = position.toFloat().coerceAtMost(total.toFloat()),
                        onValueChange = { seekTo ->
                            videoView?.seekTo(seekTo.toInt())
                            position = seekTo.toInt()
                        },
                        valueRange = 0f..total.toFloat(),
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    )
                    Text(
                        formatDuration(duration.toLong()),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            }
        }
    }
    DisposableEffect(file) {
        onDispose { runCatching { videoView?.stopPlayback() } }
    }
}

@Composable
private fun BlobVoicePlayer(messageId: String, blob: String, name: String, waveform: String? = null, hearKey: String? = null) {
    val context = LocalContext.current
    val filePath by produceState<String?>(initialValue = null, messageId, blob) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, "voice_notes").apply { mkdirs() }
                val file = File(dir, "$messageId.m4a")
                if (!file.exists() || file.length() == 0L) {
                    val bytes = android.util.Base64.decode(blob, android.util.Base64.DEFAULT)
                    file.writeBytes(bytes)
                }
                file.absolutePath
            }.getOrNull()
        }
    }
    if (filePath == null) {
        Text("Voice note couldn't be loaded.", style = MaterialTheme.typography.bodySmall)
        return
    }
    VoicePlayer(filePath = filePath, name = name, waveform = waveform, hearKey = hearKey ?: messageId)
}

@Composable
private fun VoicePlayer(url: String, name: String, waveform: String? = null, hearKey: String? = null) {
    VoicePlayer(filePath = null, streamUrl = url, name = name, waveform = waveform, hearKey = hearKey)
}

@Composable
private fun VoicePlayer(filePath: String? = null, streamUrl: String? = null, name: String, waveform: String? = null, hearKey: String? = null) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val key = filePath ?: streamUrl.orEmpty()
    val heardKey = hearKey ?: key
    var heard by remember(heardKey) { mutableStateOf(heardKey.isNotBlank() && voiceHeard(ctx, heardKey)) }
    var playing by remember(key) { mutableStateOf(false) }
    var progress by remember(key) { mutableFloatStateOf(0f) }
    var duration by remember(key) { mutableIntStateOf(0) }
    var position by remember(key) { mutableIntStateOf(0) }
    var failed by remember(key) { mutableStateOf(false) }
    var prepared by remember(key) { mutableStateOf(false) }
    val player = remember(key) { android.media.MediaPlayer() }
    val wantPlay = remember(key) { java.util.concurrent.atomic.AtomicBoolean(false) }
    val attributes = remember {
        android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }
    val audioManager = remember(ctx) { ctx.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager }
    val focusListener = remember(key) {
        android.media.AudioManager.OnAudioFocusChangeListener { focus ->
            if (focus <= 0) {
                wantPlay.set(false)
                runCatching { if (prepared && player.isPlaying) player.pause() }
                playing = false
            }
        }
    }
    // One focus request for the life of this note; a fresh one per play left old listeners
    // pausing the shared player when focus moved.
    val focusRequest = remember(key) {
        android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(focusListener)
            .build()
    }
    fun requestFocus() { runCatching { audioManager?.requestAudioFocus(focusRequest) } }
    fun abandonFocus() { runCatching { audioManager?.abandonAudioFocusRequest(focusRequest) } }

    fun stop() {
        wantPlay.set(false)
        runCatching { if (prepared && player.isPlaying) player.pause() }
        playing = false
        abandonFocus()
    }

    fun play() {
        if (!heard && heardKey.isNotBlank()) {
            heard = true
            markVoiceHeard(ctx, heardKey)
        }
        failed = false
        requestFocus()
        wantPlay.set(true)
        playing = true
        runCatching {
            if (!prepared) {
                player.reset()
                player.setAudioAttributes(attributes)
                when {
                    filePath != null -> player.setDataSource(filePath)
                    streamUrl != null -> player.setDataSource(streamUrl)
                    else -> error("no audio source")
                }
                player.setOnPreparedListener { mp ->
                    prepared = true
                    val d = runCatching { mp.duration }.getOrDefault(0)
                    if (d > 0) duration = d
                    if (wantPlay.get()) {
                        if (position > 0) runCatching { mp.seekTo(position) }
                        runCatching { mp.start() }
                    } else {
                        playing = false
                    }
                }
                player.setOnCompletionListener { mp ->
                    wantPlay.set(false)
                    playing = false
                    position = 0
                    progress = 0f
                    runCatching { mp.seekTo(0) }
                    abandonFocus()
                }
                player.setOnErrorListener { _, _, _ ->
                    wantPlay.set(false)
                    prepared = false
                    playing = false
                    failed = true
                    abandonFocus()
                    true
                }
                player.prepareAsync()
            } else {
                val pos = position
                val d = duration
                if (pos <= 0 || (d > 0 && pos >= d)) {
                    runCatching { player.seekTo(0) }
                    position = 0
                } else {
                    runCatching { player.seekTo(pos) }
                }
                player.start()
            }
        }.onFailure {
            wantPlay.set(false)
            prepared = false
            playing = false
            failed = true
            abandonFocus()
        }
    }

    // Tapping the waveform only moves the playhead; playback keeps going (or starts from the
    // tapped spot when it was paused).
    fun seekToMs(ms: Int) {
        val d = duration
        val target = if (d > 0) ms.coerceIn(0, d - 1) else ms.coerceAtLeast(0)
        position = target
        progress = if (d > 0) (target.toFloat() / d).coerceIn(0f, 1f) else 0f
        if (prepared) runCatching { player.seekTo(target) }
    }

    DisposableEffect(key) {
        onDispose {
            wantPlay.set(false)
            runCatching { if (prepared && player.isPlaying) player.pause() }
            runCatching { player.reset() }
            runCatching { player.release() }
            abandonFocus()
        }
    }
    LaunchedEffect(playing, key) {
        while (playing) {
            delay(100)
            runCatching {
                if (prepared && player.isPlaying) {
                    val pos = player.currentPosition
                    position = pos
                    val d = player.duration
                    if (d > 0) {
                        duration = d
                        progress = (pos.toFloat() / d).coerceIn(0f, 1f)
                    }
                }
            }
        }
    }
    // Real amplitude envelope recorded with the clip; clips sent before waveforms were stored
    // fall back to a flat quiet line rather than an invented pattern.
    val bars = remember(waveform, key) {
        val parsed = waveform.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull()?.coerceIn(0, 100) }
        if (parsed.isNotEmpty()) parsed else List(32) { 10 }
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val hasHeard = heard || playing
        IconButton(
            onClick = { if (playing) stop() else play() },
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (hasHeard) MaterialTheme.colorScheme.primary else Color(0xFF111827).copy(alpha = 0.62f))
        ) {
            Icon(
                if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                if (playing) "Pause" else "Play",
                tint = if (hasHeard) MaterialTheme.colorScheme.onPrimary else Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (failed) Text("Couldn't play this note.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            Box(Modifier.fillMaxWidth().height(28.dp).pointerInput(key) {
                detectTapGestures { offset ->
                    val d = duration
                    if (d <= 0) return@detectTapGestures
                    val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    seekToMs((frac * d).toInt())
                }
            }) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    bars.forEachIndexed { i, level ->
                        val played = i.toFloat() / bars.size.coerceAtLeast(1) <= progress
                        Box(Modifier.weight(1f).height((4 + (level / 100f) * 22).dp).clip(RoundedCornerShape(2.dp)).background(if (played) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)))
                    }
                }
            }
            Text("${formatDuration(position.toLong())} / ${formatDuration(duration.toLong())}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
/** The "somebody is writing" bubble: an incoming bubble holding nothing but the three dots. */
@Composable
private fun TypingBubble() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.Start
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 14.dp, vertical = 11.dp)
        ) {
            TypingDots(dotSize = 7.dp)
        }
    }
}

/**
 * What a reply quote / chat preview says about a message. A picture, a voice note and a file all
 * used to be quoted as "[photo]".
 */
internal fun replyPreviewOf(m: FirestoreChat.ChatMessage): String {
    val caption = m.text.trim()
    return when {
        m.type == "sticker" -> "Sticker"
        m.audioBlob != null -> "Voice message (${formatDuration(m.durationMs ?: 0L)})"
        m.imageUrl != null -> if (caption.isNotEmpty()) "📷 $caption" else "📷 Photo"
        m.fileUrl != null && m.type == "video" -> if (caption.isNotEmpty()) "🎞 $caption" else "🎞 Video"
        m.fileUrl != null && isAudioFileName(m.fileName) -> "Audio · " + (m.fileName ?: "audio")
        m.fileUrl != null -> "📄 " + (m.fileName ?: "File")
        else -> caption
    }.take(120)
}

/** True for audio files (mp3, m4a, aac, wav, ogg, opus, flac, amr...) by their name. */
internal fun isAudioFileName(name: String?): Boolean {
    val ext = name?.substringAfterLast('.', "")?.lowercase().orEmpty()
    return ext in setOf("mp3", "m4a", "aac", "wav", "ogg", "opus", "flac", "amr", "3ga", "oga", "wma", "mid")
}

/** Names of the people who wrote in group chats, kept for the process. */
private object SenderNameCache {
    val names = mutableStateMapOf<String, String>()
    /** The people themselves, for their small picture and for opening their profile. */
    val users = mutableStateMapOf<String, org.holidaylink.app.net.User>()
}

private val senderColors = listOf(
    androidx.compose.ui.graphics.Color(0xFF1E88E5), androidx.compose.ui.graphics.Color(0xFFD81B60),
    androidx.compose.ui.graphics.Color(0xFF43A047), androidx.compose.ui.graphics.Color(0xFFF57C00),
    androidx.compose.ui.graphics.Color(0xFF8E24AA), androidx.compose.ui.graphics.Color(0xFF00897B),
    androidx.compose.ui.graphics.Color(0xFFE53935), androidx.compose.ui.graphics.Color(0xFF6D4C41)
)

/** A steady colour per person so a name is recognisable at a glance, like WhatsApp/Telegram. */
private fun senderColor(userId: String): androidx.compose.ui.graphics.Color =
    senderColors[(userId.hashCode() and 0x7fffffff) % senderColors.size]

@Composable
internal fun StatusTick(status: String, receipts: Boolean = true) {
    val tint = when {
        // Read receipts off on either side means no blue ticks in this conversation, which is
        // the whole point of the switch: it has to hold in both directions at once.
        status == "read" && receipts -> MaterialTheme.colorScheme.primary
        status == "read" || status == "delivered" -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    }
    Icon(
        imageVector = when (status) {
            "pending" -> Icons.Default.Schedule
            "sent" -> Icons.Default.Done
            else -> Icons.Default.DoneAll
        },
        contentDescription = status,
        modifier = Modifier.size(14.dp),
        tint = tint
    )
}

@Composable
private fun ViewOnceRow(mine: Boolean, onOpen: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable { onOpen() }
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.VisibilityOff, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Text(
            if (mine) "View-once sent" else "View once — tap to open",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * Fullscreen view-once viewer. FLAG_SECURE blocks screenshots and screen
 * recording while open (a physical camera photo is still possible).
 * Closing destroys the message via consumeViewOnce.
 */
@Composable
private fun SecureViewOnceDialog(
    imageUrl: String?,
    fileUrl: String?,
    audioBlob: String? = null,
    audioWaveform: String? = null,
    audioId: String = "",
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity ?: context as? android.app.Activity
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            Modifier.fillMaxSize().background(Color.Black).clickable { onClose() },
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (imageUrl != null) {
                    RemoteImage(
                        url = imageUrl,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).padding(16.dp)
                    )
                } else if (audioBlob != null) {
                    Box(Modifier.fillMaxWidth().padding(16.dp)) {
                        BlobVoicePlayer(
                            messageId = "once-$audioId",
                            blob = audioBlob,
                            name = "View-once voice note",
                            waveform = audioWaveform
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Listen once — closing destroys it", color = Color.White)
                } else {
                    Icon(Icons.Default.Movie, null, tint = Color.White, modifier = Modifier.size(64.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("View-once video — tap to close and destroy it", color = Color.White)
                }
                Text(
                    "Screenshot and recording are blocked • closes after viewing",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.75f),
                    modifier = Modifier.padding(bottom = 24.dp)
                )
            }
        }
    }
}

@Composable
private fun AttachSheet(
    viewOnce: Boolean,
    onViewOnceChange: (Boolean) -> Unit,
    selfDestructSecs: Long,
    onSelfDestructChange: (Long) -> Unit,
    onImage: () -> Unit,
    onVideo: () -> Unit,
    onDocument: () -> Unit,
    onCamera: () -> Unit
) {    val timers = listOf(0L to "Off", 5L to "5s", 30L to "30s", 60L to "1m", 3600L to "1h", 86400L to "1d")
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 8.dp)) {
        SheetAction("Photo", Icons.Default.PhotoCamera, onImage)
        SheetAction("Video", Icons.Default.Movie, onVideo)
        SheetAction("Document", Icons.Default.Description, onDocument)
        SheetAction("Camera", Icons.Default.PhotoCamera, onCamera)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.VisibilityOff, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("View once", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Photo/video opens one time, no screenshot",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = viewOnce, onCheckedChange = onViewOnceChange)
        }
        Text(
            "Self-destruct timer",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            timers.forEach { (secs, label) ->
                FilterChip(
                    selected = selfDestructSecs == secs,
                    onClick = { onSelfDestructChange(secs) },
                    label = { Text(label) }
                )
            }
        }
    }
}

// ------------------------------------------------------------------ composer

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatComposer(
    draft: String,
    onDraftChange: (String) -> Unit,
    editingId: String?,
    replyPreview: String?,
    onCancelReply: () -> Unit,
    sending: Boolean,
    recording: Boolean,
    recordingMs: Long,
    amplitude: Int,
    recordDrag: Float,
    lockDrag: Float,
    recLocked: Boolean,
    recPaused: Boolean,
    listenOnce: Boolean,
    onListenOnceChange: (Boolean) -> Unit,
    onAttach: () -> Unit,
    onStickers: () -> Unit,
    onSend: () -> Unit,
    onPressStart: () -> Unit,
    onReleaseHold: () -> Unit,
    onSlideLock: () -> Unit,
    onSlideCancel: () -> Unit,
    onRecordDrag: (Float) -> Unit,
    onLockDrag: (Float) -> Unit,
    onStopRecording: () -> Unit,
    onCancelRecording: () -> Unit,
    onTogglePause: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        if (editingId != null || replyPreview != null) {
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    (if (editingId != null) "Editing: " else "Replying: ") + (replyPreview ?: draft),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onCancelReply, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, "Cancel", Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        Box(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Bottom) {
            if (recording) {
                RecordingBar(
                    modifier = Modifier.weight(1f),
                    recordingMs = recordingMs,
                    amplitude = amplitude,
                    recordDrag = recordDrag,
                    recLocked = recLocked,
                    recPaused = recPaused,
                    listenOnce = listenOnce,
                    onListenOnceChange = onListenOnceChange,
                    onTogglePause = onTogglePause,
                    onCancelRecording = onCancelRecording
                )
            } else {
            // Telegram-style: emoji at left, rounded input with attach inside, mic/send at right.
            Row(
                modifier = Modifier.weight(1f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                IconButton(onClick = onStickers, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.EmojiEmotions, "Emoji and stickers", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp
                    ),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                    maxLines = 6,
                    decorationBox = { inner ->
                        if (draft.isEmpty()) {
                            Text(tr("Message"), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        inner()
                    }
                )
                IconButton(onClick = onAttach, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.AttachFile, "Attach", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            }
            Spacer(Modifier.width(6.dp))
            if (!recording && (draft.isNotBlank() || editingId != null)) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(onClick = onSend),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = MaterialTheme.colorScheme.onPrimary)
                }
            } else {
                RecordButton(
                    recording = recording,
                    locked = recLocked,
                    paused = recPaused,
                    onPressStart = onPressStart,
                    onReleaseHold = onReleaseHold,
                    onSlideLock = onSlideLock,
                    onSlideCancel = onSlideCancel,
                    onDrag = onRecordDrag,
                    onLockedSend = onStopRecording,
                    onLockDrag = onLockDrag
                )
            }
        }
            // Telegram floats a "Slide up to lock" pill just above the record button while
            // holding. It rides down towards the button as the finger moves up and fades away
            // when the drag is clearly a slide-to-cancel instead.
            val lockHintAlpha = if (recording && !recLocked) {
                (1f - lockDrag * 1.7f).coerceIn(0f, 1f) * (1f - recordDrag * 4f).coerceIn(0f, 1f)
            } else 0f
            if (lockHintAlpha > 0.01f) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 0.dp, y = (-44).dp)
                        .graphicsLayer {
                            alpha = lockHintAlpha
                            translationY = lockDrag * 34.dp.toPx()
                        }
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.inverseSurface)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Lock, null,
                        Modifier.size(13.dp),
                        tint = MaterialTheme.colorScheme.inverseOnSurface
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "Slide up to lock",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.inverseOnSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordingBar(
    modifier: Modifier,
    recordingMs: Long,
    amplitude: Int,
    recordDrag: Float,
    recLocked: Boolean,
    recPaused: Boolean,
    listenOnce: Boolean,
    onListenOnceChange: (Boolean) -> Unit,
    onTogglePause: () -> Unit,
    onCancelRecording: () -> Unit
) {
    // One real amplitude sample roughly every 90 ms, like the scrolling voice waves in
    // WhatsApp and Telegram. Samples are already dB-scaled 0..100 by VoiceRecorder.
    val bars = remember { mutableStateListOf<Int>() }
    var lastBarMs by remember { mutableLongStateOf(-100L) }
    LaunchedEffect(recordingMs, amplitude) {
        if (recordingMs > 0 && recordingMs - lastBarMs >= 90) {
            bars.add(amplitude.coerceIn(4, 100))
            while (bars.size > 40) bars.removeAt(0)
            lastBarMs = recordingMs
        }
    }
    val dotTransition = rememberInfiniteTransition(label = "recDot")
    val dotAlpha by dotTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 600), repeatMode = RepeatMode.Reverse),
        label = "recDotAlpha"
    )
    Row(
        modifier.height(56.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (recLocked) {
            Icon(
                Icons.Default.Lock, "Recording locked",
                Modifier.size(15.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Box(
                Modifier.size(8.dp).clip(CircleShape).background(
                    MaterialTheme.colorScheme.error.copy(alpha = if (recPaused) 0.3f else dotAlpha)
                )
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            "%d:%02d".format(recordingMs / 60000, (recordingMs / 1000) % 60),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = if (recPaused) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.width(10.dp))
        // Live amplitude waveform (WhatsApp / Telegram style). Fewer bars fit next to the
        // cancel hint, so the window is trimmed to what the bar can show without clipping.
        val maxBars = if (recLocked) 12 else 16
        Row(
            Modifier.weight(1f).height(32.dp).clipToBounds(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.End)
        ) {
            val shown = bars.takeLast(maxBars)
            if (shown.isEmpty()) {
                repeat(maxBars) {
                    Box(
                        Modifier.width(3.dp).height(4.dp).clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                    )
                }
            } else {
                shown.forEach { level ->
                    val barHeight by animateDpAsState(
                        targetValue = (5 + (level.coerceIn(0, 100) / 100f) * 27f).dp,
                        animationSpec = tween(durationMillis = 110),
                        label = "waveBarHeight"
                    )
                    Box(
                        Modifier.width(3.dp).height(barHeight).clip(RoundedCornerShape(2.dp))
                            .background(
                                if (recPaused) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                            )
                    )
                }
            }
        }
        if (!recLocked) {
            // Telegram's SlideTextView: the cancel hint lives inside the recording panel and is
            // visible for the whole hold. It nudges left with the drag and flips to the cancel
            // colour once releasing would discard the clip.
            val cancelling = recordDrag >= 0.55f
            val tint = if (cancelling) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .padding(start = 6.dp)
                    .graphicsLayer {
                        alpha = (1f - recordDrag).coerceIn(0f, 1f)
                        translationX = -recordDrag * 14.dp.toPx()
                    }
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack, null,
                    Modifier.size(12.dp),
                    tint = tint
                )
                Spacer(Modifier.width(2.dp))
                Text(
                    if (cancelling) "Release to cancel" else "Slide to cancel",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = tint,
                    maxLines = 1
                )
            }
        }
        if (recLocked) {
            IconButton(onClick = onTogglePause, modifier = Modifier.size(40.dp)) {
                Icon(
                    if (recPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                    if (recPaused) "Resume" else "Pause"
                )
            }
            IconButton(
                onClick = { onListenOnceChange(!listenOnce) },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    Icons.Default.VisibilityOff, "Listen once",
                    tint = if (listenOnce) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onCancelRecording, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.Delete, "Delete", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/**
 * The mic button, modelled on Telegram's ChatActivityEnterView:
 *  - press down records immediately (no long-press delay) and the button springs from 48dp
 *    to 64dp with a pulsing ring;
 *  - release to send (Telegram discards anything under 0.7s as too short);
 *  - slide up 57dp to lock hands-free: the button turns into Send and trash/pause appear;
 *  - slide left to cancel: full distance is 35% of the screen width capped at 140dp, the
 *    hint under the bar fades and slides with the finger, and releasing after sliding past
 *    55% of that distance cancels instead of sending.
 *
 * Recording is silent (haptics only). pointerInput uses rememberUpdatedState so the same
 * press gesture survives the recomposition that swaps the input bar for the recording bar.
 */
@Composable
private fun RecordButton(
    recording: Boolean,
    locked: Boolean,
    paused: Boolean,
    onPressStart: () -> Unit,
    onReleaseHold: () -> Unit,
    onSlideLock: () -> Unit,
    onSlideCancel: () -> Unit,
    onDrag: (Float) -> Unit,
    onLockedSend: () -> Unit,
    onLockDrag: (Float) -> Unit
) {
    val haptics = rememberHaptics()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val screenWidthPx = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * density.density
    val lockPx = remember(density) { with(density) { 57.dp.toPx() } }
    val cancelPx = remember(density, screenWidthPx) { minOf(screenWidthPx * 0.35f, with(density) { 140.dp.toPx() }) }
    val lockedState = rememberUpdatedState(locked)
    val pressStartState = rememberUpdatedState(onPressStart)
    val releaseState = rememberUpdatedState(onReleaseHold)
    val slideLockState = rememberUpdatedState(onSlideLock)
    val slideCancelState = rememberUpdatedState(onSlideCancel)
    val dragState = rememberUpdatedState(onDrag)
    val lockedSendState = rememberUpdatedState(onLockedSend)
    val lockDragState = rememberUpdatedState(onLockDrag)

    val buttonSize by animateDpAsState(
        targetValue = if (recording && !locked) 64.dp else 48.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "recordButtonSize"
    )
    val pulse = rememberInfiniteTransition(label = "recordPulse")
    val pulseScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 650), repeatMode = RepeatMode.Reverse),
        label = "recordPulseScale"
    )
    val pulseAlpha by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.08f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 650), repeatMode = RepeatMode.Reverse),
        label = "recordPulseAlpha"
    )

    Box(contentAlignment = Alignment.Center) {
        if (recording && !locked && !paused) {
            Box(
                Modifier.size(buttonSize).graphicsLayer {
                    scaleX = pulseScale
                    scaleY = pulseScale
                    alpha = pulseAlpha
                }.clip(CircleShape).background(MaterialTheme.colorScheme.error)
            )
        }
        Box(
            Modifier.size(buttonSize).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .pointerInput(lockPx, cancelPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        if (lockedState.value) {
                            // Locked hands-free: the enlarged button is now Send.
                            haptics.recordLock()
                            lockedSendState.value()
                            return@awaitEachGesture
                        }
                        haptics.recordStart()
                        pressStartState.value()
                        val start = down.position
                        // The button springs 48dp -> 64dp on press, growing left and up from a
                        // fixed bottom-right corner. Local pointer coordinates drift by that
                        // growth, so subtract it to keep the 57dp lock distance true to the finger.
                        val baseW = size.width
                        val baseH = size.height
                        var lockedNow = false
                        var cancelled = false
                        var slide = 0f
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            if (!lockedNow && !cancelled) {
                                val dx = change.position.x - start.x - (size.width - baseW)
                                val dy = change.position.y - start.y - (size.height - baseH)
                                slide = (-dx / cancelPx).coerceIn(0f, 1f)
                                dragState.value(slide)
                                lockDragState.value((-dy / lockPx).coerceIn(0f, 1f))
                                if (slide >= 1f) {
                                    cancelled = true
                                    haptics.recordCancel()
                                    dragState.value(0f)
                                    lockDragState.value(0f)
                                    slideCancelState.value()
                                } else if (-dy >= lockPx && slide <= 0.3f) {
                                    lockedNow = true
                                    dragState.value(0f)
                                    lockDragState.value(0f)
                                    haptics.recordLock()
                                    slideLockState.value()
                                }
                            }
                        }
                        lockDragState.value(0f)
                        if (!lockedNow && !cancelled) {
                            if (slide >= 0.55f) {
                                // Released while the cancel hint was mostly faded: Telegram cancels.
                                haptics.recordCancel()
                                dragState.value(0f)
                                slideCancelState.value()
                            } else {
                                haptics.recordLock()
                                dragState.value(0f)
                                releaseState.value()
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            when {
                locked -> Icon(
                    Icons.AutoMirrored.Filled.Send, "Send voice message",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(24.dp)
                )
                recording -> Icon(
                    Icons.Default.Mic, "Recording",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(28.dp)
                )
                else -> Icon(
                    Icons.Default.Mic, "Voice message",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
private fun SheetAction(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(18.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun EmojiSheet(onPick: (String) -> Unit) {
    val picker = listOf(
        "\uD83D\uDE00", "\uD83D\uDE02", "\uD83D\uDE0D", "\uD83D\uDE18", "\uD83D\uDE21",
        "\uD83D\uDE22", "\uD83D\uDE0A", "\uD83D\uDE14", "\uD83D\uDE15", "\uD83D\uDE00",
        "\u2764\uFE0F", "\uD83D\uDC96", "\uD83D\uDE4F", "\uD83D\uDD25", "\uD83C\uDF89",
        "\uD83C\uDFAF", "\uD83D\uDCDD", "\u2705", "\u274C", "\u2B50",
        "\uD83D\uDCDA", "\uD83D\uDDE3", "\uD83D\uDE80", "\u26A1", "\uD83C\uDF1E"
    )
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        picker.chunked(6).forEach { row ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                row.forEach { emoji ->
                    Text(
                        emoji,
                        fontSize = 24.sp,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onPick(emoji) }.padding(6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ReportDialog(onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var reason by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Report message") },
        text = {
            Column {
                Text("Why are you reporting this message?")
                Spacer(Modifier.height(8.dp))
                BasicTextField(
                    value = reason,
                    onValueChange = { reason = it.take(300) },
                    modifier = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(12.dp),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                    maxLines = 3,
                    decorationBox = { inner ->
                        if (reason.isEmpty()) Text("Reason (optional)", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        inner()
                    }
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSubmit(reason.trim()) }) { Text("Send report") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } }
    )
}

@Composable
internal fun RemoteImage(
    url: String,
    modifier: Modifier = Modifier,
    contentScale: androidx.compose.ui.layout.ContentScale = androidx.compose.ui.layout.ContentScale.Fit,
    preserveAspect: Boolean = false
) {
    val context = LocalContext.current
    // Instant first frame from memory; otherwise decode the disk copy; otherwise download
    // the image once and keep it for every future open.
    var bitmap by remember(url) { mutableStateOf(MediaCache.peek(url)) }
    LaunchedEffect(url) {
        if (bitmap == null) bitmap = MediaCache.bitmap(context, url)
    }
    val image = bitmap
    if (image == null) {
        Box(
            modifier.height(140.dp).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Text(tr("Loading…"), style = MaterialTheme.typography.labelSmall)
        }
    } else {
        // Match the box to the picture's aspect ratio so ContentScale.Fit never leaves the
        // bubble colour (the "green bit") showing along an edge of the photo.
        val ratio = image.width.toFloat() / image.height.toFloat().coerceAtLeast(1f)
        val sized = if (preserveAspect && ratio > 0f) modifier.aspectRatio(ratio) else modifier
        androidx.compose.foundation.Image(
            bitmap = image.asImageBitmap(),
            contentDescription = "Attachment",
            modifier = sized,
            contentScale = contentScale
        )
    }
}

@Composable
private fun EmptyConversation(title: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(name = title, size = 72.dp)
            Spacer(Modifier.height(14.dp))
            Text("No messages yet", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "Say hello to start the conversation.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

fun clockOf(iso: String?): String {
    val instant = runCatching { java.time.Instant.parse(iso ?: return "") }.getOrNull() ?: return ""
    val time = instant.atZone(java.time.ZoneId.systemDefault()).toLocalTime()
    return time.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))
}

private fun hasMicPermission(context: Context): Boolean =
    androidx.core.content.ContextCompat.checkSelfPermission(
        context, android.Manifest.permission.RECORD_AUDIO
    ) == android.content.pm.PackageManager.PERMISSION_GRANTED

private fun hasCameraPermission(context: Context): Boolean =
    androidx.core.content.ContextCompat.checkSelfPermission(
        context, android.Manifest.permission.CAMERA
    ) == android.content.pm.PackageManager.PERMISSION_GRANTED

/** Used by "download on Wi-Fi only" so prefetching respects mobile-data limits. */
private fun onWifi(context: Context): Boolean = runCatching {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        ?: return@runCatching false
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return@runCatching false
    caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
}.getOrDefault(false)

/** Whether the user's auto-download setting allows fetching this kind of attachment now. */
private fun downloadsAllowed(mode: AutoDownload, context: Context): Boolean = when (mode) {
    AutoDownload.ALWAYS -> true
    AutoDownload.NEVER -> false
    AutoDownload.WIFI_ONLY -> onWifi(context)
}

private fun copyToClipboard(context: Context, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    manager.setPrimaryClip(ClipData.newPlainText("HolidayLink", text))
}

private fun dayOf(message: org.holidaylink.app.net.FirestoreChat.ChatMessage): java.time.LocalDate? =
    message.createdAt?.toDate()?.toInstant()
        ?.atZone(java.time.ZoneId.systemDefault())
        ?.toLocalDate()

private fun dayLabel(date: java.time.LocalDate): String {
    val today = java.time.LocalDate.now()
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))
    }
}

@Composable
private fun DateSeparator(label: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun UnreadDivider() {
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Text(
            "Unread messages",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

private const val VOICE_HEARD_PREFS = "voice_heard"

private fun voiceHeard(context: Context, key: String): Boolean =
    key.isNotBlank() && context.getSharedPreferences(VOICE_HEARD_PREFS, Context.MODE_PRIVATE).getBoolean(key, false)

private fun markVoiceHeard(context: Context, key: String) {
    if (key.isBlank()) return
    context.getSharedPreferences(VOICE_HEARD_PREFS, Context.MODE_PRIVATE).edit().putBoolean(key, true).apply()
}
