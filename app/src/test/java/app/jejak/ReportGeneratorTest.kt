package app.jejak

import app.jejak.data.BackupBundle
import app.jejak.data.CarProfile
import app.jejak.data.Expense
import app.jejak.data.FlazzTx
import app.jejak.data.KIND_SPEND
import app.jejak.data.KIND_TOPUP
import app.jejak.data.ReportGenerator
import app.jejak.data.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class ReportGeneratorTest {
    private val zone = ZoneId.of("Asia/Jakarta")
    private fun ms(y: Int, mo: Int, d: Int, h: Int = 12): Long =
        java.time.LocalDateTime.of(y, mo, d, h, 0).atZone(zone).toInstant().toEpochMilli()

    private val profile = CarProfile(carType = "Avanza", baselineKmPerLiter = 10.0)
    private val day = 86_400_000L

    @Test
    fun weeklyReportSummarizesRealPeriodAndTrends() {
        val now = ms(2026, 12, 18, 15) // Friday
        val thisWeekStart = now - 3 * day
        val prevWeek = now - 9 * day
        val trips = listOf(
            Trip(id = "a", startedAt = thisWeekStart, endedAt = thisWeekStart + 30 * 60_000, distanceM = 20_000.0, maxSpeedKmh = 50.0, avgSpeedKmh = 40.0, startName = "Rumah", destinationName = "Kantor, Jakarta"),
            Trip(id = "b", startedAt = now - day, endedAt = now - day + 20 * 60_000, distanceM = 10_000.0, startName = "Kantor", endName = "Kantor, Jakarta"),
            Trip(id = "old", startedAt = prevWeek, endedAt = prevWeek + 10 * 60_000, distanceM = 10_000.0),
        )
        val expenses = listOf(
            Expense(id = "f1", timeMs = now - day, amountRp = 300_000, category = "Pertalite", liters = 30.0, odometerKm = 1000.0),
            Expense(id = "f2", timeMs = now - 2 * day, amountRp = 200_000, category = "Pertalite", liters = 20.0, odometerKm = 800.0),
            Expense(id = "oldf", timeMs = prevWeek, amountRp = 250_000, category = "Pertalite", liters = 25.0),
        )
        val flazz = listOf(
            FlazzTx(id = "z1", timeMs = now - day, kind = KIND_SPEND, amountRp = 15_000, category = "Tol"),
            FlazzTx(id = "z2", timeMs = now - day, kind = KIND_TOPUP, amountRp = 100_000),
        )
        val report = ReportGenerator.weekly(BackupBundle(trips = trips, expenses = expenses, flazz = flazz, profile = profile), now)
        assertEquals(2, report.current.tripCount)
        assertEquals(30_000.0, report.current.distanceM, 0.001)
        // 300k + 200k are both inside the last 7 days → 500k
        assertEquals(500_000L, report.current.fuelCostRp)
        assertEquals(50.0, report.current.fuelLiters, 0.01)
        assertEquals(15_000L, report.current.tollSpendRp)
        assertNotNull(report.current.topDestination)
        assertEquals("Kantor", report.current.topDestination)
        assertNotNull(report.current.busiestDay)
        assertEquals(10_000.0, report.previous.distanceM, 0.001)
        assertTrue(report.insights.any { it.contains("Jarak minggu ini 30,0 km") || it.contains("Jarak minggu ini 30 km") })
        assertTrue(report.insights.any { it.contains("naik") })
        assertTrue(report.insights.any { it.contains("tol Rp 15.000") })
        assertTrue(report.shareText.contains("LAPORAN MINGGUAN"))
    }

    @Test
    fun monthlyReportUsesCalendarMonthAndHandlesEmpty() {
        val now = ms(2026, 12, 18, 10)
        val nov = ms(2026, 11, 10, 10)
        val dec = ms(2026, 12, 2, 10)
        val trips = listOf(
            Trip(id = "d", startedAt = dec, endedAt = dec + 600_000, distanceM = 25_000.0),
            Trip(id = "n", startedAt = nov, endedAt = nov + 600_000, distanceM = 12_000.0),
        )
        val report = ReportGenerator.monthly(BackupBundle(trips = trips, profile = profile), now)
        assertEquals(1, report.current.tripCount)
        assertEquals(25_000.0, report.current.distanceM, 0.001)
        assertEquals(12_000.0, report.previous.distanceM, 0.001)
        val empty = ReportGenerator.monthly(BackupBundle(), now)
        assertEquals(0, empty.current.tripCount)
        assertTrue(empty.insights.first().contains("Belum ada perjalanan"))
    }

    @Test
    fun schedulesAreInTheFutureAtCorrectLocalTime() {
        val friday = ms(2026, 12, 18, 9)
        val weekly = ReportGenerator.nextWeeklyTrigger(friday)
        val z = java.time.Instant.ofEpochMilli(weekly).atZone(zone)
        assertEquals(java.time.DayOfWeek.MONDAY, z.dayOfWeek)
        assertEquals(8, z.hour)
        assertEquals(0, z.minute)
        assertTrue(weekly > friday)
        val monthly = ReportGenerator.nextMonthlyTrigger(friday)
        val zm = java.time.Instant.ofEpochMilli(monthly).atZone(zone)
        assertEquals(1, zm.dayOfMonth)
        assertEquals(1, zm.monthValue)
        assertEquals(8, zm.hour)
        assertTrue(monthly > friday)
    }
}
