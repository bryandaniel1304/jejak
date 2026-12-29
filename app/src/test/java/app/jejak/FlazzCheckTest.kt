package app.jejak

import app.jejak.data.FlazzCards
import app.jejak.data.FlazzCheck
import app.jejak.data.FlazzTx
import app.jejak.data.KIND_SPEND
import app.jejak.data.KIND_TOPUP
import app.jejak.data.TollLedger
import app.jejak.data.TollMeter
import app.jejak.data.TrackPoint
import app.jejak.data.Trip
import app.jejak.data.flazzBalance
import app.jejak.data.CarProfile
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

class FlazzCheckTest {
    private val t0 = 1_766_000_000_000L

    /** Drives through GT Kembangan Selatan (Rp 17.000), stopping at the booth. */
    private fun tollTrip(id: String, startT: Long): Trip {
        val gate = app.jejak.data.TOLL_PLAZAS.first { it.id == 316224558L }.point
        val h = Math.toRadians(36.0)
        var t = startT
        val pts = mutableListOf<TrackPoint>()
        var x = -600.0
        while (x <= 600.0) {
            val v = if (x in -40.0..15.0) 5.0 else 50.0
            pts += TrackPoint(
                gate.lat + x * cos(h) / 111_195.0,
                gate.lon + x * sin(h) / (111_195.0 * cos(Math.toRadians(gate.lat))),
                t, speedKmh = v, accuracyM = 5f,
            )
            x += v / 3.6
            t += 1_000L
        }
        return Trip(id = id, startedAt = startT, endedAt = t, points = pts)
    }

    private fun topUp(rp: Long, t: Long) = FlazzTx(id = "t$t", timeMs = t, kind = KIND_TOPUP, amountRp = rp)

    @Test
    fun missedTollIsFoundOnceAndOnlyAfterTheLastCheck() {
        val trip = tollTrip("trip-aaaa", t0 + 1_000_000L)
        val charge = TollMeter.replay(trip.id, trip.points).single()
        assertEquals(17_000L, charge.amountRp)
        val opened = listOf(topUp(100_000L, t0))
        assertEquals(listOf(charge.id), FlazzCheck.missingTolls(opened, listOf(trip), emptySet()).map { it.id })
        // Already in the ledger, also when booked at the twin gate under another id.
        val booked = TollLedger.flazzTx(charge)
        assertTrue(FlazzCheck.missingTolls(opened + booked, listOf(trip), emptySet()).isEmpty())
        assertTrue(FlazzCheck.missingTolls(opened + booked.copy(id = "toll-other"), listOf(trip), emptySet()).isEmpty())
        // Deleted by the user, or driven before the last check.
        assertTrue(FlazzCheck.missingTolls(opened, listOf(trip), setOf(charge.id)).isEmpty())
        val checked = opened + FlazzCheck.closingTx(0L, "car", trip.endedAt + 1L)
        assertTrue(FlazzCheck.missingTolls(checked, listOf(trip), emptySet()).isEmpty())
    }

    @Test
    fun restBecomesParkingAndBalanceMatchesTheCard() {
        // Jejak 100k, one missed toll 17k, card shows 60k: 23k was parking.
        val gap = FlazzCheck.gap(100_000L, 17_000L, 0L, 60_000L)
        assertEquals(23_000L, gap)
        val tx = FlazzCheck.closingTx(gap, "car", t0)
        assertEquals("Parkir", tx.category)
        assertEquals(KIND_SPEND, tx.kind)
        assertEquals("car", tx.vehicleId)
        assertEquals(60_000L, 100_000L - 17_000L + flazzBalance(listOf(tx)))
        // A top-up typed in at the check is not mistaken for parking.
        assertEquals(23_000L, FlazzCheck.gap(100_000L, 17_000L, 200_000L, 260_000L))
    }

    @Test
    fun moreMoneyThanExpectedIsNotParking() {
        val tx = FlazzCheck.closingTx(FlazzCheck.gap(50_000L, 0L, 0L, 80_000L), "car", t0)
        assertEquals(KIND_TOPUP, tx.kind)
        assertEquals(30_000L, tx.amountRp)
        assertNull(tx.expenseId)
        val same = FlazzCheck.closingTx(0L, "car", t0)
        assertEquals(0L, same.amountRp)
        assertNull(same.expenseId)
    }

    @Test
    fun reminderIsSundayEvening() {
        fun wib(s: String) = java.time.OffsetDateTime.parse("$s+07:00").toInstant().toEpochMilli()
        val sunday = wib("2027-01-03T19:00:00")
        assertEquals(sunday, FlazzCheck.nextReminder(wib("2026-12-28T11:00:00")))
        assertEquals(sunday, FlazzCheck.nextReminder(wib("2027-01-03T18:59:00")))
        assertEquals(wib("2027-01-10T19:00:00"), FlazzCheck.nextReminder(sunday))
    }

    @Test
    fun reminderSkipsCardsJustCheckedOrNotInUse() {
        val cars = listOf(CarProfile(id = "a", name = "A"), CarProfile(id = "b", name = "B"), CarProfile(id = "c", name = "C"))
        val day = 86_400_000L
        val list = listOf(
            topUp(100L, t0).copy(vehicleId = "a"),
            topUp(100L, t0 + 1).copy(vehicleId = "b"),
            FlazzCheck.closingTx(0L, "a", t0 + 6 * day),
        )
        val cards = FlazzCards.all(list, emptyList(), cars)
        val ledgers = FlazzCards.ledgers(list, emptyList(), cars)
        assertEquals(listOf("b"), FlazzCheck.dueCards(cards, ledgers, t0 + 7 * day).map { it.carId })
        assertEquals(listOf("a", "b"), FlazzCheck.dueCards(cards, ledgers, t0 + 13 * day).map { it.carId })
    }

    /** With JEJAK_CHECK_DIR (copies of trips/flazz/car_profiles.json) prints what a check would find per car. */
    @Test
    fun recordedLedgerReport() {
        val dir = System.getenv("JEJAK_CHECK_DIR")?.let(::File) ?: return
        val json = Json { ignoreUnknownKeys = true }
        val trips = json.decodeFromString<List<Trip>>(File(dir, "trips.json").readText())
        val flazz = json.decodeFromString<List<FlazzTx>>(File(dir, "flazz.json").readText())
        val cars = json.decodeFromString<List<CarProfile>>(File(dir, "car_profiles.json").readText())
        val ledgers = FlazzCards.ledgers(flazz, trips, cars)
        File(dir, "check.txt").writeText(
            FlazzCards.all(flazz, trips, cars).joinToString("\n") { c ->
                val own = trips.filter { FlazzCards.carId(it.vehicleId) == c.carId }
                "${c.text} | trips ${own.size} | missed " + FlazzCheck.missingTolls(ledgers[c.carId].orEmpty(), own, emptySet()).map { it.label to it.amountRp }
            },
        )
    }
}
