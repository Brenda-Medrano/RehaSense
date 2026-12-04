package com.rehasense.app.domain.biomechanics.movement

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.processing.ProcessedJointFrame
import kotlin.math.abs

/** Engineering defaults for demonstrations; not clinical criteria. */
data class MovementConfig(
    val enterRateDegreesPerSecond: Double = 10.0,
    val exitRateDegreesPerSecond: Double = 5.0,
    val minDisplacementDegrees: Double = 3.0,
    val minConfirmationMs: Long = 150,
    val maxGapMs: Long = 400,
    val maxRateDegreesPerSecond: Double = 720.0
) {
    init {
        require(exitRateDegreesPerSecond.isFinite() && exitRateDegreesPerSecond > 0.0)
        require(enterRateDegreesPerSecond.isFinite() && enterRateDegreesPerSecond > exitRateDegreesPerSecond)
        require(minDisplacementDegrees.isFinite() && minDisplacementDegrees > 0.0 && minDisplacementDegrees <= 180.0)
        require(minConfirmationMs > 0 && maxGapMs > 0)
        require(maxRateDegreesPerSecond.isFinite() && maxRateDegreesPerSecond > enterRateDegreesPerSecond)
    }
}

enum class MovementDirection { UNKNOWN, STABLE, FLEXING, EXTENDING, ANGLE_INCREASING, ANGLE_DECREASING }
enum class MovementReason { INITIAL_SAMPLE, INVALID_MEASUREMENT, DISCONTINUITY, GAP, OUTLIER, PENDING, CONFIRMED }

/** The input angle remains unchanged; OUTLIER rejects its use as a motion signal. */
data class MovementResult(
    val measurement: JointMeasurement,
    val direction: MovementDirection,
    val reason: MovementReason,
    val continuityBroken: Boolean,
    val directionChanged: Boolean = false
)

/** Single sequential consumer per joint, convention, method and session. */
class MovementAnalyzer(
    private val joint: JointType,
    private val method: MeasurementMethod,
    private val convention: AngleConvention,
    private val config: MovementConfig = MovementConfig()
) {
    init { require(convention.supports(joint)) }

    private enum class Signal { INCREASE, DECREASE, STABLE }
    private data class Candidate(val signal: Signal, val start: JointMeasurement, val intervals: Int)
    private var lastTimestamp: Long? = null
    private var previous: JointMeasurement? = null
    private var candidate: Candidate? = null
    private var active: Signal? = null
    private var lastMoving: Signal? = null

    fun reset() { lastTimestamp = null; clearSeries() }

    private fun clearSeries() {
        previous = null; candidate = null; active = null; lastMoving = null
    }

    /** A null P04 update is not a frame and must not call this method. */
    fun process(input: ProcessedJointFrame): MovementResult? {
        require(input.frame.method == method) { "Measurement method changed; use a new analyzer" }
        val measurement = input.frame.measurementFor(joint) ?: JointMeasurement(
            joint, input.frame.timestampMs, method, convention, MeasurementStatus.UNAVAILABLE)
        return process(measurement, joint in input.discontinuities)
    }

    /** Null means a duplicate or older timestamp; state is unchanged. */
    fun process(measurement: JointMeasurement, discontinuity: Boolean = false): MovementResult? {
        require(measurement.joint == joint && measurement.method == method && measurement.convention == convention) {
            "Incompatible measurement series"
        }
        val time = measurement.timestampMs
        if (lastTimestamp?.let { time <= it } == true) return null
        lastTimestamp = time
        fun unknown(reason: MovementReason, broken: Boolean) = MovementResult(
            measurement, MovementDirection.UNKNOWN, reason, broken)
        fun restart(reason: MovementReason, seed: Boolean): MovementResult {
            clearSeries()
            if (seed) previous = measurement
            return unknown(reason, true)
        }
        if (!measurement.isValid) return restart(MovementReason.INVALID_MEASUREMENT, false)
        if (discontinuity) return restart(MovementReason.DISCONTINUITY, true)
        val old = previous ?: return restart(MovementReason.INITIAL_SAMPLE, true)
        val elapsed = time - old.timestampMs
        if (elapsed > config.maxGapMs) return restart(MovementReason.GAP, true)
        val delta = measurement.angleDegrees!! - old.angleDegrees!!
        val rate = delta * 1000.0 / elapsed
        if (abs(rate) > config.maxRateDegreesPerSecond) return restart(MovementReason.OUTLIER, false)
        previous = measurement

        val signal = when {
            rate >= config.enterRateDegreesPerSecond -> Signal.INCREASE
            rate <= -config.enterRateDegreesPerSecond -> Signal.DECREASE
            active == Signal.INCREASE && rate > config.exitRateDegreesPerSecond -> Signal.INCREASE
            active == Signal.DECREASE && rate < -config.exitRateDegreesPerSecond -> Signal.DECREASE
            abs(rate) <= config.exitRateDegreesPerSecond -> Signal.STABLE
            else -> null
        }
        if (signal == null) { candidate = null; active = null; return unknown(MovementReason.PENDING, false) }
        if (active != signal) {
            active = null
            val existing = candidate
            val next = if (existing?.signal == signal) existing.copy(intervals = existing.intervals + 1)
                else Candidate(signal, old, 1)
            candidate = next
            val displacement = abs(measurement.angleDegrees - next.start.angleDegrees!!)
            if (next.intervals < 2 || time - next.start.timestampMs < config.minConfirmationMs ||
                (signal != Signal.STABLE && displacement < config.minDisplacementDegrees)) {
                return unknown(MovementReason.PENDING, false)
            }
            active = signal
            candidate = null
        }
        val moving = signal != Signal.STABLE
        val changed = moving && lastMoving != null && lastMoving != signal
        if (moving) lastMoving = signal
        val direction = when (signal) {
            Signal.STABLE -> MovementDirection.STABLE
            Signal.INCREASE -> if (convention == AngleConvention.KNEE_FLEXION_FROM_EXTENSION)
                MovementDirection.FLEXING else MovementDirection.ANGLE_INCREASING
            Signal.DECREASE -> if (convention == AngleConvention.KNEE_FLEXION_FROM_EXTENSION)
                MovementDirection.EXTENDING else MovementDirection.ANGLE_DECREASING
        }
        return MovementResult(measurement, direction, MovementReason.CONFIRMED, false, changed)
    }
}
