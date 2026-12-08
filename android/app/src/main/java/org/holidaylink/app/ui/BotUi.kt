package org.holidaylink.app.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.holidaylink.app.config.AppConfig
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** Official accounts whose statuses every user sees in the Status screen (posted from the admin website). */
object PublicStatus {
    val officialIds: Set<String> = setOf("official_holidaylink")
}

private data class BotButton(val text: String, val data: String?, val url: String?)

private fun parseMarkup(json: String?): List<List<BotButton>> = runCatching {
    val rows = JSONObject(json.orEmpty()).getJSONArray("inline_keyboard")
    (0 until rows.length()).map { r ->
        val row = rows.getJSONArray(r)
        (0 until row.length()).map { c ->
            val o = row.getJSONObject(c)
            BotButton(o.optString("text"), o.optString("callback_data").ifBlank { null }, o.optString("url").ifBlank { null })
        }
    }
}.getOrDefault(emptyList())

/** Sends an inline-button tap to the server and returns the bot's answerCallbackQuery text, if any. */
object BotCallbacks {
    private val http = OkHttpClient()

    suspend fun tap(context: Context, chatId: String, messageId: String, data: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val token = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
                ?: return@runCatching null
            val body = JSONObject().put("chatId", chatId).put("messageId", messageId).put("data", data).toString()
                .toRequestBody("application/json".toMediaType())
            val request = Request.Builder()
                .url(AppConfig.resolve(context.applicationContext) + "/bot-callback")
                .addHeader("Authorization", "Bearer $token")
                .post(body)
                .build()
            http.newCall(request).execute().use { r ->
                JSONObject(r.body?.string().orEmpty()).optString("text").ifBlank { null }
            }
        }.getOrNull()
    }
}

/** Inline keyboard under a bot message. Draws nothing for ordinary messages. */
@Composable
fun BotButtons(markup: String?, myUid: String, botUid: String, messageId: String) {
    if (markup.isNullOrBlank() || !botUid.startsWith("bot_")) return
    val rows = remember(markup) { parseMarkup(markup) }
    if (rows.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val chatId = remember(myUid, botUid) { listOf(myUid, botUid).sorted().joinToString("_") }
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { b ->
                    OutlinedButton(
                        onClick = {
                            val link = b.url
                            val data = b.data
                            if (link != null) {
                                runCatching { uriHandler.openUri(link) }
                            } else if (data != null) {
                                scope.launch {
                                    BotCallbacks.tap(context, chatId, messageId, data)
                                        ?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(b.text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

private object BotCommandCache {
    private val cache = ConcurrentHashMap<String, List<String>>()

    suspend fun load(uid: String): List<String> {
        cache[uid]?.let { return it }
        return try {
            val d = FirebaseFirestore.getInstance().collection("users").document(uid).get().await()
            val list = if (d.getBoolean("isBot") == true) {
                (d.get("commands") as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.get("command") as? String }
            } else emptyList()
            cache[uid] = list
            list
        } catch (_: Exception) {
            emptyList()
        }
    }
}

/** The bot's command menu: a row of /command chips above the message box in a bot chat. */
@Composable
fun BotCommandBar(peerId: String?, onPick: (String) -> Unit) {
    if (peerId.isNullOrBlank() || !peerId.startsWith("bot_")) return
    var commands by remember(peerId) { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(peerId) { commands = BotCommandCache.load(peerId) }
    if (commands.isEmpty()) return
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(commands) { cmd ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.clickable { onPick("/$cmd") }
            ) {
                Text("/$cmd", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
