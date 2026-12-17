package org.holidaylink.app.net

import com.google.firebase.FirebaseApp

/** Quiet work done each time the app is opened: verified list, contact matching and location. */
object ForegroundTasks {
    suspend fun run() {
        val context = runCatching { FirebaseApp.getInstance().applicationContext }.getOrNull() ?: return
        runCatching { org.holidaylink.app.ui.VerifiedCache.warm() }
        runCatching { ContactSync.run(context) }
        runCatching { LocationSync.refreshIfStale(context) }
        runCatching { BlockSync.pull() }
    }
}
