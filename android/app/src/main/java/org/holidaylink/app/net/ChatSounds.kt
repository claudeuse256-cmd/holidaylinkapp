package org.holidaylink.app.net

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import org.holidaylink.app.R
import org.holidaylink.app.data.AppSettings

/**
 * The two sounds of a conversation: `send.m4a` when you send a message and `in_app_sound.m4a`
 * when a message arrives while that chat is open. They follow the phone: nothing plays in
 * silent/vibrate mode, during a call, or when the notification-sound switch in Settings is off.
 */
object ChatSounds {

    fun playSend(context: Context) = play(context, R.raw.send)

    fun playReceive(context: Context) = play(context, R.raw.in_app_sound)

    /** Short double blip when the mic button is pressed and recording starts. */
    fun playRecordStart(context: Context) = tone(context, ToneGenerator.TONE_PROP_BEEP2, 110)

    /** Single blip when a held recording is cancelled or was too short to send. */
    fun playRecordStop(context: Context) = tone(context, ToneGenerator.TONE_PROP_BEEP, 80)

    /** Ack blip when sliding up locks a recording hands-free. */
    fun playRecordLock(context: Context) = tone(context, ToneGenerator.TONE_PROP_ACK, 120)

    private fun tone(context: Context, type: Int, durationMs: Int) {
        if (!enabled(context)) return
        Thread {
            runCatching {
                val gen = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
                gen.startTone(type, durationMs)
                Thread.sleep((durationMs + 60).toLong())
                gen.release()
            }
        }.start()
    }

    private fun enabled(context: Context): Boolean = runCatching {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        AppSettings.state.notifySound &&
            am.ringerMode == AudioManager.RINGER_MODE_NORMAL &&
            am.mode == AudioManager.MODE_NORMAL
    }.getOrDefault(false)

    private fun play(context: Context, resId: Int) {
        if (!enabled(context)) return
        val app = context.applicationContext
        Thread {
            runCatching {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val player = MediaPlayer.create(app, resId, attrs, AudioManager.AUDIO_SESSION_ID_GENERATE) ?: return@runCatching
                player.setOnCompletionListener { it.release() }
                player.setOnErrorListener { mp, _, _ -> mp.release(); true }
                player.start()
            }
        }.start()
    }
}
