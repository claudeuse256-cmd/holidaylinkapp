package org.holidaylink.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import com.google.firebase.auth.FirebaseAuth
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

private val appealClient = OkHttpClient()

/** Banned-account screen with a WhatsApp-style "Request a review" button. */
@Composable
fun BanReviewScreen(message: String, onSwitchNumber: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf("idle") } // idle | sending | sent | error
    Column(
        Modifier.fillMaxSize().background(scheme.background).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Default.Block, null, tint = scheme.error, modifier = Modifier.size(72.dp))
        Spacer(Modifier.height(20.dp))
        Text("Account banned", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        if (state == "sent") {
            Text(
                "Your request was sent. We will review your account and you will receive a notification within 24 hours.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
        } else {
            Button(enabled = state != "sending", onClick = {
                state = "sending"
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            val token = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
                                ?: return@runCatching false
                            val body = JSONObject().put("note", "").toString().toRequestBody("application/json".toMediaType())
                            val request = Request.Builder().url(AppConfig.resolve(context.applicationContext) + "/ban-appeal")
                                .addHeader("Authorization", "Bearer $token").post(body).build()
                            appealClient.newCall(request).execute().use { it.isSuccessful }
                        }.getOrDefault(false)
                    }
                    state = if (ok) "sent" else "error"
                }
            }) { Text(if (state == "sending") "Sending…" else "Request a review") }
            if (state == "error") {
                Spacer(Modifier.height(8.dp))
                Text("Could not send the request. Check your connection and try again.", color = scheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onSwitchNumber) { Text("Use a different number") }
    }
}
