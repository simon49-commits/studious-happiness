package ca.locationswitcher.app.geo

import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A point on Earth in decimal degrees (WGS 84). No Android types, so it can be tested on a PC. */
data class LatLon(val latitude: Double, val longitude: Double) {
    init {
        require(isValidLatitude(latitude)) { "Latitude must be between -90 and 90" }
        require(isValidLongitude(longitude)) { "Longitude must be between -180 and 180" }
    }

    /** Always uses a dot as the decimal mark, so the text can be pasted back in on any phone language. */
    fun format(): String = String.format(Locale.US, "%.6f, %.6f", latitude, longitude)

    /** Great-circle distance in kilometres. */
    fun distanceKmTo(other: LatLon): Double {
        val lat1 = Math.toRadians(latitude)
        val lat2 = Math.toRadians(other.latitude)
        val dLon = Math.toRadians(other.longitude - longitude)
        val a = sin((lat2 - lat1) / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
        return 2 * 6371.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    companion object {
        fun isValidLatitude(v: Double) = v.isFinite() && v in -90.0..90.0
        fun isValidLongitude(v: Double) = v.isFinite() && v in -180.0..180.0
        fun orNull(latitude: Double, longitude: Double): LatLon? =
            if (isValidLatitude(latitude) && isValidLongitude(longitude)) LatLon(latitude, longitude) else null

        /** Map libraries can report longitudes past the date line; this folds them back into range. */
        fun wrapped(latitude: Double, longitude: Double): LatLon {
            val lon = if (longitude in -180.0..180.0) longitude else ((longitude + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
            return LatLon(latitude.coerceIn(-90.0, 90.0), lon)
        }
    }
}

/**
 * Reads coordinates the way people write them: "49.8951, -97.1384", "49.8951° N 97.1384° W",
 * "49°53'42"N 97°08'18"W" and geo: links.
 */
object CoordinateParser {
    private const val NUM = """[+-]?\d{1,3}(?:\.\d+)?"""
    private val decimal = Regex("""^($NUM)\s*°?\s*(?:,|;|\s)\s*($NUM)\s*°?$""")
    private val decimalHemisphere = Regex("""^(\d{1,3}(?:\.\d+)?)\s*°?\s*([NS])\s*[,;]?\s*(\d{1,3}(?:\.\d+)?)\s*°?\s*([EW])$""")
    private const val DMS = """(\d{1,3})\s*°\s*(\d{1,2}(?:\.\d+)?)\s*'\s*(?:(\d{1,2}(?:\.\d+)?)\s*"\s*)?"""
    private val dms = Regex("""^$DMS([NS])\s*[,;]?\s*$DMS([EW])$""")

    fun parse(input: String): LatLon? {
        val text = input.trim().uppercase(Locale.ROOT)
            .replace('\u2212', '-').replace('′', '\'').replace('’', '\'').replace('″', '"').replace('”', '"').replace("''", "\"")
            .let { if (it.startsWith("GEO:")) it.removePrefix("GEO:").substringBefore('?').substringBefore(';') else it }
            .removeSurrounding("(", ")").trim()

        decimal.find(text)?.let { m ->
            return LatLon.orNull(m.groupValues[1].toDouble(), m.groupValues[2].toDouble())
        }
        decimalHemisphere.find(text)?.let { m ->
            val (lat, ns, lon, ew) = m.destructured
            return LatLon.orNull(signed(lat.toDouble(), ns), signed(lon.toDouble(), ew))
        }
        dms.find(text)?.let { m ->
            val g = m.groupValues
            val lat = degrees(g[1], g[2], g[3]) ?: return null
            val lon = degrees(g[5], g[6], g[7]) ?: return null
            return LatLon.orNull(signed(lat, g[4]), signed(lon, g[8]))
        }
        return null
    }

    private fun signed(value: Double, hemisphere: String) = if (hemisphere == "S" || hemisphere == "W") -value else value

    private fun degrees(d: String, m: String, s: String): Double? {
        val minutes = m.toDouble()
        val seconds = if (s.isEmpty()) 0.0 else s.toDouble()
        if (minutes >= 60 || seconds >= 60) return null
        return d.toDouble() + minutes / 60 + seconds / 3600
    }
}
