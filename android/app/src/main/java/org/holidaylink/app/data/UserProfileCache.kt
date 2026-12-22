package org.holidaylink.app.data

import android.content.Context
import com.google.firebase.FirebaseApp
import org.holidaylink.app.net.Profile
import org.json.JSONObject

/**
 * Last known profile of other people (name, username, About, phone, photo, presence).
 *
 * Saved on the phone after every profile view so opening someone's profile again paints the
 * complete page on the first frame; the screen then refreshes quietly from Firestore.
 */
object UserProfileCache {
    private const val PREFS = "user_profiles"
    private const val KEY = "profiles.v1"
    private const val MAX = 80

    private fun prefs() = FirebaseApp.getInstance().applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun readAll(): JSONObject {
        val raw = runCatching { prefs().getString(KEY, null) }.getOrNull() ?: return JSONObject()
        return runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
    }

    fun load(uid: String): Profile? {
        if (uid.isBlank()) return null
        val o = runCatching { readAll().optJSONObject(uid) }.getOrNull() ?: return null
        val name = o.optString("displayName")
        val username = o.optString("username")
        if (name.isBlank() && username.isBlank()) return null
        return Profile(
            id = uid,
            displayName = name.ifBlank { "HolidayLink user" },
            username = username.takeIf { it.isNotBlank() },
            avatarUrl = o.optString("avatarUrl").takeIf { it.isNotBlank() },
            about = o.optString("about").takeIf { it.isNotBlank() },
            phone = o.optString("phone").takeIf { it.isNotBlank() },
            online = if (o.has("online") && !o.isNull("online")) o.optBoolean("online") else null,
            lastSeen = o.optString("lastSeen").takeIf { it.isNotBlank() },
            isBlocked = o.optBoolean("isBlocked", false),
            blockedByThem = o.optBoolean("blockedByThem", false)
        )
    }

    fun save(uid: String, p: Profile) {
        if (uid.isBlank()) return
        runCatching {
            val all = readAll()
            val o = JSONObject()
                .put("displayName", p.displayName)
                .put("username", p.username.orEmpty())
                .put("avatarUrl", p.avatarUrl.orEmpty())
                .put("about", p.about.orEmpty())
                .put("phone", p.phone.orEmpty())
                .put("lastSeen", p.lastSeen.orEmpty())
                .put("isBlocked", p.isBlocked)
                .put("blockedByThem", p.blockedByThem)
                .put("savedAt", System.currentTimeMillis())
            if (p.online != null) o.put("online", p.online) else o.put("online", JSONObject.NULL)
            all.put(uid, o)
            // Keep the store small: drop the oldest entries once there are too many.
            if (all.length() > MAX) {
                val oldest = all.keys().asSequence().mapNotNull { k ->
                    val savedAt = all.optJSONObject(k)?.optLong("savedAt") ?: 0L
                    k to savedAt
                }.sortedBy { it.second }.map { it.first }.take(all.length() - MAX).toList()
                oldest.forEach { all.remove(it) }
            }
            prefs().edit().putString(KEY, all.toString()).apply()
        }
    }

    fun updateFlags(uid: String, isBlocked: Boolean, blockedByThem: Boolean) {
        val p = load(uid) ?: return
        save(uid, p.copy(isBlocked = isBlocked, blockedByThem = blockedByThem))
    }

    fun remove(uid: String) {
        if (uid.isBlank()) return
        runCatching {
            val all = readAll()
            if (all.has(uid)) {
                all.remove(uid)
                prefs().edit().putString(KEY, all.toString()).apply()
            }
        }
    }
}
