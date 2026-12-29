package app.jejak

import app.jejak.data.parseNominatimReverse
import app.jejak.data.parseNominatimSearch
import app.jejak.data.parseOsrmRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteParsingTest {

    @Test
    fun parsesNominatimSearchResults() {
        val json = """
            [
              {
                "lat": "-6.1754024",
                "lon": "106.8271692",
                "name": "Monumen Nasional",
                "display_name": "Monumen Nasional, Jalan Medan Merdeka Utara, Gambir, Jakarta Pusat, Indonesia"
              },
              {
                "lat": "-6.2",
                "lon": "106.8",
                "display_name": "Stasiun Gambir, Jalan Medan Merdeka Timur, Gambir, Jakarta Pusat, Indonesia"
              }
            ]
        """.trimIndent()
        val results = parseNominatimSearch(json)
        assertEquals(2, results.size)
        assertEquals("Monumen Nasional", results[0].name)
        assertEquals(-6.1754024, results[0].lat, 0.0000001)
        assertEquals("Stasiun Gambir", results[1].name)
        assertTrue(results[0].detail.contains("Gambir"))
    }

    @Test
    fun parsesReverseGeocodeAddress() {
        val json = """
            {
              "display_name": "RW 02, Gambir, Jakarta Pusat, Indonesia",
              "address": {
                "road": "Jalan Medan Merdeka Utara",
                "neighbourhood": "Gambir",
                "city": "Jakarta Pusat"
              }
            }
        """.trimIndent()
        assertEquals("Jalan Medan Merdeka Utara, Gambir, Jakarta Pusat", parseNominatimReverse(json))
    }

    @Test
    fun reverseWithoutAddressFallsBackToDisplayName() {
        val json = """{"display_name":"Taman Suropati, Menteng, Jakarta, Indonesia"}"""
        assertEquals("Taman Suropati, Menteng", parseNominatimReverse(json))
    }

    @Test
    fun parsesOsrmRoute() {
        val json = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 1250.4,
                  "duration": 240.0,
                  "geometry": {
                    "type": "LineString",
                    "coordinates": [[106.8272, -6.1754], [106.8300, -6.1760], [106.8320, -6.1770]]
                  },
                  "legs": [
                    {
                      "steps": [
                        {"distance": 100.0, "name": "Jalan Medan Merdeka", "maneuver": {"type": "depart", "modifier": "straight"}},
                        {"distance": 1150.4, "duration": 180.0, "name": "Jalan Merdeka", "maneuver": {"type": "turn", "modifier": "right"}, "geometry": {"type": "LineString", "coordinates": [[106.8272, -6.1754], [106.8300, -6.1760]]}},
                        {"distance": 0.0, "name": "", "maneuver": {"type": "arrive"}}
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val route = parseOsrmRoute(json)
        assertNotNull(route)
        assertEquals(1250.4, route!!.distanceM, 0.01)
        assertEquals(3, route.points.size)
        assertEquals(-6.1754, route.points.first().lat, 0.00001)
        assertEquals(106.8272, route.points.first().lon, 0.00001)
        assertEquals(3, route.steps.size)
        assertEquals("Mulai dari Jalan Medan Merdeka", route.steps[0].instruction)
        assertEquals("Belok kanan ke Jalan Merdeka", route.steps[1].instruction)
        assertEquals("Tiba di tujuan", route.steps[2].instruction)
        assertEquals("turn", route.steps[1].type)
        assertEquals("right", route.steps[1].modifier)
        assertEquals("Jalan Merdeka", route.steps[1].road)
        assertEquals(180.0, route.steps[1].durationS, 0.001)
        assertEquals(2, route.steps[1].points.size)
        assertEquals(-6.1760, route.steps[1].points[1].lat, 0.00001)
    }

    @Test
    fun rejectsBadOsrmResponse() {
        assertNull(parseOsrmRoute("""{"code":"NoRoute","routes":[]}"""))
        assertNull(parseOsrmRoute("not json"))
    }
}
