package org.holidaylink.app.net

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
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
 * Opens holidaylink.org/g/<group> (joins the group) and holidaylink.org/u/<username> (opens a chat)
 * links that were tapped outside the app. The server does the joining; this only asks and navigates.
 */
object LinkRouter {
    private val client = OkHttpClient()

    fun handle(context: Context, intent: Intent?, onChat: (String) -> Unit) {
        val uri = intent?.data ?: return
        if (uri.host != "holidaylink.org" && uri.host != "www.holidaylink.org") return
        val parts = uri.pathSegments
        if (parts.size < 2 || (parts[0] != "g" && parts[0] != "u")) return
        val app = context.applicationContext
        val kind = parts[0]
        val value = parts[1]
        val main = Handler(Looper.getMainLooper())
        fun say(text: String) = main.post { Toast.makeText(app, text, Toast.LENGTH_LONG).show() }
        CoroutineScope(Dispatchers.IO).launch {
            val token = runCatching { FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token }.getOrNull()
            if (token == null) {
                say("Sign in to HolidayLink, then open the link again.")
                return@launch
            }
            runCatching {
                val body = JSONObject().put("kind", kind).put("value", value).toString()
                    .toRequestBody("application/json".toMediaType())
                val request = Request.Builder().url(AppConfig.resolve(app) + "/links/open")
                    .addHeader("Authorization", "Bearer $token").post(body).build()
                client.newCall(request).execute().use { r -> JSONObject(r.body?.string().orEmpty()) }
            }.onSuccess { json ->
                val chatId = json.optString("chatId")
                if (chatId.isBlank()) say(json.optString("message").ifBlank { "This link is not valid." })
                else main.post { onChat(chatId) }
            }.onFailure { say("Could not open the link. Check your connection.") }
        }
    }
}
