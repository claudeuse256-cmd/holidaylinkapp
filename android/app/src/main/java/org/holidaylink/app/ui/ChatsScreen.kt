
package org.holidaylink.app.ui

import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.MarkChatUnread
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.holidaylink.app.data.AppSettings
import org.holidaylink.app.net.Api
import org.holidaylink.app.net.ChatItem
import org.holidaylink.app.net.FirestoreChat
import org.holidaylink.app.net.User

/** Survives tab switches for the life of the process: the chat list loads once per launch. */
private object ChatListLoadState {
    var loadedOnce = false
    var rows: List<FirestoreChat.ChatRow> = emptyList()
    var uid: String = ""
    val peers = mutableStateMapOf<String, User>()
    var scrollIndex: Int = 0
    var scrollOffset: Int = 0
}

/** Recent conversations from Firestore (same docs as the website), realtime. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatsScreen(
    api: Api,
    currentUserId: String,
    onOpenChat: (ChatItem) -> Unit,
    header: (@Composable () -> Unit)? = null,
    pinnedHeader: (@Composable () -> Unit)? = null,
    onOpenStatus: (String) -> Unit = {}
) {
    val uid = currentUserId.ifBlank { FirestoreChat.myUid() }

    var photoPreview by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var error by remember { mutableStateOf("") }
    var menuFor by remember { mutableStateOf<ChatItem?>(null) }
    var archivedOpen by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    val selectedIds = remember { mutableStateListOf<String>() }
    val selecting = selectedIds.isNotEmpty()

    var selectionMenuOpen by remember { mutableStateOf(false) }

    fun clearSelection() {
        selectedIds.clear()
        selectionMenuOpen = false
    }

    fun toggleSelected(id: String) {
        if (id in selectedIds) selectedIds.remove(id)
        else selectedIds.add(id)
    }

    val peerCache = remember(uid) {
        if (ChatListLoadState.uid.isNotEmpty() && ChatListLoadState.uid != uid) {
            ChatListLoadState.peers.clear()
        }
        ChatListLoadState.peers
    }

    val rows by remember(uid) { FirestoreChat.chatsFlow(uid) }
        .collectAsState(
            initial = if (ChatListLoadState.uid == uid) {
                ChatListLoadState.rows
            } else {
                emptyList()
            }
        )

    LaunchedEffect(rows) {
        if (rows.isNotEmpty()) {
            ChatListLoadState.rows = rows
            ChatListLoadState.uid = uid
            ChatListLoadState.loadedOnce = true
        }

        val known = rows.map { it.id }.toSet()
        selectedIds.retainAll(known)
    }

    var firstSnapshot by remember { mutableStateOf(false) }

    LaunchedEffect(rows) {
        if (rows.isNotEmpty() || error.isNotBlank()) {
            firstSnapshot = true
        }
    }

    var skeletonExpired by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(2_500)
        skeletonExpired = true
        ChatListLoadState.loadedOnce = true
    }

    LaunchedEffect(firstSnapshot) {
        if (firstSnapshot) {
            ChatListLoadState.loadedOnce = true
        }
    }

    val showSkeleton =
        rows.isEmpty() &&
        !ChatListLoadState.loadedOnce &&
        !skeletonExpired

    var peerIds by remember { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(rows) {
        peerIds = rows.mapNotNull { it.peerId }.distinct().take(60)

        val missing = peerIds.filter { !peerCache.containsKey(it) }

        if (missing.isNotEmpty()) {
            runCatching {
                FirestoreChat.resolvePeers(missing)
            }.getOrNull()?.forEach { (id, user) ->
                peerCache[id] = user
            }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000)

            val ids = peerIds
            if (ids.isEmpty()) continue

            runCatching {
                FirestoreChat.resolvePeers(ids)
            }.getOrNull()?.forEach { (id, user) ->
                peerCache[id] = user
            }
        }
    }

    fun toItem(row: FirestoreChat.ChatRow): ChatItem {
        val peer = row.peerId?.let { peerCache[it] }

        val peerResolved =
            row.peerId == null || peerCache.containsKey(row.peerId)

        val kind = when {
            row.isCommunity -> "community"
            row.isBroadcast -> "channel"
            row.isGroup -> "group"
            else -> "direct"
        }

        val title = if (row.isGroup || row.isBroadcast || row.isCommunity) {
            row.title.ifBlank { "Group" }
        } else {
            null
        }

        val typingShown =
            AppSettings.state.typingIndicators &&
            row.peerTyping &&
            (peer?.typingIndicators ?: true)

        return ChatItem(
            row.id,
            kind,
            title,
            peer,
            row.lastBody,
            row.lastAt?.toDate()?.toInstant()?.toString(),
            row.unread,
            AppSettings.isChatPinned(row.id),
            AppSettings.isChatArchived(row.id),
            typingShown,
            peerResolved,
            groupPhoto = row.photo,
            lastTick = if (
                !row.isGroup &&
                row.lastSenderId != null &&
                row.lastSenderId == org.holidaylink.app.net.FirebaseBackend.uid
            ) {
                if (row.peerUnread == 0) 3
                else if (row.lastDelivered) 2
                else 1
            } else {
                0
            },
            tickKey = row.peerUnread * 2 +
                (if (row.lastDelivered) 1 else 0)
        )
    }

    val activityById = rows.associate { row ->
        row.id to (row.lastAt?.toDate()?.time ?: 0L)
    }

    val all = rows.map { toItem(it) }.sortedWith(
        compareByDescending<ChatItem> { it.pinned }
            .thenByDescending { activityById[it.id] ?: 0L }
            .thenBy { it.id }
    )

    val notHidden = all.filter {
        !AppSettings.isChatHidden(it.id)
    }

    val archivedCount = notHidden.count { it.archived }

    val visible = notHidden.filter {
        !it.archived
    }

    fun avatarTapped(chat: ChatItem) {
        val peerId = chat.peer?.id

        if (
            peerId != null &&
            StatusRings.of(peerId) != StatusRings.Ring.NONE
        ) {
            onOpenStatus(peerId)
        } else {
            val name =
                chat.peer?.displayName?.takeIf { it.isNotBlank() }
                    ?: chat.title
                    ?: "Contact"

            photoPreview = name to (
                chat.peer?.avatarUrl ?: chat.groupPhoto
            )
        }
    }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState(
        initialFirstVisibleItemIndex = ChatListLoadState.scrollIndex,
        initialFirstVisibleItemScrollOffset = ChatListLoadState.scrollOffset
    )

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            ChatListLoadState.scrollIndex =
                listState.firstVisibleItemIndex

            ChatListLoadState.scrollOffset =
                listState.firstVisibleItemScrollOffset
        }
    }

    // Main container. The archived page is kept inside this Box.
    Box(Modifier.fillMaxSize()) {

        Column(Modifier.fillMaxSize()) {

            if (selecting) {
                val selectedChats =
                    visible.filter { it.id in selectedIds }

                val single = selectedChats.singleOrNull()

                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { clearSelection() }) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Close selection"
                        )
                    }

                    Text(
                        "${selectedIds.size}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )

                    Box {
                        IconButton(
                            onClick = {
                                selectionMenuOpen = true
                            }
                        ) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = "More options"
                            )
                        }

                        DropdownMenu(
                            expanded = selectionMenuOpen,
                            onDismissRequest = {
                                selectionMenuOpen = false
                            }
                        ) {
                            if (single != null) {
                                val chat = single
                                val pinned =
                                    AppSettings.isChatPinned(chat.id)
                                val muted =
                                    AppSettings.isChatMuted(chat.id)
                                val archived =
                                    AppSettings.isChatArchived(chat.id)

                                DropdownMenuItem(
                                    text = {
                                        Text(if (pinned) "Unpin" else "Pin")
                                    },
                                    onClick = {
                                        AppSettings.setChatPinned(
                                            chat.id,
                                            !pinned
                                        )
                                        clearSelection()
                                    }
                                )

                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (muted) "Unmute notifications"
                                            else "Mute notifications"
                                        )
                                    },
                                    onClick = {
                                        AppSettings.setChatMuted(
                                            chat.id,
                                            !muted
                                        )
                                        clearSelection()
                                    }
                                )

                                DropdownMenuItem(
                                    text = { Text("Mark as read") },
                                    onClick = {
                                        val target = chat

                                        scope.launch {
                                            runCatching {
                                                FirestoreChat.markRead(
                                                    target.id,
                                                    sendReceipts =
                                                        AppSettings.state.readReceipts &&
                                                        (target.peer?.readReceipts ?: true)
                                                )
                                            }
                                        }

                                        clearSelection()
                                    }
                                )

                                DropdownMenuItem(
                                    text = { Text("Mark as unread") },
                                    onClick = {
                                        val target = chat

                                        scope.launch {
                                            runCatching {
                                                FirestoreChat.markUnread(
                                                    target.id
                                                )
                                            }
                                        }

                                        clearSelection()
                                    }
                                )

                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (archived) "Unarchive"
                                            else "Archive"
                                        )
                                    },
                                    onClick = {
                                        AppSettings.setChatArchived(
                                            chat.id,
                                            !archived
                                        )
                                        clearSelection()
                                    }
                                )

                                DropdownMenuItem(
                                    text = { Text("Hide chat") },
                                    onClick = {
                                        AppSettings.setChatHidden(
                                            chat.id,
                                            true
                                        )
                                        clearSelection()
                                    }
                                )
                            } else {
                                val targets = selectedChats

                                val allPinned =
                                    targets.isNotEmpty() &&
                                    targets.all {
                                        AppSettings.isChatPinned(it.id)
                                    }

                                val allMuted =
                                    targets.isNotEmpty() &&
                                    targets.all {
                                        AppSettings.isChatMuted(it.id)
                                    }

                                val allArchived =
                                    targets.isNotEmpty() &&
                                    targets.all {
                                        AppSettings.isChatArchived(it.id)
                                    }

                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (allPinned) "Unpin" else "Pin"
                                        )
                                    },
                                    onClick = {
                                        targets.forEach {
                                            AppSettings.setChatPinned(
                                                it.id,
                                                !allPinned
                                            )
                                        }
                                        clearSelection()
                                    }
                                )

                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (allMuted) "Unmute notifications"
                                            else "Mute notifications"
                                        )
                                    },
                                    onClick = {
                                        targets.forEach {
                                            AppSettings.setChatMuted(
                                                it.id,
                                                !allMuted
                                            )
                                        }
                                        clearSelection()
                                    }
                                )

                                DropdownMenuItem(
                                    text = { Text("Mark as read") },
                                    onClick = {
                                        val ids =
                                            targets.map { it.id }

                                        scope.launch {
                                            ids.forEach { id ->
                                                val chat =
                                                    targets.firstOrNull {
                                                        it.id == id
                                                    }

                                                runCatching {
                                                    FirestoreChat.markRead(
                                                        id,
                                                        sendReceipts =
                                                            AppSettings.state.readReceipts &&
                                                            (chat?.peer?.readReceipts ?: true)
                                                    )
                                                }
                                            }
                                        }

                                        clearSelection()
                                    }
                                )

                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (allArchived) "Unarchive"
                                            else "Archive"
                                        )
                                    },
                                    onClick = {
                                        targets.forEach {
                                            AppSettings.setChatArchived(
                                                it.id,
                                                !allArchived
                                            )
                                        }
                                        clearSelection()
                                    }
                                )

                                DropdownMenuItem(
                                    text = { Text("Hide chats") },
                                    onClick = {
                                        targets.forEach {
                                            AppSettings.setChatHidden(
                                                it.id,
                                                true
                                            )
                                        }
                                        clearSelection()
                                    }
                                )
                            }
                        }
                    }
                }
            } // Correctly closes if (selecting)

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = floatingNavBottomPadding()
            ) {
                if (!selecting) {
                    val headerSlot = header

                    if (headerSlot != null) {
                        item(key = "chats-header") {
                            headerSlot()
                        }
                    }

                    val pinnedSlot = pinnedHeader

                    if (pinnedSlot != null) {
                        stickyHeader(key = "chats-search") {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .background(
                                        MaterialTheme.colorScheme.background
                                    )
                            ) {
                                pinnedSlot()
                            }
                        }
                    }
                }

                when {
                    showSkeleton -> item(key = "chats-skeleton") {
                        LoadingState(
                            Modifier.heightIn(min = 460.dp),
                            label = "Loading chats…"
                        )
                    }

                    error.isNotBlank() && visible.isEmpty() ->
                        item(key = "chats-error") {
                            ErrorState(
                                error,
                                Modifier.heightIn(min = 460.dp)
                            ) {
                                error = ""
                            }
                        }

                    visible.isEmpty() && archivedCount == 0 ->
                        item(key = "chats-empty") {
                            EmptyState(
                                icon = Icons.Default.ChatBubbleOutline,
                                title = "No chats yet",
                                subtitle = "Tap Contacts or the new-chat button to start a conversation.",
                                modifier = Modifier.heightIn(min = 460.dp)
                            )
                        }

                    else -> {
                        if (archivedCount > 0) {
                            item(key = "archived-toggle") {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            archivedOpen = true
                                        }
                                        .padding(
                                            horizontal = 16.dp,
                                            vertical = 12.dp
                                        ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.Archive,
                                        contentDescription = null,
                                        modifier = Modifier.size(22.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    Spacer(Modifier.width(14.dp))

                                    Text(
                                        "Archived",
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )

                                    Text(
                                        "$archivedCount",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        items(visible, key = { it.id }) { chat ->
                            val selected =
                                chat.id in selectedIds

                            ChatRow(
                                chat = chat,
                                currentUserId = uid,
                                muted = AppSettings.isChatMuted(chat.id),
                                selected = selected,
                                selecting = selecting,
                                onClick = {
                                    if (selecting) {
                                        toggleSelected(chat.id)
                                    } else {
                                        onOpenChat(chat)
                                    }
                                },
                                onLongPress = {
                                    if (!selecting) {
                                        selectedIds.add(chat.id)
                                    } else {
                                        toggleSelected(chat.id)
                                    }
                                },
                                onAvatarClick = {
                                    if (!selecting) {
                                        avatarTapped(chat)
                                    } else {
                                        toggleSelected(chat.id)
                                    }
                                },
                                onMenuClick = {
                                    menuFor = chat
                                }
                            )
                        }
                    }
                }
            }
        } // Closes main Column

        // Archived page stays inside the main Box.
        if (archivedOpen) {
            androidx.activity.compose.BackHandler {
                archivedOpen = false
            }

            val archivedRows =
                notHidden.filter { it.archived }

            Column(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.material3.IconButton(
                        onClick = {
                            archivedOpen = false
                        }
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            "Back"
                        )
                    }

                    Text(
                        "Archived chats",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (archivedRows.isEmpty()) {
                    EmptyState(
                        icon = Icons.Default.Archive,
                        title = "No archived chats",
                        subtitle = "Chats you archive are kept here.",
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    LazyColumn(
                        Modifier.weight(1f),
                        contentPadding = floatingNavBottomPadding()
                    ) {
                        items(
                            archivedRows,
                            key = { it.id }
                        ) { chat ->
                            ChatRow(
                                chat = chat,
                                currentUserId = uid,
                                muted = AppSettings.isChatMuted(chat.id),
                                onClick = {
                                    onOpenChat(chat)
                                },
                                onLongPress = {
                                    menuFor = chat
                                },
                                onAvatarClick = {
                                    avatarTapped(chat)
                                }
                            )
                        }
                    }
                }
            }
        }
    } // Closes main Box

    // Picture preview for people without a status.
    photoPreview?.let { (name, url) ->
        ProfilePhotoPreview(
            name = name,
            photoUrl = url,
            onDismiss = {
                photoPreview = null
            }
        )
    }

    // WhatsApp-style long-press actions.
    val open = menuFor

    if (open != null) {
        ModalBottomSheet(
            onDismissRequest = {
                menuFor = null
            },
            sheetState = rememberModalBottomSheetState(
                skipPartiallyExpanded = true
            )
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp, horizontal = 8.dp)
            ) {
                val pinned =
                    AppSettings.isChatPinned(open.id)

                val muted =
                    AppSettings.isChatMuted(open.id)

                ChatMenuAction(
                    if (pinned) "Unpin chat" else "Pin chat",
                    Icons.Default.PushPin
                ) {
                    AppSettings.setChatPinned(
                        open.id,
                        !pinned
                    )
                    menuFor = null
                }

                ChatMenuAction(
                    if (muted) "Unmute notifications"
                    else "Mute notifications",
                    if (muted) Icons.Default.VolumeUp
                    else Icons.Default.VolumeOff
                ) {
                    AppSettings.setChatMuted(
                        open.id,
                        !muted
                    )
                    menuFor = null
                }

                ChatMenuAction(
                    "Mark as read",
                    Icons.Default.DoneAll
                ) {
                    scope.launch {
                        runCatching {
                            FirestoreChat.markRead(
                                open.id,
                                sendReceipts =
                                    AppSettings.state.readReceipts &&
                                    (open.peer?.readReceipts ?: true)
                            )
                        }
                    }
                    menuFor = null
                }

                ChatMenuAction(
                    "Mark as unread",
                    Icons.Default.MarkChatUnread
                ) {
                    scope.launch {
                        runCatching {
                            FirestoreChat.markUnread(open.id)
                        }
                    }
                    menuFor = null
                }

                val archived =
                    AppSettings.isChatArchived(open.id)

                ChatMenuAction(
                    if (archived) "Unarchive chat"
                    else "Archive chat",
                    Icons.Default.Archive
                ) {
                    AppSettings.setChatArchived(
                        open.id,
                        !archived
                    )
                    menuFor = null
                }

                val hidden =
                    AppSettings.isChatHidden(open.id)

                ChatMenuAction(
                    if (hidden) "Unhide chat"
                    else "Hide chat",
                    Icons.Default.VisibilityOff
                ) {
                    AppSettings.setChatHidden(
                        open.id,
                        !hidden
                    )
                    menuFor = null
                }

                val blockableId =
                    open.peer?.id?.takeIf { it.isNotBlank() }

                if (blockableId != null) {
                    val blocked =
                        AppSettings.isUserBlocked(blockableId)

                    ChatMenuAction(
                        if (blocked) "Unblock contact"
                        else "Block contact",
                        Icons.Default.Block
                    ) {
                        AppSettings.setUserBlocked(
                            blockableId,
                            !blocked
                        )
                        menuFor = null
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMenuAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable {
                onClick()
            }
            .padding(
                horizontal = 18.dp,
                vertical = 14.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.material3.Icon(
            icon,
            null,
            Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.primary
        )

        Spacer(Modifier.width(16.dp))

        Text(
            label,
            style = MaterialTheme.typography.bodyLarge
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(
    chat: ChatItem,
    currentUserId: String,
    muted: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onAvatarClick: (() -> Unit)? = null,
    selected: Boolean = false,
    selecting: Boolean = false,
    onMenuClick: (() -> Unit)? = null
) {
    val isDirect = chat.kind == "direct"
    val nameLoading = isDirect && !chat.peerResolved

    val title =
        chat.peer?.displayName?.takeIf { it.isNotBlank() }
            ?: chat.title?.takeIf { it.isNotBlank() }
            ?: if (isDirect) {
                if (nameLoading) "" else "Contact"
            } else {
                "Group"
            }

    val unread = chat.unreadCount > 0

    val preview = when {
        chat.peerTyping -> "typing…"
        chat.lastBody.isNullOrBlank() -> "No messages yet"
        else -> chat.lastBody
    }

    val haptics = rememberHaptics()

    val rowBg =
        if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            androidx.compose.ui.graphics.Color.Transparent
        }

    Row(
        Modifier
            .fillMaxWidth()
            .background(rowBg)
            .combinedClickable(
                onClick = {
                    if (selecting) haptics.select()
                    onClick()
                },
                onLongClick = {
                    haptics.longPress()
                    onLongPress()
                }
            )
            .padding(
                horizontal = 16.dp,
                vertical = 10.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            if (nameLoading) {
                val brush = shimmerBrush()

                Box(
                    Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(brush)
                )
            } else {
                Avatar(
                    name = title,
                    photo = chat.peer?.avatarUrl ?: chat.groupPhoto,
                    online = if (selecting) null else chat.peer?.online,
                    size = 52.dp,
                    statusUserId = chat.peer?.id,
                    onClick = onAvatarClick
                )
            }

            if (selected) {
                Box(
                    Modifier
                        .size(20.dp)
                        .align(Alignment.BottomEnd)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.DoneAll,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }

        Spacer(Modifier.width(14.dp))

        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (nameLoading) {
                    val brush = shimmerBrush()

                    Box(
                        Modifier
                            .width(120.dp)
                            .height(14.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(brush)
                    )
                } else {
                    Text(
                        title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (unread) {
                            FontWeight.Bold
                        } else {
                            FontWeight.Normal
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(
                            1f,
                            fill = false
                        )
                    )

                    VerifiedMark(chat.peer?.id)
                }

                if (chat.kind == "group") {
                    Spacer(Modifier.width(6.dp))

                    Icon(
                        Icons.Default.Group,
                        contentDescription = "Group chat",
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (chat.pinned) {
                    Spacer(Modifier.width(6.dp))

                    Icon(
                        Icons.Default.PushPin,
                        contentDescription = "Pinned",
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (muted) {
                    Spacer(Modifier.width(6.dp))

                    Icon(
                        Icons.Default.VolumeOff,
                        contentDescription = "Muted",
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(2.dp))

            val tickKey = "${chat.lastAt}:${chat.tickKey}"

            var tick by remember(chat.id, tickKey) {
                mutableStateOf(
                    org.holidaylink.app.net.LastTicks.peek(
                        chat.id,
                        tickKey
                    ) ?: chat.lastTick
                )
            }

            LaunchedEffect(chat.id, tickKey) {
                if (chat.kind != "group") {
                    tick = org.holidaylink.app.net.LastTicks.load(
                        chat.id,
                        tickKey
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (tick > 0 && !chat.peerTyping) {
                    Box(Modifier.padding(end = 4.dp)) {
                        StatusTick(
                            status = when (tick) {
                                3 -> "read"
                                2 -> "delivered"
                                else -> "sent"
                            },
                            receipts =
                                org.holidaylink.app.data.AppSettings.state.readReceipts &&
                                (chat.peer?.readReceipts ?: true)
                        )
                    }
                }

                Text(
                    preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        chat.peerTyping ->
                            MaterialTheme.colorScheme.primary

                        unread ->
                            MaterialTheme.colorScheme.onSurface

                        else ->
                            MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    fontWeight = if (unread) {
                        FontWeight.SemiBold
                    } else {
                        FontWeight.Normal
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                chat.lastAt?.let {
                    Spacer(Modifier.width(8.dp))

                    Text(
                        friendlyWhen(it),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (unread) {
            Spacer(Modifier.width(8.dp))
            CountBadge(chat.unreadCount)
        }

        if (!selecting && onMenuClick != null) {
            IconButton(
                onClick = onMenuClick,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = "Chat options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
