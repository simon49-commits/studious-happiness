package ca.locationswitcher.app

import ca.locationswitcher.app.data.nextDefaultName
import ca.locationswitcher.app.geo.Cities
import ca.locationswitcher.app.geo.CoordinateParser
import ca.locationswitcher.app.geo.Geocoder
import ca.locationswitcher.app.geo.LatLon
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoTest {
    private val cities = File("src/main/assets/cities.tsv").useLines { Cities.parse(it) }

    private fun assertParses(text: String, lat: Double, lon: Double) {
        val p = CoordinateParser.parse(text)
        assertNotNull("should parse: $text", p)
        assertEquals(text, lat, p!!.latitude, 1e-4)
        assertEquals(text, lon, p.longitude, 1e-4)
    }

    @Test fun readsCoordinates() {
        assertParses("49.8951, -97.1384", 49.8951, -97.1384)
        assertParses("  49.8951 -97.1384 ", 49.8951, -97.1384)
        assertParses("49.8951,\u221297.1384", 49.8951, -97.1384)
        assertParses("(0,0)", 0.0, 0.0)
        assertParses("49.8951° N, 97.1384° W", 49.8951, -97.1384)
        assertParses("33.8688S 151.2093E", -33.8688, 151.2093)
        assertParses("49°53'42\"N 97°08'18\"W", 49.895, -97.13833)
        assertParses("49° 53.7' N, 97° 8.3' W", 49.895, -97.13833)
        assertParses("geo:49.8951,-97.1384?z=12", 49.8951, -97.1384)
        assertParses("90, 180", 90.0, 180.0)
    }

    @Test fun rejectsWhatIsNotACoordinate() {
        listOf("", "Winnipeg", "91, 0", "0, 181", "49.8951", "49,8951", "1 2 3", "10 Main Street", "49°61'N 97°W", "204 555", "-, -")
            .forEach { assertNull(it, CoordinateParser.parse(it)) }
    }

    @Test fun formattedCoordinatesReadBackIn() {
        val p = LatLon(-33.868812, 151.209312)
        assertEquals(p, CoordinateParser.parse(p.format()))
    }

    @Test fun foldsLongitudesPastTheDateLine() {
        assertEquals(-179.0, LatLon.wrapped(0.0, 181.0).longitude, 1e-9)
        assertEquals(179.0, LatLon.wrapped(0.0, -181.0).longitude, 1e-9)
        assertEquals(180.0, LatLon.wrapped(0.0, 180.0).longitude, 1e-9)
        assertEquals(-97.0, LatLon.wrapped(0.0, 263.0).longitude, 1e-9)
    }

    @Test fun findsCitiesOffline() {
        assertTrue(cities.all.size > 7000)
        assertEquals("Manitoba", cities.search("winnipeg").first().region)
        assertEquals("Canada", cities.search("Quebec").first().country)
        assertEquals("France", cities.search("paris").first().country)
        assertEquals("Ontario", cities.search("london, ont").first().region)
        assertEquals("Asmara", cities.search("asmar").first().name)
        assertTrue(cities.search("x").isEmpty())
        assertTrue(cities.search(",").isEmpty())
        assertTrue(cities.search(", canada").isEmpty())
    }

    @Test fun findsNearestCity() {
        assertEquals("Winnipeg", cities.nearest(LatLon(49.8951, -97.1384))!!.first.name)
        assertNull(cities.nearest(LatLon(-48.88, -123.39))) // Point Nemo, the emptiest spot on Earth
    }

    @Test fun readsSearchAnswers() {
        val places = Geocoder.parseSearch(
            """[{"lat":"49.88","lon":"-97.14","name":"Union Station","display_name":"Union Station, Main Street, Winnipeg"},
                {"lat":"49.9","lon":"-97.1","name":"","display_name":"515, Portage Avenue, Winnipeg"},
                {"lat":"bad","lon":"-97.1","name":"x","display_name":"x"}]"""
        )
        assertEquals(2, places.size)
        assertEquals("Union Station", places[0].name)
        assertEquals("Main Street, Winnipeg", places[0].detail)
        assertEquals("515 Portage Avenue", places[1].name)
        assertNull(Geocoder.parseReverse("""{"error":"Unable to geocode"}"""))
    }

    @Test fun namesUnnamedProfiles() {
        assertEquals("Location 1", nextDefaultName(emptyList()))
        assertEquals("Location 2", nextDefaultName(listOf("Location 1", "Home", "Location 3")))
    }
}
