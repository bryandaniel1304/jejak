package app.jejak

import app.jejak.data.ActiveTrip
import app.jejak.data.BackupBundle
import app.jejak.data.CarProfile
import app.jejak.data.DEFAULT_CAR_ID
import app.jejak.data.FlazzCards
import app.jejak.data.FlazzTx
import app.jejak.data.KIND_SPEND
import app.jejak.data.KIND_TOPUP
import app.jejak.data.POWERTRAIN_ELECTRIC
import app.jejak.data.Parking
import app.jejak.data.ReportGenerator
import app.jejak.data.TrackPoint
import app.jejak.data.Trip
import app.jejak.data.flazzBalance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlazzCardsTest {
    private val petrol = CarProfile(id = DEFAULT_CAR_ID, name = "Mobil A")
    private val electric = CarProfile(id = "car-ev", name = "Mobil B", powertrain = POWERTRAIN_ELECTRIC)
    private val garage = listOf(electric, petrol)
    private val now = 1_766_000_000_000L
    private val trips = listOf(
        Trip(id = "a", startedAt = now, endedAt = now, vehicleId = DEFAULT_CAR_ID),
        Trip(id = "b", startedAt = now, endedAt = now, vehicleId = "car-ev"),
    )

    private fun tx(id: String, kind: String, rp: Long, trip: String? = null, car: String = "") =
        FlazzTx(id = id, timeMs = now - 1_000L, kind = kind, amountRp = rp, category = "Tol", tripId = trip, vehicleId = car)

    // Recorded before cards were split: no car on any entry.
    private val old = listOf(
        tx("1", KIND_TOPUP, 100_000),
        tx("2", KIND_SPEND, 8_500, "a"),
        tx("3", KIND_SPEND, 17_000, "b"),
    )

    @Test
    fun oldEntriesFollowTheCarOfTheirTrip() {
        val cards = FlazzCards.all(old, trips, garage).associateBy { it.carId }
        assertEquals(91_500L, cards.getValue(DEFAULT_CAR_ID).balanceRp)
        assertEquals("Mobil A · saldo Rp 91.500", cards.getValue(DEFAULT_CAR_ID).text)
        // No top-up on the other card yet: its balance is unknown, not negative.
        assertFalse(cards.getValue("car-ev").hasBalance)
        assertEquals("Mobil B · saldo awal belum diisi", cards.getValue("car-ev").text)
    }

    @Test
    fun openingBalanceEndsAtTheAmountOnTheCard() {
        val card = FlazzCards.all(old, trips, garage).first { it.carId == "car-ev" }
        val opened = old + tx("4", KIND_TOPUP, FlazzCards.openingTopUp(card, 200_000L), car = "car-ev")
        val cards = FlazzCards.all(opened, trips, garage).associateBy { it.carId }
        assertEquals(200_000L, cards.getValue("car-ev").balanceRp)
        assertEquals(91_500L, cards.getValue(DEFAULT_CAR_ID).balanceRp)
    }

    @Test
    fun entryKeepsItsOwnCarAndNothingIsLost() {
        val list = old + tx("5", KIND_SPEND, 5_000, trip = "a", car = "car-ev")
        val ledgers = FlazzCards.ledgers(list, trips, garage)
        assertEquals(listOf("3", "5"), ledgers.getValue("car-ev").map { it.id })
        assertEquals(flazzBalance(list), ledgers.values.sumOf { flazzBalance(it) })
    }

    @Test
    fun singleCarOwnsEverythingUnnamed() {
        val card = FlazzCards.all(old.take(2), trips, listOf(CarProfile(id = "only"))).single()
        assertEquals("only", card.carId)
        assertEquals(100_000L, card.balanceRp)
        assertFalse(card.named)
    }

    @Test
    fun reportListsBothCards() {
        val report = ReportGenerator.weekly(BackupBundle(trips = trips, flazz = old, profile = petrol, carProfiles = garage), now)
        assertTrue(report.insights.any { it == "Flazz Mobil A: tap Rp 8.500 · sisa saldo Rp 91.500." })
        assertTrue(report.insights.any { it == "Flazz Mobil B: tap Rp 17.000 · saldo awal belum diisi." })
        assertEquals(91_500L, report.current.flazzBalanceRp)
    }

    @Test
    fun parkingIsNotChargedWhenLeavingInTheOtherCar() {
        fun pt(t: Long) = TrackPoint(-6.2, 106.6, t, speedKmh = 5.0, accuracyM = 5f)
        val a = Trip(id = "a", startedAt = now, endedAt = now, points = listOf(pt(now)), vehicleId = DEFAULT_CAR_ID)
        val later = pt(now + 3_600_000L)
        fun leaveIn(car: String) = Parking.stays(listOf(a), ActiveTrip(id = "x", startedAt = later.t, points = listOf(later), vehicleId = car), 5)
        assertTrue(leaveIn("car-ev").isEmpty())
        assertEquals(DEFAULT_CAR_ID, leaveIn("").single().vehicleId)
    }
}
