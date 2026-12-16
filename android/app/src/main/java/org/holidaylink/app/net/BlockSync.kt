package org.holidaylink.app.net

import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.holidaylink.app.data.AppSettings

/**
 * Keeps the two places a block is stored in step: the phone's block list (which hides messages and calls)
 * and the account's `blocked` list (which the profile page and the other person's app read).
 */
object BlockSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun push(userId: String, blocked: Boolean) {
        scope.launch {
            runCatching {
                val me = FirebaseBackend.uid ?: return@runCatching
                val ref = FirebaseBackend.db.collection("users").document(me)
                if (blocked) ref.update("blocked", FieldValue.arrayUnion(userId)).await()
                else ref.update("blocked", FieldValue.arrayRemove(userId)).await()
            }
        }
    }

    /** Makes both lists contain everyone blocked in either place. */
    suspend fun pull() {
        val me = FirebaseBackend.uid ?: return
        val remote = (FirebaseBackend.db.collection("users").document(me).get().await().get("blocked") as? List<*>)
            .orEmpty().filterIsInstance<String>().toSet()
        val local = AppSettings.state.blockedUsers.filterValues { it }.keys
        remote.filter { it !in local }.forEach { AppSettings.setUserBlocked(it, true) }
        local.filter { it !in remote }.forEach { push(it, true) }
    }
}
