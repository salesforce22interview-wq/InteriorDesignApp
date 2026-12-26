package com.vk.interiornotes.util

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import kotlin.coroutines.resume

data class MapPoint(val lat: Double, val lng: Double) {
    fun display(): String = "%.5f, %.5f".format(lat, lng)
}

/** A place shared into the app from Google Maps (or any app sharing a maps link). */
data class SharedPlace(val name: String?, val link: String?, val point: MapPoint?)

object MapLinks {

    private const val NUM = """(-?\d{1,3}\.\d+)"""

    // Most specific first: "!3d..!4d.." is the dropped pin, "@lat,lng" is only the map viewport centre.
    private val patterns = listOf(
        Regex("""!3d$NUM!4d$NUM"""),
        Regex("""[?&](?:q|query|ll|destination|daddr|center)=(?:loc:)?$NUM,\s*$NUM"""),
        Regex("""geo:$NUM,$NUM"""),
        Regex("""@$NUM,$NUM"""),
        Regex("""/place/$NUM,\s*$NUM"""),
        Regex("""/search/$NUM,\s*\+?$NUM"""),
    )

    fun extractUrl(text: String): String? = Regex("""(https?://\S+|geo:\S+)""").find(text)?.value?.trimEnd(')', '.', ',')

    fun parseCoords(raw: String): MapPoint? {
        val s = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        for (p in patterns) {
            val m = p.find(s) ?: continue
            val lat = m.groupValues[1].toDoubleOrNull() ?: continue
            val lng = m.groupValues[2].toDoubleOrNull() ?: continue
            if (lat in -90.0..90.0 && lng in -180.0..180.0 && !(lat == 0.0 && lng == 0.0)) return MapPoint(lat, lng)
        }
        return null
    }

    /** Follows short-link redirects (maps.app.goo.gl, goo.gl/maps) until a URL with coordinates shows up. */
    suspend fun resolve(url: String): MapPoint? = withContext(Dispatchers.IO) {
        parseCoords(url)?.let { return@withContext it }
        var current = url
        repeat(6) {
            val next = runCatching {
                val conn = URL(current).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
                try {
                    conn.responseCode
                    conn.getHeaderField("Location")
                } finally {
                    conn.disconnect()
                }
            }.getOrNull() ?: return@withContext null
            current = if (next.startsWith("/")) URL(URL(current), next).toString() else next
            parseCoords(current)?.let { return@withContext it }
        }
        null
    }

    /** Turns text shared from a maps app ("Sayuk Apartments\nhttps://maps.app.goo.gl/…") into a place. */
    suspend fun fromSharedText(text: String): SharedPlace? {
        val link = extractUrl(text)
        val point = parseCoords(text) ?: link?.let { resolve(it) }
        if (link == null && point == null) return null
        val name = text.lines().map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("http") && !it.startsWith("geo:") }
        return SharedPlace(name, link, point)
    }

    fun webUrl(p: MapPoint): String = "https://www.google.com/maps/search/?api=1&query=${p.lat},${p.lng}"

    /** Opens the place in whichever maps app the user picks (Google Maps, Ola, Waze…). */
    fun open(context: Context, point: MapPoint?, link: String, label: String) {
        val uri = when {
            point != null -> Uri.parse("geo:${point.lat},${point.lng}?q=${point.lat},${point.lng}(${Uri.encode(label.ifBlank { "Site" })})")
            link.isNotBlank() -> Uri.parse(link)
            else -> return
        }
        val view = Intent(Intent.ACTION_VIEW, uri)
        try {
            context.startActivity(Intent.createChooser(view, "Open location with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            point?.let {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webUrl(it))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    /** Opens Google Maps (or the browser) searching for [query], so the designer can find the flat and share it back. */
    fun openForPicking(context: Context, query: String, near: MapPoint?) {
        val q = query.ifBlank { near?.let { "${it.lat},${it.lng}" } ?: "" }
        val geo = Uri.parse(
            if (near != null) "geo:${near.lat},${near.lng}?q=${Uri.encode(q)}" else "geo:0,0?q=${Uri.encode(q)}"
        )
        val maps = Intent(Intent.ACTION_VIEW, geo).setPackage("com.google.android.apps.maps").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(maps)
        } catch (_: ActivityNotFoundException) {
            val web = Uri.parse("https://www.google.com/maps/search/?api=1&query=${Uri.encode(q)}")
            context.startActivity(Intent(Intent.ACTION_VIEW, web).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

object DeviceLocation {
    /** Fast current position: uses a recent fix if available, otherwise races fused/network/GPS (6s max). */
    @SuppressLint("MissingPermission")
    suspend fun current(context: Context, timeoutMs: Long = 6_000): MapPoint? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }.filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        if (candidates.isEmpty()) return null

        val lastBest = candidates.mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            .maxByOrNull { it.time }
        if (lastBest != null && System.currentTimeMillis() - lastBest.time < 120_000) {
            return MapPoint(lastBest.latitude, lastBest.longitude)
        }

        val fresh = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<MapPoint?> { cont ->
                val signals = candidates.map { CancellationSignal() }
                var remaining = candidates.size
                cont.invokeOnCancellation { signals.forEach { it.cancel() } }
                candidates.forEachIndexed { idx, provider ->
                    runCatching {
                        LocationManagerCompat.getCurrentLocation(
                            lm, provider, signals[idx], ContextCompat.getMainExecutor(context),
                        ) { loc ->
                            remaining--
                            if (loc != null && cont.isActive) {
                                signals.forEach { it.cancel() }
                                cont.resume(MapPoint(loc.latitude, loc.longitude))
                            } else if (remaining <= 0 && cont.isActive) {
                                cont.resume(null)
                            }
                        }
                    }.onFailure {
                        remaining--
                        if (remaining <= 0 && cont.isActive) cont.resume(null)
                    }
                }
            }
        }
        return fresh ?: lastBest?.let { MapPoint(it.latitude, it.longitude) }
    }

    fun isEnabled(context: Context): Boolean {
        val lm = context.getSystemService(LocationManager::class.java) ?: return false
        return LocationManagerCompat.isLocationEnabled(lm)
    }
}
