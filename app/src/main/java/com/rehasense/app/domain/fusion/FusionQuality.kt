package com.rehasense.app.domain.fusion

/** Availability/quality of camera-derived joint estimates, not clinical accuracy. */
enum class VisionDataQuality { VALID, PARTIAL, INSUFFICIENT, LOW_CONFIDENCE, STALE, INVALID }

/** Availability/quality of the optional IMU. Connection alone never establishes VALID. */
enum class ImuDataQuality {
    NOT_REQUESTED, DISCONNECTED, WAITING_FOR_DATA, INSUFFICIENT,
    PARTIAL, UNCALIBRATED, INVALID, STALE, VALID
}

/** Independent quality states: poor alignment does not invalidate otherwise usable visual data. */
data class FusionQuality(
    val vision: VisionDataQuality,
    val imu: ImuDataQuality,
    val alignment: TemporalAlignment = TemporalAlignment.NOT_EVALUATED
)
