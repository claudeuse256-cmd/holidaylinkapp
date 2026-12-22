package org.holidaylink.app.call

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.holidaylink.app.MainActivity
import org.holidaylink.app.R
import org.holidaylink.app.net.CallSounds
import org.holidaylink.app.net.FirebaseBackend
import org.holidaylink.app.net.Notifier
import org.holidaylink.app.net.ServerClock

/**
 * Keeps an active HolidayLink call alive while the user leaves the app, and shows an ongoing
 * call notification so the call is visible from the lock screen / notification shade.
 *
 * It also rings for calls that arrive while the app is closed: started from the FCM service
 * with [startRinging], it posts a full-screen-intent notification with Answer / Decline,
 * plays the phone's ringtone and stops by itself when the call is answered, declined,
 * cancelled by the caller or times out.
 *
 * Starting a foreground service can be refused by the OS (missing permission, restricted
 * background start, a camera/microphone type without the runtime grant). That must never
 * take the app down: every failure here is swallowed and the call simply runs without the
 * notification.
 */
class CallService : Service() {

    private var ringWatch: ListenerRegistration? = null
    private val ringHandler = Handler(Looper.getMainLooper())
    private var ringTimeout: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.getBooleanExtra(EXTRA_RINGING, false) == true) return beginRinging(intent)
        return beginOngoing(intent)
    }

    private fun beginOngoing(intent: Intent?): Int {
        val id = intent?.getStringExtra(EXTRA_CALL_ID).orEmpty()
        val peer = intent?.getStringExtra(EXTRA_PEER)?.takeIf { it.isNotBlank() } ?: "HolidayLink call"
        val kind = if (intent?.getStringExtra(EXTRA_KIND) == "video") "video" else "audio"
        val screen = intent?.getBooleanExtra(EXTRA_SCREEN, false) == true
        // The ringing watcher belongs to an unanswered call; once the call screen takes over
        // it stops here without silencing the ringtone, which the screen keeps playing.
        ringWatch?.remove(); ringWatch = null
        ringTimeout?.let { ringHandler.removeCallbacks(it) }; ringTimeout = null
        CallService.ringing = false
        if (!ongoing || CallService.callId != id) {
            startedAtMs = System.currentTimeMillis()
            mutedState = false
        }
        callId = id
        peerName = peer
        callKind = kind
        ongoing = true
        val started = runCatching {
            val notification = buildOngoingNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundTypes(kind, screen))
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.isSuccess
        projectionReady = started && screen
        if (!started) {
            stopSelf()
        }
        // Not sticky: a restarted service would have no call behind it and would leave a
        // "call in progress" notification that nothing can dismiss.
        return START_NOT_STICKY
    }

    private fun beginRinging(intent: Intent): Int {
        val id = intent.getStringExtra(EXTRA_CALL_ID).orEmpty()
        if (id.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        // A duplicate push for the call that is already ringing must not restart the ringtone.
        if (ringing && callId == id) return START_NOT_STICKY
        val callerId = intent.getStringExtra(EXTRA_CALLER_ID).orEmpty()
        val name = intent.getStringExtra(EXTRA_CALLER_NAME)?.takeIf { it.isNotBlank() } ?: "HolidayLink user"
        val photo = intent.getStringExtra(EXTRA_CALLER_PHOTO).orEmpty()
        val kind = if (intent.getStringExtra(EXTRA_KIND) == "video") "video" else "audio"
        callId = id
        peerName = name
        callKind = kind
        ringing = true
        ongoing = false
        startedAtMs = System.currentTimeMillis()
        val notification = buildRingingNotification(id, callerId, name, photo, kind)
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ringingTypes())
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.isSuccess
        if (!started) {
            // Background FGS start refused: fall back to a plain heads-up notification.
            runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification) }
        }
        runCatching { CallSounds.startIncoming(applicationContext) }
        watchRingStatus(id)
        // A new ring replaces any previous state.
        projectionReady = false
        return START_NOT_STICKY
    }

    /** Stops ringing as soon as the call leaves `ringing` on Firestore (answered, declined, cancelled, missed). */
    private fun watchRingStatus(id: String) {
        ringWatch?.remove()
        ringWatch = runCatching {
            FirebaseBackend.db.collection("calls").document(id)
                .addSnapshotListener { snap, _ ->
                    val status = snap?.getString("status") ?: return@addSnapshotListener
                    if (ringing && callId == id && status != "ringing") finishRinging()
                }
        }.getOrNull()
        // The caller marks the call missed after 45s; this is the backstop when Firestore
        // cannot deliver the status change (offline), so the phone can never ring forever.
        ringTimeout?.let { ringHandler.removeCallbacks(it) }
        val timeout = Runnable {
            if (ringing && callId == id) finishRinging()
        }
        ringTimeout = timeout
        ringHandler.postDelayed(timeout, RING_TIMEOUT_MS)
    }

    private fun finishRinging() {
        ringWatch?.remove(); ringWatch = null
        ringTimeout?.let { ringHandler.removeCallbacks(it) }; ringTimeout = null
        if (!ringing) return
        ringing = false
        runCatching { CallSounds.stop() }
        runCatching { NotificationManagerCompat.from(applicationContext).cancel(NOTIFICATION_ID) }
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        projectionReady = false
        ringWatch?.remove(); ringWatch = null
        ringTimeout?.let { ringHandler.removeCallbacks(it) }; ringTimeout = null
        if (ringing) {
            ringing = false
            runCatching { CallSounds.stop() }
            runCatching { NotificationManagerCompat.from(applicationContext).cancel(NOTIFICATION_ID) }
        }
        ongoing = false
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        if (instance === this) instance = null
        super.onDestroy()
    }

    /**
     * The types declared in the manifest are phoneCall|microphone|camera, but Android only
     * accepts a type whose runtime permission is already granted, so only ask for what we hold.
     */
    private fun foregroundTypes(kind: String, screen: Boolean): Int {
        var types = 0
        // Screen sharing: Android only allows the media-projection type after the user has
        // approved the capture prompt, so it is added only when the call screen asks for it.
        if (screen && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (granted(Manifest.permission.RECORD_AUDIO)) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            if (kind == "video" && granted(Manifest.permission.CAMERA)) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
        }
        return types
    }

    /**
     * Ringing only plays the ringtone, so it asks for the phoneCall type alone. Microphone and
     * camera are "while-in-use" types that Android 14 refuses to start from the background,
     * which is exactly where a cold-start ring comes from.
     */
    private fun ringingTypes(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        } else {
            0
        }

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (mgr.getNotificationChannel(CHANNEL_ONGOING) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(CHANNEL_ONGOING, "Ongoing call", NotificationManager.IMPORTANCE_HIGH).apply {
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                }
            )
        }
        if (mgr.getNotificationChannel(CHANNEL_RINGING) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(CHANNEL_RINGING, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Full-screen alerts for incoming HolidayLink calls"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    // CallSounds plays the phone's ringtone and drives the vibration itself.
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }
    }

    private fun buildOngoingNotification(): Notification {
        ensureChannels()
        val label = if (callKind == "video") "Video call" else "Voice call"
        val openPi = PendingIntent.getActivity(
            this, REQ_OPEN,
            openAppIntent(ACTION_OPEN, "open", callId.orEmpty(), callKind, autoAnswer = false),
            PENDING_FLAGS
        )
        val mutePi = PendingIntent.getBroadcast(
            this, REQ_MUTE,
            actionIntent(ACTION_MUTE, callId.orEmpty()), PENDING_FLAGS
        )
        val speakerPi = PendingIntent.getBroadcast(
            this, REQ_SPEAKER,
            actionIntent(ACTION_SPEAKER, callId.orEmpty()), PENDING_FLAGS
        )
        val hangPi = PendingIntent.getBroadcast(
            this, REQ_HANGUP,
            actionIntent(ACTION_HANGUP, callId.orEmpty()), PENDING_FLAGS
        )
        return NotificationCompat.Builder(this, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_stat_holidaylink)
            .setColor(ContextCompat.getColor(this, R.color.notification_accent))
            .setContentTitle(peerName)
            .setContentText("$label · tap to return to the call")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setShowWhen(true)
            .setWhen(startedAtMs)
            .setUsesChronometer(true)
            .setContentIntent(openPi)
            .addAction(R.drawable.ic_stat_holidaylink, if (mutedState) "Unmute" else "Mute", mutePi)
            .addAction(R.drawable.ic_stat_holidaylink, if (speakerState) "Speaker on" else "Speaker", speakerPi)
            .addAction(R.drawable.ic_stat_holidaylink, "Hang up", hangPi)
            .build()
    }

    private fun buildRingingNotification(
        id: String,
        callerId: String,
        name: String,
        photo: String,
        kind: String
    ): Notification {
        ensureChannels()
        val fullPi = PendingIntent.getActivity(
            this, REQ_RING_FULL,
            openAppIntent(ACTION_RING, "incoming", id, kind, autoAnswer = false, callerId, name, photo),
            PENDING_FLAGS
        )
        val answerPi = PendingIntent.getActivity(
            this, REQ_RING_ANSWER,
            openAppIntent(ACTION_RING, "answer", id, kind, autoAnswer = true, callerId, name, photo),
            PENDING_FLAGS
        )
        val declinePi = PendingIntent.getBroadcast(
            this, REQ_RING_DECLINE,
            actionIntent(ACTION_DECLINE, id), PENDING_FLAGS
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_RINGING)
            .setSmallIcon(R.drawable.ic_stat_holidaylink)
            .setColor(ContextCompat.getColor(this, R.color.notification_accent))
            .setContentTitle(name)
            .setContentText(if (kind == "video") "Incoming video call" else "Incoming audio call")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            // Full screen on the lock screen and over other apps; a heads-up card when the
            // user is actively using the phone.
            .setFullScreenIntent(fullPi, true)
            .setContentIntent(fullPi)
            .setDeleteIntent(declinePi)
            .addAction(R.drawable.ic_stat_holidaylink, "Decline", declinePi)
            .addAction(R.drawable.ic_stat_holidaylink, "Answer", answerPi)
        runCatching { Notifier.logo(this) }.getOrNull()?.let { builder.setLargeIcon(it) }
        return builder.build()
    }

    private fun actionIntent(action: String, id: String): Intent =
        Intent(this, CallActionReceiver::class.java).setAction(action).putExtra(EXTRA_CALL_ID, id)

    private fun openAppIntent(
        intentAction: String,
        routerAction: String,
        id: String,
        kind: String,
        autoAnswer: Boolean,
        callerId: String = "",
        callerName: String = "",
        callerPhoto: String = ""
    ): Intent = Intent(this, MainActivity::class.java).apply {
        action = intentAction
        addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        putExtra("hl_call_id", id)
        putExtra("hl_call_kind", kind)
        putExtra("hl_call_action", routerAction)
        putExtra("hl_call_answer", autoAnswer)
        putExtra("hl_call_peer_id", callerId)
        putExtra("hl_call_name", callerName)
        putExtra("hl_call_photo", callerPhoto)
    }

    companion object {
        private const val NOTIFICATION_ID = 1
        private const val CHANNEL_ONGOING = "hl_call_ongoing"
        private const val CHANNEL_RINGING = "hl_call_ringing"
        private const val RING_TIMEOUT_MS = 55_000L
        private val PENDING_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        private const val REQ_OPEN = 0x2101
        private const val REQ_MUTE = 0x2102
        private const val REQ_SPEAKER = 0x2103
        private const val REQ_HANGUP = 0x2104
        private const val REQ_RING_FULL = 0x2105
        private const val REQ_RING_ANSWER = 0x2106
        private const val REQ_RING_DECLINE = 0x2107

        const val EXTRA_CALL_ID = "hl_call_id"
        const val EXTRA_CALLER_ID = "hl_call_caller_id"
        const val EXTRA_CALLER_NAME = "hl_call_caller_name"
        const val EXTRA_CALLER_PHOTO = "hl_call_caller_photo"
        const val EXTRA_KIND = "hl_call_kind"
        const val EXTRA_PEER = "hl_call_peer"
        const val EXTRA_SCREEN = "hl_call_screen"
        const val EXTRA_RINGING = "hl_call_ringing"

        const val ACTION_OPEN = "org.holidaylink.app.action.CALL_OPEN"
        const val ACTION_RING = "org.holidaylink.app.action.CALL_RING"
        const val ACTION_DECLINE = "org.holidaylink.app.action.CALL_DECLINE"
        const val ACTION_HANGUP = "org.holidaylink.app.action.CALL_HANGUP"
        const val ACTION_MUTE = "org.holidaylink.app.action.CALL_MUTE"
        const val ACTION_SPEAKER = "org.holidaylink.app.action.CALL_SPEAKER"

        /** True once the service is running with the screen-capture type, so capture may begin. */
        @Volatile
        var projectionReady = false

        @Volatile private var instance: CallService? = null
        @Volatile private var ringing = false
        @Volatile private var ongoing = false
        @Volatile private var callId: String? = null
        @Volatile private var peerName: String = "HolidayLink call"
        @Volatile private var callKind: String = "audio"
        @Volatile private var startedAtMs: Long = 0L
        @Volatile private var mutedState = false
        @Volatile private var speakerState = false

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun isMuted(): Boolean = mutedState
        fun isSpeakerOn(): Boolean = speakerState

        /** Best-effort start of the ongoing-call foreground service; never throws. */
        fun start(context: Context, callId: String, peer: String, kind: String, screen: Boolean = false) {
            runCatching {
                val intent = Intent(context, CallService::class.java).apply {
                    putExtra(EXTRA_CALL_ID, callId)
                    putExtra(EXTRA_PEER, peer)
                    putExtra(EXTRA_KIND, kind)
                    putExtra(EXTRA_SCREEN, screen)
                }
                ContextCompat.startForegroundService(context, intent)
            }
        }

        /** Best-effort stop of the ongoing-call foreground service; never throws. */
        fun stop(context: Context) {
            // While ringing, the ringing flow (answer / decline / caller cancelled / timeout)
            // owns the service — opening the app must not silence an unanswered call.
            if (ringing) return
            runCatching { context.stopService(Intent(context, CallService::class.java)) }
        }

        /** Mirrors mute / speaker changes into the ongoing notification. */
        fun updateOngoing(muted: Boolean? = null, speaker: Boolean? = null) {
            if (muted != null) mutedState = muted
            if (speaker != null) speakerState = speaker
            val svc = instance ?: return
            if (!ongoing) return
            runCatching {
                NotificationManagerCompat.from(svc).notify(NOTIFICATION_ID, svc.buildOngoingNotification())
            }
        }

        /** Rings for an incoming call while the app is not on screen. */
        fun startRinging(
            context: Context,
            callId: String,
            callerId: String,
            callerName: String,
            callerPhoto: String,
            kind: String
        ) {
            if (callId.isBlank()) return
            runCatching {
                val intent = Intent(context, CallService::class.java).apply {
                    putExtra(EXTRA_RINGING, true)
                    putExtra(EXTRA_CALL_ID, callId)
                    putExtra(EXTRA_CALLER_ID, callerId)
                    putExtra(EXTRA_CALLER_NAME, callerName)
                    putExtra(EXTRA_CALLER_PHOTO, callerPhoto)
                    putExtra(EXTRA_KIND, kind)
                }
                ContextCompat.startForegroundService(context, intent)
            }
        }

        /** Declined from the notification: write it on the call doc and stop ringing at once. */
        fun declineRinging(context: Context, callId: String?) {
            val app = context.applicationContext
            if (!callId.isNullOrBlank()) {
                scope.launch {
                    runCatching {
                        FirebaseBackend.db.collection("calls").document(callId)
                            .update(mapOf("status" to "declined", "endedAt" to ServerClock.now())).await()
                    }
                }
            }
            val svc = instance
            if (svc != null) {
                svc.finishRinging()
            } else {
                ringing = false
                runCatching { CallSounds.stop() }
                runCatching { NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID) }
            }
        }

        /** Unconditional teardown used when no in-process CallManager owns the call. */
        fun stopNow(context: Context) {
            ringing = false
            ongoing = false
            runCatching { CallSounds.stop() }
            runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
            runCatching { context.stopService(Intent(context, CallService::class.java)) }
        }
    }
}
