package org.holidaylink.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.holidaylink.app.config.AppConfig
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Access state for the papers library, as returned by /papers/access/{uid}. */
data class PapersAccessState(
    val pageAccess: Boolean = false,
    val pageAccessUntil: Long = 0L,
    val unlockedPaperIds: Set<String> = emptySet(),
    val billingPhone: String = ""
) {
    fun hasAccess(paperId: String): Boolean = pageAccess || unlockedPaperIds.contains(paperId)
}

data class PaperPaymentStart(
    val checkoutUrl: String,
    val reference: String,
    val amount: Long,
    val currency: String,
    val type: String
)

data class PaperPaymentVerify(
    val paid: Boolean,
    val status: String
)

object PapersAccessApi {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun base(context: Context): String = AppConfig.resolve(context).trimEnd('/')

    suspend fun fetchAccess(context: Context, uid: String): Result<PapersAccessState> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url(base(context) + "/papers/access/" + uid.trim())
                    .get()
                    .header("Accept", "application/json")
                    .build()
                client.newCall(req).execute().use { res ->
                    val body = res.body?.string().orEmpty()
                    if (!res.isSuccessful) error(parseError(body, "Couldn't load access (${res.code})"))
                    val o = JSONObject(body)
                    val papersObj = o.optJSONObject("papers")
                    val unlocked = mutableSetOf<String>()
                    if (papersObj != null) {
                        val keys = papersObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            if (papersObj.optBoolean(k, false)) unlocked.add(k)
                        }
                    }
                    PapersAccessState(
                        pageAccess = o.optBoolean("pageAccess", false),
                        pageAccessUntil = o.optLong("pageAccessUntil", 0L),
                        unlockedPaperIds = unlocked,
                        billingPhone = o.optString("billingPhone", "")
                    )
                }
            }
        }

    suspend fun startPayment(
        context: Context,
        uid: String,
        paperId: String?,
        phone: String?
    ): Result<PaperPaymentStart> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("uid", uid.trim())
                if (!paperId.isNullOrBlank()) put("paperId", paperId)
                if (!phone.isNullOrBlank()) put("phone", phone.trim())
            }
            val req = Request.Builder()
                .url(base(context) + "/papers/payment/start")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error(parseError(body, "Couldn't start payment (${res.code})"))
                val o = JSONObject(body)
                PaperPaymentStart(
                    checkoutUrl = o.optString("checkoutUrl", ""),
                    reference = o.optString("reference", ""),
                    amount = o.optLong("amount", 0L),
                    currency = o.optString("currency", "UGX"),
                    type = o.optString("type", "")
                )
            }
        }
    }

    suspend fun verifyPayment(context: Context, reference: String): Result<PaperPaymentVerify> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply { put("reference", reference.trim()) }
                val req = Request.Builder()
                    .url(base(context) + "/papers/payment/verify")
                    .post(payload.toString().toRequestBody(jsonMediaType))
                    .header("Accept", "application/json")
                    .build()
                client.newCall(req).execute().use { res ->
                    val body = res.body?.string().orEmpty()
                    if (!res.isSuccessful) error(parseError(body, "Couldn't verify payment (${res.code})"))
                    val o = JSONObject(body)
                    PaperPaymentVerify(
                        paid = o.optBoolean("paid", false),
                        status = o.optString("status", "")
                    )
                }
            }
        }

    private fun parseError(body: String, fallback: String): String {
        val o = runCatching { JSONObject(body) }.getOrNull()
        val msg = o?.optString("message", "")?.takeIf { it.isNotBlank() }
            ?: o?.optString("error", "")?.takeIf { it.isNotBlank() }
        return msg ?: fallback
    }
}

fun openCheckoutUrl(context: Context, url: String): Boolean {
    return runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
