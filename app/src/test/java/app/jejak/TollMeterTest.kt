package app.jejak

import app.jejak.data.LatLon
import app.jejak.data.RouteInfo
import app.jejak.data.TollCharge
import app.jejak.data.TollEngine
import app.jejak.data.TollFareBook
import app.jejak.data.TollLedger
import app.jejak.data.TollMeter
import app.jejak.data.TollNetwork
import app.jejak.data.TollPlaza
import app.jejak.data.TollRateSource
import app.jejak.data.TollRoutePricer
import app.jejak.data.TollTap
import app.jejak.data.TrackPoint
import app.jejak.data.Trip
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

class TollMeterTest {

    private fun plaza(id: Long): TollPlaza = TollNetwork.plazas.single { it.id == id }

    // Karawaci eastbound entry ramp (Jakarta–Tangerang, open road, heading 86°).
    private val karawaciEntry get() = plaza(12526185630L)

    /** A drive along [headingDeg] through [center]: cruise, crawl through the booth, cruise on. */
    private fun driveThrough(center: LatLon, headingDeg: Double, startT: Long = 1_000_000L, stopAtM: Double = 0.0): List<TrackPoint> {
        val out = mutableListOf<TrackPoint>()
        val rad = Math.toRadians(headingDeg)
        fun at(offsetM: Double) = LatLon(
            center.lat + offsetM * cos(rad) / 110_574.0,
            center.lon + offsetM * sin(rad) / (111_320.0 * cos(Math.toRadians(center.lat))),
        )
        var t = startT
        var x = -400.0
        while (x < 400.0) {
            val speed = if (x - stopAtM in -40.0..15.0) 5.0 else 40.0
            val p = at(x)
            out += TrackPoint(p.lat, p.lon, t, speedKmh = speed, accuracyM = 5f)
            val stepS = 1.0
            x += speed / 3.6 * stepS
            t += 1_000L
        }
        return out
    }

    @Test
    fun stoppingAtAGateChargesItsTariffOnce() {
        val pts = driveThrough(karawaciEntry.point, 86.0)
        val charges = TollMeter.replay("trip-abc12345", pts)
        assertEquals(1, charges.size)
        val c = charges.single()
        assertEquals("jt", c.ruas.id)
        assertEquals(8_500L, c.amountRp)
        assertEquals(TollCharge.Kind.PAY, c.kind)
        assertTrue(c.id.startsWith("toll-trip-abc-12526185630-"))
        assertEquals("Tol Jakarta–Tangerang · GT Karawaci", c.label)
    }

    @Test
    fun incrementalFeedMatchesReplayAndNeverRepeats() {
        val pts = driveThrough(karawaciEntry.point, 86.0)
        val meter = TollMeter("trip-1")
        val live = mutableListOf<TollCharge>()
        for (i in 1..pts.size) live += meter.feed(pts.subList(0, i))
        live += meter.feed(pts, final = true)
        assertEquals(TollMeter.replay("trip-1", pts).map { it.id }, live.map { it.id })
        assertEquals(1, live.size)
    }

    @Test
    fun crawlingPastAGateTheOtherWayChargesNothing() {
        val pts = driveThrough(karawaciEntry.point, 266.0)
        assertTrue(TollMeter.replay("trip-1", pts).none { it.plaza.id == karawaciEntry.id })
    }

    @Test
    fun cruisingThroughAGateChargesNothing() {
        val fast = driveThrough(karawaciEntry.point, 86.0).map { it.copy(speedKmh = 60.0) }
        assertTrue(TollMeter.replay("trip-1", fast).isEmpty())
    }

    @Test
    fun boothsBeforeOrAfterTheMappedPointStillCharge() {
        // Recorded cases: the booth used was ~107 m before / ~60 m after the plaza's map point.
        val kembangan = plaza(316224558L)
        for (stopAt in listOf(-90.0, 75.0)) {
            val pts = driveThrough(kembangan.point, 36.0, stopAtM = stopAt)
            val charges = TollMeter.replay("trip-1", pts)
            assertEquals("stop at $stopAt", listOf(17_000L), charges.map { it.amountRp })
            val meter = TollMeter("trip-1")
            val live = (1..pts.size).flatMap { meter.feed(pts.subList(0, it)) } + meter.feed(pts, final = true)
            assertEquals(charges.map { it.id }, live.map { it.id })
        }
        // A traffic light well away from the gate is not a tap.
        assertTrue(TollMeter.replay("trip-1", driveThrough(kembangan.point, 36.0, stopAtM = -250.0)).isEmpty())
    }

    @Test
    fun openRoadIsPaidOncePerVisit() {
        val book = TollFareBook()
        val t0 = 10_000_000L
        assertEquals(8_500L, book.charge("t", TollTap(karawaciEntry, t0))!!.amountRp)
        val again = book.charge("t", TollTap(plaza(316224586L), t0 + 20 * 60_000L))!!
        assertEquals(TollCharge.Kind.ALREADY_PAID, again.kind)
        assertEquals(0L, again.amountRp)
        // Sliding window: 30 min after the last tap is still the same visit, 41 min is a new one.
        assertEquals(0L, book.charge("t", TollTap(karawaciEntry, t0 + 50 * 60_000L))!!.amountRp)
        assertEquals(8_500L, book.charge("t", TollTap(karawaciEntry, t0 + 91 * 60_000L))!!.amountRp)
    }

    @Test
    fun closedRoadChargesTheEntryExitFare() {
        val book = TollFareBook()
        val entry = book.charge("t", TollTap(plaza(8589135082L), 0L))!! // Benda Utama, from Sedyatmo
        assertEquals(TollCharge.Kind.ENTRY, entry.kind)
        assertEquals(0L, entry.amountRp)
        val exit = book.charge("t", TollTap(plaza(2107528736L), 9 * 60_000L))!! // Kunciran 8
        assertEquals(TollCharge.Kind.EXIT, exit.kind)
        assertEquals("JC Benda", exit.fromCode)
        assertEquals(27_000L, exit.amountRp)
    }

    @Test
    fun closedRoadExitWithoutEntryChargesTheLongestFare() {
        val exit = TollFareBook().charge("t", TollTap(plaza(2107528736L), 0L))!!
        assertEquals(TollCharge.Kind.EXIT_WITHOUT_ENTRY, exit.kind)
        assertEquals(27_000L, exit.amountRp)
        // Pinang → JC Kunciran is the short BPJT pair.
        val book = TollFareBook()
        book.charge("t", TollTap(plaza(7968512188L), 0L))
        assertEquals(3_000L, book.charge("t", TollTap(plaza(2107528736L), 60_000L))!!.amountRp)
    }

    @Test
    fun ledgerEntriesMirrorAManualFlazzSpend() {
        val c = TollMeter.replay("trip-abc12345", driveThrough(karawaciEntry.point, 86.0)).single()
        val tx = TollLedger.flazzTx(c)
        val exp = TollLedger.expense(c)
        assertEquals(c.id, tx.id)
        assertEquals("SPEND", tx.kind)
        assertEquals("Tol", tx.category)
        assertEquals("trip-abc12345", tx.tripId)
        assertEquals(exp.id, tx.expenseId)
        assertEquals("Flazz", exp.category)
        assertTrue(exp.fromFlazz)
        assertEquals("Flazz · Tol — Tol Jakarta–Tangerang · GT Karawaci", exp.note)
    }

    @Test
    fun routeThroughAGateShowsItsOfficialTariff() {
        val g = karawaciEntry.point
        val rad = Math.toRadians(86.0)
        fun at(m: Double) = LatLon(g.lat + m * cos(rad) / 110_574.0, g.lon + m * sin(rad) / (111_320.0 * cos(Math.toRadians(g.lat))))
        val line = listOf(at(-600.0), at(-150.0), at(0.0), at(200.0), at(900.0))
        val priced = TollRoutePricer.price(line)
        assertEquals(1, priced.size)
        assertEquals(600.0, priced.single().first, 15.0)

        val info = RouteInfo(distanceM = 1_500.0, durationS = 120.0, points = line, steps = emptyList(), description = "Jl. Tol Jakarta-Tangerang", usesToll = true)
        val toll = TollEngine.analyze(info, 0L)
        val seg = toll.segments.single()
        assertEquals(TollRateSource.GATE, seg.source)
        assertEquals(8_500L, seg.rateRp)
        assertEquals("GT Karawaci", seg.gateName)
        assertEquals(g, seg.midPoint)
        assertEquals("Tol Rp 8.500", seg.shortLabel)
    }

    @Test
    fun routeDrivingAwayFromAGateIsNotCharged() {
        val g = karawaciEntry.point
        val rad = Math.toRadians(266.0)
        fun at(m: Double) = LatLon(g.lat + m * cos(rad) / 110_574.0, g.lon + m * sin(rad) / (111_320.0 * cos(Math.toRadians(g.lat))))
        assertTrue(TollRoutePricer.price(listOf(at(-600.0), at(0.0), at(900.0))).isEmpty())
    }

    /**
     * Not a regular test: with JEJAK_TRIPS pointing at a copy of trips.json it prints every
     * trip's gate charges and, with JEJAK_TOLL_REPORT, writes them as ledger entries.
     */
    @Test
    fun recordedTripsReport() {
        val tripsPath = System.getenv("JEJAK_TRIPS") ?: return
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val trips = json.decodeFromString(ListSerializer(Trip.serializer()), File(tripsPath).readText())
        val report = StringBuilder("[")
        trips.sortedBy { it.startedAt }.forEach { trip ->
            val charges = TollMeter.replay(trip.id, trip.points)
            println("${trip.id.take(8)} Rp ${charges.sumOf { it.amountRp }} " +
                charges.joinToString(" ") { "${it.ruas.id}:${it.plaza.name}:${it.amountRp}" })
            charges.filter { it.amountRp > 0L }.forEach { c ->
                if (report.length > 1) report.append(',')
                report.append("{\"tx\":").append(json.encodeToString(app.jejak.data.FlazzTx.serializer(), TollLedger.flazzTx(c)))
                    .append(",\"expense\":").append(json.encodeToString(app.jejak.data.Expense.serializer(), TollLedger.expense(c)))
                    .append('}')
            }
        }
        report.append(']')
        System.getenv("JEJAK_TOLL_REPORT")?.let { File(it).writeText(report.toString()) }
    }
}
