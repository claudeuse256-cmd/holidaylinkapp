package org.holidaylink.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.holidaylink.app.config.AppConfig
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class LinkPreview(
    val url: String,
    val title: String,
    val description: String,
    val image: String,
    val site: String,
    val embed: String?
)

/** Fetches the title, description and picture of a link through the HolidayLink server. */
object LinkPreviews {
    private val client = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).build()
    private val cache = ConcurrentHashMap<String, LinkPreview>()
    private val empty = ConcurrentHashMap.newKeySet<String>()
    private val urlRegex = Regex("https?://[^\\s<>\"]+")
    private val images = LruCache<String, ImageBitmap>(24)

    fun firstUrl(text: String): String? =
        urlRegex.find(text)?.value?.trimEnd('.', ',', ')', '!', '?', ';', ':')

    fun peek(url: String): LinkPreview? = cache[url]

    fun cachedImage(url: String): ImageBitmap? = images.get(url)

    suspend fun load(context: Context, url: String): LinkPreview? {
        cache[url]?.let { return it }
        if (url in empty) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val token = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
                    ?: return@runCatching null
                val request = Request.Builder()
                    .url(AppConfig.resolve(context.applicationContext) + "/link-preview?url=" + URLEncoder.encode(url, "UTF-8"))
                    .addHeader("Authorization", "Bearer $token")
                    .build()
                client.newCall(request).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    val o = JSONObject(r.body?.string().orEmpty())
                    val title = o.optString("title")
                    val image = o.optString("image")
                    if (title.isBlank() && image.isBlank()) {
                        empty.add(url)
                        null
                    } else {
                        LinkPreview(
                            url = o.optString("url").ifBlank { url },
                            title = title,
                            description = o.optString("description"),
                            image = image,
                            site = o.optString("site"),
                            embed = o.optString("embed").ifBlank { null }
                        ).also { cache[url] = it }
                    }
                }
            }.getOrNull()
        }
    }

    suspend fun loadImage(url: String): ImageBitmap? {
        images.get(url)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    val bytes = r.body?.bytes() ?: return@use null
                    if (bytes.size > 8_000_000) return@use null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (bounds.outWidth / sample > 1000) sample *= 2
                    val options = BitmapFactory.Options().apply { inSampleSize = sample }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
                        ?.also { images.put(url, it) }
                }
            }.getOrNull()
        }
    }
}

@Composable
private fun PreviewImage(url: String, modifier: Modifier) {
    val bitmap by produceState<ImageBitmap?>(initialValue = LinkPreviews.cachedImage(url), url) {
        if (value == null) value = LinkPreviews.loadImage(url)
    }
    bitmap?.let { Image(bitmap = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier) }
}

/** In-app player for TikTok and YouTube links. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EmbedPlayerDialog(embedUrl: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            var web by remember { mutableStateOf<WebView?>(null) }
            AndroidView(
                modifier = Modifier.fillMaxSize().padding(top = 48.dp),
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        webViewClient = WebViewClient()
                        loadUrl(embedUrl)
                        web = this
                    }
                }
            )
            DisposableEffect(Unit) { onDispose { web?.destroy() } }
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
            }
        }
    }
}

/** WhatsApp-style card under a message that contains a link. Draws nothing when there is no link or no preview. */
@Composable
fun LinkPreviewCard(text: String) {
    val url = remember(text) { LinkPreviews.firstUrl(text) } ?: return
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var preview by remember(url) { mutableStateOf(LinkPreviews.peek(url)) }
    LaunchedEffect(url) { if (preview == null) preview = LinkPreviews.load(context, url) }
    val p = preview ?: return
    var playing by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
        modifier = Modifier
            .padding(top = 6.dp)
            .widthIn(max = 260.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { runCatching { uriHandler.openUri(p.url) } }
    ) {
        Column {
            if (p.image.isNotBlank()) {
                Box(Modifier.fillMaxWidth().aspectRatio(1.6f)) {
                    PreviewImage(p.image, Modifier.fillMaxSize())
                    if (p.embed != null) {
                        Box(
                            Modifier.align(Alignment.Center).size(52.dp).background(Color(0x99000000), CircleShape).clickable { playing = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(32.dp))
                        }
                    }
                }
            }
            Column(Modifier.padding(10.dp)) {
                if (p.site.isNotBlank()) {
                    Text(p.site, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                if (p.title.isNotBlank()) {
                    Text(p.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (p.description.isNotBlank()) {
                    Text(p.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    if (playing && p.embed != null) EmbedPlayerDialog(p.embed) { playing = false }
}

/** The preview shown above the message box while a link is being typed, before it is sent. */
@Composable
fun ComposerLinkPreview(draft: String) {
    val url = remember(draft) { LinkPreviews.firstUrl(draft) }
    var dismissed by remember { mutableStateOf<String?>(null) }
    if (url == null || dismissed == url) return
    val context = LocalContext.current
    var preview by remember(url) { mutableStateOf(LinkPreviews.peek(url)) }
    LaunchedEffect(url) {
        if (preview == null) {
            delay(600)
            preview = LinkPreviews.load(context, url)
        }
    }
    val p = preview ?: return
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (p.image.isNotBlank()) {
                PreviewImage(p.image, Modifier.size(64.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
                if (p.site.isNotBlank()) Text(p.site, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                if (p.title.isNotBlank()) Text(p.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (p.description.isNotBlank()) Text(p.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { dismissed = url }) { Icon(Icons.Filled.Close, contentDescription = "Remove preview") }
        }
    }
}
