package com.rehasense.app.presentation.biomechanics

import com.rehasense.app.data.biomechanics.LivePoseInput
import com.rehasense.app.domain.biomechanics.engine.*
import com.rehasense.app.domain.biomechanics.exercise.*
import com.rehasense.app.domain.biomechanics.metrics.*
import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.movement.MovementConfig
import com.rehasense.app.domain.biomechanics.processing.*

/** Values are null when unavailable; ROM is accumulated over accepted observations. */
data class LiveJointMetrics(val convention: AngleConvention, val status: MeasurementStatus,
    val angleDegrees: Double?, val romDegrees: Double?, val velocityDegreesPerSecond: Double?)
data class LiveBilateralMetrics(val angleDifferenceDegrees: Double?, val romDifferenceDegrees: Double?,
    val speedDifferenceDegreesPerSecond: Double?)
data class LiveBiomechanicsSnapshot(val timestampMs: Long, val method: MeasurementMethod,
    val quality: FrameMeasurementQuality, val phase: ExercisePhase, val interruption: PhaseInterruption?,
    val completedRepetitions: Int, val joints: Map<JointType, LiveJointMetrics>,
    val bilateral: Map<BilateralJoint, LiveBilateralMetrics>)
data class LiveBiomechanicsUpdate(val result: BiomechanicalEngineResult, val snapshot: LiveBiomechanicsSnapshot)

/** An opaque identity prevents callbacks queued in a prior session from entering a new one. */
class AnalysisSessionToken internal constructor()

/** Single sequential owner (background worker). All methods, including start/finish/latest,
 * must be called on that same owner. Consume result events before conflating snapshots for UI.
 * A null input means skipped inference; an empty map means actual tracking loss.
 */
class RealtimeBiomechanicsSession(private val preset: ExercisePhasePreset = ExercisePhasePresets.squat(),
    private val filterConfig: CoordinateFilterConfig = CoordinateFilterConfig(),
    private val movementConfig: MovementConfig = MovementConfig(),
    private val romGoals: Map<JointType, Double> = emptyMap()) {
    private val method = MeasurementMethod.IMAGE_2D
    private var token: AnalysisSessionToken? = null
    private var engine: BiomechanicalEngine<Int>? = null
    private var last: LiveBiomechanicsUpdate? = null

    fun start(): AnalysisSessionToken {
        check(token == null) { "Finish the active session first" }
        engine = BiomechanicalEngine(lowerBodyMappings(), method, preset, filterConfig, movementConfig, romGoals)
        last = null
        return AnalysisSessionToken().also { token = it }
    }

    fun submit(owner: AnalysisSessionToken, input: LivePoseInput?): LiveBiomechanicsUpdate? {
        if (owner !== token || input == null) return null
        val result = engine!!.process(input.timestampMs, input.observations, input.imageWidth, input.imageHeight) ?: return null
        val frame = result.processed.frame
        val joints = frame.measurements.associate { m -> m.joint to LiveJointMetrics(m.convention, m.status,
            m.angleDegrees, result.rom.sessionRanges[m.joint]?.observedRomDegrees,
            result.velocity.samples[m.joint]?.degreesPerSecond) }
        val bilateral = result.symmetry.pairs.mapValues { (_, p) -> LiveBilateralMetrics(p.angleDifferenceDegrees,
            p.summary.romDifferenceDegrees, p.speedDifferenceDegreesPerSecond) }
        val snapshot = LiveBiomechanicsSnapshot(frame.timestampMs, frame.method, frame.quality,
            result.phase.phase, result.phase.interruption, result.repetition.completedRepetitions, joints, bilateral)
        return LiveBiomechanicsUpdate(result, snapshot).also { last = it }
    }

    fun latest(owner: AnalysisSessionToken): LiveBiomechanicsSnapshot? = if (owner === token) last?.snapshot else null

    /** Returns the last accepted result; not a persisted or clinically validated session. */
    fun finish(owner: AnalysisSessionToken): BiomechanicalEngineResult? {
        if (owner !== token) return null
        val result = last?.result
        token = null; engine = null; last = null
        return result
    }

    private fun lowerBodyMappings(): List<JointLandmarkMapping<Int>> = listOf(
        JointLandmarkMapping(JointType.LEFT_HIP,11,23,25,AngleConvention.SEGMENT_ANGLE),
        JointLandmarkMapping(JointType.RIGHT_HIP,12,24,26,AngleConvention.SEGMENT_ANGLE),
        JointLandmarkMapping(JointType.LEFT_KNEE,23,25,27,AngleConvention.KNEE_FLEXION_FROM_EXTENSION),
        JointLandmarkMapping(JointType.RIGHT_KNEE,24,26,28,AngleConvention.KNEE_FLEXION_FROM_EXTENSION),
        JointLandmarkMapping(JointType.LEFT_ANKLE,25,27,31,AngleConvention.SEGMENT_ANGLE),
        JointLandmarkMapping(JointType.RIGHT_ANKLE,26,28,32,AngleConvention.SEGMENT_ANGLE)
    )
}
