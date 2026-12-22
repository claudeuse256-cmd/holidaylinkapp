package org.holidaylink.app.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.holidaylink.app.net.CallManager
import org.holidaylink.app.net.FirebaseBackend
import org.holidaylink.app.net.ServerClock

/** Handles the buttons on the call notifications (Decline, Mute, Speaker, Hang up). */
class CallActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val id = intent.getStringExtra(CallService.EXTRA_CALL_ID)?.takeIf { it.isNotBlank() }
        when (intent.action) {
            CallService.ACTION_DECLINE -> CallService.declineRinging(app, id)
            CallService.ACTION_MUTE -> {
                val next = !CallService.isMuted()
                val manager = CallManager.active
                if (manager != null && manager.hasCall(id)) manager.toggleMute(next)
                else CallService.updateOngoing(muted = next)
            }
            CallService.ACTION_SPEAKER -> {
                val next = !CallService.isSpeakerOn()
                val manager = CallManager.active
                if (manager != null && manager.hasCall(id)) manager.setSpeaker(next)
                else CallService.updateOngoing(speaker = next)
            }
            CallService.ACTION_HANGUP -> {
                val manager = CallManager.active
                if (manager != null && manager.hasCall(id)) {
                    manager.end()
                } else {
                    // No live manager in this process: end the call document directly.
                    val pending = goAsync()
                    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                        try {
                            if (id != null) {
                                runCatching {
                                    FirebaseBackend.db.collection("calls").document(id)
                                        .update(mapOf("status" to "ended", "endedAt" to ServerClock.now())).await()
                                }
                            }
                        } finally {
                            CallService.stopNow(app)
                            pending.finish()
                        }
                    }
                }
            }
        }
    }
}
