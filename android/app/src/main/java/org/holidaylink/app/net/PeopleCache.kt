package org.holidaylink.app.net

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.holidaylink.app.phone.ContactMatcher
import org.holidaylink.app.phone.DeviceContacts
import org.holidaylink.app.phone.PhoneNumbers
import org.json.JSONArray
import org.json.JSONObject

data class CachedPerson(
    val id: String,
    val name: String,
    val username: String,
    val avatar: String?,
    val lastSeenMs: Long?
)

/** Everything the People page needs, saved on the phone so the list opens instantly and in the same order. */
data class PeopleSnapshot(
    val people: List<CachedPerson>,
    val contactIds: Set<String>,
    val friendIds: Set<String>,
    val mutual: Map<String, Int>,
    val nearKm: Map<String, Int>,
    val savedAt: Long
) {
    companion object {
        val EMPTY = PeopleSnapshot(emptyList(), emptySet(), emptySet(), emptyMap(), emptyMap(), 0L)
    }
}

object PeopleCache {
    private fun prefs(c: Context) = c.getSharedPreferences("people_cache", Context.MODE_PRIVATE)

    fun load(c: Context): PeopleSnapshot = runCatching {
        val o = JSONObject(prefs(c).getString("snap", null) ?: return PeopleSnapshot.EMPTY)
        val people = o.getJSONArray("p").let { a ->
            (0 until a.length()).map { i ->
                val x = a.getJSONObject(i)
                CachedPerson(x.getString("id"), x.optString("n"), x.optString("u"), x.optString("a").ifBlank { null }, if (x.has("s")) x.getLong("s") else null)
            }
        }
        fun ids(key: String): Set<String> = o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
        fun ints(key: String): Map<String, Int> = o.optJSONObject(key)?.let { m -> m.keys().asSequence().associateWith { m.getInt(it) } } ?: emptyMap()
        PeopleSnapshot(people, ids("c"), ids("f"), ints("m"), ints("k"), o.optLong("t"))
    }.getOrDefault(PeopleSnapshot.EMPTY)

    fun save(c: Context, s: PeopleSnapshot) {
        runCatching {
            val o = JSONObject()
            o.put("p", JSONArray().also { a ->
                s.people.forEach { p ->
                    a.put(JSONObject().put("id", p.id).put("n", p.name).put("u", p.username).put("a", p.avatar ?: "").also { if (p.lastSeenMs != null) it.put("s", p.lastSeenMs) })
                }
            })
            o.put("c", JSONArray(s.contactIds.toList()))
            o.put("f", JSONArray(s.friendIds.toList()))
            o.put("m", JSONObject(s.mutual.mapValues { it.value }))
            o.put("k", JSONObject(s.nearKm.mapValues { it.value }))
            o.put("t", s.savedAt)
            prefs(c).edit().putString("snap", o.toString()).apply()
        }
    }

    fun filter(c: Context): String = prefs(c).getString("filter", "Suggested") ?: "Suggested"
    fun sort(c: Context): String = prefs(c).getString("sort", "Best match") ?: "Best match"
    fun setFilter(c: Context, v: String) = prefs(c).edit().putString("filter", v).apply()
    fun setSort(c: Context, v: String) = prefs(c).edit().putString("sort", v).apply()
}

/** Matches the phone's address book against HolidayLink accounts and remembers the result. */
object ContactSync {
    private fun prefs(c: Context) = c.getSharedPreferences("contact_sync", Context.MODE_PRIVATE)

    fun cached(c: Context): Set<String> = runCatching {
        val a = JSONArray(prefs(c).getString("ids", "[]"))
        (0 until a.length()).map { a.getString(it) }.toSet()
    }.getOrDefault(emptySet())

    /** Returns the matched account ids, or null when the contacts permission has not been given. */
    suspend fun run(c: Context, force: Boolean = false): Set<String>? {
        if (ContextCompat.checkSelfPermission(c, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        if (!force && System.currentTimeMillis() - prefs(c).getLong("at", 0L) < 12 * 3600_000L) return cached(c)
        val dialCodes = ContactMatcher.defaultDialCodes(c)
        val numbers = runCatching {
            withContext(Dispatchers.IO) { DeviceContacts.read(c, dialCodes) }
                .flatMap { contact -> contact.phones.flatMap { PhoneNumbers.candidatesFor(it.raw, dialCodes) } }
                .distinct().take(1000)
        }.getOrDefault(emptyList())
        val found = mutableSetOf<String>()
        for (chunk in numbers.chunked(10)) {
            if (chunk.isEmpty()) continue
            val snap = FirebaseBackend.db.collection("users").whereIn("phone", chunk).get().awaitOrNull(8_000) ?: continue
            snap.documents.forEach { found.add(it.id) }
        }
        found.remove(FirebaseBackend.uid.orEmpty())
        prefs(c).edit().putString("ids", JSONArray(found.toList()).toString()).putLong("at", System.currentTimeMillis()).apply()
        return found
    }
}
