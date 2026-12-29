package app.jejak

import app.jejak.data.BackupManager
import app.jejak.data.Expense
import app.jejak.data.Trip
import app.jejak.data.reimburseTotal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaggingTest {
    private val trips = listOf(
        Trip(id = "k", startedAt = 1000, endedAt = 2000, distanceM = 10000.0, tag = "Kerja", receiptFile = "receipts/k.jpg"),
        Trip(id = "p", startedAt = 3000, endedAt = 4000, distanceM = 5000.0, tag = "Pribadi"),
    )
    private val expenses = listOf(
        Expense(id = "e1", timeMs = 1, amountRp = 350_000, category = "Pertalite", tripId = "k"),
        Expense(id = "e2", timeMs = 2, amountRp = 15_000, category = "Flazz", tripId = "k", fromFlazz = true),
        Expense(id = "e3", timeMs = 3, amountRp = 50_000, category = "Pertalite", tripId = "p"),
        Expense(id = "e4", timeMs = 4, amountRp = 20_000, category = "Pertalite", tripId = null),
    )

    @Test
    fun reimburseTotalOnlyCountsExpensesLinkedToTripsWithThatTag() {
        assertEquals(365_000L, reimburseTotal(expenses, trips, "Kerja"))
        assertEquals(50_000L, reimburseTotal(expenses, trips, "Pribadi"))
        assertEquals(0L, reimburseTotal(expenses, trips, "Komuter"))
        // Empty tag = all trips (still excludes unlinked expenses).
        assertEquals(415_000L, reimburseTotal(expenses, trips, ""))
    }

    @Test
    fun tripsCsvExportsTagAndReceiptFlag() {
        val csv = BackupManager.tripsCsv(trips)
        assertTrue(csv.startsWith("id,mulai,selesai,jarak_km,durasi_menit,kecepatan_maks_kmh,rata_kmh,dari,ke,tujuan,tag,struk,catatan"))
        assertTrue(csv.contains(",Kerja,ada,"))
        assertTrue(csv.contains(",Pribadi,,"))
    }
}
