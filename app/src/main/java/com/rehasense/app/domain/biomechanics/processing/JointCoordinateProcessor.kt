package com.rehasense.app.domain.biomechanics.processing

import com.rehasense.app.domain.biomechanics.geometry.JointAngleCalculator
import com.rehasense.app.domain.biomechanics.model.*

/** Bind to verified anatomical keys at the adapter, not detector SDK types. */
data class JointLandmarkMapping<K>(val joint: JointType, val first: K, val vertex: K, val last: K, val convention: AngleConvention) {
    init { require(convention.supports(joint)); require(setOf(first, vertex, last).size == 3) }
}

data class ProcessedJointFrame(val frame: BiomechanicalFrameResult, val discontinuities: Set<JointType>)

/** Shared point filtering followed by P03 geometry. One instance per session and method. */
class JointCoordinateProcessor<K>(mappings: List<JointLandmarkMapping<K>>, private val method: MeasurementMethod,
    config: CoordinateFilterConfig = CoordinateFilterConfig(), private val calculator: JointAngleCalculator = JointAngleCalculator()) {
    private val mappings = mappings.toList()
    private val joints = this.mappings.map { it.joint }.toSet()
    init { require(this.mappings.isNotEmpty() && joints.size == this.mappings.size) }
    private val filter = CoordinateFrameFilter(this.mappings.flatMap { listOf(it.first, it.vertex, it.last) }.toSet(), method, config)
    private val previousValid = mutableSetOf<JointType>()
    fun reset() { filter.reset(); previousValid.clear() }

    fun process(timestampMs: Long, observations: Map<K, CoordinateObservation>, imageWidth: Int? = null,
        imageHeight: Int? = null): ProcessedJointFrame? {
        val filtered = filter.process(timestampMs, observations, imageWidth, imageHeight) ?: return null
        val breaks = mutableSetOf<JointType>()
        val measurements = mappings.map { mapping ->
            // Read the same anatomical order without creating two temporary lists per joint.
            val first = filtered.points.getValue(mapping.first)
            val vertex = filtered.points.getValue(mapping.vertex)
            val last = filtered.points.getValue(mapping.last)
            val status = when {
                first.status != MeasurementStatus.VALID -> first.status
                vertex.status != MeasurementStatus.VALID -> vertex.status
                else -> last.status
            }
            val result = calculator.measure(mapping.joint, timestampMs, method, mapping.convention, status,
                first.point, vertex.point, last.point)
            // Invalid geometry also interrupts the downstream angular series.
            if (mapping.first in filtered.discontinuities || mapping.vertex in filtered.discontinuities ||
                mapping.last in filtered.discontinuities || !result.isValid || mapping.joint !in previousValid) breaks.add(mapping.joint)
            if (result.isValid) previousValid.add(mapping.joint) else previousValid.remove(mapping.joint)
            result
        }
        return ProcessedJointFrame(BiomechanicalFrameResult(timestampMs, method, joints, measurements), breaks.toSet())
    }
}
