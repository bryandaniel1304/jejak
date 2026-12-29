package app.jejak.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class BackupBundle(
    val version: Int = 1,
    val exportedAt: Long = 0L,
    val trips: List<Trip> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val flazz: List<FlazzTx> = emptyList(),
    val profile: CarProfile = CarProfile(),
    val flazzScans: List<FlazzScan> = emptyList(),
    val favorites: List<FavoritePlace> = emptyList(),
    val carProfiles: List<CarProfile> = emptyList(),
    val parkingPlaces: List<ParkingPlace> = emptyList(),
)

/** Builds and parses Jejak's single-file backup (.zip with JSON + CSV + report). */
object BackupManager {
    const val BACKUP_ENTRY = "jejak-backup.json"
    const val TRIPS_CSV = "perjalanan.csv"
    const val EXPENSES_CSV = "bensin.csv"
    const val FLAZZ_CSV = "flazz.csv"
    const val SUMMARY_TXT = "ringkasan.txt"
    const val FAVORITES_CSV = "favorit.csv"
    const val MIME_ZIP = "application/zip"

    private val pretty = Json { prettyPrint = true; encodeDefaults = true; ignoreUnknownKeys = true }
    private val compact = Json { encodeDefaults = true; ignoreUnknownKeys = true; isLenient = true }

    fun backupFileName(now: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
        return "jejak-backup-${fmt.format(Date(now))}.zip"
    }

    fun encodeBundleBundle(bundle: BackupBundle): String = pretty.encodeToString(bundle)

    fun decodeBundle(json: String): BackupBundle? =
        runCatching { compact.decodeFromString<BackupBundle>(json) }
            .getOrNull()
            ?.takeIf { it.version in 1..99 }

    private fun csvCell(value: String): String {
        val clean = value.replace("\r", " ").replace("\n", " ")
        return if (clean.contains(',') || clean.contains('"')) "\"${clean.replace("\"", "\"\"")}\"" else clean
    }

    private fun csv(rows: List<List<String>>): String = buildString {
        rows.forEach { row -> append(row.joinToString(",") { csvCell(it) }).append("\r\n") }
    }

    private fun iso(ms: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale("id", "ID")).format(Date(ms))

    fun tripsCsv(trips: List<Trip>): String = csv(
        listOf(listOf("id", "mulai", "selesai", "jarak_km", "durasi_menit", "kecepatan_maks_kmh", "rata_kmh", "dari", "ke", "tujuan", "tag", "struk", "catatan")) +
            trips.map {
                listOf(
                    it.id, iso(it.startedAt), iso(it.endedAt),
                    String.format(Locale.US, "%.3f", it.distanceM / 1000.0),
                    String.format(Locale.US, "%.1f", it.durationMs / 60000.0),
                    String.format(Locale.US, "%.1f", it.maxSpeedKmh),
                    String.format(Locale.US, "%.1f", it.avgSpeedKmh),
                    it.startName.orEmpty(), it.endName.orEmpty(), it.destinationName.orEmpty(), it.tag, if (it.receiptFile != null) "ada" else "", it.note,
                )
            }
    )

    fun expensesCsv(expenses: List<Expense>): String = csv(
        listOf(listOf("id", "waktu", "jenis_bensin", "nominal_rp", "liter", "harga_per_liter", "odometer_km", "catatan", "trip_id", "kwh", "harga_per_kwh", "baterai_awal_persen", "baterai_akhir_persen", "kendaraan_id")) +
            expenses.filter { !it.fromFlazz }.map {
                listOf(
                    it.id, iso(it.timeMs), it.category, it.amountRp.toString(),
                    if (it.liters > 0) String.format(Locale.US, "%.2f", it.liters) else "",
                    if (it.liters > 0) (it.amountRp / it.liters).toLong().toString() else "",
                    if (it.odometerKm > 0) String.format(Locale.US, "%.1f", it.odometerKm) else "",
                    it.note, it.tripId.orEmpty(),
                    if (it.kwh > 0) String.format(Locale.US, "%.2f", it.kwh) else "",
                    if (it.kwh > 0) (it.amountRp / it.kwh).toLong().toString() else "",
                    if (it.batteryStartPct >= 0) it.batteryStartPct.toString() else "",
                    if (it.batteryEndPct >= 0) it.batteryEndPct.toString() else "",
                    it.vehicleId,
                )
            }
    )

    fun flazzCsv(flazz: List<FlazzTx>, scans: List<FlazzScan> = emptyList()): String = buildString {
        append(csv(
            listOf(listOf("id", "waktu", "jenis", "kategori", "nominal_rp", "catatan", "trip_id", "mobil_id")) +
                flazz.map {
                    listOf(
                        it.id, iso(it.timeMs), if (it.isTopUp) "TOPUP" else "TAP", it.category,
                        it.amountRp.toString(), it.note, it.tripId.orEmpty(), it.vehicleId,
                    )
                }
        ))
        if (scans.isNotEmpty()) {
            append("\r\n")
            append(csv(listOf(listOf("scan_id", "waktu_scan", "kartu")) + scans.map { listOf(it.id, iso(it.timeMs), it.uid) }))
        }
    }

    fun summaryTxt(bundle: BackupBundle): String = buildString {
        appendLine("JEJAK — RINGKASAN BACKUP")
        appendLine("Dibuat: ${iso(bundle.exportedAt)}")
        appendLine()
        appendLine("Perjalanan: ${bundle.trips.size}")
        appendLine("Total jarak: ${formatDistance(bundle.trips.sumOf { it.distanceM })}")
        appendLine("Total waktu: ${formatDuration(bundle.trips.sumOf { it.durationMs })}")
        val fuel = bundle.expenses.filter { !it.fromFlazz && !it.isCharge }
        val charges = bundle.expenses.filter { !it.fromFlazz && it.isCharge }
        appendLine("Catatan bensin: ${fuel.size}")
        appendLine("Total bensin: ${formatRp(fuel.sumOf { it.amountRp })} · ${formatLiters(fuel.sumOf { it.liters })}")
        if (charges.isNotEmpty()) {
            appendLine("Catatan isi daya: ${charges.size}")
            appendLine("Total listrik: ${formatRp(charges.sumOf { it.amountRp })} · ${formatKwh(charges.sumOf { it.kwh })}")
        }
        appendLine("Transaksi Flazz: ${bundle.flazz.size}")
        val cards = FlazzCards.all(bundle.flazz, bundle.trips, bundle.carProfiles)
        if (cards.size > 1) {
            cards.forEach { appendLine("Flazz ${it.text}") }
        } else {
            appendLine("Saldo Flazz: ${formatRp(flazzBalance(bundle.flazz))}")
        }
        appendLine("Scan kartu NFC: ${bundle.flazzScans.size}")
        appendLine("Tujuan favorit: ${bundle.favorites.size}")
        appendLine("Profil mobil: ${bundle.profile.carType.ifBlank { "(belum diisi)" }}")
        appendLine()
        appendLine("Isi file: $BACKUP_ENTRY (untuk pulihkan), $TRIPS_CSV, $EXPENSES_CSV, $FLAZZ_CSV")
    }

    /** Builds the real ZIP backup file bytes. */
    fun buildZip(bundle: BackupBundle): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put(BACKUP_ENTRY, encodeBundleBundle(bundle))
            put(TRIPS_CSV, tripsCsv(bundle.trips))
            put(EXPENSES_CSV, expensesCsv(bundle.expenses))
            put(FLAZZ_CSV, flazzCsv(bundle.flazz, bundle.flazzScans))
            put(FAVORITES_CSV, csv(listOf(listOf("id", "nama", "alamat", "lat", "lon")) + bundle.favorites.map { listOf(it.id, it.name, it.address, it.lat.toString(), it.lon.toString()) }))
            put(SUMMARY_TXT, summaryTxt(bundle))
        }
        return out.toByteArray()
    }

    /** Parses a ZIP produced by [buildZip] (or a plain JSON backup) into a bundle. */
    fun parseBackup(bytes: ByteArray): BackupBundle? {
        runCatching {
            ZipInputStream(bytes.inputStream()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name == BACKUP_ENTRY) {
                        val text = zip.readBytes().toString(Charsets.UTF_8)
                        return decodeBundle(text)
                    }
                    entry = zip.nextEntry
                }
            }
        }
        return decodeBundle(bytes.toString(Charsets.UTF_8))
    }
}
