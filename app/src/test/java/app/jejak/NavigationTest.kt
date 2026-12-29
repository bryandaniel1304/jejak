package app.jejak

import app.jejak.data.LatLon
import app.jejak.data.NavigationEngine
import app.jejak.data.RouteInfo
import app.jejak.data.RouteStep
import app.jejak.data.haversineM
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationTest {

    // Straight road north: 0.00 → 0.01° latitude (~1112 m) in 10 segments.
    private val points: List<LatLon> = (0..10).map { LatLon(it * 0.001, 106.8) }
    private val totalM = haversineM(points.first(), points.last())

    private fun route() = RouteInfo(
        distanceM = totalM,
        durationS = 600.0, // 10 minutes
        points = points,
        steps = listOf(
            RouteStep("Mulai dari Jalan A", 300.0, type = "depart", modifier = "", road = "Jalan A"),
            RouteStep("Belok kanan ke Jalan B", 500.0, type = "turn", modifier = "right", road = "Jalan B"),
            RouteStep("Belok kiri ke Jalan C", 300.0, type = "turn", modifier = "left", road = "Jalan C"),
            RouteStep("Tiba di tujuan", 0.0, type = "arrive", modifier = "", road = ""),
        ),
    )

    @Test
    fun atStartShowsFirstUpcomingTurn() {
        val p = NavigationEngine.evaluate(route(), LatLon(0.0, 106.8))!!
        assertFalse(p.offRoute)
        assertFalse(p.arrived)
        assertEquals(0.0, p.traveledM, 1.0)
        assertEquals(totalM, p.remainingM, 2.0)
        assertEquals("Belok kanan ke Jalan B", p.nextInstruction)
        // Step 0 is 300/1100 of the route.
        assertEquals(totalM * 300.0 / 1100.0, p.nextDistanceM, 2.0)
        assertEquals("turn", p.nextType)
        assertEquals("right", p.nextModifier)
        assertEquals(0.0, p.bearingDeg, 1.0)
        assertEquals(600.0, p.remainingS, 1.0)
    }

    @Test
    fun midwayAdvancesToSecondTurn() {
        // ~300 m north: finished the first step, now on step 1.
        val mid = LatLon(totalM * 300.0 / 1100.0 / 111_195.0, 106.8)
        val p = NavigationEngine.evaluate(route(), mid)!!
        assertEquals(1, p.currentStepIndex)
        assertEquals("Belok kiri ke Jalan C", p.nextInstruction)
        assertEquals("left", p.nextModifier)
        val expectedNext = totalM * 800.0 / 1100.0 - p.traveledM
        assertEquals(expectedNext, p.nextDistanceM, 8.0)
        // 800/1100 of the route is still ahead → ~436 s of the original 600 s.
        assertTrue("remainingS was ${p.remainingS}", p.remainingS in 425.0..445.0)
    }

    @Test
    fun destinationTriggersArrival() {
        val p = NavigationEngine.evaluate(route(), LatLon(0.01, 106.8))!!
        assertTrue(p.arrived)
        assertFalse(p.offRoute)
        assertEquals(0.0, p.remainingM, 1.0)
        assertEquals("Tiba di tujuan", p.nextInstruction)
        assertEquals("arrive", p.nextType)
    }

    @Test
    fun farFromRouteIsOffRoute() {
        val p = NavigationEngine.evaluate(route(), LatLon(0.004, 106.9))!!
        assertTrue(p.offRoute)
        assertFalse(p.arrived)
    }

    @Test
    fun beingNearRouteEndDoesNotCountAsArrivedWhenOffRoute() {
        // At the route's latitude band but 400 m east: not on the route, not arrived.
        val p = NavigationEngine.evaluate(route(), LatLon(0.0095, 106.804))!!
        assertTrue(p.offRoute)
        assertFalse(p.arrived)
    }

    @Test
    fun withinThirtyMetersOfDestinationPinIsArrival() {
        val p = NavigationEngine.evaluate(route(), LatLon(0.00985, 106.8))!!
        assertTrue(p.arrived)
        assertEquals("Tiba di tujuan", p.nextInstruction)
    }

    @Test
    fun coarseAccuracyWidensOffRouteThreshold() {
        val slightlyOff = LatLon(0.005, 106.8 + 0.0007) // ~78 m east of the road
        val precise = NavigationEngine.evaluate(route(), slightlyOff, accuracyM = 5f)!!
        val coarse = NavigationEngine.evaluate(route(), slightlyOff, accuracyM = 100f)!!
        assertTrue(precise.offRoute)
        assertFalse(coarse.offRoute)
    }

    @Test
    fun previousProgressWindowStillSnapsToCorrectPlace() {
        val atStart = LatLon(0.0, 106.8)
        val withWindow = NavigationEngine.evaluate(route(), atStart, previousTraveledM = 600.0)!!
        assertEquals(0.0, withWindow.traveledM, 1.0)
        val offWindow = NavigationEngine.evaluate(route(), LatLon(0.008, 106.8), previousTraveledM = 600.0)!!
        assertEquals(totalM * 800.0 / 1000.0, offWindow.traveledM, 40.0)
        assertNotNull(offWindow.snapped)
    }

    @Test
    fun remainingAndTraveledSlicesCoverWholeRoute() {
        val fix = LatLon(0.005, 106.8)
        val p = NavigationEngine.evaluate(route(), fix)!!
        val remaining = NavigationEngine.remainingPoints(points, p.traveledM, p.snapped)
        val traveled = NavigationEngine.traveledPoints(points, p.traveledM, p.snapped)
        assertTrue(remaining.size >= 2)
        assertTrue(traveled.size >= 2)
        assertEquals(points.last(), remaining.last())
        assertEquals(points.first(), traveled.first())
        assertEquals(p.snapped, remaining.first())
        assertEquals(p.snapped, traveled.last())
    }

    @Test
    fun routeWithoutStepDistancesStillGivesGuidance() {
        val bare = RouteInfo(totalM, 600.0, points, listOf(RouteStep("Ikuti jalan", 0.0)))
        val p = NavigationEngine.evaluate(bare, LatLon(0.005, 106.8))!!
        assertEquals("Ikuti jalan", p.nextInstruction)
        assertTrue(p.nextDistanceM > 0.0)
    }

    // Divided road with a U-turn ("putar balik"): 500 m north on the west carriageway, turn,
    // then 500 m back south on the east carriageway, 16 m apart.
    private val uTurnPoints: List<LatLon> =
        (0..10).map { LatLon(it * 0.00045, 106.8) } + (10 downTo 0).map { LatLon(it * 0.00045, 106.80015) }

    private fun uTurnRoute() = RouteInfo(
        distanceM = 1_016.0,
        durationS = 120.0,
        points = uTurnPoints,
        steps = listOf(
            RouteStep("Mulai dari Jalan A", 500.0, type = "depart", modifier = "", road = "Jalan A"),
            RouteStep("Putar balik", 516.0, type = "turn", modifier = "uturn", road = "Jalan A"),
            RouteStep("Tiba di tujuan", 0.0, type = "arrive", modifier = "", road = ""),
        ),
    )

    @Test
    fun gpsDriftTowardTheOtherCarriagewayDoesNotSkipTheUTurn() {
        // 300 m north, drifted 10 m east: nearer the return carriageway (6 m) than ours (10 m).
        val drifted = LatLon(0.0027, 106.8 + 10.0 / 110_400.0)
        val noHistory = NavigationEngine.evaluate(uTurnRoute(), drifted)!!
        assertTrue("nearest is the far side: ${noHistory.traveledM}", noHistory.traveledM > 600.0)
        val p = NavigationEngine.evaluate(uTurnRoute(), drifted, previousTraveledM = 290.0)!!
        assertEquals(300.0, p.traveledM, 15.0)
        assertEquals("Putar balik", p.nextInstruction)
        assertFalse(p.offRoute)
    }

    @Test
    fun afterTheUTurnDriftDoesNotSnapBackToTheOutboundSide() {
        // Back on the east side at 300 m north (≈ 716 m along the route), drifted 10 m west.
        val drifted = LatLon(0.0027, 106.80015 - 10.0 / 110_400.0)
        val p = NavigationEngine.evaluate(uTurnRoute(), drifted, previousTraveledM = 705.0)!!
        assertEquals(716.0, p.traveledM, 20.0)
    }

    @Test
    fun longGpsGapStillFindsTheCarFurtherAlong() {
        val p = NavigationEngine.evaluate(route(), LatLon(0.009, 106.8), previousTraveledM = 50.0)!!
        assertEquals(totalM * 0.9, p.traveledM, 10.0)
        assertFalse(p.offRoute)
    }

    @Test
    fun carIsDrawnOnTheRoadOnlyWhileFollowingIt() {
        val near = LatLon(0.005, 106.8 + 12.0 / 110_400.0)
        val onRoute = NavigationEngine.evaluate(route(), near)!!
        assertEquals(onRoute.snapped, NavigationEngine.displayPosition(onRoute, near))
        val far = LatLon(0.005, 106.8 + 300.0 / 110_400.0)
        val offRoute = NavigationEngine.evaluate(route(), far)!!
        assertTrue(offRoute.offRoute)
        assertEquals(far, NavigationEngine.displayPosition(offRoute, far))
    }

    @Test
    fun wrongProgressNeverHoldsTheCarOffRoute() {
        // A coarse fix once moved progress 600 m too far ahead; a precise fix on the road behind
        // it must still count as on route (it used to be locked "off route" for minutes).
        val onRoad = LatLon(0.0027, 106.8)
        val p = NavigationEngine.evaluate(route(), onRoad, previousTraveledM = 900.0)!!
        assertFalse(p.offRoute)
        assertEquals(300.0, p.traveledM, 5.0)
    }
}

