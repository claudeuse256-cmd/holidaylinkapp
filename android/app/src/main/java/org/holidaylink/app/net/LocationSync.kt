
package org.holidaylink.app.net

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.holidaylink.app.config.AppConfig
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class NearbyPerson(
    val id: String,
    val name: String,
    val username: String,
    val avatarUrl: String?,
    val km: Int,
    val lastSeenMs: Long?
)

/**
 * Saves the phone's real location on the server (never shown to other people,
 * who only see a rounded distance) so HolidayLink can suggest people nearby.
 * The person can switch it off in Settings.
 */
object LocationSync {

    private val client = OkHttpClient.Builder()
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun prefs(c: Context) =
        c.getSharedPreferences("location_sync", Context.MODE_PRIVATE)

    fun hasPermission(c: Context): Boolean =
        ContextCompat.checkSelfPermission(
            c,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(
            c,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    private fun hasFine(c: Context): Boolean =
        ContextCompat.checkSelfPermission(
            c,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    fun isEnabled(c: Context): Boolean =
        prefs(c).getBoolean("enabled", true)

    fun wasPrompted(c: Context): Boolean =
        prefs(c).getBoolean("prompted", false)

    fun markPrompted(c: Context) {
        prefs(c).edit().putBoolean("prompted", true).apply()
    }

    suspend fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("enabled", on).apply()

        if (!on) {
            post(c, JSONObject().put("enabled", false))
        }
    }

    /**
     * Saves a fresh location when permission is on and the last save
     * is older than six hours (or force is true).
     */
    suspend fun refreshIfStale(c: Context, force: Boolean = false) {
        if (!hasPermission(c) || !isEnabled(c)) return

        if (
            !force &&
            System.currentTimeMillis() -
            prefs(c).getLong("saved_at", 0L) < 6 * 3600_000L
        ) return

        val loc = currentLocation(c) ?: return

        val success = post(
            c,
            JSONObject()
                .put("lat", loc.latitude)
                .put("lng", loc.longitude)
                .put("enabled", true)
        )

        if (success) {
            prefs(c).edit()
                .putLong("saved_at", System.currentTimeMillis())
                .apply()
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun currentLocation(c: Context): Location? =
        withContext(Dispatchers.Main) {

            val lm = c.getSystemService(Context.LOCATION_SERVICE)
                as? LocationManager
                ?: return@withContext null

            val provider: String? = when {
                hasFine(c) &&
                    runCatching {
                        lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
                    }.getOrDefault(false) -> LocationManager.GPS_PROVIDER

                runCatching {
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
                }.getOrDefault(false) -> LocationManager.NETWORK_PROVIDER

                else -> null
            }

            val fresh: Location? = if (provider == null) {
                null
            } else {
                withTimeoutOrNull(12_000L) {
                    suspendCancellableCoroutine<Location?> { cont ->

                        val signal = CancellationSignal()

                        cont.invokeOnCancellation {
                            signal.cancel()
                        }

                        val callback =
                            androidx.core.util.Consumer<Location> { location: Location? ->
                                if (cont.isActive) {
                                    cont.resume(location)
                                }
                            }

                        try {
                            LocationManagerCompat.getCurrentLocation(
                                lm,
                                provider,
                                signal,
                                ContextCompat.getMainExecutor(c),
                                callback
                            )
                        } catch (e: Exception) {
                            if (cont.isActive) {
                                cont.resume(null)
                            }
                        }
                    }
                }
            }

            fresh ?: listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            ).mapNotNull { providerName ->
                runCatching {
                    lm.getLastKnownLocation(providerName)
                }.getOrNull()
            }.maxByOrNull { location ->
                location.time
            }
        }

    private suspend fun post(
        c: Context,
        body: JSONObject
    ): Boolean = withContext(Dispatchers.IO) {

        runCatching {
            val token = FirebaseAuth.getInstance()
                .currentUser
                ?.getIdToken(false)
                ?.await()
                ?.token
                ?: return@runCatching false

            val request = Request.Builder()
                .url(
                    AppConfig.resolve(c.applicationContext) +
                        "/me/location"
                )
                .addHeader("Authorization", "Bearer $token")
                .post(
                    body.toString().toRequestBody(
                        "application/json".toMediaType()
                    )
                )
                .build()

            client.newCall(request).execute().use { response ->
                response.isSuccessful
            }
        }.getOrDefault(false)
    }

    suspend fun nearby(c: Context): List<NearbyPerson> =
        withContext(Dispatchers.IO) {

            runCatching {
                val token = FirebaseAuth.getInstance()
                    .currentUser
                    ?.getIdToken(false)
                    ?.await()
                    ?.token
                    ?: return@runCatching emptyList()

                val request = Request.Builder()
                    .url(
                        AppConfig.resolve(c.applicationContext) +
                            "/discover/nearby"
                    )
                    .addHeader("Authorization", "Bearer $token")
                    .build()

                client.newCall(request).execute().use { response ->

                    if (!response.isSuccessful) {
                        return@use emptyList()
                    }

                    val array = JSONObject(
                        response.body?.string().orEmpty()
                    ).optJSONArray("items")
                        ?: return@use emptyList()

                    (0 until array.length()).map { index ->

                        val obj = array.getJSONObject(index)

                        NearbyPerson(
                            id = obj.getString("id"),
                            name = obj.optString("name"),
                            username = obj.optString("username"),
                            avatarUrl = obj.optString("avatarUrl")
                                .ifBlank { null },
                            km = obj.optInt("km", 1),
                            lastSeenMs = if (
                                obj.has("lastSeenMs") &&
                                !obj.isNull("lastSeenMs")
                            ) {
                                obj.getLong("lastSeenMs")
                            } else {
                                null
                            }
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }
}
