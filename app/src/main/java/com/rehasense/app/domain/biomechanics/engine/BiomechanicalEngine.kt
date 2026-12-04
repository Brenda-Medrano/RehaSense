package com.rehasense.app.domain.biomechanics.engine

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.processing.*
import com.rehasense.app.domain.biomechanics.movement.*
import com.rehasense.app.domain.biomechanics.exercise.*
import com.rehasense.app.domain.biomechanics.metrics.*

/** All outputs refer to the same accepted frame; consume events before UI conflation. */
data class BiomechanicalEngineResult(
    val processed: ProcessedJointFrame,
    val movements: Map<JointType, MovementResult>,
    val phase: ExercisePhaseResult,
    val repetition: RepetitionUpdate,
    val rom: RangeOfMotionUpdate,
    val velocity: AngularVelocityUpdate,
    val symmetry: SymmetryUpdate
)

/** One instance per exercise, method and session. Invoke serially off the UI thread. */
class BiomechanicalEngine<K>(
    mappings: List<JointLandmarkMapping<K>>,
    method: MeasurementMethod,
    preset: ExercisePhasePreset,
    filterConfig: CoordinateFilterConfig = CoordinateFilterConfig(),
    movementConfig: MovementConfig = MovementConfig(),
    romGoals: Map<JointType, Double> = emptyMap()
) {
    private val definition = preset.definition
    private val conventions = mappings.associate { it.joint to it.convention }
    init {
        require(mappings.size==conventions.size && definition.requiredJoints.all { it in conventions })
        require(conventions[definition.primaryJoint]==definition.primaryConvention)
    }
    private val coordinates = JointCoordinateProcessor(mappings,method,filterConfig)
    private val movements = conventions.mapValues { (joint,convention) -> MovementAnalyzer(joint,method,convention,movementConfig) }
    private val phases = ExerciseStateMachine(definition,method,preset.config)
    private val repetitions = RepetitionCounter(definition.id)
    private val ranges = RangeOfMotionCalculator(definition.id,method,conventions,romGoals)
    private val velocities = AngularVelocityCalculator(method,conventions,AngularVelocityConfig.fromMovement(movementConfig))
    private val symmetry = SymmetryAnalyzer(method,conventions,movementConfig.exitRateDegreesPerSecond)

    /** Stop upstream capture and discard queued results before resetting. */
    fun reset() {
        coordinates.reset(); movements.values.forEach { it.reset() }; phases.reset(); repetitions.reset()
        ranges.reset(); velocities.reset(); symmetry.reset()
    }

    /** Skipped inference: do not invoke. Empty observations: real loss. Null result: rejected timestamp. */
    fun process(timestampMs: Long, observations: Map<K,CoordinateObservation>, imageWidth: Int?=null,
        imageHeight: Int?=null): BiomechanicalEngineResult? {
        val frame=coordinates.process(timestampMs,observations,imageWidth,imageHeight) ?: return null
        val directions=movements.mapValues { (_,analyzer) -> checkNotNull(analyzer.process(frame)) }
        val phase=checkNotNull(phases.process(frame,directions.getValue(definition.primaryJoint)))
        val repetition=checkNotNull(repetitions.process(phase))
        val rom=checkNotNull(ranges.process(frame,phase,repetition.newRepetition))
        val velocity=checkNotNull(velocities.process(frame))
        val bilateral=checkNotNull(symmetry.process(frame,velocity))
        return BiomechanicalEngineResult(frame,directions,phase,repetition,rom,velocity,bilateral)
    }
}
