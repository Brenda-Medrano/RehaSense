package com.rehasense.app.domain.biomechanics.model

import org.junit.Test

class BiomechanicalModelsTest {
    private val left = JointType.LEFT_KNEE
    private val right = JointType.RIGHT_KNEE
    private val method = MeasurementMethod.IMAGE_2D
    private val convention = AngleConvention.KNEE_FLEXION_FROM_EXTENSION

    private fun sample(
        joint: JointType = left,
        angle: Double? = 45.0,
        status: MeasurementStatus = MeasurementStatus.VALID,
        time: Long = 100L,
        source: MeasurementMethod = method,
        angleConvention: AngleConvention = convention
    ) = JointMeasurement(joint, time, source, angleConvention, status, angle)

    private fun frame(vararg values: JointMeasurement) =
        BiomechanicalFrameResult(100L, method, setOf(left, right), values.toList())

    private fun rejects(block: () -> Unit) {
        val error = runCatching(block).exceptionOrNull()
        check(error is IllegalArgumentException) { "Expected IllegalArgumentException, got $error" }
    }

    @Test fun acceptsZeroAnd180AsValidAngles() {
        check(sample(angle = 0.0).isValid)
        check(sample(angle = 180.0).angleDegrees == 180.0)
    }

    @Test fun rejectsNonFiniteAndOutOfRangeAngles() {
        for (angle in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -0.1, 180.1)) {
            rejects { sample(angle = angle) }
        }
    }

    @Test fun validMeasurementCannotBeMissing() {
        rejects { sample(angle = null) }
    }

    @Test fun unavailableMeasurementsNeverContainNumericValues() {
        for (status in MeasurementStatus.values().filter { it != MeasurementStatus.VALID }) {
            rejects { sample(status = status, angle = 0.0) }
            val unavailable = sample(status = status, angle = null)
            check(!unavailable.isValid && unavailable.angleDegrees == null)
        }
    }

    @Test fun rejectsNegativeTimestamp() {
        rejects { sample(time = -1) }
        rejects { BiomechanicalFrameResult(-1L, method, setOf(left), listOf(sample())) }
    }

    @Test fun kneeConventionCannotBeUsedForHipOrAnkle() {
        for (joint in JointType.values().filter { !it.isKnee }) {
            rejects { sample(joint = joint) }
            check(sample(joint = joint, angleConvention = AngleConvention.SEGMENT_ANGLE).isValid)
        }
    }

    @Test fun allRequestedJointsValidMeansValidFrame() {
        val result = frame(sample(), sample(joint = right))
        check(result.quality == FrameMeasurementQuality.VALID)
        check(result.measurementFor(right)?.angleDegrees == 45.0)
        check(result.measurementFor(JointType.LEFT_ANKLE) == null)
    }

    @Test fun oneInvalidJointMeansPartialFrame() {
        val result = frame(sample(), sample(joint = right, angle = null, status = MeasurementStatus.LOW_CONFIDENCE))
        check(result.quality == FrameMeasurementQuality.PARTIAL)
        check(result.measurementFor(right)?.status == MeasurementStatus.LOW_CONFIDENCE)
    }

    @Test fun allInvalidJointsMeansUnavailableFrame() {
        val result = frame(sample(angle = null, status = MeasurementStatus.TRACKING_LOST),
            sample(joint = right, angle = null, status = MeasurementStatus.TRACKING_LOST))
        check(result.quality == FrameMeasurementQuality.UNAVAILABLE)
    }

    @Test fun rejectsDuplicateMissingOrUnexpectedJoint() {
        rejects { frame(sample(), sample()) }
        rejects { frame(sample()) }
        rejects { frame(sample(), sample(joint = JointType.LEFT_HIP, angleConvention = AngleConvention.SEGMENT_ANGLE)) }
        rejects { BiomechanicalFrameResult(100L, method, emptySet(), emptyList()) }
    }

    @Test fun rejectsMixedTimestampsAndMethods() {
        rejects { frame(sample(), sample(joint = right, time = 101L)) }
        rejects { frame(sample(), sample(joint = right, source = MeasurementMethod.WORLD_3D_ESTIMATE)) }
    }

    @Test fun frameCopiesInputCollections() {
        val joints = mutableSetOf(left, right)
        val samples = mutableListOf(sample(), sample(joint = right))
        val result = BiomechanicalFrameResult(100L, method, joints, samples)
        joints.clear()
        samples.clear()
        check(result.requestedJoints.size == 2 && result.measurements.size == 2)
    }

    @Test fun exerciseRequiresPrimaryJointAndValidConvention() {
        rejects { ExerciseDefinition("", "Example", left, setOf(left), convention) }
        rejects { ExerciseDefinition("example", " ", left, setOf(left), convention) }
        rejects { ExerciseDefinition("example", "Example", left, setOf(right), convention) }
        rejects { ExerciseDefinition("example", "Example", JointType.LEFT_HIP, setOf(JointType.LEFT_HIP), convention) }
        val required = mutableSetOf(left, right)
        val exercise = ExerciseDefinition("example", "Example", left, required, convention)
        required.clear()
        check(exercise.primaryJoint == left && exercise.requiredJoints == setOf(left, right))
    }
}
