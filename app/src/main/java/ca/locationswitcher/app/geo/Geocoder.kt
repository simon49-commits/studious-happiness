package ca.locationswitcher.app.geo

import ca.locationswitcher.app.BuildConfig
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class Place(val name: String, val detail: String, val point: LatLon)

/**
 * Address search through Nominatim, OpenStreetMap's free geocoder. No API key.
 *
 * Usage policy: https://operations.osmfoundation.org/policies/nominatim/
 *  - at most one request per second: enforced by [throttle]
 *  - no search-as-you-type: callers only use this when the user presses Search
 *  - identify the app: see USER_AGENT
 *  - show OpenStreetMap attribution: shown with the results and in Settings
 *  - cache repeats: see [cache]
 *  - must be possible to switch off or move: the server address is a setting
 */
class Geocoder(private val server: () -> String) {
    private val throttle = Mutex()
    private var lastRequest = 0L
    private val cache = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > 40
    }

    suspend fun search(query: String): List<Place> {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        return parseSearch(get("/search?format=jsonv2&limit=8&q=$q"))
    }

    /** The address at a point, or null when there is none (open water, for example). */
    suspend fun addressAt(point: LatLon): String? {
        val query = String.format(Locale.US, "/reverse?format=jsonv2&zoom=18&lat=%.6f&lon=%.6f", point.latitude, point.longitude)
        return parseReverse(get(query))
    }

    fun clearCache() = synchronized(cache) { cache.clear() }

    private suspend fun get(path: String): String = throttle.withLock {
        val url = server().trimEnd('/') + path
        synchronized(cache) { cache[url] }?.let { return@withLock it }
        val now = System.nanoTime() / 1_000_000
        if (lastRequest != 0L) delay((lastRequest + 1_100 - now).coerceAtLeast(0))
        try {
            withContext(Dispatchers.IO) { fetch(url) }.also { body -> synchronized(cache) { cache[url] = body } }
        } finally {
            lastRequest = System.nanoTime() / 1_000_000
        }
    }

    private fun fetch(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("Accept-Language", Locale.getDefault().toLanguageTag())
            val code = connection.responseCode
            if (code != 200) throw IOException("Search server answered $code")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val DEFAULT_SERVER = "https://nominatim.openstreetmap.org"
        private val USER_AGENT = "LocationSwitcher/${BuildConfig.VERSION_NAME} (Android; ${BuildConfig.APPLICATION_ID})"

        fun parseSearch(body: String): List<Place> {
            val array = JSONArray(body)
            return (0 until array.length()).mapNotNull { i ->
                val o = array.getJSONObject(i)
                val point = LatLon.orNull(o.optDouble("lat"), o.optDouble("lon")) ?: return@mapNotNull null
                val full = o.optString("display_name")
                val name = o.optString("name").ifBlank { full.split(", ").take(2).joinToString(" ") }
                Place(name, full.removePrefix("$name, "), point)
            }
        }

        fun parseReverse(body: String): String? =
            JSONObject(body).optString("display_name").takeIf { it.isNotBlank() }
    }
}
