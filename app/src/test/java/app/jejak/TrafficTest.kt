package app.jejak

import app.jejak.data.LatLon
import app.jejak.data.Traffic
import app.jejak.data.TrafficInterval
import app.jejak.data.parseGoogleRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrafficTest {
    private val pts = (0..5).map { LatLon(-6.0 + it * 0.001, 106.8) }

    @Test
    fun splitsRouteIntoNormalSlowAndJamRuns() {
        val intervals = listOf(
            TrafficInterval(0, 2, Traffic.NORMAL),
            TrafficInterval(2, 4, Traffic.JAM),
            TrafficInterval(4, 5, Traffic.SLOW),
        )
        val segs = Traffic.segments(pts, intervals)
        assertEquals(3, segs.size)
        assertEquals(Traffic.NORMAL, segs[0].speed)
        assertEquals(Traffic.JAM, segs[1].speed)
        assertEquals(Traffic.SLOW, segs[2].speed)
        assertEquals(pts[2], segs[0].points.last())
        assertEquals(pts[2], segs[1].points.first())
        assertEquals(pts[4], segs[1].points.last())
        assertEquals(pts[5], segs[2].points.last())
    }

    @Test
    fun traveledPartIsTrimmedAndStartsFromSnappedPosition() {
        val intervals = listOf(TrafficInterval(0, 5, Traffic.JAM))
        // Total ≈ 556 m; car already 300 m ahead, snapped near 0.0027°
        val snap = LatLon(-5.9973, 106.8)
        val segs = Traffic.segments(pts, intervals, traveledM = 300.0, snapped = snap)
        assertEquals(1, segs.size)
        assertEquals(snap, segs[0].points.first())
        assertEquals(pts.last(), segs[0].points.last())
    }

    @Test
    fun parsesGoogleSpeedReadingIntervals() {
        val json = """
            {"routes":[{"distanceMeters":500,"duration":"60s","polyline":{"encodedPolyline":"_p~iF~ps|U_ulLnnqC_mqNvxq`@"},
              "travelAdvisory":{"speedReadingIntervals":[
                {"startPolylinePointIndex":0,"endPolylinePointIndex":1,"speed":"NORMAL"},
                {"startPolylinePointIndex":1,"endPolylinePointIndex":3,"speed":"TRAFFIC_JAM"}
              ]},"legs":[]}]}
        """.trimIndent()
        val route = parseGoogleRoutes(json).single()
        assertEquals(2, route.traffic.size)
        assertEquals(1, route.traffic[1].startIndex)
        assertEquals(3, route.traffic[1].endIndex)
        assertEquals("TRAFFIC_JAM", route.traffic[1].speed)
        assertTrue(route.traffic.isNotEmpty())
    }
}
