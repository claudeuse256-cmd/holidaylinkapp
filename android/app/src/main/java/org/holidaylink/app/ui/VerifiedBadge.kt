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
import java.util.concurrent.ConcurrentHashMap

/**
 * Verified badge for accounts an admin has verified (users/{uid}.verified == true), such as
 * "HolidayLink Developers", "HolidayLink Bots" and verified bots. Additive: nothing else reads it.
 */
object VerifiedCache {
    private val cache = ConcurrentHashMap<String, Boolean>()

    fun peek(uid: String): Boolean? = cache[uid]

    suspend fun load(uid: String): Boolean {
        cache[uid]?.let { return it }
        val verified = try {
            FirebaseFirestore.getInstance().collection("users").document(uid).get().await()
                .getBoolean("verified") == true
        } catch (_: Exception) {
            return false // Not cached, so a later recomposition can try again.
        }
        cache[uid] = verified
        return verified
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
