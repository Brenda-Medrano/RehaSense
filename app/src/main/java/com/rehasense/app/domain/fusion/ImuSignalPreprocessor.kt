package com.rehasense.app.domain.fusion

import com.rehasense.app.domain.wearable.WearableSample
import java.util.ArrayDeque
import kotlin.math.exp
import kotlin.math.sqrt

/** Conservative V1 wire-range check, not the physical full-scale range of the BMI160.
 * Endpoint codes are rejected as potentially clipped; actual sensor saturation may occur
 * earlier and cannot be inferred without firmware configuration/status.
 */
internal object ImuWireRange {
    fun accepts(sample: WearableSample): Boolean =
        acceleration(sample.ax) && acceleration(sample.ay) && acceleration(sample.az) &&
            angularSpeed(sample.gx) && angularSpeed(sample.gy) && angularSpeed(sample.gz)

    private fun acceleration(value: Double): Boolean = value > -32.768 && value < 32.767
    private fun angularSpeed(value: Double): Boolean = value > -327.68 && value < 327.67
}

/** Engineering defaults, not clinical thresholds. Zero time constant disables smoothing. */
data class ImuPreprocessingPolicy(val timeConstantMs: Long = 40, val maxContinuousGapMs: Long = 100) {
    init { require(timeConstantMs in 0..1_000 && maxContinuousGapMs in 1..2_000) }
}

data class ImuVector(val x: Double, val y: Double, val z: Double) {
    init { require(x.isFinite() && y.isFinite() && z.isFinite()) }
    val magnitude: Double get() = sqrt(x * x + y * y + z * z)
    internal fun smooth(next: ImuVector, alpha: Double) = ImuVector(
        x + alpha * (next.x - x), y + alpha * (next.y - y), z + alpha * (next.z - z)
    )
}

/** Describes the filter continuity, not a guarantee of physical measurement accuracy. */
enum class ImuFilterState { INITIAL, CONTINUOUS, RESET_AFTER_GAP, RESET_AFTER_DISCONTINUITY, BYPASSED }

/** Keeps the real observation intact. Smoothed values are causal estimates and have lag;
 * they must not be represented as instantaneous joint angles or gravity-free acceleration.
 * Calibration is the firmware flag only: no extra bias subtraction is applied here.
 */
data class ProcessedImuObservation(
    val raw: ImuFusionObservation,
    val acceleration: ImuVector,
    val angularVelocity: ImuVector,
    val smoothedAcceleration: ImuVector,
    val smoothedAngularVelocity: ImuVector,
    val filterState: ImuFilterState,
    val missingSamplesBefore: Int?
)

/** Latest independent IMU feature and the exact historical feature selected by P04.
 * Only matchedImu is eligible for temporally associated analysis. A filter does not
 * establish alignment; it also introduces lag not covered by P04's capture-time bounds.
 */
data class PreprocessedFusionSnapshot(
    val temporal: TemporalFusionSnapshot,
    val latestImu: ProcessedImuObservation?,
    val matchedImu: ProcessedImuObservation?
)

/** Session-local bounded history. Called under the FusionSources monitor. */
internal class ImuSignalPreprocessor(private val policy: ImuPreprocessingPolicy) {
    private val history = ArrayDeque<ProcessedImuObservation>()

    fun clear() = history.clear()

    fun record(observation: ImuFusionObservation) {
        val s = observation.sample
        if (!s.calibrated || !ImuWireRange.accepts(s)) { clear(); return }
        val a = ImuVector(s.ax, s.ay, s.az)
        val g = ImuVector(s.gx, s.gy, s.gz)
        val previous = history.lastOrNull()
        val sameStream = previous?.raw?.stream == observation.stream
        val old = previous?.raw?.sample
        val seqDelta = if (sameStream && old != null) (s.sequence - old.sequence) and 0xffff else null
        val dt = if (sameStream && old != null) (s.timestampMs - old.timestampMs) and 0xffff_ffffL else null
        val hostDelta = if (sameStream && previous != null) observation.arrivalElapsedMs - previous.raw.arrivalElapsedMs else null
        val ordered = seqDelta != null && seqDelta in 1..0x7fff && dt != null && dt in 1L..0x7fff_ffffL && hostDelta != null && hostDelta >= 0
        val missing = if (ordered) checkNotNull(seqDelta) - 1 else null
        val continuous = ordered && seqDelta == 1 && checkNotNull(dt) <= policy.maxContinuousGapMs &&
            checkNotNull(hostDelta) <= policy.maxContinuousGapMs
        val state = when {
            previous == null -> ImuFilterState.INITIAL
            !sameStream || !ordered -> ImuFilterState.RESET_AFTER_DISCONTINUITY
            !continuous -> ImuFilterState.RESET_AFTER_GAP
            policy.timeConstantMs == 0L -> ImuFilterState.BYPASSED
            else -> ImuFilterState.CONTINUOUS
        }
        // No interpolation or smoothing over missing samples; discard ambiguous clock history.
        if (previous != null && (!sameStream || !ordered)) clear()
        val alpha = if (state == ImuFilterState.CONTINUOUS)
            1.0 - exp(-checkNotNull(dt).toDouble() / policy.timeConstantMs.toDouble()) else 1.0
        val filteredA = if (state == ImuFilterState.CONTINUOUS) checkNotNull(previous).smoothedAcceleration.smooth(a, alpha) else a
        val filteredG = if (state == ImuFilterState.CONTINUOUS) checkNotNull(previous).smoothedAngularVelocity.smooth(g, alpha) else g
        history.addLast(ProcessedImuObservation(observation, a, g, filteredA, filteredG, state, missing))
        while (history.size > 128 || observation.arrivalElapsedMs - history.first().raw.arrivalElapsedMs > 2_000L) history.removeFirst()
    }

    fun find(observation: ImuFusionObservation?): ProcessedImuObservation? =
        if (observation == null) null else {
            // Most reads ask for the newest sample; search backwards without copying history.
            val iterator = history.descendingIterator()
            var found: ProcessedImuObservation? = null
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.raw == observation) { found = entry; break }
            }
            found
        }
}
