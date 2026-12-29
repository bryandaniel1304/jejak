package app.jejak

import app.jejak.data.LatLon
import app.jejak.data.RouteInfo
import app.jejak.data.RouteStep
import app.jejak.data.TollEngine
import app.jejak.data.TollRateSource
import app.jejak.data.parseGoogleRoute
import app.jejak.data.parseOsrmRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TollTest {

    private fun route(
        distanceM: Double,
        description: String,
        steps: List<RouteStep>,
        usesToll: Boolean = true,
        tollDistanceM: Double = 0.0,
        googleTollRp: Long? = null,
    ) = RouteInfo(
        distanceM = distanceM,
        durationS = 600.0,
        points = listOf(LatLon(-6.20, 106.85), LatLon(-6.23, 106.90), LatLon(-6.24, 106.97)),
        steps = steps,
        description = description,
        usesToll = usesToll,
        tollDistanceM = tollDistanceM,
        googleTollEstimateRp = googleTollRp,
    )

    private fun step(distanceM: Double, instruction: String, road: String = "") =
        RouteStep(instruction = instruction, distanceM = distanceM, road = road)

    @Test
    fun analyzesBecakayuRouteAndTriggersAtExitGate() {
        val r = route(
            distanceM = 23_747.0,
            description = "Jl. Tol Becakayu",
            tollDistanceM = 10_525.0,
            steps = listOf(
                step(1_000.0, "Mulai perjalanan"),
                step(3_147.0, "Ambil jalan ke Jatiwaringin/Pd. Klp./Bekasi\nJalan tol"),
                step(6_548.0, "Teruskan ke Jl. Tol Becakayu\nJalan tol"),
                step(830.0, "Ambil jalan keluar Jakasampurna/Jatibening menuju Kranji\nJalan tol"),
                step(12_222.0, "Lurus di jalan biasa"),
            ),
        )
        val toll = TollEngine.analyze(r, ratePerKmRp = 0L)
        assertTrue(toll.usesToll)
        assertEquals(1, toll.segments.size)
        val seg = toll.segments.single()
        assertEquals("Tol Becakayu", seg.roadName)
        assertEquals(10_525.0, seg.distanceM, 0.01)
        assertEquals(23_000L, seg.rateRp)
        assertEquals(TollRateSource.CATALOG, seg.source)
        assertEquals(1_000.0, seg.startDistanceM, 0.01)
        assertEquals(11_525.0, seg.endDistanceM, 0.01)
        assertEquals(11_465.0, seg.triggerDistanceM, 0.01)
        assertEquals(23_000L, toll.totalRp)

        // Crossing the exit gate charges once; re-reporting the same progress or an already
        // charged key does not charge again.
        val crossed = TollEngine.crossedTolls(toll, 11_000.0, 11_470.0, emptySet(), "trip-1")
        assertEquals(listOf(seg), crossed)
        val key = "trip-1|${seg.paymentKey}"
        assertTrue(TollEngine.crossedTolls(toll, 11_000.0, 11_470.0, setOf(key), "trip-1").isEmpty())
        assertTrue(TollEngine.crossedTolls(toll, 11_470.0, 12_000.0, emptySet(), "trip-1").isEmpty())
        // A different trip pays again.
        assertEquals(1, TollEngine.crossedTolls(toll, 11_000.0, 11_470.0, setOf(key), "trip-2").size)
    }

    @Test
    fun splitsMultipleTollRoadsAndUsesCatalogTiers() {
        val r = route(
            distanceM = 27_000.0,
            description = "Jl. Tol Dalam Kota",
            tollDistanceM = 25_000.0,
            steps = listOf(
                step(10_000.0, "Masuk ke Jl. Tol Dalam Kota"),
                step(1_000.0, "Belok kanan ke jalan biasa"),
                step(15_000.0, "Teruskan ke Jl. Tol Jagorawi"),
                step(1_000.0, "Tiba di tujuan"),
            ),
        )
        val toll = TollEngine.analyze(r, 0L)
        assertEquals(2, toll.segments.size)
        assertEquals("Tol Dalam Kota", toll.segments[0].roadName)
        assertEquals(11_000L, toll.segments[0].rateRp)
        assertEquals("Tol Jagorawi", toll.segments[1].roadName)
        assertEquals(7_500L, toll.segments[1].rateRp)
        assertEquals(18_500L, toll.totalRp)
        assertFalse(toll.hasEstimate)
    }

    @Test
    fun specificCatalogRuleWinsOverBroadKeyword() {
        val r = route(
            distanceM = 50_000.0,
            description = "Jl. Tol Cikampek-Palimanan",
            tollDistanceM = 50_000.0,
            steps = listOf(step(50_000.0, "Teruskan ke Jl. Tol Cikampek-Palimanan")),
        )
        val toll = TollEngine.analyze(r, 0L)
        val seg = toll.segments.single()
        assertEquals("Tol Cikampek-Palimanan", seg.roadName)
        assertEquals(72_000L, seg.rateRp)
    }

    @Test
    fun fallsBackToProfileRateThenDefaultEstimate() {
        val r = route(
            distanceM = 5_000.0,
            description = "Jl. Tol Misterius",
            tollDistanceM = 5_000.0,
            steps = listOf(step(5_000.0, "Teruskan ke Jl. Tol Misterius")),
        )
        val profile = TollEngine.analyze(r, 1_200L)
        assertEquals(6_000L, profile.segments.single().rateRp)
        assertEquals(TollRateSource.PROFILE, profile.segments.single().source)
        assertTrue(profile.hasEstimate)

        val fallback = TollEngine.analyze(r, 0L)
        assertEquals(5_000L, fallback.segments.single().rateRp)
        assertEquals(TollRateSource.ESTIMATE, fallback.segments.single().source)
    }

    @Test
    fun googleTollEstimateIsAllocatedAcrossSegments() {
        val r = route(
            distanceM = 20_000.0,
            description = "Jl. Tol Dalam Kota",
            tollDistanceM = 20_000.0,
            googleTollRp = 15_000L,
            steps = listOf(
                step(10_000.0, "Masuk ke Jl. Tol Dalam Kota"),
                step(10_000.0, "Teruskan ke Jl. Tol Jagorawi"),
            ),
        )
        val toll = TollEngine.analyze(r, 0L)
        assertEquals(2, toll.segments.size)
        assertEquals(15_000L, toll.totalRp)
        assertTrue(toll.segments.all { it.source == TollRateSource.GOOGLE })
    }

    @Test
    fun paidTollSectionsStayPaidEvenIfProgressSnapsBack() {
        val r = route(
            distanceM = 20_000.0,
            description = "Jl. Tol Dalam Kota",
            tollDistanceM = 20_000.0,
            steps = listOf(
                step(10_000.0, "Masuk ke Jl. Tol Dalam Kota"),
                step(10_000.0, "Teruskan ke Jl. Tol Jagorawi"),
            ),
        )
        val toll = TollEngine.analyze(r, 0L)
        val paid = setOf(toll.segments[0].paymentKey)
        assertEquals(1, toll.remainingSegments(0.0, paid).size)
        assertEquals(toll.segments[1].rateRp, toll.remainingTotalRp(0.0, paid))
        assertEquals(0, toll.remainingSegments(20_000.0, paid).size)
    }

    @Test
    fun noTollRouteProducesNoSegments() {
        val r = route(
            distanceM = 3_000.0,
            description = "Jl. I Gusti Ngurah Rai",
            usesToll = false,
            steps = listOf(step(3_000.0, "Lurus di Jl. I Gusti Ngurah Rai")),
        )
        val toll = TollEngine.analyze(r, 1_000L)
        assertFalse(toll.usesToll)
        assertEquals(0L, toll.totalRp)
    }

    @Test
    fun parsesGoogleTollInfoEstimateInIdr() {
        val json = """
            {
              "routes": [
                {
                  "distanceMeters": 10000,
                  "duration": "600s",
                  "description": "Jl. Tol Dalam Kota",
                  "polyline": {"encodedPolyline": "_p~iF~ps|U_ulLnnqC_mqNvxq`@"},
                  "travelAdvisory": {
                    "tollInfo": {
                      "estimatedPrice": {"currencyCode": "IDR", "units": "15000", "nanos": 0}
                    }
                  },
                  "legs": [
                    {"steps": [
                      {"distanceMeters": 10000, "navigationInstruction": {"maneuver": "STRAIGHT", "instructions": "Teruskan ke Jl. Tol Dalam Kota"}}
                    ]}
                  ]
                }
              ]
            }
        """.trimIndent()
        val parsed = parseGoogleRoute(json)
        assertNotNull(parsed)
        assertEquals(15_000L, parsed!!.googleTollEstimateRp)
        assertEquals(15_000L, TollEngine.analyze(parsed, 0L).totalRp)
    }

    @Test
    fun osrmFallbackAlsoDetectsTollRoad() {
        val json = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 5000,
                  "duration": 300,
                  "geometry": {"type": "LineString", "coordinates": [[106.85, -6.20], [106.90, -6.23]]},
                  "legs": [
                    {"steps": [
                      {"distance": 5000, "duration": 300, "name": "Jalan Tol Jakarta-Cikampek",
                       "maneuver": {"type": "continue", "modifier": "straight"},
                       "geometry": {"type": "LineString", "coordinates": [[106.85, -6.20], [106.90, -6.23]]}}
                    ]}
                  ]
                }
              ]
            }
        """.trimIndent()
        val parsed = parseOsrmRoute(json)
        assertNotNull(parsed)
        assertTrue(parsed!!.usesToll)
        assertEquals(5000.0, parsed.tollDistanceM, 0.01)
        val toll = TollEngine.analyze(parsed, 0L)
        assertEquals("Tol Jakarta-Cikampek", toll.segments.single().roadName)
        assertEquals(12_000L, toll.segments.single().rateRp)
    }
}
