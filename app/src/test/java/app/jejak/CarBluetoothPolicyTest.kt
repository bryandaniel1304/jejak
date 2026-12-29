package app.jejak

import app.jejak.data.ActiveTrip
import app.jejak.data.CarBluetoothPolicy
import app.jejak.data.CarProfile
import app.jejak.data.DEFAULT_CAR_ID
import app.jejak.data.POWERTRAIN_ELECTRIC
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarBluetoothPolicyTest {

    private val petrol = CarProfile(id = DEFAULT_CAR_ID, carType = "MPV", baselineKmPerLiter = 12.0, bluetoothName = "MPV Audio", bluetoothAddress = "AA:BB:CC:00:00:01")
    private val ev = CarProfile(id = "car-ev", carType = "EV", powertrain = POWERTRAIN_ELECTRIC, baselineKmPerKwh = 6.0, bluetoothName = "EV", bluetoothAddress = "AA:BB:CC:00:00:02")
    private val unlinked = CarProfile(id = "car-3", carType = "Lain", baselineKmPerLiter = 10.0)

    @Test
    fun connectedCarBluetoothPicksThatCar() {
        val all = listOf(petrol, ev, unlinked)
        assertEquals(ev.id, CarBluetoothPolicy.carFor(all, setOf("11:22:33:44:55:66", "aa:bb:cc:00:00:02"))?.id)
        assertEquals(petrol.id, CarBluetoothPolicy.carFor(all, listOf("AA:BB:CC:00:00:01"))?.id)
        // Earbuds or no device: nothing changes.
        assertNull(CarBluetoothPolicy.carFor(all, setOf("11:22:33:44:55:66")))
        assertNull(CarBluetoothPolicy.carFor(all, emptySet()))
        assertNull(CarBluetoothPolicy.carFor(listOf(unlinked), setOf("")))
    }

    @Test
    fun onlyAJustStartedTripIsMovedToTheConnectedCar() {
        val start = 1_766_000_000_000L
        val trip = ActiveTrip(id = "t", startedAt = start, vehicleId = petrol.id)
        assertTrue(CarBluetoothPolicy.shouldRetag(trip, ev.id, start + 60_000L))
        assertTrue(CarBluetoothPolicy.shouldRetag(trip, ev.id, start + CarBluetoothPolicy.RETAG_WINDOW_MS))
        assertFalse(CarBluetoothPolicy.shouldRetag(trip, ev.id, start + CarBluetoothPolicy.RETAG_WINDOW_MS + 1))
        assertFalse(CarBluetoothPolicy.shouldRetag(trip, petrol.id, start + 60_000L))
        assertFalse(CarBluetoothPolicy.shouldRetag(null, ev.id, start))
    }

    @Test
    fun oldProfileJsonHasNoBluetoothLink() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val p = json.decodeFromString(CarProfile.serializer(), """{"carType":"Mobil lama","baselineKmPerLiter":15.0}""")
        assertEquals("", p.bluetoothAddress)
        assertNull(CarBluetoothPolicy.carFor(listOf(p), setOf("AA:BB:CC:00:00:01")))
    }
}
