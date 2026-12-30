package org.holidaylink.app.ui

import java.net.URL
import java.io.ByteArrayOutputStream
import com.google.firebase.FirebaseApp
import androidx.compose.ui.graphics.asImageBitmap
import android.view.TextureView
import android.view.Surface
import android.media.MediaPlayer
import android.graphics.SurfaceTexture
import android.graphics.Matrix
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.annotation.SuppressLint
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.collectAsState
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
import org.holidaylink.app.net.MonetiseStore
import org.holidaylink.app.net.Imgbb
import org.holidaylink.app.net.userMessage
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Banner addresses (users/{id}.bannerUrl), saved on the phone. An empty string means "no banner". */
object BannerCache {
    val urls = ConcurrentHashMap<String, String>()
    private val refreshed = ConcurrentHashMap.newKeySet<String>()
    @Volatile
    private var loaded = false

    private fun prefs() = FirebaseApp.getInstance().applicationContext.getSharedPreferences("banner_cache", Context.MODE_PRIVATE)

    private fun ensure() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            runCatching { prefs().all.forEach { (k, v) -> if (v is String) urls.putIfAbsent(k, v) } }
            loaded = true
        }
    }

    /** Remembers a banner address (empty = none) here and on the phone's storage. */
    fun remember(uid: String, url: String) {
        urls[uid] = url
        runCatching { prefs().edit().putString(uid, url).apply() }
    }

    /** What the phone already knows from an earlier visit, so nothing waits for the network. */
    fun known(uid: String): String? {
        ensure()
        return urls[uid]?.ifBlank { null }
    }

    /** Asks the server once per app run whether the banner changed; returns the best known address. */
    suspend fun refresh(uid: String): String? {
        ensure()
        if (!refreshed.add(uid)) return known(uid)
        val url = try {
            FirebaseBackend.db.collection("users").document(uid).get().await().getString("bannerUrl")
        } catch (_: Exception) {
            refreshed.remove(uid)
            return known(uid)
        }
        remember(uid, url.orEmpty())
        return url?.ifBlank { null }
    }
}

@Composable
fun rememberBannerUrl(uid: String?): String? {
    var url by remember(uid) { mutableStateOf(uid?.let { BannerCache.known(it) }) }
    LaunchedEffect(uid) { if (uid != null) url = BannerCache.refresh(uid) }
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

/** Banner pictures are saved in the app's files after the first download, so they open instantly and offline. */
private object BannerDisk {
    // Recently shown banners stay in memory too, so reopening a profile paints the picture on
    // the very first frame instead of waiting for the file to be decoded again.
    private val memory = android.util.LruCache<String, ImageBitmap>(8)

    fun cached(url: String): ImageBitmap? = memory.get(url)

    suspend fun load(context: Context, url: String): ImageBitmap? = withContext(Dispatchers.IO) {
        memory.get(url)?.let { return@withContext it }
        val dir = File(context.filesDir, "banners").apply { mkdirs() }
        val file = File(dir, Integer.toHexString(url.hashCode()) + ".img")
        if (file.exists() && file.length() > 0) {
            BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()?.also { memory.put(url, it) }?.let { return@withContext it }
        }
        val saved = runCatching {
            val connection = URL(url).openConnection().apply { connectTimeout = 8_000; readTimeout = 15_000 }
            connection.getInputStream().use { input -> file.outputStream().use { input.copyTo(it) } }
        }.isSuccess
        if (!saved) {
            file.delete()
            return@withContext null
        }
        BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()?.also { memory.put(url, it) }
    }
}

@Composable
private fun BannerImage(url: String, modifier: Modifier) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(
        initialValue = LinkPreviews.cachedImage(url) ?: BannerDisk.cached(url),
        url
    ) {
        if (value == null) value = BannerDisk.load(context, url)
    }
    bitmap?.let { Image(bitmap = it, contentDescription = "Profile banner", contentScale = ContentScale.Crop, modifier = modifier) }
}

/** A short muted video (or animated picture) that loops behind the profile photo, cropped to fill the whole banner. */
@Composable
private fun LiveBanner(source: String, modifier: Modifier) {
    val holder = remember { arrayOfNulls<MediaPlayer>(1) }
    DisposableEffect(source) {
        onDispose {
            runCatching { holder[0]?.release() }
            holder[0] = null
        }
    }
    AndroidView(
        modifier = modifier.clipToBounds(),
        factory = { context ->
            val texture = TextureView(context)
            val videoW = intArrayOf(0)
            val videoH = intArrayOf(0)
            fun applyCrop() {
                if (videoW[0] > 0 && videoH[0] > 0) fillCrop(texture, videoW[0], videoH[0])
            }
            texture.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                if (r - l != or - ol || b - t != ob - ot || videoW[0] == 0) texture.post { applyCrop() }
            }
            texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                    runCatching {
                        val player = MediaPlayer()
                        holder[0] = player
                        player.setDataSource(source)
                        player.setSurface(Surface(st))
                        player.isLooping = true
                        player.setVolume(0f, 0f)
                        player.setOnVideoSizeChangedListener { _, vw, vh ->
                            videoW[0] = vw
                            videoH[0] = vh
                            texture.post { applyCrop() }
                        }
                        player.setOnPreparedListener {
                            it.start()
                            texture.post { applyCrop() }
                        }
                        player.setOnErrorListener { _, _, _ -> true }
                        player.prepareAsync()
                    }
                }

                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                    texture.post { applyCrop() }
                }

                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    runCatching { holder[0]?.release() }
                    holder[0] = null
                    return true
                }

                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
            texture
        }
    )
}

/**
 * TextureView stretches the video over itself; scale one side up so it is cropped to fill instead
 * (a portrait video fills the landscape banner without making it taller, exactly like the website).
 */
private fun fillCrop(view: TextureView, vw: Int, vh: Int) {
    if (vw <= 0 || vh <= 0 || view.width <= 0 || view.height <= 0) return
    val viewRatio = view.width.toFloat() / view.height
    val videoRatio = vw.toFloat() / vh
    val matrix = Matrix()
    if (videoRatio > viewRatio) matrix.setScale(videoRatio / viewRatio, 1f, view.width / 2f, view.height / 2f)
    else if (videoRatio < viewRatio) matrix.setScale(1f, viewRatio / videoRatio, view.width / 2f, view.height / 2f)
    view.setTransform(matrix)
}

/** Banner height: always 16:7 like the website cover, capped so a banner never floods the profile. */
private fun bannerHeight(maxWidth: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp =
    minOf(maxWidth * 7f / 16f, 220.dp)

/** Banner picture or live banner, cropped to fill the space it is given. */
@Composable
fun BannerMedia(url: String, modifier: Modifier) {
    val live = remember(url) { liveSource(url) }
    if (live != null) LiveBanner(live, modifier) else BannerImage(url, modifier)
}

/** Other people's profile: the banner with the photo overlapping its bottom edge, then room for the half that hangs below. */
@Composable
fun BannerHeroTop(url: String, avatar: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val h = bannerHeight(maxWidth)
        Box(Modifier.fillMaxWidth().height(h)) {
            BannerMedia(url, Modifier.fillMaxSize().clipToBounds())
            Box(
                Modifier.align(Alignment.BottomCenter).offset(y = 52.dp)
                    .background(MaterialTheme.colorScheme.surface, CircleShape).padding(4.dp)
            ) { avatar() }
        }
    }
    Spacer(Modifier.height(64.dp))
}

/** Banners are always landscape (16:7): a portrait or square picture is trimmed from the middle to fit. */
private fun toLandscapeBanner(bytes: ByteArray): ByteArray {
    val source = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("That image couldn't be read.")
    val target = 16f / 7f
    val ratio = source.width.toFloat() / source.height
    val cropW: Int
    val cropH: Int
    if (ratio > target) {
        cropH = source.height
        cropW = (cropH * target).toInt()
    } else {
        cropW = source.width
        cropH = (cropW / target).toInt()
    }
    var out = Bitmap.createBitmap(source, (source.width - cropW) / 2, (source.height - cropH) / 2, cropW, cropH)
    if (out.width > 1280) out = Bitmap.createScaledBitmap(out, 1280, (1280 / target).toInt(), true)
    val stream = ByteArrayOutputStream()
    out.compress(Bitmap.CompressFormat.JPEG, 88, stream)
    return stream.toByteArray()
}

private suspend fun uploadLiveBanner(context: Context, uri: Uri, mime: String, premium: Boolean): String = withContext(Dispatchers.IO) {
    val maxMs = if (premium) 60_000L else 15_000L
    val maxBytes = (if (premium) 100L else 30L) * 1024 * 1024
    if (mime.startsWith("video/")) {
        val retriever = MediaMetadataRetriever()
        val ms = try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            runCatching { retriever.release() }
        }
        if (ms > maxMs) throw IllegalStateException("A live banner can be up to ${maxMs / 1000} seconds.")
    }
    val file = File(context.cacheDir, "banner_${System.currentTimeMillis()}." + if (mime == "image/gif") "gif" else "mp4")
    context.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } }
        ?: throw IllegalStateException("That file couldn't be read.")
    if (file.length() > maxBytes) {
        file.delete()
        throw IllegalStateException("That file is too large (${maxBytes / (1024 * 1024)} MB at most).")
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
fun ProfileBannerHeader(onOpenPremium: () -> Unit = {}, avatar: @Composable () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uid = FirebaseBackend.uid
    val status by MonetiseStore.status.collectAsState()
    val premium = status?.premiumActive() == true
    var url by remember { mutableStateOf(uid?.let { BannerCache.known(it) }) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var lockedLive by remember { mutableStateOf(false) }
    LaunchedEffect(uid) { if (uid != null) url = BannerCache.refresh(uid) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && uid != null) {
            val mime = context.contentResolver.getType(uri).orEmpty()
            val live = mime.startsWith("video/") || mime == "image/gif"
            if (live && !premium) {
                lockedLive = true
            } else {
                busy = true
                message = ""
                scope.launch {
                    runCatching {
                        val link = if (live) {
                            uploadLiveBanner(context, uri, mime, premium)
                        } else {
                            val bytes = MediaPicker.imageJpegBytes(context, uri) ?: error("That image couldn't be read.")
                            Imgbb.uploadJpeg(withContext(Dispatchers.IO) { toLandscapeBanner(bytes) })
                        }
                        FirebaseBackend.db.collection("users").document(uid).update("bannerUrl", link).await()
                        link
                    }.onSuccess { link ->
                        BannerCache.remember(uid, link)
                        url = link
                    }.onFailure { error ->
                        message = error.userMessage("We couldn't save the banner. Check your internet and try again.")
                    }
                    busy = false
                }
            }
        }
    }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
    Column(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val h = bannerHeight(maxWidth)
            Box(Modifier.fillMaxWidth().height(h)) {
                Box(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant).clickable { pick() },
                    contentAlignment = Alignment.Center
                ) {
                    val current = url
                    if (current != null) {
                        BannerMedia(current, Modifier.fillMaxSize().clipToBounds())
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.AddPhotoAlternate, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Add a banner", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "A photo, or a live video (up to ${if (premium) "60 s" else "15 s"})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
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
                                            .onSuccess { BannerCache.remember(uid, ""); url = null }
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
        }
        Spacer(Modifier.height(68.dp))
        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    if (lockedLive) {
        PremiumLockDialog(
            title = "Live banner is a Premium feature",
            body = "Animated GIF and video profile banners are part of HolidayLink Premium. Get Premium to unlock them.",
            onDismiss = { lockedLive = false },
            onOpenPremium = { lockedLive = false; onOpenPremium() }
        )
    }
}
