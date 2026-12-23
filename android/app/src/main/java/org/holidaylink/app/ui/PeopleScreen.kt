package org.holidaylink.app.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.firebase.Timestamp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.holidaylink.app.net.Api
import org.holidaylink.app.net.CachedPerson
import org.holidaylink.app.net.ContactSync
import org.holidaylink.app.net.FirebaseBackend
import org.holidaylink.app.net.LocationSync
import org.holidaylink.app.net.PeopleCache
import org.holidaylink.app.net.PeopleSnapshot
import org.holidaylink.app.net.User
import org.holidaylink.app.net.awaitOrNull

private data class Presence(val online: Boolean, val seen: Long?)

/** Remembers where the list was scrolled to while the person visits other tabs. */
private object PeopleUiState {
    var index = 0
    var offset = 0
}

private val FILTERS = listOf("Suggested", "All", "Online", "Nearby", "Friends", "Contacts")
private val SORTS = listOf("Best match", "Most active", "Recently online", "Name (A-Z)", "Name (Z-A)")

/**
 * Find People: suggestions first (contacts, friends, shared groups, people nearby), then everyone.
 * The ranking is saved on the phone, so the page opens at once in the same order and only re-ranks
 * when the person taps Refresh. Online dots and last seen update live.
 */
@Composable
fun PeopleScreen(
    api: Api,
    onOpenChat: (User) -> Unit,
    onOpenProfile: (User) -> Unit
) {
    var showDevice by remember { mutableStateOf(false) }
    if (showDevice) {
        DeviceContactsPage(api = api, onBack = { showDevice = false }, onOpenChat = onOpenChat, onOpenProfile = onOpenProfile)
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snap by remember { mutableStateOf(PeopleCache.load(context)) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(PeopleCache.filter(context)) }
    var sort by remember { mutableStateOf(PeopleCache.sort(context)) }
    var showSort by remember { mutableStateOf(false) }
    var presence by remember { mutableStateOf(emptyMap<String, Presence>()) }
    var loading by remember { mutableStateOf(snap.people.isEmpty()) }
    var error by remember { mutableStateOf("") }
    var refreshKey by remember { mutableStateOf(0) }
    var visible by remember { mutableStateOf(40) }
    var remote by remember { mutableStateOf(emptyList<CachedPerson>()) }
    var askLocation by remember { mutableStateOf(false) }
    var locationOn by remember { mutableStateOf(LocationSync.hasPermission(context) && LocationSync.isEnabled(context)) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) {
            locationOn = true
            scope.launch {
                LocationSync.setEnabled(context, true)
                LocationSync.refreshIfStale(context, force = true)
                refreshKey++
            }
        }
    }

    // Ask once, for new accounts and for people who just updated the app.
    LaunchedEffect(Unit) {
        if (!LocationSync.wasPrompted(context) && !LocationSync.hasPermission(context)) askLocation = true
    }

    // Live presence: everybody active in the last two hours, updated as it changes.
    DisposableEffect(Unit) {
        val since = Timestamp(java.util.Date(org.holidaylink.app.net.ServerClock.nowMs() - 2 * 3600_000L))
        val registration = FirebaseBackend.db.collection("users").whereGreaterThan("lastSeen", since).limit(300)
            .addSnapshotListener { value, _ ->
                if (value != null) {
                    presence = value.documents.associate { d ->
                        val seen = FirebaseBackend.docLastSeenMillis(d.data.orEmpty())
                        d.id to Presence(FirebaseBackend.isTrulyOnline(d.getBoolean("online") == true, seen), seen)
                    }
                }
            }
        onDispose { registration.remove() }
    }

    LaunchedEffect(refreshKey) {
        val ctx = context.applicationContext
        try {
            val uid = FirebaseBackend.uid.orEmpty()
            val contacts = runCatching { ContactSync.run(ctx, force = refreshKey > 0) }.getOrNull() ?: ContactSync.cached(ctx)
            val dir = FirebaseBackend.db.collection("users").limit(300).get().awaitOrNull(12_000)
                ?: throw IllegalStateException("offline")
            val base = LinkedHashMap<String, CachedPerson>()
            dir.documents.filter { it.id != uid }.forEach { d ->
                val name = d.getString("name").orEmpty()
                if (name.isBlank() || d.getBoolean("banned") == true) return@forEach
                base[d.id] = CachedPerson(d.id, name, d.getString("username").orEmpty(), d.getString("profilePic"), FirebaseBackend.docLastSeenMillis(d.data.orEmpty()))
            }
            val chatDocs = FirebaseBackend.db.collection("chats").whereArrayContains("users", uid).get().awaitOrNull(12_000)?.documents.orEmpty()
            val friends = chatDocs.filter { it.getBoolean("isGroup") != true }
                .mapNotNull { doc -> (doc.get("users") as? List<*>)?.filterIsInstance<String>()?.firstOrNull { it != uid } }.toSet()
            val mutual = mutableMapOf<String, Int>()
            chatDocs.filter { it.getBoolean("isGroup") == true }.forEach { doc ->
                val members = ((doc.get("members") as? List<*>) ?: (doc.get("users") as? List<*>)).orEmpty().filterIsInstance<String>()
                members.filter { it != uid }.forEach { m -> mutual[m] = (mutual[m] ?: 0) + 1 }
            }
            val nearby = if (LocationSync.hasPermission(ctx) && LocationSync.isEnabled(ctx)) LocationSync.nearby(ctx) else emptyList()
            nearby.forEach { n -> if (n.id !in base) base[n.id] = CachedPerson(n.id, n.name, n.username, n.avatarUrl, n.lastSeenMs) }
            val nearKm = nearby.associate { it.id to it.km }
            val now = org.holidaylink.app.net.ServerClock.nowMs()
            fun score(p: CachedPerson): Int {
                var s = 0
                if (p.id in contacts) s += 10_000
                if (p.id in friends) s += 5_000
                s += (mutual[p.id] ?: 0) * 100
                nearKm[p.id]?.let { s += 3_000 - minOf(it, 50) * 40 }
                if (p.lastSeenMs != null && now - p.lastSeenMs < 15 * 60_000L) s += 50
                return s
            }
            val ranked = base.values.sortedWith(compareByDescending<CachedPerson> { score(it) }.thenBy { it.name.lowercase() })
            val fresh = PeopleSnapshot(ranked, contacts, friends, mutual, nearKm, now)
            PeopleCache.save(ctx, fresh)
            // The order on screen only changes the first time, or when the person taps Refresh.
            if (snap.people.isEmpty() || refreshKey > 0) snap = fresh
            error = ""
        } catch (e: Exception) {
            if (snap.people.isEmpty()) error = "Couldn't load people. Check your internet."
        } finally {
            loading = false
        }
    }

    // Names that are not in the first 300: search the server by username.
    LaunchedEffect(query) {
        remote = emptyList()
        val q = query.trim().lowercase().removePrefix("@")
        if (q.length < 2) return@LaunchedEffect
        delay(500)
        val uid = FirebaseBackend.uid.orEmpty()
        val found = FirebaseBackend.db.collection("users").whereGreaterThanOrEqualTo("username", q)
            .whereLessThan("username", q + "\uf8ff").limit(20).get().awaitOrNull(8_000)
        remote = found?.documents?.filter { it.id != uid && it.getBoolean("banned") != true }?.mapNotNull { d ->
            val name = d.getString("name").orEmpty()
            if (name.isBlank()) null else CachedPerson(d.id, name, d.getString("username").orEmpty(), d.getString("profilePic"), FirebaseBackend.docLastSeenMillis(d.data.orEmpty()))
        }.orEmpty()
    }

    val people = snap.people
    val q = query.trim()
    val shown: List<CachedPerson> = run {
        val pool = if (q.isNotBlank()) {
            (people + remote).distinctBy { it.id }.filter { it.name.contains(q, true) || it.username.contains(q.removePrefix("@"), true) }
        } else when (filter) {
            "Online" -> people.filter { presence[it.id]?.online == true }
            "Nearby" -> people.filter { it.id in snap.nearKm }.sortedBy { snap.nearKm[it.id] ?: 99 }
            "Friends" -> people.filter { it.id in snap.friendIds }
            "Contacts" -> people.filter { it.id in snap.contactIds }
            "Suggested" -> people.take(30)
            else -> people
        }
        if (q.isNotBlank() || filter == "Nearby") pool else when (sort) {
            "Most active" -> pool.sortedWith(compareByDescending<CachedPerson> { snap.mutual[it.id] ?: 0 }.thenByDescending { it.lastSeenMs ?: 0L })
            "Recently online" -> pool.sortedByDescending { it.lastSeenMs ?: 0L }
            "Name (A-Z)" -> pool.sortedBy { it.name.lowercase() }
            "Name (Z-A)" -> pool.sortedByDescending { it.name.lowercase() }
            else -> pool
        }
    }

    val listState = rememberLazyListState(PeopleUiState.index, PeopleUiState.offset)
    DisposableEffect(Unit) {
        onDispose {
            PeopleUiState.index = listState.firstVisibleItemIndex
            PeopleUiState.offset = listState.firstVisibleItemScrollOffset
        }
    }

    fun asUser(p: CachedPerson): User {
        val pr = presence[p.id]
        val seen = pr?.seen ?: p.lastSeenMs
        return User(
            id = p.id, displayName = p.name, username = p.username, avatarUrl = p.avatar,
            online = pr?.online == true, lastSeen = seen?.let { java.time.Instant.ofEpochMilli(it).toString() }
        )
    }

    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = floatingNavBottomPadding()) {
        item(key = "people-header") {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Find People", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Discover and connect with other users", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { refreshKey++ }) { Icon(Icons.Default.Refresh, "Refresh") }
                    IconButton(onClick = { showDevice = true }) { Icon(Icons.Default.Contacts, "Phone contacts") }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it; visible = 40 },
                        placeholder = { Text("Search users…") },
                        leadingIcon = { Icon(Icons.Default.PersonSearch, null) },
                        singleLine = true, shape = RoundedCornerShape(24.dp), modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { showSort = true }) {
                        Icon(Icons.Default.FilterList, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Sort")
                    }
                }
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(FILTERS) { f ->
                        FilterChip(selected = filter == f, onClick = { filter = f; PeopleCache.setFilter(context, f); visible = 40 }, label = { Text(f) })
                    }
                }
                Spacer(Modifier.size(6.dp))
            }
        }
        when {
            loading && people.isEmpty() -> item(key = "people-loading") { LoadingState(Modifier.heightIn(min = 420.dp), label = "Loading people…") }
            error.isNotBlank() && people.isEmpty() -> item(key = "people-error") { ErrorState(error, Modifier.heightIn(min = 420.dp)) { refreshKey++ } }
            filter == "Nearby" && q.isBlank() && !locationOn -> item(key = "people-location") {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.LocationOn, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.size(8.dp))
                    Text("See people near you", style = MaterialTheme.typography.titleMedium)
                    Text("Turn on location to find people around you.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.size(12.dp))
                    Button(onClick = { permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }) { Text("Turn on location") }
                }
            }
            shown.isEmpty() -> item(key = "people-empty") {
                EmptyState(icon = Icons.Default.PersonSearch, title = "Nobody found", subtitle = "Try another name, another filter or open phone contacts.", modifier = Modifier.heightIn(min = 420.dp))
            }
            else -> {
                items(shown.take(visible), key = { it.id }) { p ->
                    val pr = presence[p.id]
                    PersonRow(
                        person = p, online = pr?.online == true, seenMs = pr?.seen ?: p.lastSeenMs,
                        km = snap.nearKm[p.id], groups = snap.mutual[p.id] ?: 0, isContact = p.id in snap.contactIds,
                        onOpen = { onOpenProfile(asUser(p)) }, onMessage = { onOpenChat(asUser(p)) }
                    )
                }
                if (shown.size > visible) item(key = "people-more") { LaunchedEffect(visible) { visible += 40 } }
            }
        }
    }

    if (showSort) {
        AlertDialog(
            onDismissRequest = { showSort = false },
            title = { Text("Sort by") },
            text = {
                Column {
                    SORTS.forEach { s ->
                        Row(
                            Modifier.fillMaxWidth().clickable { sort = s; PeopleCache.setSort(context, s); showSort = false }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = sort == s, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(s)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSort = false }) { Text("Close") } },
            dismissButton = { TextButton(onClick = { sort = "Best match"; PeopleCache.setSort(context, "Best match"); showSort = false }) { Text("Reset") } }
        )
    }

    if (askLocation) {
        AlertDialog(
            onDismissRequest = { LocationSync.markPrompted(context); askLocation = false },
            icon = { Icon(Icons.Default.LocationOn, null) },
            title = { Text("Find people near you") },
            text = { Text("HolidayLink uses your device location to suggest people nearby. Other people only see a rounded distance, never your exact position. You can change this any time in Settings.") },
            confirmButton = {
                TextButton(onClick = {
                    LocationSync.markPrompted(context); askLocation = false
                    permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }) { Text("Allow") }
            },
            dismissButton = { TextButton(onClick = { LocationSync.markPrompted(context); askLocation = false }) { Text("Not now") } }
        )
    }
}

@Composable
private fun PersonRow(
    person: CachedPerson, online: Boolean, seenMs: Long?, km: Int?, groups: Int, isContact: Boolean,
    onOpen: () -> Unit, onMessage: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable { onOpen() }.padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Avatar(name = person.name, photo = person.avatar, size = 48.dp, online = online, statusUserId = person.id)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NameText(
                    uid = person.id,
                    text = person.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, false)
                )
                VerifiedMark(person.id)
                PremiumMark(person.id)
            }
            val parts = buildList {
                add(
                    when {
                        online -> "Online"
                        seenMs != null -> "Last seen ${friendlyWhen(java.time.Instant.ofEpochMilli(seenMs).toString())}"
                        person.username.isNotBlank() -> "@${person.username}"
                        else -> "HolidayLink member"
                    }
                )
                if (groups > 0) add(if (groups == 1) "1 group" else "$groups groups")
                if (isContact) add("In your contacts")
                if (km != null) add("~$km km away")
            }
            Text(
                parts.joinToString(" • "), style = MaterialTheme.typography.bodySmall,
                color = if (online) Color(0xFF2EB872) else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        FilledTonalButton(onClick = onMessage, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
            Icon(Icons.Default.Chat, null, Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Message")
        }
    }
}
