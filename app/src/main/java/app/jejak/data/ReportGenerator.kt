package app.jejak.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

data class PeriodSummary(
    val label: String,
    val startMs: Long,
    val endMs: Long,
    val distanceM: Double,
    val durationMs: Long,
    val tripCount: Int,
    val fuelCostRp: Long,
    val fuelLiters: Double,
    val fuelFills: Int,
    val flazzSpendRp: Long,
    val flazzTopUpRp: Long,
    val flazzBalanceRp: Long,
    val tollSpendRp: Long,
    val measuredKmPerL: Double?,
    val estimateKmPerL: Double,
    val confidencePercent: Int,
    val sampleCount: Int,
    val activeDays: Int,
    val longestTripM: Double,
    val topDestination: String?,
    val topDestinationCount: Int,
    val busiestDay: String?,
    /** Electric-car charging in the period (fuel* fields hold petrol/diesel only). */
    val chargeCostRp: Long = 0L,
    val chargeKwh: Double = 0.0,
    val chargeCount: Int = 0,
    /** The active car is electric: consumption figures are km/kWh. */
    val electric: Boolean = false,
    /** One line per car's Flazz card, when there are several. */
    val flazzCardLines: List<String> = emptyList(),
) {
    val energyCostRp: Long get() = fuelCostRp + chargeCostRp
}

data class Report(
    val title: String,
    val periodLabel: String,
    val current: PeriodSummary,
    val previous: PeriodSummary,
    val insights: List<String>,
    val shareText: String,
)

/** Weekly & monthly summaries computed only from real recorded data. */
object ReportGenerator {
    private val zone: ZoneId = ZoneId.of("Asia/Jakarta")
    private val dayFmt = DateTimeFormatter.ofPattern("EEEE", Locale("id", "ID"))
    private val dateFmt = DateTimeFormatter.ofPattern("d MMM", Locale("id", "ID"))

    private fun dayStartMs(date: LocalDate): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()

    private fun pct(cur: Double, prev: Double): Int? =
        if (prev > 0.0) (((cur - prev) / prev) * 100.0).roundToInt() else null

    private fun trendText(cur: Double, prev: Double, up: String, down: String, same: String): String {
        val p = pct(cur, prev) ?: return ""
        return when {
            p == 0 -> " ($same)"
            p > 0 -> " ($up ${kotlin.math.abs(p)}%)"
            else -> " ($down ${kotlin.math.abs(p)}%)"
        }
    }

    fun weekly(bundle: BackupBundle, now: Long = System.currentTimeMillis()): Report {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val startDate = today.minusDays(6)
        val start = dayStartMs(startDate)
        val end = dayStartMs(today.plusDays(1))
        val prevStart = dayStartMs(startDate.minusDays(7))
        val title = "Laporan mingguan"
        val label = "${dateFmt.format(startDate)} – ${dateFmt.format(today)}"
        return build(title, label, bundle, start, end, prevStart, start, now, "minggu ini", "minggu lalu")
    }

    fun monthly(bundle: BackupBundle, now: Long = System.currentTimeMillis()): Report {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val monthStart = today.withDayOfMonth(1)
        val nextMonth = monthStart.plusMonths(1)
        val prevMonth = monthStart.minusMonths(1)
        val label = "${monthStart.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale("id", "ID")))}"
        return build(
            "Laporan bulanan", label, bundle,
            dayStartMs(monthStart), dayStartMs(nextMonth), dayStartMs(prevMonth), dayStartMs(monthStart),
            now, "bulan ini", "bulan lalu",
        )
    }

    private fun build(
        title: String,
        label: String,
        bundle: BackupBundle,
        start: Long,
        end: Long,
        prevStart: Long,
        prevEnd: Long,
        now: Long,
        curWord: String,
        prevWord: String,
    ): Report {
        val cur = summarize(bundle, start, end, label)
        val prev = summarize(bundle, prevStart, prevEnd, "sebelumnya")
        val lines = mutableListOf<String>()
        // Distance & trips
        if (cur.tripCount > 0) {
            val tr = trendText(cur.distanceM, prev.distanceM, "naik", "turun", "sama")
            lines += "Jarak $curWord ${formatDistance(cur.distanceM)} dari ${cur.tripCount} perjalanan" +
                " · ${formatDuration(cur.durationMs)}$tr dibanding $prevWord."
        } else {
            lines += "Belum ada perjalanan tercatat $curWord (auto-track aktif saat Android Auto terhubung)."
        }
        // Fuel spend & consumption
        if (cur.fuelFills > 0) {
            val tr = trendText(cur.fuelCostRp.toDouble(), prev.fuelCostRp.toDouble(), "naik", "turun", "sama")
            lines += "Bensin ${formatRp(cur.fuelCostRp)} untuk ${formatLiters(cur.fuelLiters)} (${cur.fuelFills} pengisian)$tr."
        }
        if (cur.chargeCount > 0) {
            val tr = trendText(cur.chargeCostRp.toDouble(), prev.chargeCostRp.toDouble(), "naik", "turun", "sama")
            val kwh = if (cur.chargeKwh > 0.0) " untuk ${formatKwh(cur.chargeKwh)}" else ""
            lines += "Listrik ${formatRp(cur.chargeCostRp)}$kwh (${cur.chargeCount} kali isi daya)$tr."
        }
        val rate: (Double) -> String = { if (cur.electric) formatKmPerKwh(it) else formatKmPerLiter(it) }
        if (cur.measuredKmPerL != null) {
            val measured = "Konsumsi nyata ${rate(cur.measuredKmPerL)} (${cur.sampleCount} sampel)"
            val prevM = prev.measuredKmPerL
            val cmp = if (prevM != null && prevM > 0) {
                " vs ${rate(prevM)} $prevWord" + trendText(cur.measuredKmPerL, prevM, "naik", "turun", "sama")
            } else ""
            lines += "$measured$cmp."
        } else if (cur.confidencePercent > 0) {
            lines += "Perkiraan konsumsi ${rate(cur.estimateKmPerL)} (akurasi ± ${cur.confidencePercent}%) — belum ada sampel pengisian baru $curWord."
        }
        if (cur.electric && cur.estimateKmPerL > 0 && cur.chargeKwh > 0.0) {
            val costPerKm = (cur.chargeCostRp.toDouble() / cur.chargeKwh / cur.estimateKmPerL)
            lines += "Biaya listrik ± ${formatRp(costPerKm.roundToInt().toLong())}/km berdasarkan estimasi ${rate(cur.estimateKmPerL)}."
        } else if (!cur.electric && cur.estimateKmPerL > 0 && cur.fuelFills > 0) {
            val costPerKm = (cur.fuelCostRp.toDouble() / cur.fuelLiters / cur.estimateKmPerL)
            lines += "Biaya bensin ± ${formatRp(costPerKm.roundToInt().toLong())}/km berdasarkan estimasi ${rate(cur.estimateKmPerL)}."
        }
        // Flazz & toll
        if (cur.flazzSpendRp > 0 || cur.tollSpendRp > 0) {
            lines += "Tap Flazz ${formatRp(cur.flazzSpendRp)}" +
                (if (cur.tollSpendRp > 0) " · tol ${formatRp(cur.tollSpendRp)}" else "") +
                (if (cur.flazzCardLines.isEmpty()) " · sisa saldo ${formatRp(cur.flazzBalanceRp)}." else ".")
            lines += cur.flazzCardLines
        }
        // Places / habits
        if (cur.topDestination != null && cur.topDestinationCount > 1) {
            lines += "Tujuan tersering: ${cur.topDestination} (${cur.topDestinationCount}×)."
        }
        if (cur.busiestDay != null && cur.longestTripM > 0) {
            lines += "Hari tersibuk ${cur.busiestDay} · perjalanan terjauh ${formatDistance(cur.longestTripM)}."
        }
        if (cur.activeDays > 0) lines += "Aktif berkendara di ${cur.activeDays} hari."
        val share = buildString {
            appendLine("JEJAK — ${title.uppercase(Locale("id", "ID"))}")
            appendLine(label)
            appendLine()
            lines.forEach { appendLine("• $it") }
        }.trim()
        return Report(title = title, periodLabel = label, current = cur, previous = prev, insights = lines, shareText = share)
    }

    private fun summarize(bundle: BackupBundle, start: Long, end: Long, label: String): PeriodSummary {
        val trips = bundle.trips.filter { it.startedAt in start until end }
        val energy = bundle.expenses.filter { !it.fromFlazz && it.timeMs in start until end }
        val fuel = energy.filter { !it.isCharge }
        val charges = energy.filter { it.isCharge }
        val flazzSpend = bundle.flazz.filter { !it.isTopUp && it.timeMs in start until end }
        val flazzTopUp = bundle.flazz.filter { it.isTopUp && it.timeMs in start until end }
        val ledgerNow = bundle.flazz.filter { it.timeMs < end }
        val cards = FlazzCards.all(ledgerNow, bundle.trips, bundle.carProfiles)
        // A card without a recorded balance would only subtract its taps from the others.
        val balanceNow = if (cards.size > 1) cards.filter { it.hasBalance }.sumOf { it.balanceRp } else flazzBalance(ledgerNow)
        val spendByCar = FlazzCards.ledgers(flazzSpend, bundle.trips, bundle.carProfiles)
        val cardLines = if (cards.size < 2) emptyList() else cards.map { card ->
            val spent = spendByCar[card.carId].orEmpty().sumOf { it.amountRp }
            "Flazz ${card.label}: tap ${formatRp(spent)} · " +
                (if (card.hasBalance) "sisa saldo ${formatRp(card.balanceRp)}." else "saldo awal belum diisi.")
        }
        val analysis = FuelAnalyzer.analyze(bundle.profile, bundle.expenses, bundle.trips)
        val periodSamples = analysis.samples.filter { it.timeMs in start until end }
        val measured = if (periodSamples.isNotEmpty()) periodSamples.map { it.kmPerLiter }.average() else null
        val destCounts = trips.mapNotNull { t ->
            (t.destinationName ?: t.endName)?.substringBefore(",")?.trim()?.takeIf { it.isNotBlank() }
        }.groupingBy { it }.eachCount()
        val topDest = destCounts.maxByOrNull { it.value }
        val byDate = trips.groupBy { Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() }
        val busiestDate = byDate.maxByOrNull { entry -> entry.value.sumOf { it.distanceM } }?.key
        val busiestDay = busiestDate?.let { d ->
            d.format(dayFmt).replaceFirstChar { it.uppercase(Locale("id", "ID")) }
        }
        return PeriodSummary(
            label = label,
            startMs = start,
            endMs = end,
            distanceM = trips.sumOf { it.distanceM },
            durationMs = trips.sumOf { it.durationMs },
            tripCount = trips.size,
            fuelCostRp = fuel.sumOf { it.amountRp },
            fuelLiters = fuel.sumOf { it.liters },
            fuelFills = fuel.count { it.liters > 0.0 },
            chargeCostRp = charges.sumOf { it.amountRp },
            chargeKwh = charges.sumOf { it.kwh },
            chargeCount = charges.size,
            electric = analysis.electric,
            flazzSpendRp = flazzSpend.sumOf { it.amountRp },
            flazzTopUpRp = flazzTopUp.sumOf { it.amountRp },
            flazzBalanceRp = balanceNow,
            flazzCardLines = cardLines,
            tollSpendRp = flazzSpend.filter { it.category.equals("Tol", ignoreCase = true) }.sumOf { it.amountRp },
            measuredKmPerL = measured,
            estimateKmPerL = analysis.estimatedKmPerLiter,
            confidencePercent = analysis.confidencePercent,
            sampleCount = periodSamples.size,
            activeDays = byDate.size,
            longestTripM = trips.maxOfOrNull { it.distanceM } ?: 0.0,
            topDestination = topDest?.key,
            topDestinationCount = topDest?.value ?: 0,
            busiestDay = busiestDay,
        )
    }

    /** Next Monday 08:00 WIB strictly after [now]. */
    fun nextWeeklyTrigger(now: Long = System.currentTimeMillis()): Long {
        val zdt = Instant.ofEpochMilli(now).atZone(zone)
        var date = zdt.toLocalDate().plusDays(1)
        while (date.dayOfWeek != DayOfWeek.MONDAY) date = date.plusDays(1)
        var trigger = date.atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        if (trigger <= now) trigger += 7L * 86_400_000L
        return trigger
    }

    /** First day of next month 08:00 WIB. */
    fun nextMonthlyTrigger(now: Long = System.currentTimeMillis()): Long {
        val zdt = Instant.ofEpochMilli(now).atZone(zone)
        val firstNext = zdt.toLocalDate().withDayOfMonth(1).plusMonths(1)
        var trigger = firstNext.atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        if (trigger <= now) trigger = zdt.toLocalDate().withDayOfMonth(1).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        return trigger
    }
}
