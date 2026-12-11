package org.holidaylink.app.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import android.content.Context
import com.google.firebase.FirebaseApp
import java.util.concurrent.ConcurrentHashMap

/**
 * Verified badge for accounts an admin has verified (users/{uid}.verified == true), such as
 * "HolidayLink Developers", "HolidayLink Bots" and verified bots. Additive: nothing else reads it.
 */
object VerifiedCache {
    private val ids = ConcurrentHashMap.newKeySet<String>()
    private val checkedNot = ConcurrentHashMap<String, Long>()
    @Volatile
    private var loaded = false

    private fun prefs() = FirebaseApp.getInstance().applicationContext.getSharedPreferences("verified_cache", Context.MODE_PRIVATE)

    private fun ensure() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            runCatching { ids.addAll(prefs().getStringSet("ids", emptySet()) ?: emptySet()) }
            loaded = true
        }
    }

    private fun persist() {
        runCatching { prefs().edit().putStringSet("ids", HashSet(ids)).apply() }
    }

    /** Known answer straight from the phone: true, false, or null when this account was never checked. */
    fun peek(uid: String): Boolean? {
        ensure()
        if (uid in ids) return true
        val checked = checkedNot[uid]
        return if (checked != null && System.currentTimeMillis() - checked < 6 * 3600_000L) false else null
    }

    suspend fun load(uid: String): Boolean {
        peek(uid)?.let { return it }
        val verified = try {
            FirebaseFirestore.getInstance().collection("users").document(uid).get().await().getBoolean("verified") == true
        } catch (_: Exception) {
            return false // Not remembered, so a later screen can try again.
        }
        if (verified) { ids.add(uid); persist() } else checkedNot[uid] = System.currentTimeMillis()
        return verified
    }

    /** Downloads the list of verified accounts once every six hours so badges show instantly everywhere. */
    suspend fun warm() {
        ensure()
        val p = prefs()
        if (System.currentTimeMillis() - p.getLong("warmed_at", 0L) < 6 * 3600_000L) return
        val snap = FirebaseFirestore.getInstance().collection("users").whereEqualTo("verified", true).limit(500).get().await()
        ids.clear()
        snap.documents.forEach { ids.add(it.id) }
        checkedNot.clear()
        persist()
        p.edit().putLong("warmed_at", System.currentTimeMillis()).apply()
    }
}

@Composable
fun VerifiedMark(uid: String?) {
    if (uid.isNullOrBlank()) return
    var verified by remember(uid) { mutableStateOf(VerifiedCache.peek(uid)) }
    LaunchedEffect(uid) { if (verified == null) verified = VerifiedCache.load(uid) }
    if (verified == true) {
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.Filled.CheckCircle,
            contentDescription = "Verified",
            tint = Color(0xFF1D9BF0),
            modifier = Modifier.size(16.dp)
        )
    }
}
