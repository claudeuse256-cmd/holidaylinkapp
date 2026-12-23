package org.holidaylink.app.net

import android.content.Context
import android.provider.Settings
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Firebase backend: same Firestore + Auth the website uses.
 *
 * Login: Render OTP service (/otp/request + /otp/verify over Infobip SMS)
 * returns a Firebase custom token; this signs in with Firebase Auth.
 * Profile, 2FA (twoFactorRequests + sessions, like security-shared.js) and
 * everything else live in Firestore — no app content touches Render.
 */
object FirebaseBackend {

    val auth: FirebaseAuth get() = FirebaseAuth.getInstance()
    val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()

    val currentUser: FirebaseUser? get() = auth.currentUser
    val uid: String? get() = auth.currentUser?.uid

    suspend fun signInWithCustomToken(token: String): FirebaseUser {
        return auth.signInWithCustomToken(token).await().user
            ?: throw ApiException("Sign-in failed. Please try again.")
    }

    /**
     * Signs out after detaching this device from the account's push list.
     *
     * The removal has to happen *before* the session disappears: Firestore refuses the
     * write once there is no signed-in user. It is bounded so a dead network can never
     * trap somebody on the sign-out button.
     */
    fun signOut() {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            auth.signOut()
            return
        }
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
            kotlinx.coroutines.withTimeoutOrNull(4_000) {
                org.holidaylink.app.push.PushTokens.unregisterFrom(uid)
            }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                runCatching { auth.signOut() }
                Unit
            }
        }
    }

    /** Website users doc shape (login.html / signup.html). */
    data class FirebaseProfile(
        val name: String = "",
        val username: String = "",
        val phone: String = "",
        val email: String = "",
        val bio: String = "",
        val profilePic: String? = null,
        val banned: Boolean = false,
        val banReason: String? = null,
        val disabled: Boolean = false,
        val activated: Boolean = false,
        val twoFactorEnabled: Boolean = false,
        val premium: Boolean = false,
        val premiumUntil: Long = 0L,
        val premiumLifetime: Boolean = false,
        val premiumDeveloper: Boolean = false
    )

    suspend fun loadProfile(uid: String): FirebaseProfile? {
        val snap = db.collection("users").document(uid).get().await()
        if (!snap.exists()) return null
        return FirebaseProfile(
            name = snap.getString("name").orEmpty(),
            username = snap.getString("username").orEmpty(),
            phone = snap.getString("phone").orEmpty(),
            email = snap.getString("email").orEmpty(),
            bio = snap.getString("bio").orEmpty(),
            profilePic = snap.getString("profilePic"),
            banned = snap.getBoolean("banned") == true,
            banReason = snap.getString("banReason"),
            disabled = snap.getBoolean("disabled") == true,
            activated = snap.getBoolean("activated") == true,
            twoFactorEnabled = snap.getBoolean("twoFactorEnabled") == true,
            premium = snap.getBoolean("premium") == true,
            premiumUntil = (snap.get("premiumUntil") as? Number)?.toLong() ?: 0L,
            premiumLifetime = snap.getBoolean("premiumLifetime") == true,
            premiumDeveloper = snap.getBoolean("premiumDeveloper") == true
        )
    }

    suspend fun saveProfile(uid: String, name: String, username: String, bio: String) {
        db.collection("users").document(uid).update(
            mapOf("name" to name, "username" to username.lowercase(), "bio" to bio)
        ).await()
    }

    suspend fun isUsernameTaken(username: String, exceptUid: String): Boolean {
        val found = db.collection("users")
            .whereEqualTo("username", username.lowercase())
            .limit(2).get().await()
        return found.documents.any { it.id != exceptUid }
    }

    fun deviceId(context: Context): String {
        return Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?: "unknown-device"
    }

    fun deviceLabel(): String = android.os.Build.MODEL ?: "Android device"

    /** Heartbeat: marks this user online with a fresh timestamp. */
    suspend fun touchPresence() {
        val uid = uid ?: return
        runCatching {
            val ref = db.collection("users").document(uid)
            val sentAt = System.currentTimeMillis()
            // The server stamps lastSeen, so a phone with a wrong clock still looks online
            // (and last seen) at the right time to everybody else.
            ref.update(
                mapOf("online" to true, "lastSeen" to com.google.firebase.firestore.FieldValue.serverTimestamp())
            ).await()
            val ackedAt = System.currentTimeMillis()
            // Read the stamp back from the server: that is how this phone learns how far its
            // own clock is from the real time (see ServerClock).
            runCatching {
                val snap = ref.get(com.google.firebase.firestore.Source.SERVER).await()
                val stamp = snap.get("lastSeen") as? com.google.firebase.Timestamp
                if (stamp != null) {
                    ServerClock.record(stamp.seconds * 1000L + stamp.nanoseconds / 1_000_000L, sentAt, ackedAt)
                }
            }
        }
    }

    /** Best-effort offline mark for logout. */
    suspend fun goOffline() {
        val uid = uid ?: return
        runCatching {
            db.collection("users").document(uid).update(
                mapOf("online" to false, "lastSeen" to com.google.firebase.firestore.FieldValue.serverTimestamp())
            ).await()
        }
    }

    /**
     * True only when the online flag is fresh.
     *
     * The visible app writes a heartbeat once a minute, so two minutes allows one missed
     * tick on a slow network. The old five-minute window left a green dot next to somebody
     * who had already put the phone down, which read as "they are online" when they were not.
     */
    fun isTrulyOnline(online: Boolean, lastSeenMillis: Long?): Boolean {
        if (!online) return false
        if (lastSeenMillis == null) return false
        return ServerClock.nowMs() - lastSeenMillis < 2 * 60 * 1000L
    }

    /**
     * The green dot for a user document, computed the only honest way.
     *
     * `online` is set to false by a clean `onStop`, and Firestore has no `onDisconnect`
     * hook, so a phone whose app was swiped away or killed leaves the flag true forever.
     * Reading it raw is what put a green dot next to people who had not opened the app in
     * days; the heartbeat timestamp is the only real evidence that somebody is there.
     */
    fun snapshotOnline(doc: com.google.firebase.firestore.DocumentSnapshot): Boolean =
        isTrulyOnline(doc.getBoolean("online") == true, docLastSeenMillis(doc.data.orEmpty()))

    /** Reads lastSeen whether stored as Timestamp, millis Long, or ISO string. */
    fun docLastSeenMillis(data: Map<String, Any?>): Long? {
        (data["lastSeen"] as? com.google.firebase.Timestamp)?.let { return it.seconds * 1000L }
        (data["lastSeen"] as? Number)?.let { return it.toLong() }
        (data["lastSeen"] as? String)?.let {
            return runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull()
        }
        (data["last_seen"] as? com.google.firebase.Timestamp)?.let { return it.seconds * 1000L }
        return null
    }

    sealed interface TwoFactorGate {
        data object Allowed : TwoFactorGate
        data class Waiting(val requestId: String) : TwoFactorGate
    }

    /**
     * Website 2FA parity (security-shared.js): if users/{uid}.twoFactorEnabled
     * and this device has no sessions/{deviceId} doc while other sessions
     * exist, file a pending twoFactorRequests doc for approval on another device.
     */
    suspend fun checkTwoFactor(context: Context, uid: String): TwoFactorGate {
        val profile = loadProfile(uid) ?: return TwoFactorGate.Allowed
        if (!profile.twoFactorEnabled) {
            touchSession(context, uid)
            return TwoFactorGate.Allowed
        }
        val did = deviceId(context)
        val mine = db.collection("sessions").document(did).get().await()
        if (mine.exists()) {
            touchSession(context, uid)
            return TwoFactorGate.Allowed
        }
        val others = db.collection("sessions").whereEqualTo("userId", uid).limit(1).get().await()
        if (others.isEmpty) {
            // No other device to approve from: this becomes the trusted device.
            touchSession(context, uid)
            return TwoFactorGate.Allowed
        }
        val req = hashMapOf(
            "userId" to uid,
            "requestingDeviceId" to did,
            "requestingDeviceLabel" to deviceLabel(),
            "status" to "pending",
            "createdAt" to ServerClock.now()
        )
        val ref = db.collection("twoFactorRequests").add(req).await()
        return TwoFactorGate.Waiting(ref.id)
    }

    suspend fun touchSession(context: Context, uid: String) {
        val did = deviceId(context)
        db.collection("sessions").document(did).set(
            mapOf(
                "userId" to uid,
                "deviceId" to did,
                "deviceLabel" to deviceLabel(),
                "lastActiveAt" to ServerClock.now(),
                "createdAt" to ServerClock.now()
            )
        ).await()
    }

    /** Calls back with true=approved, false=denied. Returns a remover. */
    fun watchTwoFactorRequest(requestId: String, onResult: (Boolean) -> Unit): ListenerRegistration {
        return db.collection("twoFactorRequests").document(requestId)
            .addSnapshotListener { snap, _ ->
                val status = snap?.getString("status") ?: return@addSnapshotListener
                if (status == "approved") onResult(true)
                else if (status == "denied") onResult(false)
            }
    }

    suspend fun cancelTwoFactorRequest(requestId: String) {
        runCatching { db.collection("twoFactorRequests").document(requestId).delete().await() }
    }
}
