package org.holidaylink.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.holidaylink.app.media.MediaPicker
import org.holidaylink.app.net.Cloudinary
import org.holidaylink.app.net.FirebaseBackend
import org.holidaylink.app.net.Imgbb
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Banner addresses (users/{id}.bannerUrl) remembered while the app runs. An empty string means "no banner". */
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
fun rememberBannerUrl(uid: String?): String? {
    var url by remember(uid) { mutableStateOf(uid?.let { BannerCache.urls[it]?.ifBlank { null } }) }
    LaunchedEffect(uid) { if (uid != null && BannerCache.urls[uid] == null) url = BannerCache.load(uid) }
    return url
}

/** The address a live banner plays from, or null when the banner is a normal picture. */
private fun liveSource(url: String): String? {
    val clean = url.substringBefore('?').lowercase()
    return when {
        "/video/upload/" in clean -> if ("f_mp4" in url) url else url.replace("/video/upload/", "/video/upload/f_mp4,vc_h264,q_auto,w_1080/")
        clean.endsWith(".mp4") || clean.endsWith(".mov") || clean.endsWith(".webm") || clean.endsWith(".m4v") -> url
        clean.endsWith(".gif") && "res.cloudinary.com" in clean -> url.substringBeforeLast('.') + ".mp4"
        else -> null
    }
}

@Composable
private fun BannerImage(url: String, modifier: Modifier) {
    val bitmap by produceState<ImageBitmap?>(initialValue = LinkPreviews.cachedImage(url), url) {
        if (value == null) value = LinkPreviews.loadImage(url)
    }
    bitmap?.let { Image(bitmap = it, contentDescription = "Profile banner", contentScale = ContentScale.Crop, modifier = modifier) }
}

/** A short muted video (or animated picture) that loops behind the profile photo. */
@Composable
private fun LiveBanner(source: String, modifier: Modifier) {
    var view by remember { mutableStateOf<VideoView?>(null) }
    DisposableEffect(source) { onDispose { runCatching { view?.stopPlayback() } } }
    Box(modifier.clipToBounds()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                VideoView(context).apply {
                    setVideoURI(Uri.parse(source))
                    setOnPreparedListener { player ->
                        player.isLooping = true
                        player.setVolume(0f, 0f)
                        start()
                        val vw = player.videoWidth.toFloat()
                        val vh = player.videoHeight.toFloat()
                        post {
                            if (vw > 0f && vh > 0f && width > 0 && height > 0) {
                                // VideoView fits the picture inside itself; scale it up so it fills like a cropped photo.
                                val fit = minOf(width / vw, height / vh)
                                val fill = maxOf(width / vw, height / vh)
                                scaleX = fill / fit
                                scaleY = fill / fit
                            }
                        }
                    }
                    setOnErrorListener { _, _, _ -> true }
                    view = this
                }
            }
        )
    }
}

/** Banner picture or live banner, cropped to fill the space it is given. */
@Composable
fun BannerMedia(url: String, modifier: Modifier) {
    val live = remember(url) { liveSource(url) }
    if (live != null) LiveBanner(live, modifier) else BannerImage(url, modifier)
}

/** Other people's profile: the banner with the photo overlapping its bottom edge, then room for the half that hangs below. */
@Composable
fun BannerHeroTop(url: String, avatar: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        BannerMedia(url, Modifier.fillMaxWidth().aspectRatio(16f / 7f))
        Box(
            Modifier.align(Alignment.BottomCenter).offset(y = 52.dp)
                .background(MaterialTheme.colorScheme.surface, CircleShape).padding(4.dp)
        ) { avatar() }
    }
    Spacer(Modifier.height(64.dp))
}

private suspend fun uploadLiveBanner(context: Context, uri: Uri, mime: String): String = withContext(Dispatchers.IO) {
    if (mime.startsWith("video/")) {
        val retriever = MediaMetadataRetriever()
        val ms = try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            runCatching { retriever.release() }
        }
        if (ms > 15_000L) throw IllegalStateException("A live banner can be up to 15 seconds.")
    }
    val file = File(context.cacheDir, "banner_${System.currentTimeMillis()}." + if (mime == "image/gif") "gif" else "mp4")
    context.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } }
        ?: throw IllegalStateException("That file couldn't be read.")
    if (file.length() > 30L * 1024 * 1024) {
        file.delete()
        throw IllegalStateException("That file is too large (30 MB at most).")
    }
    try {
        Cloudinary.uploadFile(context, file, file.name, mime.ifBlank { "video/mp4" })
    } finally {
        file.delete()
    }
}

/**
 * Own profile: the banner (picture or short live video) with your photo on top of its bottom edge.
 * Pictures are stored on ImgBB, live banners on Cloudinary.
 */
@SuppressLint("ComposableNaming")
@Composable
fun ProfileBannerHeader(avatar: @Composable () -> Unit) {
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
                    val mime = context.contentResolver.getType(uri).orEmpty()
                    val link = if (mime.startsWith("video/") || mime == "image/gif") {
                        uploadLiveBanner(context, uri, mime)
                    } else {
                        val bytes = MediaPicker.imageJpegBytes(context, uri) ?: error("That image couldn't be read.")
                        Imgbb.uploadJpeg(bytes)
                    }
                    FirebaseBackend.db.collection("users").document(uid).update("bannerUrl", link).await()
                    link
                }.onSuccess { link ->
                    BannerCache.urls[uid] = link
                    url = link
                }.onFailure { error ->
                    message = error.message?.takeIf { it.length < 90 } ?: "We couldn't save the banner. Check your internet and try again."
                }
                busy = false
            }
        }
    }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth()) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(16f / 7f).clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant).clickable { pick() },
                contentAlignment = Alignment.Center
            ) {
                val current = url
                if (current != null) {
                    BannerMedia(current, Modifier.fillMaxSize())
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.AddPhotoAlternate, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Add a banner", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("A photo or a short live video (up to 15 s)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Box(
                    Modifier.align(Alignment.TopEnd).padding(8.dp).size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.CameraAlt, "Change banner", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp)) }
                if (current != null && uid != null) {
                    Box(
                        Modifier.align(Alignment.TopStart).padding(8.dp).size(36.dp).clip(CircleShape)
                            .background(Color(0x99000000))
                            .clickable(enabled = !busy) {
                                scope.launch {
                                    runCatching { FirebaseBackend.db.collection("users").document(uid).update("bannerUrl", FieldValue.delete()).await() }
                                        .onSuccess { BannerCache.urls[uid] = ""; url = null }
                                        .onFailure { message = "Could not remove the banner." }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Default.Close, "Remove banner", tint = Color.White, modifier = Modifier.size(20.dp)) }
                }
                if (busy) CircularProgressIndicator(Modifier.size(32.dp))
            }
            Box(
                Modifier.align(Alignment.BottomCenter).offset(y = 60.dp)
                    .background(MaterialTheme.colorScheme.surface, CircleShape).padding(4.dp)
            ) { avatar() }
        }
        Spacer(Modifier.height(68.dp))
        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}
