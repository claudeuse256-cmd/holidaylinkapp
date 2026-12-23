package org.holidaylink.app.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import org.holidaylink.app.net.FirebaseBackend
import org.holidaylink.app.net.MonetiseStore
import org.holidaylink.app.net.ServerClock
import java.util.concurrent.ConcurrentHashMap

/**
 * Premium badge lookup for other accounts, mirroring [VerifiedCache]: the phone remembers
 * who is premium (until / lifetime / developer) and warms the list every six hours so the
 * gold badge shows instantly in chats, contact lists and profiles.
 */
object PremiumCache {
    // uid -> "until|lifetime|developer"
    private val entries = ConcurrentHashMap<String, String>()
    private val checkedNot = ConcurrentHashMap<String, Long>()
    @Volatile
    private var loaded = false

    private fun prefs() = FirebaseApp.getInstance().applicationContext.getSharedPreferences("premium_cache", Context.MODE_PRIVATE)

    private fun ensure() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            runCatching {
                prefs().getStringSet("ids", emptySet())?.forEach { raw ->
                    val i = raw.indexOf('|')
                    if (i > 0) entries[raw.substring(0, i)] = raw.substring(i + 1)
                }
            }
            loaded = true
        }
    }

    private fun persist() {
        runCatching { prefs().edit().putStringSet("ids", HashSet(entries.map { "${it.key}|${it.value}" })).apply() }
    }

    private fun encode(until: Long, lifetime: Boolean, developer: Boolean): String =
        "$until|${if (lifetime) 1 else 0}|${if (developer) 1 else 0}"

    private fun active(raw: String): Boolean {
        val parts = raw.split("|")
        val until = parts.getOrNull(0)?.toLongOrNull() ?: 0L
        val lifetime = parts.getOrNull(1) == "1"
        val developer = parts.getOrNull(2) == "1"
        return lifetime || developer || until > ServerClock.nowMs()
    }

    /** Known answer straight from the phone: true, false, or null when this account was never checked. */
    fun peek(uid: String): Boolean? {
        ensure()
        entries[uid]?.let { return active(it) }
        val checked = checkedNot[uid]
        return if (checked != null && System.currentTimeMillis() - checked < 6 * 3600_000L) false else null
    }

    suspend fun load(uid: String): Boolean {
        peek(uid)?.let { return it }
        val doc = try {
            FirebaseFirestore.getInstance().collection("users").document(uid).get().await()
        } catch (_: Exception) {
            return false // Not remembered, so a later screen can try again.
        }
        val until = (doc.get("premiumUntil") as? Number)?.toLong() ?: 0L
        val lifetime = doc.getBoolean("premiumLifetime") == true
        val developer = doc.getBoolean("premiumDeveloper") == true
        val on = doc.getBoolean("premium") == true && (lifetime || developer || until > ServerClock.nowMs())
        if (on) {
            entries[uid] = encode(until, lifetime, developer)
            persist()
        } else {
            checkedNot[uid] = System.currentTimeMillis()
        }
        return on
    }

    /** Downloads the premium accounts once every six hours so badges show instantly everywhere. */
    suspend fun warm() {
        ensure()
        val p = prefs()
        if (System.currentTimeMillis() - p.getLong("warmed_at", 0L) < 6 * 3600_000L) return
        val snap = try {
            FirebaseFirestore.getInstance().collection("users").whereEqualTo("premium", true).limit(500).get().await()
        } catch (_: Exception) {
            return
        }
        entries.clear()
        snap.documents.forEach { d ->
            val until = (d.get("premiumUntil") as? Number)?.toLong() ?: 0L
            val lifetime = d.getBoolean("premiumLifetime") == true
            val developer = d.getBoolean("premiumDeveloper") == true
            entries[d.id] = encode(until, lifetime, developer)
        }
        checkedNot.clear()
        persist()
        p.edit().putLong("warmed_at", System.currentTimeMillis()).apply()
    }
}

/** Gold premium badge shown next to a member's name. Own account reads the live Premium state. */
@Composable
fun PremiumMark(uid: String?, size: Dp = 16.dp, tint: Color = Color(0xFFE6A700)) {
    if (uid.isNullOrBlank()) return
    val own = FirebaseBackend.uid == uid
    val status by MonetiseStore.status.collectAsState()
    var cached by remember(uid) { mutableStateOf(PremiumCache.peek(uid)) }
    val live = if (own) status?.premiumActive() else null
    LaunchedEffect(uid) {
        if (live == null && cached == null) cached = PremiumCache.load(uid)
    }
    if (live ?: (cached == true)) {
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.Filled.WorkspacePremium,
            contentDescription = "Premium",
            tint = tint,
            modifier = Modifier.size(size)
        )
    }
}

/** Centered "HolidayLink Premium" pill used at the top of profile headers. */
@Composable
fun PremiumLine(uid: String?) {
    if (uid.isNullOrBlank()) return
    val own = FirebaseBackend.uid == uid
    val status by MonetiseStore.status.collectAsState()
    var cached by remember(uid) { mutableStateOf(PremiumCache.peek(uid)) }
    val live = if (own) status?.premiumActive() else null
    LaunchedEffect(uid) {
        if (live == null && cached == null) cached = PremiumCache.load(uid)
    }
    if (live ?: (cached == true)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Brush.horizontalGradient(listOf(Color(0xFFFFF4CC), Color(0xFFFFD86B))))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    Icons.Filled.WorkspacePremium,
                    contentDescription = null,
                    tint = Color(0xFF8A5A00),
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    "HolidayLink Premium",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF7A5200),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
