package org.holidaylink.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.holidaylink.app.media.MediaPicker
import org.holidaylink.app.net.FirebaseBackend
import org.holidaylink.app.net.Imgbb
import java.util.concurrent.ConcurrentHashMap

/** Banner pictures (users/{id}.bannerUrl) remembered while the app runs. An empty string means "no banner". */
object BannerCache {
    val urls = ConcurrentHashMap<String, String>()

    suspend fun load(uid: String): String? {
        urls[uid]?.let { return it.ifBlank { null } }
        val url = try {
            FirebaseBackend.db.collection("users").document(uid).get().await().getString("bannerUrl")
        } catch (_: Exception) {
            return null
        }
        urls[uid] = url.orEmpty()
        return url?.ifBlank { null }
    }
}

@Composable
private fun BannerImage(url: String, modifier: Modifier) {
    val bitmap by produceState<ImageBitmap?>(initialValue = LinkPreviews.cachedImage(url), url) {
        if (value == null) value = LinkPreviews.loadImage(url)
    }
    bitmap?.let { Image(bitmap = it, contentDescription = "Profile banner", contentScale = ContentScale.Crop, modifier = modifier) }
}

/** The banner on someone's profile. Draws nothing when they have not set one. */
@Composable
fun ProfileBannerView(uid: String?, modifier: Modifier = Modifier) {
    if (uid.isNullOrBlank()) return
    var url by remember(uid) { mutableStateOf(BannerCache.urls[uid]?.ifBlank { null }) }
    LaunchedEffect(uid) { if (BannerCache.urls[uid] == null) url = BannerCache.load(uid) }
    val shown = url ?: return
    BannerImage(shown, modifier.fillMaxWidth().aspectRatio(16f / 7f).clip(RoundedCornerShape(16.dp)))
}

/** Own profile: add, change or remove the banner other people see above your photo. */
@Composable
fun ProfileBannerEditor() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uid = FirebaseBackend.uid
    var url by remember { mutableStateOf(uid?.let { BannerCache.urls[it]?.ifBlank { null } }) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(uid) { if (uid != null && BannerCache.urls[uid] == null) url = BannerCache.load(uid) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && uid != null) {
            busy = true
            message = ""
            scope.launch {
                runCatching {
                    val bytes = MediaPicker.imageJpegBytes(context, uri) ?: error("unreadable")
                    val link = Imgbb.uploadJpeg(bytes)
                    FirebaseBackend.db.collection("users").document(uid).update("bannerUrl", link).await()
                    link
                }.onSuccess { link ->
                    BannerCache.urls[uid] = link
                    url = link
                }.onFailure { message = "We couldn't save the banner. Check your internet and try again." }
                busy = false
            }
        }
    }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 7f).clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant).clickable { pick() },
            contentAlignment = Alignment.Center
        ) {
            val current = url
            if (current != null) {
                BannerImage(current, Modifier.fillMaxWidth().aspectRatio(16f / 7f))
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(8.dp).size(36.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.CameraAlt, "Change banner", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp)) }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.AddPhotoAlternate, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Add a banner", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("People see it when they open your profile", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (busy) CircularProgressIndicator(Modifier.size(32.dp))
        }
        if (url != null && uid != null) {
            Row {
                TextButton(enabled = !busy, onClick = {
                    scope.launch {
                        runCatching { FirebaseBackend.db.collection("users").document(uid).update("bannerUrl", FieldValue.delete()).await() }
                            .onSuccess { BannerCache.urls[uid] = ""; url = null }
                            .onFailure { message = "Could not remove the banner." }
                    }
                }) { Text("Remove banner") }
            }
        }
        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.size(4.dp))
    }
}
