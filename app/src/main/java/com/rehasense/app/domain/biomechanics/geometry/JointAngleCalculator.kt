package com.rehasense.app.domain.biomechanics.geometry

import com.rehasense.app.domain.biomechanics.model.AngleConvention
import com.rehasense.app.domain.biomechanics.model.JointMeasurement
import com.rehasense.app.domain.biomechanics.model.JointType
import com.rehasense.app.domain.biomechanics.model.MeasurementMethod
import com.rehasense.app.domain.biomechanics.model.MeasurementStatus
import kotlin.math.acos

/** Stateless geometry. Caller validates pose quality and converts 2D inputs to image pixels. */
class JointAngleCalculator(
    private val minImageSegmentPixels: Double = 1.0,
    private val minWorldSegmentMeters: Double = 0.000001
) {
    init {
        require(minImageSegmentPixels.isFinite() && minImageSegmentPixels > 0.0)
        require(minWorldSegmentMeters.isFinite() && minWorldSegmentMeters > 0.0)
    }

    fun measure(
        joint: JointType, timestampMs: Long, method: MeasurementMethod,
        convention: AngleConvention, sourceStatus: MeasurementStatus,
        first: AnglePoint?, vertex: AnglePoint?, last: AnglePoint?
    ): JointMeasurement {
        require(timestampMs >= 0) { "Timestamp must be non-negative" }
        require(convention.supports(joint)) { "Unsupported joint convention" }
        fun unavailable(status: MeasurementStatus) = JointMeasurement(joint, timestampMs, method, convention, status)
        if (sourceStatus != MeasurementStatus.VALID) return unavailable(sourceStatus)
        if (first == null || vertex == null || last == null) return unavailable(MeasurementStatus.MISSING_LANDMARK)
        if (!valid(first, method) || !valid(vertex, method) || !valid(last, method)) return unavailable(MeasurementStatus.INVALID_COORDINATES)
        val u = difference(first, vertex)
        val v = difference(last, vertex)
        val uLength = u.length()
        val vLength = v.length()
        val minimum = when (method) {
            MeasurementMethod.IMAGE_2D -> minImageSegmentPixels
            MeasurementMethod.WORLD_3D_ESTIMATE -> minWorldSegmentMeters
        }
        if (!uLength.isFinite() || !vLength.isFinite() || uLength < minimum || vLength < minimum) return unavailable(MeasurementStatus.INVALID_GEOMETRY)
        // Normalize before multiplying to avoid overflow in dot products and length products.
        val cosine = (u.x / uLength) * (v.x / vLength) +
            (u.y / uLength) * (v.y / vLength) + (u.z / uLength) * (v.z / vLength)
        if (!cosine.isFinite()) return unavailable(MeasurementStatus.INVALID_GEOMETRY)
        val internal = Math.toDegrees(acos(cosine.coerceIn(-1.0, 1.0)))
        val angle = when (convention) {
            AngleConvention.SEGMENT_ANGLE -> internal
            AngleConvention.KNEE_FLEXION_FROM_EXTENSION -> 180.0 - internal
        }.coerceIn(0.0, 180.0)
        return JointMeasurement(joint, timestampMs, method, convention, MeasurementStatus.VALID, angle)
    }

    private fun valid(point: AnglePoint, method: MeasurementMethod): Boolean =
        point.x.isFinite() && point.y.isFinite() && when (method) {
            MeasurementMethod.IMAGE_2D -> point.z == null
            MeasurementMethod.WORLD_3D_ESTIMATE -> point.z?.isFinite() == true
        }

    private fun difference(a: AnglePoint, b: AnglePoint) = Vector(a.x - b.x, a.y - b.y, (a.z ?: 0.0) - (b.z ?: 0.0))
    private data class Vector(val x: Double, val y: Double, val z: Double) {
        fun length(): Double = Math.hypot(Math.hypot(x, y), z)
    }
}
