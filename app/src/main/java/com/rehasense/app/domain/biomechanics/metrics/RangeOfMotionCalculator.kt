package com.rehasense.app.domain.biomechanics.metrics

import com.rehasense.app.domain.biomechanics.exercise.ExercisePhase
import com.rehasense.app.domain.biomechanics.exercise.ExercisePhaseResult
import com.rehasense.app.domain.biomechanics.exercise.RepetitionRecord
import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.processing.ProcessedJointFrame

/** Observed extrema, not a clinical or calibrated range. A single sample cannot establish ROM. */
data class JointRangeOfMotion(
    val joint: JointType,
    val method: MeasurementMethod,
    val convention: AngleConvention,
    val minimumDegrees: Double?,
    val maximumDegrees: Double?,
    val validSamples: Long,
    val invalidSamples: Long,
    val discontinuitySamples: Long,
    val goalRomDegrees: Double?
) {
    val observedRomDegrees: Double?
        get() = if (validSamples >= 2) maximumDegrees!! - minimumDegrees!! else null
    /** Descriptive comparison only; insufficient sampling cannot establish a goal verdict. */
    val goalMet: Boolean?
        get() = observedRomDegrees?.let { observed -> goalRomDegrees?.let { observed >= it } }
}

data class RepetitionRangeOfMotion(val repetition: RepetitionRecord, val ranges: Map<JointType, JointRangeOfMotion>)
data class RangeOfMotionUpdate(val timestampMs: Long, val sessionRanges: Map<JointType, JointRangeOfMotion>,
    val completedRange: RepetitionRangeOfMotion?)

/** Single sequential consumer per session, exercise and method. Feed every processed frame before UI conflation.
 * Session extrema span valid samples even across gaps; counts expose missing data and discontinuities.
 * Repetition extrema start at P06's confirmed OUTBOUND timestamp, not the preceding initial dwell.
 */
class RangeOfMotionCalculator(private val exerciseId: String, private val method: MeasurementMethod,
    conventions: Map<JointType, AngleConvention>, goals: Map<JointType, Double> = emptyMap()) {
    private val conventions = conventions.toMap()
    private val goals = goals.toMap()
    init {
        require(exerciseId.isNotBlank() && this.conventions.isNotEmpty())
        require(this.conventions.all { (joint, convention) -> convention.supports(joint) })
        require(this.goals.all { (joint, goal) -> joint in this.conventions && goal.isFinite() && goal in 0.0..180.0 })
    }
    private class Accumulator {
        var min: Double? = null
        var max: Double? = null
        var valid = 0L
        var invalid = 0L
        var breaks = 0L
        fun add(measurement: JointMeasurement?, discontinuity: Boolean) {
            if (discontinuity) breaks++
            val angle = measurement?.angleDegrees
            if (measurement?.isValid != true || angle == null) { invalid++; return }
            min = min?.let { minOf(it, angle) } ?: angle
            max = max?.let { maxOf(it, angle) } ?: angle
            valid++
        }
    }
    private fun newAccumulators() = conventions.mapValues { Accumulator() }
    private var session = newAccumulators()
    private var cycle: Map<JointType, Accumulator>? = null
    private var cycleStart: Long? = null
    private var lastTime: Long? = null
    var lastCompletedRange: RepetitionRangeOfMotion? = null
        private set
    private fun clearCycle() { cycle = null; cycleStart = null }
    fun reset() { session = newAccumulators(); clearCycle(); lastTime = null; lastCompletedRange = null }
    private fun snapshot(source: Map<JointType, Accumulator>): Map<JointType, JointRangeOfMotion> =
        source.mapValues { (joint, a) -> JointRangeOfMotion(joint, method, conventions.getValue(joint),
            a.min, a.max, a.valid, a.invalid, a.breaks, goals[joint]) }
    fun sessionRanges(): Map<JointType, JointRangeOfMotion> = snapshot(session)
    private fun accumulate(source: Map<JointType, Accumulator>, input: ProcessedJointFrame) {
        source.forEach { (joint, a) -> a.add(input.frame.measurementFor(joint), joint in input.discontinuities) }
    }

    /** Phase and repetition must be the trusted P06/P07 outputs for this same frame.
     * A null phase still permits session metrics but discards any active cycle.
     * A null return means no accepted frame. A repetition event without a tracked start is not exported.
     */
    fun process(input: ProcessedJointFrame?, phase: ExercisePhaseResult? = null,
        repetition: RepetitionRecord? = null): RangeOfMotionUpdate? {
        if (input == null) { require(phase == null && repetition == null); return null }
        val frame = input.frame
        val time = frame.timestampMs
        if (lastTime?.let { time <= it } == true) return null
        require(frame.method == method) { "Incompatible measurement method" }
        require(frame.measurements.all { m -> conventions[m.joint]?.let { it == m.convention } ?: true }) { "Incompatible angle convention" }
        if (phase != null) {
            require(phase.exerciseId == exerciseId && phase.timestampMs == time)
            require(phase.completedCycle == (phase.phase == ExercisePhase.COMPLETED))
            require(phase.cycleStartedAtMs?.let { it in 0..time } ?: true)
        }
        if (repetition != null) {
            require(phase?.completedCycle == true && phase.interruption == null &&
                repetition.exerciseId == exerciseId && repetition.startedAtMs == phase.cycleStartedAtMs &&
                repetition.completedAtMs == time) { "Incompatible repetition event" }
        }
        lastTime = time
        accumulate(session, input)
        var completed: RepetitionRangeOfMotion? = null
        if (phase == null || phase.interruption != null || phase.phase == ExercisePhase.WAITING_INITIAL || phase.phase == ExercisePhase.INITIAL) {
            clearCycle()
        } else {
            val start = phase.cycleStartedAtMs
            if (start != cycleStart) clearCycle()
            if (cycle == null && phase.phase == ExercisePhase.OUTBOUND && start == time) {
                cycle = newAccumulators(); cycleStart = start
            }
            cycle?.let { accumulate(it, input) }
            if (phase.completedCycle) {
                if (repetition != null && cycleStart == repetition.startedAtMs) {
                    completed = cycle?.let { RepetitionRangeOfMotion(repetition, snapshot(it)) }
                    if (completed != null) lastCompletedRange = completed
                }
                clearCycle()
            }
        }
        return RangeOfMotionUpdate(time, sessionRanges(), completed)
    }
}
