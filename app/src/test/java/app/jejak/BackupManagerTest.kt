package app.jejak

import app.jejak.data.BackupBundle
import app.jejak.data.BackupManager
import app.jejak.data.CarProfile
import app.jejak.data.Expense
import app.jejak.data.FlazzScan
import app.jejak.data.FlazzTx
import app.jejak.data.KIND_TOPUP
import app.jejak.data.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupManagerTest {

    private val bundle = BackupBundle(
        exportedAt = 1_700_000_000_000L,
        trips = listOf(
            Trip(
                id = "t1", startedAt = 1_700_000_000_000L, endedAt = 1_700_000_600_000L,
                distanceM = 12500.0, maxSpeedKmh = 60.0, avgSpeedKmh = 30.0,
                startName = "Rumah, Tangerang", endName = "Kantor, Jakarta", note = "lewat tol, macet",
            )
        ),
        expenses = listOf(
            Expense(id = "e1", timeMs = 1_700_000_100_000L, amountRp = 350_000, category = "Pertamax", note = "isi \"full\"", liters = 35.0, odometerKm = 45230.0),
            Expense(id = "e2", timeMs = 1_700_000_200_000L, amountRp = 10_000, category = "Flazz", fromFlazz = true),
        ),
        flazz = listOf(
            FlazzTx(id = "f1", timeMs = 1_700_000_300_000L, kind = KIND_TOPUP, amountRp = 100_000, note = "top up"),
        ),
        profile = CarProfile(name = "Mobil harian", carType = "Toyota Avanza 1.5 G", baselineKmPerLiter = 12.5, tankCapacityL = 45.0, tollRatePerKmRp = 1200L),
        flazzScans = listOf(FlazzScan(id = "s1", timeMs = 1_700_000_400_000L, uid = "ABCD")),
    )

    @Test
    fun zipBackupRoundTripsAllData() {
        val zip = BackupManager.buildZip(bundle)
        assertTrue(zip.size > 200)
        val restored = BackupManager.parseBackup(zip)
        assertNotNull(restored)
        assertEquals(bundle.trips, restored!!.trips)
        assertEquals(bundle.expenses, restored.expenses)
        assertEquals(bundle.flazz, restored.flazz)
        assertEquals(bundle.profile, restored.profile)
        assertEquals(bundle.flazzScans, restored.flazzScans)
    }

    @Test
    fun plainJsonBackupIsAlsoAccepted() {
        val text = BackupManager.encodeBundleBundle(bundle)
        val restored = BackupManager.parseBackup(text.toByteArray())
        assertNotNull(restored)
        assertEquals("Toyota Avanza 1.5 G", restored!!.profile.carType)
    }

    @Test
    fun rejectsGarbageFiles() {
        assertNull(BackupManager.parseBackup("bukan backup".toByteArray()))
        assertNull(BackupManager.decodeBundle("""{"version":0,"bukan":"backup"}"""))
    }

    @Test
    fun csvContainsEscapedRealRows() {
        val csv = BackupManager.expensesCsv(bundle.expenses)
        assertTrue(csv.startsWith("id,waktu,jenis_bensin,nominal_rp,liter,harga_per_liter,odometer_km,catatan,trip_id"))
        assertTrue(csv.contains("e1,"))
        assertTrue(csv.contains("Pertamax,350000,35.00,10000,45230.0,\"isi \"\"full\"\"\","))
        // Flazz mirrors are not fuel fills, so they must not appear in bensin.csv.
        assertTrue(!csv.contains("e2,"))
    }

    @Test
    fun tripsAndFlazzCsvAndSummaryContainTotals() {
        val tripsCsv = BackupManager.tripsCsv(bundle.trips)
        assertTrue(tripsCsv.contains("t1,"))
        assertTrue(tripsCsv.contains("12.500"))
        assertTrue(tripsCsv.contains("Rumah, Tangerang"))
        val flazzCsv = BackupManager.flazzCsv(bundle.flazz, bundle.flazzScans)
        assertTrue(flazzCsv.contains("TOPUP"))
        assertTrue(flazzCsv.contains("scan_id,waktu_scan,kartu"))
        assertTrue(flazzCsv.contains("ABCD"))
        val summary = BackupManager.summaryTxt(bundle)
        assertTrue(summary.contains("Perjalanan: 1"))
        assertTrue(summary.contains("Saldo Flazz: Rp 100.000"))
        assertTrue(summary.contains("Scan kartu NFC: 1"))
    }

    @Test
    fun backupFileNameHasZipExtension() {
        val name = BackupManager.backupFileName(1_700_000_000_000L)
        assertTrue(name.startsWith("jejak-backup-"))
        assertTrue(name.endsWith(".zip"))
    }
}
