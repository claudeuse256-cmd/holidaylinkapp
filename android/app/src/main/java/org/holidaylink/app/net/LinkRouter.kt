package org.holidaylink.app.net

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.holidaylink.app.config.AppConfig
import org.json.JSONObject

/**
 * Opens holidaylink.org/g/<group id>, holidaylink.org/invite/<code> and
 * holidaylink.org/u/<username> (or /u?username=<username>) links tapped outside the app.
 * The server does the joining; this only asks it to resolve the link and then navigates.
 *
 * A link tapped before sign-in — the usual "Open in app" case just after installing — is
 * saved in SharedPreferences and replayed by MainActivity as soon as the app is signed in.
 */
object LinkRouter {
    private val client = OkHttpClient()

    /** Same preferences as AppSettings; not a "set." key, so settings backups ignore it. */
    private const val PENDING_KEY = "hl_pending_link"

    private data class Link(val kind: String, val value: String, val url: String)

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(AppConfig.PREFS, Context.MODE_PRIVATE)

    /** Accepts /g/<id>, /u/<id>, /u?username=<id> and /invite/<code> on holidaylink.org. */
    private fun parse(intent: Intent?): Link? = parseUri(intent?.data)

    private fun parse(url: String): Link? = runCatching { parseUri(Uri.parse(url)) }.getOrNull()

    private fun parseUri(uri: Uri?): Link? {
        if (uri == null) return null
        if (uri.host != "holidaylink.org" && uri.host != "www.holidaylink.org") return null
        val parts = uri.pathSegments
        val kind = parts.firstOrNull() ?: return null
        val value = when (kind) {
            "g", "invite" -> parts.getOrNull(1)
            "u" -> parts.getOrNull(1) ?: uri.getQueryParameter("username")
            else -> null
        }?.trim()?.removePrefix("@")?.takeIf { it.isNotBlank() } ?: return null
        return Link(kind, value, uri.toString())
    }

    /**
     * Called from MainActivity.onCreate / onNewIntent. The URL is saved even when nobody is
     * signed in yet, so installing from a link still lands on the right screen afterwards.
     */
    fun handle(
        context: Context,
        intent: Intent?,
        onChat: (String) -> Unit,
        onUser: (User) -> Unit,
        onError: (String) -> Unit
    ) {
        val link = parse(intent) ?: return // a normal launch never touches this code
        val app = context.applicationContext
        prefs(app).edit().putString(PENDING_KEY, link.url).apply()
        if (FirebaseAuth.getInstance().currentUser == null) return // replay once signed in
        prefs(app).edit().remove(PENDING_KEY).apply()
        deliver(app, link, onChat, onUser, onError)
    }

    /** Replays a link that arrived before authentication; called once from SignedInApp. */
    fun consumePending(
        context: Context,
        onChat: (String) -> Unit,
        onUser: (User) -> Unit,
        onError: (String) -> Unit
    ) {
        val app = context.applicationContext
        val url = prefs(app).getString(PENDING_KEY, null)?.takeIf { it.isNotBlank() } ?: return
        if (FirebaseAuth.getInstance().currentUser == null) return // keep it for the next launch
        prefs(app).edit().remove(PENDING_KEY).apply()
        val link = parse(url) ?: return
        deliver(app, link, onChat, onUser, onError)
    }

    /** /invite/<code> can carry an invite code instead of a chat document id. */
    private suspend fun resolveInviteCode(code: String): String? = runCatching {
        FirebaseBackend.db.collection("chats")
            .whereEqualTo("inviteCode", code).limit(1).get().await()
            .documents.firstOrNull()?.id
    }.getOrNull()

    private fun deliver(
        app: Context,
        link: Link,
        onChat: (String) -> Unit,
        onUser: (User) -> Unit,
        onError: (String) -> Unit
    ) {
        val main = Handler(Looper.getMainLooper())
        fun say(text: String) = main.post { onError(text) }
        fun errorFor(json: JSONObject?): String =
            json?.optString("message")?.ifBlank { null }
                ?: if (json == null) "Could not open the link. Check your connection."
                else "This link is not valid."

        CoroutineScope(Dispatchers.IO).launch {
            val token = runCatching {
                FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
            }.getOrNull()
            if (token == null) {
                say("Sign in to HolidayLink, then open the link again.")
                return@launch
            }

            suspend fun askServer(kind: String, value: String): JSONObject? = runCatching {
                val body = JSONObject().put("kind", kind).put("value", value).toString()
                    .toRequestBody("application/json".toMediaType())
                val request = Request.Builder().url(AppConfig.resolve(app) + "/links/open")
                    .addHeader("Authorization", "Bearer $token").post(body).build()
                client.newCall(request).execute().use { r -> JSONObject(r.body?.string().orEmpty()) }
            }.getOrNull()

            when (link.kind) {
                "u" -> {
                    val json = askServer("u", link.value)
                    val chatId = json?.optString("chatId").orEmpty()
                    if (chatId.isNotBlank()) {
                        // Usernames are resolved server-side into the shared direct chat.
                        main.post { onChat(chatId) }
                    } else {
                        // /u/<id> may be a raw uid rather than a @username: open that profile.
                        val doc = runCatching {
                            FirebaseBackend.db.collection("users").document(link.value).get().await()
                        }.getOrNull()
                        val user = if (doc?.exists() == true) {
                            runCatching { FirestoreChat.resolvePeer(link.value) }.getOrNull()
                        } else null
                        if (user != null) main.post { onUser(user) } else say(errorFor(json))
                    }
                }

                else -> { // g and invite: the server joins a group and returns its chat id.
                    val json = askServer("g", link.value)
                    var chatId = json?.optString("chatId").orEmpty()
                    if (chatId.isBlank() && (link.kind == "invite" ||
                            json?.optString("message").orEmpty().contains("not valid", true))) {
                        // The link carried an invite code rather than a chat document id.
                        val resolved = resolveInviteCode(link.value)
                        if (resolved != null) {
                            runCatching { FirestoreGroups.joinGroup(resolved) }
                            chatId = resolved
                        }
                    }
                    if (chatId.isNotBlank()) main.post { onChat(chatId) } else say(errorFor(json))
                }
            }
        }
    }
}
