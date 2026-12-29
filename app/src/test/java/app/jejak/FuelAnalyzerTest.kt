package app.jejak

import app.jejak.data.CarProfile
import app.jejak.data.Expense
import app.jejak.data.FuelAnalyzer
import app.jejak.data.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelAnalyzerTest {

    private fun fill(
        t: Long,
        liters: Double,
        odo: Double = 0.0,
        amount: Long = (liters * 10_000).toLong(),
        cat: String = "Pertalite",
    ) = Expense(
        id = "f$t",
        timeMs = t,
        amountRp = amount,
        category = cat,
        liters = liters,
        odometerKm = odo,
    )

    private fun trip(id: String, start: Long, end: Long, distanceM: Double) =
        Trip(id = id, startedAt = start, endedAt = end, distanceM = distanceM)

    private val profile = CarProfile(
        name = "Mobil harian",
        carType = "Toyota Avanza 1.5 G",
        year = 2022,
        fuelType = "Pertalite",
        transmission = "Manual",
        engineCc = 1500,
        baselineKmPerLiter = 10.0,
        tankCapacityL = 45.0,
    )

    @Test
    fun incompleteProfileAsksForProfileFirst() {
        val a = FuelAnalyzer.analyze(CarProfile(), emptyList(), emptyList())
        assertFalse(a.profileComplete)
        assertEquals(0.0, a.estimatedKmPerLiter, 0.001)
        assertEquals(0, a.confidencePercent)
        assertNotNull(a.note)
    }

    @Test
    fun baselineOnlyUsesManufacturerFigureWithLowConfidence() {
        val a = FuelAnalyzer.analyze(profile, emptyList(), emptyList())
        assertTrue(a.profileComplete)
        assertEquals(10.0, a.estimatedKmPerLiter, 0.001)
        assertEquals(30, a.confidencePercent)
        assertTrue(a.samples.isEmpty())
        assertEquals(450.0, a.estimatedRangeKm, 0.01)
        assertNotNull(a.note)
    }

    @Test
    fun odometerSamplesUpdateEstimateAndGetMoreAccurateOverTime() {
        val t0 = 1_000_000L
        val fills = mutableListOf(fill(t0, 40.0, odo = 10_000.0))
        // Four fill-ups, each exactly 300 km at a true 12 km/L (25 L each).
        for (i in 1..4) {
            fills += fill(t0 + i * 86_400_000L, 25.0, odo = 10_000.0 + i * 300.0)
        }
        val a = FuelAnalyzer.analyze(profile, fills, emptyList())
        assertEquals(4, a.samples.size)
        assertEquals("odometer", a.samples.first().source)
        assertEquals(12.0, a.samples.first().kmPerLiter, 0.001)
        assertEquals(300.0, a.samples.first().distanceKm, 0.001)

        // Weighted mean of baseline (weight 1) and four samples: (10 + 4*12) / 5 = 11.6
        assertEquals(11.6, a.estimatedKmPerLiter, 0.001)
        assertEquals(78, a.confidencePercent)
        assertEquals(1200.0, a.measuredDistanceKm, 0.001)

        // Error against the true consumption shrinks with each new sample.
        val errors = a.samples.map { kotlin.math.abs(it.estimateAfter - 12.0) }
        assertEquals(1.0, errors[0], 0.001)
        for (i in 1 until errors.size) {
            assertTrue("error should decrease: $errors", errors[i] < errors[i - 1])
        }
        assertNull(a.note)
    }

    @Test
    fun usesRecordedTripDistanceWhenOdometerMissing() {
        val t0 = 2_000_000L
        val fills = listOf(
            fill(t0, 35.0),
            fill(t0 + 400_000L, 20.0),
        )
        val trips = listOf(
            trip("a", t0 + 10_000L, t0 + 200_000L, 150_000.0),
            trip("b", t0 + 210_000L, t0 + 390_000L, 90_000.0),
        )
        val a = FuelAnalyzer.analyze(profile, fills, trips)
        assertEquals(1, a.samples.size)
        val s = a.samples.first()
        assertEquals("perjalanan", s.source)
        assertEquals(240.0, s.distanceKm, 0.01)
        assertEquals(12.0, s.kmPerLiter, 0.01)
        // (10 + 12) / 2
        assertEquals(11.0, a.estimatedKmPerLiter, 0.001)
    }

    @Test
    fun lastFillComparesPredictionWithActualLiters() {
        val t0 = 3_000_000L
        val fills = listOf(
            fill(t0, 40.0, odo = 20_000.0),
            fill(t0 + 86_400_000L, 33.0, odo = 20_300.0),
        )
        val a = FuelAnalyzer.analyze(profile, fills, emptyList())
        val last = a.lastSample
        assertNotNull(last)
        // Baseline predicted 300 / 10 = 30 L, the tank actually took 33 L.
        assertEquals(30.0, last!!.predictedLiters, 0.01)
        assertEquals(3.0, a.lastLitersDelta, 0.01)
        // Updated estimate = (10 + 300/33) / 2
        assertEquals((10.0 + 300.0 / 33.0) / 2.0, a.estimatedKmPerLiter, 0.001)
        assertEquals((10.0 + 300.0 / 33.0) / 2.0, last.estimateAfter, 0.001)
    }

    @Test
    fun computesPricePerLiterCostPerKmAndTotals() {
        val t0 = 4_000_000L
        val fills = listOf(
            fill(t0, 20.0, odo = 30_000.0, amount = 200_000),
            fill(t0 + 86_400_000L, 35.0, odo = 30_360.0, amount = 350_000),
        )
        val a = FuelAnalyzer.analyze(profile, fills, emptyList())
        assertEquals(55.0, a.totalLiters, 0.001)
        assertEquals(550_000L, a.totalFuelCostRp)
        assertEquals(10_000L, a.avgPricePerLiterRp)
        // 360 km / 35 L ≈ 10.29 km/L → estimate = (10 + 10.2857) / 2 ≈ 10.143
        // cost per km = 10.000 / 10.143 ≈ 986
        assertEquals(985L, a.costPerKmRp)
        assertEquals(2, a.fillCount)
    }

    @Test
    fun ignoresImplausibleSamplesAndFlazzMirrorExpenses() {
        val t0 = 5_000_000L
        val fills = listOf(
            fill(t0, 40.0, odo = 40_000.0),
            fill(t0 + 60_000L, 40.0, odo = 40_001.0), // 0.025 km/L: sensor/fill mistake, ignored
            Expense(id = "x", timeMs = t0 + 120_000L, amountRp = 15_000, category = "Flazz", fromFlazz = true, liters = 10.0),
        )
        val a = FuelAnalyzer.analyze(profile, fills, emptyList())
        assertTrue(a.samples.isEmpty())
        assertEquals(10.0, a.estimatedKmPerLiter, 0.001)
        assertEquals(80.0, a.totalLiters, 0.001)
    }

    @Test
    fun multiVehicleFillsAreAnalysedPerCarProfile() {
        val carA = profile.copy(id = "car-a", carType = "Avanza", baselineKmPerLiter = 10.0)
        val carB = profile.copy(id = "car-b", carType = "Motor", baselineKmPerLiter = 40.0)
        val t0 = 7_000_000L
        val A1 = fill(t0, 40.0, odo = 10_000.0).copy(vehicleId = "car-a")
        val A2 = fill(t0 + 86_400_000L, 25.0, odo = 10_300.0).copy(vehicleId = "car-a") // 300 km → 12 km/L
        val B1 = fill(t0, 5.0, odo = 500.0).copy(vehicleId = "car-b")
        val B2 = fill(t0 + 86_400_000L, 3.0, odo = 620.0).copy(vehicleId = "car-b") // 120 km → 40 km/L
        val all = listOf(A1, A2, B1, B2)
        val analysisA = FuelAnalyzer.analyze(carA, all, emptyList())
        val analysisB = FuelAnalyzer.analyze(carB, all, emptyList())
        assertEquals(1, analysisA.samples.size)
        assertEquals(12.0, analysisA.samples.first().kmPerLiter, 0.01)
        assertEquals(11.0, analysisA.estimatedKmPerLiter, 0.01)
        assertEquals(65.0, analysisA.totalLiters, 0.01) // 40 + 25 only
        assertEquals(1, analysisB.samples.size)
        assertEquals(40.0, analysisB.samples.first().kmPerLiter, 0.01)
        assertEquals(40.0, analysisB.estimatedKmPerLiter, 0.01)
        assertEquals(8.0, analysisB.totalLiters, 0.01) // 5 + 3 only
    }

    @Test
    fun estimatesLitersAndCostForDistance() {
        val t0 = 6_000_000L
        val fills = listOf(
            fill(t0, 40.0, odo = 50_000.0, amount = 400_000),
            fill(t0 + 86_400_000L, 25.0, odo = 50_300.0, amount = 250_000),
        )
        val a = FuelAnalyzer.analyze(profile, fills, emptyList())
        // estimate = (10 + 12) / 2 = 11 km/L; 110 km → 10 L; price 10.000/L → Rp 100.000
        assertEquals(10.0, FuelAnalyzer.estimateLitersFor(a, 110.0), 0.01)
        assertEquals(100_000L, FuelAnalyzer.estimateCostFor(a, 110.0))
        assertTrue(FuelAnalyzer.estimationError(a, 12.0) < 2.0)
    }
}
