package com.rehasense.app.domain.biomechanics.metrics

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.movement.MovementConfig
import com.rehasense.app.domain.biomechanics.processing.ProcessedJointFrame
import kotlin.math.abs

/** Engineering limits, not clinical thresholds. Share the P05 limits when composing the engine. */
data class AngularVelocityConfig(
    val maxGapMs: Long = MovementConfig().maxGapMs,
    val maxRateDegreesPerSecond: Double = MovementConfig().maxRateDegreesPerSecond
) {
    init {
        require(maxGapMs > 0)
        require(maxRateDegreesPerSecond.isFinite() && maxRateDegreesPerSecond > 0.0)
    }
    companion object {
        fun fromMovement(config: MovementConfig) = AngularVelocityConfig(config.maxGapMs, config.maxRateDegreesPerSecond)
    }
}

enum class VelocityStatus { VALID, INITIAL_SAMPLE, INVALID_MEASUREMENT, DISCONTINUITY, GAP, OUTLIER }

/** Signed mean slope over one accepted interval, not a calibrated instantaneous derivative. */
data class JointAngularVelocity(
    val joint: JointType,
    val method: MeasurementMethod,
    val convention: AngleConvention,
    val timestampMs: Long,
    val status: VelocityStatus,
    val fromTimestampMs: Long? = null,
    val degreesPerSecond: Double? = null
) {
    init {
        require(timestampMs >= 0 && convention.supports(joint))
        if (status == VelocityStatus.VALID) {
            require(fromTimestampMs != null && fromTimestampMs >= 0 && fromTimestampMs < timestampMs)
            require(degreesPerSecond != null && degreesPerSecond.isFinite())
        } else require(fromTimestampMs == null && degreesPerSecond == null)
    }
    val intervalMs: Long? get() = fromTimestampMs?.let { timestampMs - it }
    val absoluteDegreesPerSecond: Double? get() = degreesPerSecond?.let { abs(it) }
}

/** Only accepted intervals contribute to the means, peak and covered duration. */
data class JointVelocitySummary(
    val joint: JointType,
    val method: MeasurementMethod,
    val convention: AngleConvention,
    val validIntervals: Long,
    val coveredDurationMs: Long,
    val meanSignedDegreesPerSecond: Double?,
    val meanAbsoluteDegreesPerSecond: Double?,
    val peakAbsoluteDegreesPerSecond: Double?,
    val invalidSamples: Long,
    val discontinuitySamples: Long,
    val gapSamples: Long,
    val outlierSamples: Long
)

data class AngularVelocityUpdate(
    val timestampMs: Long,
    val samples: Map<JointType, JointAngularVelocity>,
    val sessionSummaries: Map<JointType, JointVelocitySummary>
)

/** One sequential consumer per session. Feed every P04 frame before UI conflation. */
class AngularVelocityCalculator(
    private val method: MeasurementMethod,
    conventions: Map<JointType, AngleConvention>,
    private val config: AngularVelocityConfig = AngularVelocityConfig()
) {
    private val conventions = conventions.toMap()
    init {
        require(this.conventions.isNotEmpty())
        require(this.conventions.all { (joint, convention) -> convention.supports(joint) })
    }
    private class Accumulator {
        var previous: JointMeasurement? = null
        var valid = 0L
        var duration = 0L
        var signedDisplacement = 0.0
        var absoluteDisplacement = 0.0
        var peak: Double? = null
        var invalid = 0L
        var discontinuities = 0L
        var gaps = 0L
        var outliers = 0L
        fun add(delta: Double, elapsed: Long, rate: Double) {
            valid++
            duration += elapsed
            signedDisplacement += delta
            absoluteDisplacement += abs(delta)
            peak = maxOf(peak ?: 0.0, abs(rate))
        }
    }
    private fun newAccumulators() = conventions.mapValues { Accumulator() }
    private var accumulators = newAccumulators()
    private var lastTime: Long? = null

    fun reset() { accumulators = newAccumulators(); lastTime = null }

    fun sessionSummaries(): Map<JointType, JointVelocitySummary> = accumulators.mapValues { (joint, a) ->
        val seconds = a.duration / 1000.0
        JointVelocitySummary(joint, method, conventions.getValue(joint), a.valid, a.duration,
            if (a.valid == 0L) null else a.signedDisplacement / seconds,
            if (a.valid == 0L) null else a.absoluteDisplacement / seconds,
            a.peak, a.invalid, a.discontinuities, a.gaps, a.outliers)
    }

    /** Null input is a skipped frame, not loss of tracking. Null output never changes state. */
    fun process(input: ProcessedJointFrame?): AngularVelocityUpdate? {
        if (input == null) return null
        val frame = input.frame
        val time = frame.timestampMs
        if (lastTime?.let { time <= it } == true) return null
        require(frame.method == method) { "Incompatible measurement method" }
        require(frame.measurements.all { m -> conventions[m.joint]?.let { it == m.convention } ?: true }) {
            "Incompatible angle convention"
        }
        lastTime = time
        val samples = accumulators.mapValues { (joint, a) ->
            val current = frame.measurementFor(joint)
            val convention = conventions.getValue(joint)
            fun unavailable(status: VelocityStatus) = JointAngularVelocity(joint, method, convention, time, status)
            val broken = joint in input.discontinuities
            if (broken) a.discontinuities++
            val previous = a.previous
            when {
                current == null || !current.isValid -> {
                    a.invalid++; a.previous = null
                    unavailable(VelocityStatus.INVALID_MEASUREMENT)
                }
                broken -> {
                    a.previous = current
                    unavailable(VelocityStatus.DISCONTINUITY)
                }
                previous == null -> {
                    a.previous = current
                    unavailable(VelocityStatus.INITIAL_SAMPLE)
                }
                time - previous.timestampMs > config.maxGapMs -> {
                    a.gaps++; a.previous = current
                    unavailable(VelocityStatus.GAP)
                }
                else -> {
                    val elapsed = time - previous.timestampMs
                    val delta = current.angleDegrees!! - previous.angleDegrees!!
                    val rate = delta * 1000.0 / elapsed
                    if (!rate.isFinite() || abs(rate) > config.maxRateDegreesPerSecond) {
                        a.outliers++; a.previous = null
                        unavailable(VelocityStatus.OUTLIER)
                    } else {
                        a.previous = current
                        a.add(delta, elapsed, rate)
                        JointAngularVelocity(joint, method, convention, time, VelocityStatus.VALID, previous.timestampMs, rate)
                    }
                }
            }
        }
        return AngularVelocityUpdate(time, samples, sessionSummaries())
    }
}
