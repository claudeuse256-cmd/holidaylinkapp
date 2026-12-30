package org.holidaylink.app.net

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

private val TECHNICAL_DETAIL = Regex(
    "(?i)(" +
        "https?://|www\\.|onrender|\\.(?:com|org|net|io|dev|app|workers|run|africa)\\b|" +
        "unknownhost|unable to resolve|no address associated|failed to connect|connection refused|" +
        "connection reset|connect timed out|read timed out|socket|ssl|handshake|hostname|" +
        "java\\.|okhttp|econnrefused|enotfound|network is unreachable|network error|" +
        "\\bHTTP\\s*\\d{3}\\b|status code \\d{3}"
    )
)

/** Strips anything that looks like a URL, hostname or raw network detail from an error shown to a user. */
fun sanitizeUserError(raw: String?, fallback: String): String {
    val msg = raw?.trim().orEmpty()
    if (msg.isEmpty()) return fallback
    if (TECHNICAL_DETAIL.containsMatchIn(msg)) return fallback
    return msg
}

/** Friendly message for a failure that reached the UI. Never returns a server URL or raw network error. */
fun Throwable.userMessage(fallback: String): String = when (this) {
    is UnknownHostException, is SocketTimeoutException, is IOException -> fallback
    else -> sanitizeUserError(message, fallback)
}
