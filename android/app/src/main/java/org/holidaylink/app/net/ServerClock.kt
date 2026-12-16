package org.holidaylink.app.net

import android.content.Context
import com.google.firebase.Timestamp
import java.time.Instant
import java.util.Date

/**
 * The server's idea of "now", whatever this phone's clock says.
 *
 * Every phone writes timestamps (messages, last seen, typing) and every phone compares them
 * with its own clock. When one phone is wrong by an hour (wrong time zone, manual time),
 * its messages sort in the wrong place, the other person looks "last seen 1h ago" while
 * chatting, and "typing…" never shows. So instead of trusting the clock, the app measures
 * how far it is from the server on every presence heartbeat (see
 * [FirebaseBackend.touchPresence]) and uses that offset wherever it needs the time.
 *
 * Until the first measurement the offset is whatever was saved last time, or 0 (the phone's
 * own clock, i.e. the old behaviour).
 */
object ServerClock {
    private const val PREFS = "server_clock"
    private const val KEY = "offset_ms"
    private const val MAX_ROUND_TRIP_MS = 8_000L

    @Volatile
    private var offsetMs: Long = 0L

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        offsetMs = runCatching {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY, 0L)
        }.getOrDefault(0L)
    }

    /** Server time in epoch millis. */
    fun nowMs(): Long = System.currentTimeMillis() + offsetMs

    /** Server time as a Firestore [Timestamp], for writes that need a concrete value. */
    fun now(): Timestamp {
        val ms = nowMs()
        return Timestamp(Date(ms))
    }

    fun instant(): Instant = Instant.ofEpochMilli(nowMs())

    /** How far this phone's clock is from the server (positive = phone is behind). */
    fun offsetMillis(): Long = offsetMs

    /**
     * Records one measurement: the server stamped a write with [serverMs] while this phone's
     * clock read [sentAtMs] when the write started and [doneAtMs] when it was acknowledged.
     * The server stamp happened somewhere in between; the middle is the best guess.
     */
    fun record(serverMs: Long, sentAtMs: Long, doneAtMs: Long) {
        if (doneAtMs < sentAtMs || doneAtMs - sentAtMs > MAX_ROUND_TRIP_MS) return
        val midpoint = sentAtMs + (doneAtMs - sentAtMs) / 2
        val fresh = serverMs - midpoint
        if (fresh == offsetMs) return
        offsetMs = fresh
        runCatching {
            appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                ?.edit()?.putLong(KEY, fresh)?.apply()
        }
    }
}
