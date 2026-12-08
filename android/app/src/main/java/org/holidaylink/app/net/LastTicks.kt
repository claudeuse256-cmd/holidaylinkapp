package org.holidaylink.app.net

import com.google.firebase.firestore.Query
import java.util.concurrent.ConcurrentHashMap

/**
 * The ticks on my last message in the chat list, read from that message itself (the same sent / delivered /
 * read flags the chat bubbles use), so they are right for old conversations too.
 */
object LastTicks {
    private val cache = ConcurrentHashMap<String, Pair<String, Int>>()

    fun peek(chatId: String, key: String): Int? = cache[chatId]?.takeIf { it.first == key }?.second

    /** 0 none (the last message is not mine), 1 sent, 2 delivered, 3 read. */
    suspend fun load(chatId: String, key: String): Int {
        val me = FirebaseBackend.uid ?: return 0
        val snap = FirebaseBackend.db.collection("chats").document(chatId).collection("messages")
            .orderBy("timestamp", Query.Direction.DESCENDING).limit(1).get().awaitOrNull(8_000) ?: return peek(chatId, key) ?: 0
        val last = snap.documents.firstOrNull()
        val tick = when {
            last == null || last.getString("senderId") != me -> 0
            last.getBoolean("read") == true -> 3
            last.getBoolean("delivered") == true -> 2
            else -> 1
        }
        cache[chatId] = key to tick
        return tick
    }
}
