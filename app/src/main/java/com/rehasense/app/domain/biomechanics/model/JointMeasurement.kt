package com.rehasense.app.domain.biomechanics.model

/** Outcome of a derived joint measurement, distinct from raw pose quality. */
enum class MeasurementStatus {
    VALID, MISSING_LANDMARK, LOW_CONFIDENCE, UNKNOWN_CONFIDENCE,
    TRACKING_LOST, INVALID_COORDINATES, INVALID_GEOMETRY,
    INVALID_TIMESTAMP, UNAVAILABLE
}

/** One joint estimate. Invalid samples never carry a numeric angle. */
data class JointMeasurement(
    val joint: JointType,
    val timestampMs: Long,
    val method: MeasurementMethod,
    val convention: AngleConvention,
    val status: MeasurementStatus,
    val angleDegrees: Double? = null
) {
    init {
        require(timestampMs >= 0) { "Timestamp must be non-negative" }
        require(convention.supports(joint)) { "Convention does not support joint" }
        if (status == MeasurementStatus.VALID) {
            require(angleDegrees != null && angleDegrees.isFinite() &&
                angleDegrees in 0.0..180.0) { "Valid angle must be finite and in 0..180 degrees" }
        } else {
            require(angleDegrees == null) { "Invalid measurement must not contain an angle" }
        }
    }

    val isValid: Boolean get() = status == MeasurementStatus.VALID
}
