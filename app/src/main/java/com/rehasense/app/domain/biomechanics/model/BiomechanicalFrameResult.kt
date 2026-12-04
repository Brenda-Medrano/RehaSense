package com.rehasense.app.domain.biomechanics.model

enum class FrameMeasurementQuality { VALID, PARTIAL, UNAVAILABLE }

/** A result for exactly the requested joints at one timestamp and measurement method. */
class BiomechanicalFrameResult(
    val timestampMs: Long,
    val method: MeasurementMethod,
    requestedJoints: Set<JointType>,
    measurements: List<JointMeasurement>
) {
    val requestedJoints: Set<JointType> = requestedJoints.toSet()
    val measurements: List<JointMeasurement> = measurements.toList()

    init {
        require(timestampMs >= 0) { "Timestamp must be non-negative" }
        require(this.requestedJoints.isNotEmpty()) { "At least one joint is required" }
        require(this.measurements.size == this.requestedJoints.size &&
            this.measurements.map { it.joint }.toSet() == this.requestedJoints) {
            "Provide exactly one measurement for every requested joint"
        }
        require(this.measurements.all { it.timestampMs == timestampMs && it.method == method }) {
            "Measurements must share frame timestamp and method"
        }
    }

    val quality: FrameMeasurementQuality = when {
        this.measurements.all { it.isValid } -> FrameMeasurementQuality.VALID
        this.measurements.any { it.isValid } -> FrameMeasurementQuality.PARTIAL
        else -> FrameMeasurementQuality.UNAVAILABLE
    }

    fun measurementFor(joint: JointType): JointMeasurement? =
        measurements.firstOrNull { it.joint == joint }
}
