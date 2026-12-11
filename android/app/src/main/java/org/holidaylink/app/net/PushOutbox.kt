package org.holidaylink.app.net

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Message pushes that could not be sent (the sender's data was off) wait here and are sent as soon as the
 * phone is online again, so the other person still gets the notification, like WhatsApp.
 */
object PushOutbox {
    private val lock = Any()
    private const val MAX_AGE_MS = 24 * 3600 * 1000L

    private fun prefs(c: Context) = c.getSharedPreferences("push_outbox", Context.MODE_PRIVATE)

    private fun read(c: Context): JSONArray =
        runCatching { JSONArray(prefs(c).getString("items", "[]")) }.getOrDefault(JSONArray())

    fun add(c: Context, payload: JSONObject) = synchronized(lock) {
        val all = read(c)
        val next = JSONArray()
        for (i in maxOf(0, all.length() - 49) until all.length()) next.put(all.get(i))
        next.put(JSONObject().put("p", payload.toString()).put("t", System.currentTimeMillis()))
        prefs(c).edit().putString("items", next.toString()).apply()
    }

    suspend fun drain(c: Context, send: suspend (JSONObject) -> Boolean) {
        val items = synchronized(lock) {
            val all = read(c)
            prefs(c).edit().remove("items").apply()
            all
        }
        val keep = JSONArray()
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            if (System.currentTimeMillis() - item.optLong("t") > MAX_AGE_MS) continue
            val ok = runCatching { send(JSONObject(item.getString("p"))) }.getOrDefault(false)
            if (!ok) keep.put(item)
        }
        if (keep.length() > 0) synchronized(lock) {
            val current = read(c)
            for (i in 0 until keep.length()) current.put(keep.get(i))
            prefs(c).edit().putString("items", current.toString()).apply()
        }
    }
}
