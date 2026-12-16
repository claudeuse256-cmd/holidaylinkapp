package org.holidaylink.app.net

import android.os.Build
import com.google.firebase.Timestamp
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import org.holidaylink.app.BuildConfig

/** Tells the server which app version and device this account uses (admins see it). Once per app start. */
object AppReport {
    @Volatile
    private var sent = false

    suspend fun sendOnce() {
        val uid = FirebaseBackend.uid ?: return
        if (sent) return
        runCatching {
            FirebaseBackend.db.collection("users").document(uid).set(
                mapOf(
                    "appVersion" to BuildConfig.VERSION_NAME,
                    "appVersionCode" to BuildConfig.VERSION_CODE,
                    "androidSdk" to Build.VERSION.SDK_INT,
                    "deviceModel" to "${Build.MANUFACTURER} ${Build.MODEL}".take(60),
                    "reportedAt" to ServerClock.now()
                ),
                SetOptions.merge()
            ).await()
            sent = true
        }
    }
}
