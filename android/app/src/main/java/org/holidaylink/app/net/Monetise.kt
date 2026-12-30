package org.holidaylink.app.net

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.holidaylink.app.config.AppConfig
import org.holidaylink.app.ui.PremiumLooks
import org.holidaylink.app.ui.normalizeStickerRef
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

/** "UGX 5,000" — every price in the app is settled and shown in UGX. */
fun ugx(amount: Long): String = "UGX " + NumberFormat.getNumberInstance(Locale.US).format(amount)

/** The admin-controlled access fee. One-time = pay once forever; subscription = access for [periodDays] days. */
data class AccessFee(
    val enabled: Boolean = false,
    val mode: String = "one_time",
    val amount: Long = 0L,
    val periodDays: Int = 30
) {
    val isSubscription: Boolean get() = mode == "subscription"
}

data class AccessState(
    val hasAccess: Boolean = false,
    val granted: Boolean = false,
    val oneTime: Boolean = false,
    val until: Long = 0L
)

data class PremiumState(
    val active: Boolean = false,
    val until: Long = 0L,
    val lifetime: Boolean = false,
    val developer: Boolean = false,
    val nameEffect: String = "",
    val statusRing: String = "",
    val giftFrom: String = ""
)

/** Premium look perks shown next to an account elsewhere in the app. */
data class UserLook(
    val uid: String,
    val nameEffect: String = "",
    val statusRing: String = ""
)

data class PremiumPlan(
    val id: String,
    val label: String,
    val days: Int,
    val price: Long,
    val lifetime: Boolean,
    val discount: Int
)

data class MonetiseStatus(
    val accessFee: AccessFee = AccessFee(),
    val access: AccessState = AccessState(),
    val premium: PremiumState = PremiumState(),
    val plans: List<PremiumPlan> = emptyList(),
    val fetchedAt: Long = 0L
) {
    /** Server time, so a phone with a wrong clock still keeps paid access / premium until it really ends. */
    private fun now(): Long = ServerClock.nowMs()

    fun needsAccessGate(): Boolean =
        accessFee.enabled && !access.granted && !access.oneTime && access.until <= now()

    fun premiumActive(): Boolean = premium.lifetime || premium.developer || premium.until > now()
}

data class AccessPaymentStart(
    val checkoutUrl: String,
    val reference: String,
    val amount: Long,
    val currency: String,
    val type: String,
    val label: String,
    val free: Boolean
)

data class AccessPaymentVerify(
    val paid: Boolean,
    val status: String,
    val type: String
)

data class RemoteSticker(
    val file: String,
    val title: String,
    val premium: Boolean,
    val url: String
)

data class RemoteStickerPack(
    val id: String,
    val title: String,
    val premium: Boolean,
    val stickers: List<RemoteSticker>
)

data class StickerLockPack(
    val premium: Boolean,
    val stickers: Set<String>
)

data class StickerConfig(
    val locks: Map<String, StickerLockPack> = emptyMap(),
    val packs: List<RemoteStickerPack> = emptyList()
)

object MonetiseApi {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun base(context: Context): String = AppConfig.resolve(context).trimEnd('/')

    private fun parseError(body: String, fallback: String): String {
        val o = runCatching { JSONObject(body) }.getOrNull()
        val msg = o?.optString("message", "")?.takeIf { it.isNotBlank() }
            ?: o?.optString("error", "")?.takeIf { it.isNotBlank() }
        return sanitizeUserError(msg, fallback)
    }

    private fun networkError(e: IOException, fallback: String, slowMessage: String): Nothing {
        if (e is SocketTimeoutException) error(slowMessage)
        throw IllegalStateException(fallback)
    }

    private fun getJson(context: Context, path: String): JSONObject {
        val req = Request.Builder()
            .url(base(context) + path)
            .get()
            .header("Accept", "application/json")
            .build()
        return try {
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error(parseError(body, "Couldn't load right now. Please try again."))
                JSONObject(body.ifBlank { "{}" })
            }
        } catch (e: IOException) {
            networkError(e, "Can't connect right now. Check your internet connection and try again.", "The server took too long to respond. Please try again.")
        }
    }

    private fun postJson(context: Context, path: String, payload: JSONObject): JSONObject {
        val req = Request.Builder()
            .url(base(context) + path)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .header("Accept", "application/json")
            .build()
        return try {
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error(parseError(body, "That didn't work right now. Please try again."))
                JSONObject(body.ifBlank { "{}" })
            }
        } catch (e: IOException) {
            networkError(e, "Can't connect right now. Check your internet connection and try again.", "The server took too long to respond. Please try again.")
        }
    }

    suspend fun fetchStatus(context: Context, uid: String): Result<MonetiseStatus> =
        withContext(Dispatchers.IO) {
            runCatching { statusFromJson(getJson(context, "/monetise/status/" + uid.trim())) }
        }

    suspend fun startPayment(
        context: Context,
        uid: String,
        type: String,
        planId: String?,
        phone: String,
        toUid: String? = null
    ): Result<AccessPaymentStart> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("uid", uid.trim())
                put("type", type)
                if (!planId.isNullOrBlank()) put("planId", planId)
                if (!toUid.isNullOrBlank()) put("toUid", toUid.trim())
                put("phone", phone.trim())
            }
            val o = postJson(context, "/monetise/pay/start", payload)
            AccessPaymentStart(
                checkoutUrl = o.optString("checkoutUrl", ""),
                reference = o.optString("reference", ""),
                amount = o.optLong("amount", 0L),
                currency = o.optString("currency", "UGX"),
                type = o.optString("type", type),
                label = o.optString("label", ""),
                free = o.optBoolean("free", false)
            )
        }
    }

    suspend fun verifyPayment(context: Context, reference: String): Result<AccessPaymentVerify> =
        withContext(Dispatchers.IO) {
            runCatching {
                val o = postJson(context, "/monetise/pay/verify", JSONObject().apply { put("reference", reference.trim()) })
                AccessPaymentVerify(
                    paid = o.optBoolean("paid", false),
                    status = o.optString("status", ""),
                    type = o.optString("type", "")
                )
            }
        }

    suspend fun fetchStickers(context: Context): Result<StickerConfig> =
        withContext(Dispatchers.IO) {
            runCatching { stickersFromJson(getJson(context, "/monetise/stickers/packs")) }
        }

    /** Saves this account's premium look perks (name effect, status ring). Empty string clears one. */
    suspend fun savePerks(context: Context, uid: String, nameEffect: String, statusRing: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                postJson(
                    context,
                    "/monetise/profile/perks",
                    JSONObject().apply {
                        put("uid", uid.trim())
                        put("nameEffect", nameEffect)
                        put("statusRing", statusRing)
                    }
                )
                Unit
            }
        }

    /** Every account that currently shows a premium name effect or status ring. */
    suspend fun fetchEffects(context: Context): Result<List<UserLook>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val o = getJson(context, "/monetise/effects")
                val arr = o.optJSONArray("items") ?: JSONArray()
                (0 until arr.length()).mapNotNull { i ->
                    val it = arr.optJSONObject(i) ?: return@mapNotNull null
                    val uid = it.optString("uid", "")
                    if (uid.isBlank()) null
                    else UserLook(
                        uid = uid,
                        nameEffect = it.optString("nameEffect", ""),
                        statusRing = it.optString("statusRing", "")
                    )
                }
            }
        }

    /** Sends a help message (premium accounts are queued as priority). Returns the server's reply text. */
    suspend fun sendSupport(context: Context, uid: String, message: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val o = postJson(
                    context,
                    "/monetise/support",
                    JSONObject().apply { put("uid", uid.trim()); put("message", message.trim()) }
                )
                o.optString("message", "Message sent.")
            }
        }

    suspend fun fetchFavourites(context: Context, uid: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val o = getJson(context, "/monetise/favourites/" + uid.trim())
                val arr = o.optJSONArray("items") ?: JSONArray()
                (0 until arr.length()).mapNotNull { arr.optString(it, "").takeIf { s -> s.isNotBlank() } }
            }
        }

    suspend fun setFavourite(context: Context, uid: String, ref: String, add: Boolean): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val o = postJson(
                    context,
                    "/monetise/favourites/" + uid.trim(),
                    JSONObject().apply { put("action", if (add) "add" else "remove"); put("ref", ref) }
                )
                val arr = o.optJSONArray("items") ?: JSONArray()
                (0 until arr.length()).mapNotNull { arr.optString(it, "").takeIf { s -> s.isNotBlank() } }
            }
        }

    suspend fun setFavourites(context: Context, uid: String, refs: List<String>): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                postJson(
                    context,
                    "/monetise/favourites/" + uid.trim(),
                    JSONObject().apply {
                        put("action", "set")
                        put("refs", JSONArray().apply { refs.forEach { put(it) } })
                    }
                )
                Unit
            }
        }
}

private fun statusFromJson(o: JSONObject): MonetiseStatus {
    val fee = o.optJSONObject("accessFee") ?: JSONObject()
    val access = o.optJSONObject("access") ?: JSONObject()
    val premium = o.optJSONObject("premium") ?: JSONObject()
    val plansArr = o.optJSONArray("plans") ?: JSONArray()
    val plans = (0 until plansArr.length()).mapNotNull { i ->
        val p = plansArr.optJSONObject(i) ?: return@mapNotNull null
        PremiumPlan(
            id = p.optString("id", ""),
            label = p.optString("label", ""),
            days = p.optInt("days", 0),
            price = p.optLong("price", 0L),
            lifetime = p.optBoolean("lifetime", false),
            discount = p.optInt("discount", 0)
        )
    }
    return MonetiseStatus(
        accessFee = AccessFee(
            enabled = fee.optBoolean("enabled", false),
            mode = fee.optString("mode", "one_time"),
            amount = fee.optLong("amount", 0L),
            periodDays = fee.optInt("periodDays", 30)
        ),
        access = AccessState(
            hasAccess = access.optBoolean("hasAccess", false),
            granted = access.optBoolean("granted", false),
            oneTime = access.optBoolean("oneTime", false),
            until = access.optLong("until", 0L)
        ),
        premium = PremiumState(
            active = premium.optBoolean("active", false),
            until = premium.optLong("until", 0L),
            lifetime = premium.optBoolean("lifetime", false),
            developer = premium.optBoolean("developer", false),
            nameEffect = premium.optString("nameEffect", ""),
            statusRing = premium.optString("statusRing", ""),
            giftFrom = premium.optString("giftFrom", "")
        ),
        plans = plans,
        fetchedAt = System.currentTimeMillis()
    )
}

private fun statusToJson(s: MonetiseStatus): String = JSONObject().apply {
    put("accessFee", JSONObject().apply {
        put("enabled", s.accessFee.enabled); put("mode", s.accessFee.mode)
        put("amount", s.accessFee.amount); put("periodDays", s.accessFee.periodDays)
    })
    put("access", JSONObject().apply {
        put("hasAccess", s.access.hasAccess); put("granted", s.access.granted)
        put("oneTime", s.access.oneTime); put("until", s.access.until)
    })
    put("premium", JSONObject().apply {
        put("active", s.premium.active); put("until", s.premium.until)
        put("lifetime", s.premium.lifetime); put("developer", s.premium.developer)
        put("nameEffect", s.premium.nameEffect); put("statusRing", s.premium.statusRing)
        put("giftFrom", s.premium.giftFrom)
    })
    put("plans", JSONArray().apply {
        s.plans.forEach { p ->
            put(JSONObject().apply {
                put("id", p.id); put("label", p.label); put("days", p.days)
                put("price", p.price); put("lifetime", p.lifetime); put("discount", p.discount)
            })
        }
    })
}.toString()

private fun stickersFromJson(o: JSONObject): StickerConfig {
    if (o.length() == 0) return StickerConfig()
    val locksObj = o.optJSONObject("locks") ?: JSONObject()
    val locks = mutableMapOf<String, StickerLockPack>()
    val lockKeys = locksObj.keys()
    while (lockKeys.hasNext()) {
        val key = lockKeys.next()
        val p = locksObj.optJSONObject(key) ?: continue
        val st = p.optJSONObject("stickers") ?: JSONObject()
        val files = mutableSetOf<String>()
        val sk = st.keys()
        while (sk.hasNext()) {
            val f = sk.next()
            if (st.optBoolean(f, false)) files.add(f)
        }
        locks[key] = StickerLockPack(premium = p.optBoolean("premium", false), stickers = files)
    }
    val packsArr = o.optJSONArray("packs") ?: JSONArray()
    val packs = (0 until packsArr.length()).mapNotNull { i ->
        val p = packsArr.optJSONObject(i) ?: return@mapNotNull null
        val items = p.optJSONArray("stickers") ?: JSONArray()
        val stickers = (0 until items.length()).mapNotNull { j ->
            val s = items.optJSONObject(j) ?: return@mapNotNull null
            val url = s.optString("url", "")
            if (url.isBlank()) null
            else RemoteSticker(
                file = s.optString("file", ""),
                title = s.optString("title", ""),
                premium = s.optBoolean("premium", false),
                url = url
            )
        }
        val id = p.optString("id", "")
        if (id.isBlank() || stickers.isEmpty()) null
        else RemoteStickerPack(id = id, title = p.optString("title", "Stickers"), premium = p.optBoolean("premium", false), stickers = stickers)
    }
    return StickerConfig(locks = locks, packs = packs)
}

private fun stickersToJson(c: StickerConfig): String = JSONObject().apply {
    put("locks", JSONObject().apply {
        c.locks.forEach { (pack, lock) ->
            put(pack, JSONObject().apply {
                put("premium", lock.premium)
                put("stickers", JSONObject().apply { lock.stickers.forEach { put(it, true) } })
            })
        }
    })
    put("packs", JSONArray().apply {
        c.packs.forEach { p ->
            put(JSONObject().apply {
                put("id", p.id); put("title", p.title); put("premium", p.premium)
                put("stickers", JSONArray().apply {
                    p.stickers.forEach { s ->
                        put(JSONObject().apply {
                            put("file", s.file); put("title", s.title); put("premium", s.premium); put("url", s.url)
                        })
                    }
                })
            })
        }
    })
}.toString()

private fun effectsFromJson(text: String): List<UserLook> = runCatching {
    val a = JSONArray(text)
    (0 until a.length()).mapNotNull { i ->
        val o = a.optJSONObject(i) ?: return@mapNotNull null
        val uid = o.optString("uid", "")
        if (uid.isBlank()) null
        else UserLook(uid = uid, nameEffect = o.optString("nameEffect", ""), statusRing = o.optString("statusRing", ""))
    }
}.getOrDefault(emptyList())

private fun effectsToJson(list: List<UserLook>): String = JSONArray().apply {
    list.forEach { l ->
        put(JSONObject().apply {
            put("uid", l.uid); put("nameEffect", l.nameEffect); put("statusRing", l.statusRing)
        })
    }
}.toString()

/**
 * Access fee, premium and sticker state for the signed-in account.
 *
 * Everything is kept in SharedPreferences per account so the app opens with the right state
 * before the network answers, and a flaky connection never locks a paying user out.
 */
object MonetiseStore {
    private const val PREFS = "monetise_store"
    private val _status = MutableStateFlow<MonetiseStatus?>(null)
    val status: StateFlow<MonetiseStatus?> = _status
    private val _stickers = MutableStateFlow<StickerConfig?>(null)
    val stickers: StateFlow<StickerConfig?> = _stickers
    private val _favourites = MutableStateFlow<List<String>>(emptyList())
    val favourites: StateFlow<List<String>> = _favourites
    private val _effects = MutableStateFlow<List<UserLook>>(emptyList())
    val effects: StateFlow<List<UserLook>> = _effects
    @Volatile private var loadedUid: String = ""

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Applies the network/prefs list of premium looks, then overlays this account's own fresh look. */
    private fun publishEffects(uid: String) {
        val own = _status.value?.takeIf { it.premium.active }?.premium
        val merged = _effects.value.filter { it.uid != uid }.toMutableList()
        if (own != null && (own.nameEffect.isNotBlank() || own.statusRing.isNotBlank())) {
            merged.add(UserLook(uid, own.nameEffect, own.statusRing))
        }
        _effects.value = merged
        PremiumLooks.apply(merged)
    }

    fun start(context: Context, uid: String) {
        if (uid.isBlank() || uid == loadedUid) return
        loadedUid = uid
        val p = prefs(context)
        _status.value = runCatching { JSONObject(p.getString("status_$uid", "") ?: "") }
            .getOrNull()?.takeIf { it.length() > 0 }
            ?.let { runCatching { statusFromJson(it) }.getOrNull() }
        _stickers.value = runCatching { stickersFromJson(JSONObject(p.getString("stickers", "") ?: "")) }.getOrNull()
        _favourites.value = runCatching {
            val a = JSONArray(p.getString("favs_$uid", "[]") ?: "[]")
            (0 until a.length()).mapNotNull { a.optString(it, "").takeIf { s -> s.isNotBlank() } }
        }.getOrDefault(emptyList())
        _effects.value = effectsFromJson(p.getString("effects", "") ?: "")
        publishEffects(uid)
    }

    /** Fetches the latest status; keeps the cached one when offline. Returns the status now known. */
    suspend fun refresh(context: Context, uid: String): MonetiseStatus? {
        if (uid.isBlank()) return null
        if (uid != loadedUid) start(context, uid)
        val fresh = MonetiseApi.fetchStatus(context, uid).getOrNull()
        if (fresh != null) {
            _status.value = fresh
            runCatching { prefs(context).edit().putString("status_$uid", statusToJson(fresh)).apply() }
        }
        publishEffects(uid)
        return _status.value
    }

    suspend fun refreshEffects(context: Context, uid: String) {
        val list = MonetiseApi.fetchEffects(context).getOrNull() ?: return
        _effects.value = list
        runCatching { prefs(context).edit().putString("effects", effectsToJson(list)).apply() }
        publishEffects(uid)
    }

    /** Saves name effect / status ring for this account. Requires active premium (server enforces it). */
    suspend fun savePerks(context: Context, uid: String, nameEffect: String, statusRing: String): Result<Unit> {
        if (uid.isBlank()) return Result.failure(IllegalStateException("Sign in first."))
        val res = MonetiseApi.savePerks(context, uid, nameEffect, statusRing)
        res.onSuccess {
            _status.value = _status.value?.let { s ->
                s.copy(premium = s.premium.copy(nameEffect = nameEffect, statusRing = statusRing))
            }
            _status.value?.let { s ->
                runCatching { prefs(context).edit().putString("status_$uid", statusToJson(s)).apply() }
            }
            publishEffects(uid)
        }
        return res
    }

    suspend fun refreshStickers(context: Context) {
        val cfg = MonetiseApi.fetchStickers(context).getOrNull() ?: return
        _stickers.value = cfg
        runCatching { prefs(context).edit().putString("stickers", stickersToJson(cfg)).apply() }
    }

    suspend fun refreshFavourites(context: Context, uid: String) {
        if (uid.isBlank()) return
        val items = MonetiseApi.fetchFavourites(context, uid).getOrNull() ?: return
        _favourites.value = items
        saveFavs(context, uid, items)
    }

    private fun saveFavs(context: Context, uid: String, items: List<String>) {
        runCatching {
            prefs(context).edit().putString("favs_$uid", JSONArray().apply { items.forEach { put(it) } }.toString()).apply()
        }
    }

    fun isFavourite(ref: String?): Boolean = ref != null && _favourites.value.contains(ref)

    /** Adds or removes a favourite sticker. Returns true when it was added. */
    suspend fun toggleFavourite(context: Context, uid: String, ref: String): Boolean {
        if (ref.isBlank()) return false
        val cur = _favourites.value
        val add = ref !in cur
        val next = (if (add) cur + ref else cur - ref).take(300)
        _favourites.value = next
        if (uid.isNotBlank()) saveFavs(context, uid, next)
        val server = if (uid.isNotBlank()) MonetiseApi.setFavourite(context, uid, ref, add).getOrNull() else null
        if (server != null) {
            _favourites.value = server
            if (uid.isNotBlank()) saveFavs(context, uid, server)
        } else if (uid.isNotBlank()) {
            // Offline: the phone keeps the change and the whole list is pushed next time.
            runCatching { MonetiseApi.setFavourites(context, uid, next) }
        }
        return add
    }

    /** True when this sticker is premium-locked for non-premium users (whole pack or single sticker). */
    fun isLocked(ref: String?): Boolean {
        if (ref.isNullOrBlank()) return false
        val cfg = _stickers.value ?: return false
        val remotePack = cfg.packs.firstOrNull { p -> p.stickers.any { it.url == ref } }
        if (remotePack != null) {
            val s = remotePack.stickers.first { it.url == ref }
            return remotePack.premium || s.premium
        }
        val norm = normalizeStickerRef(ref) ?: return false
        if (norm.startsWith("hlsticker://pack/")) {
            val rest = norm.removePrefix("hlsticker://pack/")
            val slash = rest.indexOf('/')
            if (slash <= 0) return false
            val pack = rest.substring(0, slash).lowercase()
            val file = rest.substring(slash + 1)
            val lock = cfg.locks[pack] ?: cfg.locks.entries.firstOrNull { it.key.equals(pack, true) }?.value ?: return false
            return lock.premium || lock.stickers.contains(file)
        }
        return false
    }
}
