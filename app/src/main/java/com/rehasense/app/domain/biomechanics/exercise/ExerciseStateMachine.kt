package com.rehasense.app.domain.biomechanics.exercise

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.movement.*
import com.rehasense.app.domain.biomechanics.processing.ProcessedJointFrame

/** Zone boundaries and dwell times are technical settings, not clinical targets. */
data class ExercisePhaseConfig(
    val initialAngleDegrees: Double,
    val targetAngleDegrees: Double,
    val initialHoldMs: Long = 200,
    val targetHoldMs: Long = 150,
    val returnHoldMs: Long = 200,
    val maxGapMs: Long = 400,
    val maxCycleMs: Long = 30000
) {
    init {
        require(initialAngleDegrees in 0.0..180.0 && targetAngleDegrees in 0.0..180.0)
        require(initialAngleDegrees != targetAngleDegrees)
        require(initialHoldMs > 0 && targetHoldMs > 0 && returnHoldMs > 0)
        require(maxGapMs > 0 && maxCycleMs > 0)
        require(maxCycleMs >= maxOf(targetHoldMs, returnHoldMs))
    }
    val increasingOutbound: Boolean get() = targetAngleDegrees > initialAngleDegrees
    fun inInitial(angle: Double): Boolean = if (increasingOutbound) angle <= initialAngleDegrees else angle >= initialAngleDegrees
    fun inTarget(angle: Double): Boolean = if (increasingOutbound) angle >= targetAngleDegrees else angle <= targetAngleDegrees
}

enum class ExercisePhase { WAITING_INITIAL, INITIAL, OUTBOUND, TARGET, RETURNING, COMPLETED }
enum class PhaseInterruption { INVALID_REQUIRED_MEASUREMENT, DISCONTINUITY, GAP, PREMATURE_REVERSAL, TIMEOUT }

/** completedCycle is a one-update event, not a cumulative repetition counter. */
data class ExercisePhaseResult(
    val exerciseId: String,
    val timestampMs: Long,
    val phase: ExercisePhase,
    val cycleStartedAtMs: Long?,
    val completedCycle: Boolean = false,
    val interruption: PhaseInterruption? = null
)

/** Single sequential consumer per exercise, method and session. */
class ExerciseStateMachine(
    private val definition: ExerciseDefinition,
    private val method: MeasurementMethod,
    private val config: ExercisePhaseConfig
) {
    private var phase = ExercisePhase.WAITING_INITIAL
    private var lastTimestamp: Long? = null
    private var cycleStart: Long? = null
    private var dwellStart: Long? = null
    private var dwellSamples = 0
    private val outboundDirection = direction(config.increasingOutbound)
    private val returnDirection = direction(!config.increasingOutbound)

    private fun direction(increasing: Boolean): MovementDirection = when (definition.primaryConvention) {
        AngleConvention.KNEE_FLEXION_FROM_EXTENSION -> if (increasing) MovementDirection.FLEXING else MovementDirection.EXTENDING
        AngleConvention.SEGMENT_ANGLE -> if (increasing) MovementDirection.ANGLE_INCREASING else MovementDirection.ANGLE_DECREASING
    }

    fun reset() { lastTimestamp = null; clearCycle() }
    private fun clearDwell() { dwellStart = null; dwellSamples = 0 }
    private fun clearCycle() { phase = ExercisePhase.WAITING_INITIAL; cycleStart = null; clearDwell() }
    private fun transition(next: ExercisePhase) { phase = next; clearDwell() }
    private fun dwell(qualifies: Boolean, time: Long, duration: Long): Boolean {
        if (!qualifies) { clearDwell(); return false }
        if (dwellStart == null) dwellStart = time
        if (dwellSamples < 2) dwellSamples++
        return dwellSamples >= 2 && time - dwellStart!! >= duration
    }

    /** The movement must correspond to the same frame. Null means an old/duplicate update. */
    fun process(input: ProcessedJointFrame, movement: MovementResult): ExercisePhaseResult? {
        val frame = input.frame
        val m = movement.measurement
        require(frame.method == method && m.method == method && m.joint == definition.primaryJoint &&
            m.convention == definition.primaryConvention && m.timestampMs == frame.timestampMs) { "Incompatible exercise input" }
        val primary = frame.measurementFor(definition.primaryJoint)
        require(primary == null || primary == m) { "Movement must describe the primary frame measurement" }
        val time = frame.timestampMs
        val previousTime = lastTimestamp
        if (previousTime != null && time <= previousTime) return null
        lastTimestamp = time
        fun result(completed: Boolean = false, interruption: PhaseInterruption? = null) =
            ExercisePhaseResult(definition.id, time, phase, cycleStart, completed, interruption)
        fun abort(reason: PhaseInterruption): ExercisePhaseResult { clearCycle(); return result(interruption = reason) }
        if (definition.requiredJoints.any { frame.measurementFor(it)?.isValid != true } || !m.isValid)
            return abort(PhaseInterruption.INVALID_REQUIRED_MEASUREMENT)
        if (movement.continuityBroken || definition.requiredJoints.any { it in input.discontinuities } ||
            movement.reason in setOf(MovementReason.INITIAL_SAMPLE, MovementReason.INVALID_MEASUREMENT,
                MovementReason.DISCONTINUITY, MovementReason.GAP, MovementReason.OUTLIER))
            return abort(PhaseInterruption.DISCONTINUITY)
        if (previousTime != null && time - previousTime > config.maxGapMs) return abort(PhaseInterruption.GAP)
        // COMPLETED persists for one update only; the preceding confirmed initial dwell remains usable.
        if (phase == ExercisePhase.COMPLETED) { cycleStart = null; transition(ExercisePhase.INITIAL) }
        if (cycleStart?.let { time - it > config.maxCycleMs } == true) return abort(PhaseInterruption.TIMEOUT)
        val angle = m.angleDegrees!!
        val initial = config.inInitial(angle)
        val target = config.inTarget(angle)
        val d = if (movement.reason == MovementReason.CONFIRMED) movement.direction else MovementDirection.UNKNOWN
        when (phase) {
            ExercisePhase.WAITING_INITIAL -> if (dwell(initial && d == MovementDirection.STABLE, time, config.initialHoldMs)) transition(ExercisePhase.INITIAL)
            ExercisePhase.INITIAL -> {
                if (!initial && d == outboundDirection) {
                    cycleStart = time; transition(ExercisePhase.OUTBOUND)
                    dwell(target, time, config.targetHoldMs)
                } else if (!initial && (d == returnDirection || d == MovementDirection.STABLE)) {
                    return abort(PhaseInterruption.PREMATURE_REVERSAL)
                }
            }
            ExercisePhase.OUTBOUND -> {
                if (d == returnDirection || initial && d == MovementDirection.STABLE) return abort(PhaseInterruption.PREMATURE_REVERSAL)
                if (dwell(target && (d == outboundDirection || d == MovementDirection.STABLE), time, config.targetHoldMs)) transition(ExercisePhase.TARGET)
            }
            ExercisePhase.TARGET -> {
                if (d == returnDirection) transition(ExercisePhase.RETURNING)
                else if (!target && d == MovementDirection.STABLE) return abort(PhaseInterruption.PREMATURE_REVERSAL)
            }
            ExercisePhase.RETURNING -> {
                if (d == outboundDirection) return abort(PhaseInterruption.PREMATURE_REVERSAL)
                if (dwell(initial && d == MovementDirection.STABLE, time, config.returnHoldMs)) {
                    transition(ExercisePhase.COMPLETED); return result(completed = true)
                }
            }
            ExercisePhase.COMPLETED -> error("Completion must have been consumed")
        }
        return result()
    }
}

/** Demonstration configuration only; a clinician must establish patient-specific criteria. */
data class ExercisePhasePreset(val definition: ExerciseDefinition, val config: ExercisePhaseConfig)
object ExercisePhasePresets {
    fun squat(primary: JointType = JointType.LEFT_KNEE): ExercisePhasePreset {
        require(primary.isKnee)
        return ExercisePhasePreset(
            ExerciseDefinition("squat_demo", "Sentadilla (demostración)", primary,
                setOf(JointType.LEFT_KNEE, JointType.RIGHT_KNEE), AngleConvention.KNEE_FLEXION_FROM_EXTENSION),
            ExercisePhaseConfig(initialAngleDegrees = 15.0, targetAngleDegrees = 70.0)
        )
    }
}
