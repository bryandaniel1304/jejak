package app.jejak

import app.jejak.data.CHARGE_TYPES
import app.jejak.data.CarProfile
import app.jejak.data.DEFAULT_CAR_ID
import app.jejak.data.Expense
import app.jejak.data.FuelAnalyzer
import app.jejak.data.POWERTRAIN_ELECTRIC
import app.jejak.data.ReportGenerator
import app.jejak.data.Trip
import app.jejak.data.owns
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ElectricCarTest {

    private val day = 86_400_000L
    private val t0 = 1_766_000_000_000L

    private val ev = CarProfile(
        id = "car-ev",
        name = "Mobil listrik",
        carType = "Contoh EV 60 kWh",
        powertrain = POWERTRAIN_ELECTRIC,
        batteryKwh = 60.0,
        baselineKmPerKwh = 6.0,
    )

    private val petrol = CarProfile(
        id = DEFAULT_CAR_ID,
        carType = "Contoh MPV",
        baselineKmPerLiter = 12.0,
        tankCapacityL = 45.0,
    )

    private fun charge(t: Long, kwh: Double, amount: Long, odo: Double = 0.0, start: Int = -1, end: Int = -1) = Expense(
        id = "c$t",
        timeMs = t,
        amountRp = amount,
        category = CHARGE_TYPES.first(),
        kwh = kwh,
        odometerKm = odo,
        vehicleId = ev.id,
        batteryStartPct = start,
        batteryEndPct = end,
    )

    @Test
    fun electricProfileIsCompleteWithKmPerKwhOnly() {
        assertTrue(ev.isElectric)
        assertTrue(ev.isComplete)
        assertFalse(ev.copy(baselineKmPerKwh = 0.0).isComplete)
        // A petrol profile still needs km/L.
        assertTrue(petrol.isComplete)
        assertFalse(petrol.isElectric)
    }

    @Test
    fun oldJsonStillParsesAsPetrolCarAndPlainFill() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val p = json.decodeFromString(CarProfile.serializer(), """{"carType":"Mobil lama","baselineKmPerLiter":15.0}""")
        assertFalse(p.isElectric)
        assertTrue(p.isComplete)
        val e = json.decodeFromString(Expense.serializer(), """{"id":"x","timeMs":1,"amountRp":100000,"category":"Pertalite","liters":10.0}""")
        assertFalse(e.isCharge)
        assertEquals(-1, e.batteryEndPct)
        val trip = json.decodeFromString(Trip.serializer(), """{"id":"t","startedAt":1}""")
        assertEquals("", trip.vehicleId)
    }

    @Test
    fun kwhChargesGiveKmPerKwhFromOdometer() {
        val a = FuelAnalyzer.analyze(
            ev,
            listOf(
                charge(t0, 40.0, 100_000L, odo = 1_000.0),
                charge(t0 + day, 30.0, 75_000L, odo = 1_210.0), // 210 km / 30 kWh = 7 km/kWh
            ),
            emptyList(),
        )
        assertTrue(a.electric)
        assertEquals(1, a.samples.size)
        assertEquals(7.0, a.samples.first().kmPerLiter, 0.01)
        assertEquals(6.5, a.estimatedKmPerLiter, 0.01) // baseline 6 and one sample 7
        assertEquals(2_500L, a.avgPricePerLiterRp) // Rp/kWh
        assertEquals(60.0 * 6.5, a.estimatedRangeKm, 0.1)
        assertEquals("6,5 km/kWh", FuelAnalyzer.formatRate(a, a.estimatedKmPerLiter))
        assertEquals("70 kWh", FuelAnalyzer.formatAmount(a, a.totalLiters))
    }

    @Test
    fun batteryPercentDropGivesEnergyUsedWithoutKwh() {
        // Charged to 80 %, drove 180 km of this car's own trips, back at 30 %: 50 % of 60 kWh = 30 kWh.
        val trips = listOf(
            Trip(id = "a", startedAt = t0 + 1_000, endedAt = t0 + 2_000, distanceM = 180_000.0, vehicleId = ev.id),
            // Petrol car trip in the same window must not count for the EV.
            Trip(id = "b", startedAt = t0 + 3_000, endedAt = t0 + 4_000, distanceM = 500_000.0, vehicleId = ""),
        )
        val a = FuelAnalyzer.analyze(
            ev,
            listOf(
                charge(t0, 0.0, 90_000L, start = 20, end = 80),
                charge(t0 + day, 0.0, 70_000L, start = 30, end = 80),
            ),
            trips,
        )
        assertEquals(1, a.samples.size)
        val s = a.samples.first()
        assertEquals("perjalanan", s.source)
        assertEquals(180.0, s.distanceKm, 0.01)
        assertEquals(30.0, s.liters, 0.01)
        assertEquals(6.0, s.kmPerLiter, 0.01)
    }

    @Test
    fun petrolAndElectricLedgersStaySeparate() {
        val fills = listOf(
            Expense(id = "p1", timeMs = t0, amountRp = 400_000L, category = "Pertalite", liters = 40.0, odometerKm = 10_000.0),
            Expense(id = "p2", timeMs = t0 + day, amountRp = 250_000L, category = "Pertalite", liters = 25.0, odometerKm = 10_300.0),
        )
        val charges = listOf(
            charge(t0, 40.0, 100_000L, odo = 1_000.0),
            charge(t0 + day, 30.0, 75_000L, odo = 1_210.0),
        )
        val petrolA = FuelAnalyzer.analyze(petrol, fills + charges, emptyList())
        val evA = FuelAnalyzer.analyze(ev, fills + charges, emptyList())
        assertFalse(petrolA.electric)
        assertEquals(2, petrolA.fillCount)
        assertEquals(12.0, petrolA.samples.single().kmPerLiter, 0.01)
        assertEquals(2, evA.fillCount)
        assertEquals(7.0, evA.samples.single().kmPerLiter, 0.01)
        assertTrue(petrol.owns(""))
        assertFalse(ev.owns(""))
    }

    @Test
    fun implausibleEvRateIsIgnored() {
        val a = FuelAnalyzer.analyze(
            ev,
            listOf(
                charge(t0, 40.0, 100_000L, odo = 1_000.0),
                charge(t0 + day, 2.0, 5_000L, odo = 1_300.0), // 150 km/kWh: impossible
            ),
            emptyList(),
        )
        assertTrue(a.samples.isEmpty())
        assertEquals(6.0, a.estimatedKmPerLiter, 0.01)
        assertNotNull(a.note)
    }

    @Test
    fun reportSplitsFuelAndChargingCosts() {
        val now = System.currentTimeMillis()
        val bundle = app.jejak.data.BackupBundle(
            profile = ev,
            expenses = listOf(
                Expense(id = "p1", timeMs = now - day, amountRp = 300_000L, category = "Pertalite", liters = 30.0),
                charge(now - day + 1_000, 40.0, 100_000L),
            ),
        )
        val r = ReportGenerator.weekly(bundle, now)
        assertEquals(300_000L, r.current.fuelCostRp)
        assertEquals(1, r.current.fuelFills)
        assertEquals(100_000L, r.current.chargeCostRp)
        assertEquals(40.0, r.current.chargeKwh, 0.01)
        assertEquals(400_000L, r.current.energyCostRp)
        assertTrue(r.current.electric)
        assertTrue(r.insights.any { it.startsWith("Listrik Rp") })
    }
}
