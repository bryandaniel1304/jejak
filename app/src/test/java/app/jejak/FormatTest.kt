package app.jejak

import app.jejak.data.LatLon
import app.jejak.data.compassDirection
import app.jejak.data.formatClock
import app.jejak.data.formatDistance
import app.jejak.data.formatDuration
import app.jejak.data.formatRp
import app.jejak.data.formatSpeed
import app.jejak.data.haversineM
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {

    @Test
    fun formatsRupiahWithDotThousands() {
        assertEquals("Rp 0", formatRp(0))
        assertEquals("Rp 35.000", formatRp(35_000))
        assertEquals("Rp 1.250.000", formatRp(1_250_000))
        assertEquals("-Rp 5.000", formatRp(-5_000))
    }

    @Test
    fun formatsDistanceInMetersAndKilometers() {
        assertEquals("850 m", formatDistance(850.0))
        assertEquals("1,5 km", formatDistance(1_500.0))
        assertEquals("123 km", formatDistance(123_400.0))
    }

    @Test
    fun formatsClockAndDuration() {
        assertEquals("01:02:03", formatClock(3_723_000L))
        assertEquals("35 dtk", formatDuration(35_000L))
        assertEquals("48 mnt", formatDuration(48 * 60_000L))
        assertEquals("1 j 12 mnt", formatDuration(72 * 60_000L))
    }

    @Test
    fun formatsSpeedRounded() {
        assertEquals("0 km/j", formatSpeed(0.2))
        assertEquals("27 km/j", formatSpeed(26.6))
    }

    @Test
    fun compassHasEightDirections() {
        assertEquals("utara", compassDirection(0.0))
        assertEquals("timur", compassDirection(90.0))
        assertEquals("tenggara", compassDirection(135.0))
        assertEquals("selatan", compassDirection(180.0))
        assertEquals("barat", compassDirection(270.0))
        assertEquals("utara", compassDirection(350.0))
    }

    @Test
    fun haversineMatchesKnownDistance() {
        // Monas Jakarta → Bandung is roughly 119 km.
        val monas = LatLon(-6.1754, 106.8272)
        val bandung = LatLon(-6.9175, 107.6191)
        val km = haversineM(monas, bandung) / 1000.0
        assertTrue("expected ~119 km but was $km", km in 115.0..125.0)
    }
}
