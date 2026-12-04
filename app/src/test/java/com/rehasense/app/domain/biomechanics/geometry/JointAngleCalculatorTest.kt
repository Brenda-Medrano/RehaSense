package com.rehasense.app.domain.biomechanics.geometry

import com.rehasense.app.domain.biomechanics.model.*
import org.junit.Test
import kotlin.math.abs

class JointAngleCalculatorTest {
    private val calculator = JointAngleCalculator()
    private val vertex = AnglePoint(0.0, 0.0)
    private val first = AnglePoint(10.0, 0.0)
    private fun measure(
        a: AnglePoint? = first, b: AnglePoint? = vertex,
        c: AnglePoint? = AnglePoint(0.0, 10.0),
        joint: JointType = JointType.LEFT_KNEE,
        method: MeasurementMethod = MeasurementMethod.IMAGE_2D,
        convention: AngleConvention = AngleConvention.SEGMENT_ANGLE,
        status: MeasurementStatus = MeasurementStatus.VALID,
        timestamp: Long = 100L, engine: JointAngleCalculator = calculator
    ) = engine.measure(joint, timestamp, method, convention, status, a, b, c)

    private fun angle(expected: Double, result: JointMeasurement) {
        check(result.isValid && result.angleDegrees != null)
        check(abs(result.angleDegrees!! - expected) < 1e-6) { "Expected $expected, got $result" }
    }
    private fun invalid(expected: MeasurementStatus, result: JointMeasurement) {
        check(result.status == expected && result.angleDegrees == null) { "Expected $expected, got $result" }
    }
    @Test fun perpendicularSegmentsAre90Degrees() = angle(90.0, measure())
    @Test fun oppositeSegmentsAre180Degrees() = angle(180.0, measure(c = AnglePoint(-10.0, 0.0)))
    @Test fun parallelSegmentsAreZeroDegrees() = angle(0.0, measure(c = AnglePoint(20.0, 0.0)))
    @Test fun obliqueSegmentsAre45Degrees() = angle(45.0, measure(c = AnglePoint(10.0, 10.0)))
    @Test fun translatedAndRotatedCoordinatesPreserveAngle() {
        angle(90.0, measure(a = AnglePoint(20.0, 30.0), b = AnglePoint(20.0, 20.0), c = AnglePoint(10.0, 20.0)))
    }
    @Test fun kneeFlexionIsComplementOfInternalAngle() {
        val conv = AngleConvention.KNEE_FLEXION_FROM_EXTENSION
        angle(0.0, measure(c = AnglePoint(-10.0, 0.0), convention = conv))
        angle(135.0, measure(c = AnglePoint(10.0, 10.0), convention = conv))
    }
    @Test fun coincidentVertexIsInvalid() {
        invalid(MeasurementStatus.INVALID_GEOMETRY, measure(a = vertex))
        invalid(MeasurementStatus.INVALID_GEOMETRY, measure(c = vertex))
    }
    @Test fun shortSegmentsRespectMethodSpecificLimits() {
        invalid(MeasurementStatus.INVALID_GEOMETRY, measure(a = AnglePoint(0.5, 0.0)))
        angle(90.0, measure(a = AnglePoint(0.5, 0.0), engine = JointAngleCalculator(0.1, 0.001)))
    }
    @Test fun nonFiniteCoordinatesAreInvalid() {
        for (v in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            invalid(MeasurementStatus.INVALID_COORDINATES, measure(a = AnglePoint(v, 0.0)))
        }
    }
    @Test fun missingLandmarkHasNoAngle() = invalid(MeasurementStatus.MISSING_LANDMARK, measure(c = null))
    @Test fun invalidSourceStatusCannotProduceAnAngle() {
        for (status in MeasurementStatus.values().filter { it != MeasurementStatus.VALID }) invalid(status, measure(status = status))
    }
    @Test fun estimated3DUsesDepth() {
        angle(60.0, measure(a = AnglePoint(1.0, 0.0, 1.0), b = AnglePoint(0.0, 0.0, 0.0),
            c = AnglePoint(0.0, 1.0, 1.0), method = MeasurementMethod.WORLD_3D_ESTIMATE))
    }
    @Test fun coordinateSpacesCannotBeMixed() {
        invalid(MeasurementStatus.INVALID_COORDINATES, measure(a = AnglePoint(10.0, 0.0, 0.0)))
        invalid(MeasurementStatus.INVALID_COORDINATES, measure(method = MeasurementMethod.WORLD_3D_ESTIMATE))
    }
    @Test fun spatialMinimumUsesMetersNotPixels() {
        angle(90.0, measure(a = AnglePoint(0.1, 0.0, 0.0), b = AnglePoint(0.0, 0.0, 0.0),
            c = AnglePoint(0.0, 0.1, 0.0), method = MeasurementMethod.WORLD_3D_ESTIMATE))
    }
    @Test fun rectangularImageNeedsPixelScaling() {
        val expected = Math.toDegrees(kotlin.math.atan2(72.0, 128.0))
        angle(expected, measure(a = AnglePoint(128.0, 0.0), c = AnglePoint(128.0, 72.0)))
    }
    @Test fun allJointsSupportSegmentConventionAndPreserveMetadata() {
        for (joint in JointType.values()) {
            val result = measure(joint = joint, timestamp = 987L)
            angle(90.0, result)
            check(result.joint == joint && result.timestampMs == 987L && result.method == MeasurementMethod.IMAGE_2D)
        }
    }
    @Test fun callerContractRejectsInvalidConfigurationAndTimestamp() {
        check(runCatching { measure(timestamp = -1) }.exceptionOrNull() is IllegalArgumentException)
        check(runCatching { measure(joint = JointType.LEFT_HIP, convention = AngleConvention.KNEE_FLEXION_FROM_EXTENSION) }.exceptionOrNull() is IllegalArgumentException)
        for (v in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            check(runCatching { JointAngleCalculator(v, 0.001) }.exceptionOrNull() is IllegalArgumentException)
            check(runCatching { JointAngleCalculator(1.0, v) }.exceptionOrNull() is IllegalArgumentException)
        }
    }
    @Test fun overflowInCoordinateDifferenceIsRejected() {
        invalid(MeasurementStatus.INVALID_GEOMETRY, measure(a = AnglePoint(Double.MAX_VALUE, 0.0), b = AnglePoint(-Double.MAX_VALUE, 0.0)))
    }
}
