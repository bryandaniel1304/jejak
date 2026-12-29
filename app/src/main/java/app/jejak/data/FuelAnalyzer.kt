package app.jejak.data

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * One adaptive measurement learned from a real fill-up between two consecutive fills. For an
 * electric car every "liter" field holds kWh and every "km/L" field holds km/kWh.
 */
data class FuelSample(
    val timeMs: Long,
    val liters: Double,
    val distanceKm: Double,
    val kmPerLiter: Double,
    /** "odometer" when the user typed odometer readings, "perjalanan" when app trip tracking supplied distance. */
    val source: String,
    /** What the model predicted before seeing this sample. */
    val predictedLiters: Double,
    /** Model estimate after incorporating this sample. */
    val estimateAfter: Double,
)

data class FuelAnalysis(
    val profileComplete: Boolean,
    val baselineKmPerLiter: Double,
    /** Adaptive estimate: starts from the car profile baseline and converges to real measurements. */
    val estimatedKmPerLiter: Double,
    /** Rough confidence (0-100): grows with every valid real-world sample. */
    val confidencePercent: Int,
    val samples: List<FuelSample>,
    val fillCount: Int,
    val totalLiters: Double,
    val totalFuelCostRp: Long,
    val measuredDistanceKm: Double,
    val avgPricePerLiterRp: Long,
    val costPerKmRp: Long,
    val estimatedRangeKm: Double,
    val lastSample: FuelSample?,
    /** Positive = the tank took more fuel than predicted (driving used more fuel than estimated). */
    val lastLitersDelta: Double,
    val note: String?,
    /** True for an electric car: amounts are kWh, rates km/kWh, prices Rp/kWh, range per battery. */
    val electric: Boolean = false,
)

/**
 * Adaptive fuel-consumption analyser.
 *
 * 1. The car profile supplies the starting reference (manufacturer km/L) with a low confidence.
 * 2. Every fuel fill-up (real liters) is compared with the previous fill-up:
 *    distance comes from odometer readings when provided, otherwise from the app's real
 *    recorded trip distances between the two fill-ups (Android Auto auto-track).
 * 3. Each valid measurement becomes a sample; the estimate is the weighted mean of the
 *    profile baseline (weight 1) and all real samples (weight 1 each). The baseline's
 *    influence shrinks as samples accumulate, so the analysis gets more accurate over time.
 * 4. The engine also reports what it predicted before the latest fill, so the user sees
 *    "predicted vs actual liters" recalculated with real data.
 */
object FuelAnalyzer {
    private const val MIN_KM_PER_L = 1.5
    private const val MAX_KM_PER_L = 80.0
    private const val MAX_PLAUSIBLE_TANK_L = 400.0
    private const val MIN_KM_PER_KWH = 1.5
    private const val MAX_KM_PER_KWH = 15.0
    private const val MAX_PLAUSIBLE_CHARGE_KWH = 250.0
    private const val BASELINE_WEIGHT = 1.0
    private const val BASE_CONFIDENCE = 30
    private const val CONFIDENCE_PER_SAMPLE = 12

    fun analyze(
        profile: CarProfile,
        expenses: List<Expense>,
        trips: List<Trip>,
    ): FuelAnalysis {
        val electric = profile.isElectric
        val minRate = if (electric) MIN_KM_PER_KWH else MIN_KM_PER_L
        val maxRate = if (electric) MAX_KM_PER_KWH else MAX_KM_PER_L
        val entries = expenses
            .filter { profile.owns(it.vehicleId) && !it.fromFlazz }
            .filter { e ->
                if (electric) {
                    e.isCharge && (e.kwh in 0.01..MAX_PLAUSIBLE_CHARGE_KWH || e.batteryEndPct >= 0)
                } else {
                    !e.isCharge && e.liters > 0.0 && e.liters <= MAX_PLAUSIBLE_TANK_L
                }
            }
            .sortedBy { it.timeMs }
        val ownTrips = trips.filter { profile.owns(it.vehicleId) }

        val profileComplete = profile.isComplete
        val rawBaseline = if (electric) profile.baselineKmPerKwh else profile.baselineKmPerLiter
        val baseline = rawBaseline.takeIf { it in minRate..maxRate } ?: 0.0

        var weightedSum = 0.0
        var weightTotal = 0.0
        if (baseline > 0.0) {
            weightedSum = baseline * BASELINE_WEIGHT
            weightTotal = BASELINE_WEIGHT
        }

        val samples = mutableListOf<FuelSample>()
        var measuredKm = 0.0
        for (i in 1 until entries.size) {
            val prev = entries[i - 1]
            val cur = entries[i]
            if (cur.timeMs <= prev.timeMs) continue
            val odometerDist = if (cur.odometerKm > 0.0 && prev.odometerKm > 0.0 && cur.odometerKm > prev.odometerKm) {
                cur.odometerKm - prev.odometerKm
            } else {
                0.0
            }
            val source: String
            val distKm: Double
            if (odometerDist > 0.0) {
                source = "odometer"
                distKm = odometerDist
            } else {
                // Real recorded trips of this car that ended between the two entries.
                val tracked = ownTrips
                    .filter { it.endedAt in (prev.timeMs + 1)..cur.timeMs && it.distanceM > 0.0 }
                    .sumOf { it.distanceM } / 1000.0
                if (tracked <= 0.0) continue
                source = "perjalanan"
                distKm = tracked
            }
            val used = if (electric) usedKwh(profile, prev, cur) else cur.liters
            if (used <= 0.0) continue
            val rate = distKm / used
            if (rate !in minRate..maxRate) continue

            val priorEstimate = if (weightTotal > 0.0) weightedSum / weightTotal else 0.0
            val predicted = if (priorEstimate > 0.0) distKm / priorEstimate else 0.0
            weightedSum += rate
            weightTotal += 1.0
            val estimateAfter = weightedSum / weightTotal
            measuredKm += distKm
            samples += FuelSample(
                timeMs = cur.timeMs,
                liters = used,
                distanceKm = distKm,
                kmPerLiter = rate,
                source = source,
                predictedLiters = predicted,
                estimateAfter = estimateAfter,
            )
        }

        val estimated = when {
            weightTotal > 0.0 -> weightedSum / weightTotal
            else -> 0.0
        }

        val totalAmount = entries.sumOf { if (electric) it.kwh else it.liters }
        val totalCost = entries.sumOf { it.amountRp }
        // Price per kWh only from sessions whose kWh is known.
        val pricedAmount = if (electric) entries.filter { it.kwh > 0.0 } else entries
        val pricedUnits = pricedAmount.sumOf { if (electric) it.kwh else it.liters }
        val avgPrice = if (pricedUnits > 0.0) (pricedAmount.sumOf { it.amountRp } / pricedUnits).toLong() else 0L
        val costPerKm = if (estimated > 0.0) (avgPrice / estimated).toLong() else 0L
        val capacity = if (electric) profile.batteryKwh else profile.tankCapacityL
        val rangeKm = if (capacity > 0.0 && estimated > 0.0) capacity * estimated else 0.0
        val confidence = when {
            !profileComplete && samples.isEmpty() -> 0
            else -> min(95, BASE_CONFIDENCE + samples.size * CONFIDENCE_PER_SAMPLE)
        }
        val last = samples.lastOrNull()
        val delta = last?.let { it.liters - it.predictedLiters } ?: 0.0
        val note = when {
            !profileComplete && electric -> "Isi profil mobil listrik dulu (tipe & konsumsi acuan km/kWh) agar analisa bisa dimulai."
            !profileComplete -> "Isi profil mobil dulu agar analisa konsumsi bisa dimulai."
            entries.isEmpty() && electric -> "Belum ada catatan isi daya. Catat kWh atau % baterai tiap charging agar analisa mulai belajar."
            entries.isEmpty() -> "Belum ada pengisian bensin dengan liter. Catat liter tiap isi agar analisa mulai belajar."
            samples.isEmpty() && electric -> "Butuh minimal 2 catatan isi daya dengan kWh atau % baterai (dan jarak dari odometer atau perjalanan Android Auto) untuk mengukur konsumsi asli."
            samples.isEmpty() -> "Butuh minimal 2 pengisian dengan liter (dan jarak dari odometer atau perjalanan Android Auto) untuk mengukur konsumsi asli."
            else -> null
        }

        return FuelAnalysis(
            profileComplete = profileComplete,
            baselineKmPerLiter = baseline,
            estimatedKmPerLiter = estimated,
            confidencePercent = confidence,
            samples = samples,
            fillCount = entries.size,
            totalLiters = totalAmount,
            totalFuelCostRp = totalCost,
            measuredDistanceKm = measuredKm,
            avgPricePerLiterRp = avgPrice,
            costPerKmRp = costPerKm,
            estimatedRangeKm = rangeKm,
            lastSample = last,
            lastLitersDelta = delta,
            note = note,
            electric = electric,
        )
    }

    /**
     * Battery energy used between two charging sessions. With battery levels and capacity known,
     * it is the drop from the previous session's end to this one's start; otherwise the kWh
     * this session put back, assuming it charged back to the previous level.
     */
    private fun usedKwh(profile: CarProfile, prev: Expense, cur: Expense): Double {
        if (profile.batteryKwh > 0.0 && prev.batteryEndPct in 0..100 && cur.batteryStartPct in 0..100 &&
            prev.batteryEndPct > cur.batteryStartPct
        ) {
            return (prev.batteryEndPct - cur.batteryStartPct) / 100.0 * profile.batteryKwh
        }
        return cur.kwh
    }

    /** Error between the current estimate and a known reference — used in tests to show convergence. */
    fun estimationError(analysis: FuelAnalysis, trueKmPerLiter: Double): Double =
        abs(analysis.estimatedKmPerLiter - trueKmPerLiter)

    /** Estimated liters needed for a trip of [distanceKm] with the current adaptive estimate. */
    fun estimateLitersFor(analysis: FuelAnalysis, distanceKm: Double): Double =
        if (analysis.estimatedKmPerLiter > 0.0) distanceKm / analysis.estimatedKmPerLiter else 0.0

    /** Estimated rupiah cost for [distanceKm] using current estimate and average price per liter. */
    fun estimateCostFor(analysis: FuelAnalysis, distanceKm: Double): Long =
        (estimateLitersFor(analysis, distanceKm) * analysis.avgPricePerLiterRp).toLong()

    /** "12,5 km/L" or "6,8 km/kWh" for the analysis' powertrain. */
    fun formatRate(analysis: FuelAnalysis, value: Double): String =
        if (analysis.electric) formatKmPerKwh(value) else formatKmPerLiter(value)

    /** "32 L" or "41,5 kWh" for the analysis' powertrain. */
    fun formatAmount(analysis: FuelAnalysis, value: Double): String =
        if (analysis.electric) formatKwh(value) else formatLiters(value)

    fun clampEstimate(value: Double): Double = max(MIN_KM_PER_L, value)
}
