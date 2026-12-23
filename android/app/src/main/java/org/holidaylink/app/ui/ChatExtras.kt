package org.holidaylink.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import org.holidaylink.app.net.MonetiseStore

/** Fires whenever the other person's user document changes (online dot, last seen), so presence never lags. */
fun peerDocChanges(uid: String): Flow<Unit> = callbackFlow {
    val registration = FirebaseFirestore.getInstance().collection("users").document(uid)
        .addSnapshotListener { _, _ -> trySend(Unit) }
    awaitClose { registration.remove() }
}

/** "Verified account" line for profile screens. Draws nothing for ordinary accounts. */
@Composable
fun VerifiedLine(uid: String?) {
    if (uid.isNullOrBlank()) return
    var verified by remember(uid) { mutableStateOf(VerifiedCache.peek(uid)) }
    LaunchedEffect(uid) { if (verified == null) verified = VerifiedCache.load(uid) }
    if (verified == true) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Color(0xFF1D9BF0), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Verified account", style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * Shown in a conversation that has no messages yet: the secure-messaging notice for verified
 * accounts, and a random animated sticker to tap as a first hello (like Telegram).
 */
@Composable
fun ConversationStarter(peerId: String?, onSticker: (String) -> Unit) {
    val context = LocalContext.current
    val status by MonetiseStore.status.collectAsState()
    val stickers by MonetiseStore.stickers.collectAsState()
    val sticker = remember(status, stickers) {
        val premium = status?.premiumActive() == true
        runCatching {
            StickerCatalog.packs(context)
                .flatMap { it.stickers }
                .filter { premium || !MonetiseStore.isLocked(it.ref) }
                .randomOrNull()
        }.getOrNull()
    }
    var verified by remember(peerId) { mutableStateOf(peerId?.let { VerifiedCache.peek(it) }) }
    LaunchedEffect(peerId) { if (!peerId.isNullOrBlank() && verified == null) verified = VerifiedCache.load(peerId) }
    var sent by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom
    ) {
        if (verified == true) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Color(0xFF1D9BF0), modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "This account is verified by HolidayLink and uses secure messaging from HolidayLink.",
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Start
                    )
                }
            }
        }
        if (sticker != null && !sent) {
            Spacer(Modifier.height(18.dp))
            Text("Say hi with a sticker", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            AnimatedSticker(
                url = null,
                assetPath = sticker.assetPath,
                resId = sticker.resId,
                size = 120.dp,
                onClick = { sent = true; onSticker(sticker.ref) }
            )
        }
    }
}
