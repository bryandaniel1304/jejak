package app.jejak

import app.jejak.data.decodePolyline
import app.jejak.data.estimateTollCostRp
import app.jejak.data.parseGoogleGeocodeReverse
import app.jejak.data.parseGooglePlaces
import app.jejak.data.parseGoogleRoute
import app.jejak.data.parseGoogleRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleMapsParsingTest {

    @Test
    fun decodesGoogleEncodedPolyline() {
        val pts = decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        assertEquals(3, pts.size)
        assertEquals(38.5, pts[0].lat, 1e-5)
        assertEquals(-120.2, pts[0].lon, 1e-5)
        assertEquals(40.7, pts[1].lat, 1e-5)
        assertEquals(-120.95, pts[1].lon, 1e-5)
        assertEquals(43.252, pts[2].lat, 1e-5)
        assertEquals(-126.453, pts[2].lon, 1e-5)
    }

    @Test
    fun parsesPlacesNewSearchResults() {
        val json = """
            {
              "places": [
                {
                  "formattedAddress": "Merdeka Square, Jalan Lapangan Monas, Gambir, Kota Jakarta Pusat, Indonesia",
                  "shortFormattedAddress": "Gambir, Kota Jakarta Pusat",
                  "location": {"latitude": -6.1753083, "longitude": 106.8271106},
                  "displayName": {"text": "Monumen Nasional", "languageCode": "id"}
                }
              ]
            }
        """.trimIndent()
        val places = parseGooglePlaces(json)
        assertEquals(1, places.size)
        assertEquals("Monumen Nasional", places[0].name)
        assertEquals("Gambir, Kota Jakarta Pusat", places[0].detail)
        assertEquals(-6.1753083, places[0].lat, 1e-6)
        assertEquals(106.8271106, places[0].lon, 1e-6)
    }

    @Test
    fun parsesGoogleReverseGeocode() {
        val json = """
            {
              "status": "OK",
              "results": [
                {
                  "formatted_address": "Jl. Tugu Monas No.1, Gambir, Kota Jakarta Pusat, Indonesia",
                  "address_components": [
                    {"long_name": "1", "short_name": "1", "types": ["street_number"]},
                    {"long_name": "Jalan Tugu Monas", "short_name": "Jl. Tugu Monas", "types": ["route"]},
                    {"long_name": "Gambir", "short_name": "Gambir", "types": ["administrative_area_level_4", "political"]},
                    {"long_name": "Kota Jakarta Pusat", "short_name": "Jakarta Pusat", "types": ["administrative_area_level_2", "political"]}
                  ]
                }
              ]
            }
        """.trimIndent()
        assertEquals("Jalan Tugu Monas, Gambir, Kota Jakarta Pusat", parseGoogleGeocodeReverse(json))
        assertNull(parseGoogleGeocodeReverse("""{"status":"ZERO_RESULTS","results":[]}"""))
    }

    @Test
    fun parsesGoogleRouteWithStepsAndSyntheticArrival() {
        val json = """
            {
              "routes": [
                {
                  "distanceMeters": 520,
                  "duration": "120s",
                  "polyline": {"encodedPolyline": "_p~iF~ps|U_ulLnnqC_mqNvxq`@"},
                  "legs": [
                    {
                      "steps": [
                        {
                          "distanceMeters": 120,
                          "staticDuration": "30s",
                          "navigationInstruction": {"maneuver": "DEPART", "instructions": "Ambil arah utara"},
                          "polyline": {"encodedPolyline": "_p~iF~ps|U_ulLnnqC"}
                        },
                        {
                          "distanceMeters": 400,
                          "staticDuration": "90s",
                          "navigationInstruction": {"maneuver": "TURN_LEFT", "instructions": "Belok kiri ke Jalan Medan Merdeka Timur"},
                          "polyline": {"encodedPolyline": "_ulLnnqC_mqNvxq`@"}
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val route = parseGoogleRoute(json)
        assertNotNull(route)
        assertEquals(520.0, route!!.distanceM, 0.01)
        assertEquals(120.0, route.durationS, 0.01)
        assertEquals(3, route.points.size)
        // Google ends with the final turn; Jejak appends a synthetic arrival step.
        assertEquals(3, route.steps.size)
        assertEquals("depart", route.steps[0].type)
        assertEquals("turn", route.steps[1].type)
        assertEquals("left", route.steps[1].modifier)
        assertEquals("Belok kiri ke Jalan Medan Merdeka Timur", route.steps[1].instruction)
        assertEquals("arrive", route.steps[2].type)
        assertEquals("Tiba di tujuan", route.steps[2].instruction)
        assertTrue(route.steps[1].points.size >= 2)
    }

    @Test
    fun detectsTollRoadFromGoogleInstructionsAndEstimatesCost() {
        val json = """
            {
              "routes": [
                {
                  "distanceMeters": 31808,
                  "duration": "2849s",
                  "description": "Jl. Tol Dalam Kota",
                  "polyline": {"encodedPolyline": "_p~iF~ps|U_ulLnnqC_mqNvxq`@"},
                  "legs": [
                    {
                      "steps": [
                        {"distanceMeters": 9000, "navigationInstruction": {"maneuver": "TURN_RIGHT", "instructions": "Belok kanan\nJalan tol"}},
                        {"distanceMeters": 21925, "navigationInstruction": {"maneuver": "STRAIGHT", "instructions": "Teruskan ke Jl. Tol Dalam Kota\nJalan tol"}},
                        {"distanceMeters": 883, "navigationInstruction": {"maneuver": "STRAIGHT", "instructions": "Lurus di Jalan biasa"}}
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val route = parseGoogleRoutes(json).single()
        assertTrue(route.usesToll)
        assertEquals("Jl. Tol Dalam Kota", route.description)
        assertEquals(30925.0, route.tollDistanceM, 0.01)
        assertEquals(30925L, estimateTollCostRp(route.tollDistanceM, 1000L))
        assertEquals(37110L, estimateTollCostRp(route.tollDistanceM, 1200L))
        assertNull(estimateTollCostRp(route.tollDistanceM, 0L))
    }

    @Test
    fun parsesMultipleRoutesForAlternatives() {
        val json = """
            {
              "routes": [
                {"distanceMeters": 520, "duration": "120s", "polyline": {"encodedPolyline": "_p~iF~ps|U_ulLnnqC_mqNvxq`@"}, "routeLabels": ["DEFAULT_ROUTE"], "legs": []},
                {"distanceMeters": 610, "duration": "150s", "polyline": {"encodedPolyline": "_p~iF~ps|U_ulLnnqC_mqNvxq`@"}, "routeLabels": ["ALTERNATE_ROUTE"], "legs": []}
              ]
            }
        """.trimIndent()
        val routes = parseGoogleRoutes(json)
        assertEquals(2, routes.size)
        assertEquals(520.0, routes[0].distanceM, 0.01)
        assertEquals(610.0, routes[1].distanceM, 0.01)
        assertEquals(150.0, routes[1].durationS, 0.01)
        assertEquals("Tiba di tujuan", routes[1].steps.last().instruction)
        assertFalse(routes[0].usesToll)
        assertEquals(0.0, routes[0].tollDistanceM, 0.01)
    }

    @Test
    fun rejectsEmptyGoogleRoutes() {
        assertNull(parseGoogleRoute("""{"routes":[]}"""))
        assertNull(parseGoogleRoute("not json"))
    }
}
