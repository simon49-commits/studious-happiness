package ca.locationswitcher.app.geo

import java.text.Normalizer
import java.util.Locale

data class City(val name: String, val region: String, val country: String, val point: LatLon, internal val key: String) {
    val detail: String get() = listOf(region, country).filter { it.isNotBlank() && it != name }.joinToString(", ")
}

/** About 7,300 cities bundled with the app (Natural Earth, public domain). Search never leaves the phone. */
class Cities(val all: List<City>) {

    /** The file is sorted by population, so bigger places come first within each group. */
    fun search(query: String, limit: Int = 6): List<City> {
        val q = fold(query)
        if (q.length < 2) return emptyList()
        // "London, Ontario" narrows by region or country after the comma.
        val name = q.substringBefore(',').trim()
        val rest = q.substringAfter(',', "").trim()
        if (name.isEmpty()) return emptyList()
        val hits = all.filter { c ->
            matches(c.key, name) && (rest.isEmpty() || matches(fold(c.region), rest) || matches(fold(c.country), rest))
        }
        return hits.sortedBy { c -> if (c.key.split('|').any { it == name }) 0 else if (c.key.startsWith(name)) 1 else 2 }.take(limit)
    }

    fun nearest(point: LatLon, withinKm: Double = 150.0): Pair<City, Double>? =
        all.asSequence()
            .filter { kotlin.math.abs(it.point.latitude - point.latitude) < withinKm / 110.0 }
            .map { it to it.point.distanceKmTo(point) }
            .minByOrNull { it.second }
            ?.takeIf { it.second <= withinKm }

    private fun matches(text: String, start: String) =
        text.startsWith(start) || text.contains(" $start") || text.contains("-$start") || text.contains("|$start")

    companion object {
        fun parse(lines: Sequence<String>): Cities = Cities(lines.mapNotNull { line ->
            val f = line.split('\t')
            if (f.size < 6) return@mapNotNull null
            val point = LatLon.orNull(f[4].toDoubleOrNull() ?: return@mapNotNull null, f[5].toDoubleOrNull() ?: return@mapNotNull null)
                ?: return@mapNotNull null
            val key = if (f[1].isBlank()) fold(f[0]) else fold(f[0]) + "|" + fold(f[1])
            City(f[0], f[2], f[3], point, key)
        }.toList())

        /** Lower-case without accents, so "Quebec" finds "Québec". */
        fun fold(s: String): String =
            Normalizer.normalize(s.trim(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)
    }
}
