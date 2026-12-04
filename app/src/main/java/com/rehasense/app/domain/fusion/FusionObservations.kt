package com.rehasense.app.domain.fusion

import com.rehasense.app.domain.biomechanics.model.BiomechanicalFrameResult
import com.rehasense.app.domain.biomechanics.model.FrameMeasurementQuality
import com.rehasense.app.domain.biomechanics.model.MeasurementStatus
import com.rehasense.app.domain.wearable.WearableSample

/** Wraps the existing biomechanical frame without running pose detection or computing angles again.
 * A new binding must have a new stream ID. Skipped inference must not create this observation.
 */
data class VisionFusionObservation(
    val frame: BiomechanicalFrameResult,
    val cameraStreamId: String
) {
    init { require(cameraStreamId.isNotBlank()) }

    val captureTime: FusionTimestamp get() = FusionTimestamp(frame.timestampMs, FusionClock.CAMERA_CAPTURE)

    /** Quality at capture only; freshness will be checked separately by a later stage. */
    val captureQuality: VisionDataQuality get() = when (frame.quality) {
        FrameMeasurementQuality.VALID -> VisionDataQuality.VALID
        FrameMeasurementQuality.PARTIAL -> VisionDataQuality.PARTIAL
        FrameMeasurementQuality.UNAVAILABLE -> if (frame.measurements.all {
            it.status == MeasurementStatus.LOW_CONFIDENCE || it.status == MeasurementStatus.UNKNOWN_CONFIDENCE
        }) VisionDataQuality.LOW_CONFIDENCE else VisionDataQuality.INSUFFICIENT
    }
}

/** Runtime-only identifiers. A new connection must receive a new connection ID, even for the
 * same device; clocks and sequence numbers from different connections must not be mixed.
 * Do not persist the device identifier with patient summaries.
 */
data class ImuStreamIdentity(val deviceId: String, val connectionId: String, val node: Int) {
    init {
        require(deviceId.isNotBlank() && connectionId.isNotBlank())
        require(node in 1..255) { "V1 node must fit a nonzero uint8" }
    }
}

/** Accepted decoded V1 sample, plus the Android monotonic time at reception/processing.
 * Existing units: acceleration m/s², angular velocity degrees/s. No gravity removal or
 * orientation estimate is implied. Arrival time is NOT the sensor capture time.
 */
data class ImuFusionObservation(
    val sample: WearableSample,
    val stream: ImuStreamIdentity,
    val arrivalElapsedMs: Long
) {
    init {
        require(sample.node == stream.node) { "Sample and stream node must match" }
        require(sample.sequence in 0..0xffff) { "V1 sequence must fit uint16" }
        require(sample.timestampMs in 0L..0xffff_ffffL) { "V1 timestamp must fit uint32" }
        require(arrivalElapsedMs >= 0) { "Arrival time must be non-negative" }
        require(sample.ax.isFinite() && sample.ay.isFinite() && sample.az.isFinite() &&
            sample.gx.isFinite() && sample.gy.isFinite() && sample.gz.isFinite()) {
            "Sample axes must be finite"
        }
    }

    val captureTime: FusionTimestamp get() = FusionTimestamp(sample.timestampMs, FusionClock.WEARABLE_DEVICE_UINT32)
    val arrivalTime: FusionTimestamp get() = FusionTimestamp(arrivalElapsedMs, FusionClock.ANDROID_ELAPSED_REALTIME)
}
