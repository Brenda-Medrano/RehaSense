package com.rehasense.app.domain.fusion

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.wearable.WearablePacketV1
import com.rehasense.app.domain.wearable.WearableSample
import org.junit.Test

class FusionModelsTest {
    private fun sample() = WearableSample(1, true, 12, 20L, 0.0, 0.0, 9.81, 1.0, 2.0, 3.0)
    private fun stream() = ImuStreamIdentity("device-1", "connection-1", 1)
    private fun frame(left: MeasurementStatus, right: MeasurementStatus, timestamp: Long = 100L): BiomechanicalFrameResult {
        val method = MeasurementMethod.IMAGE_2D
        fun joint(joint: JointType, status: MeasurementStatus) = JointMeasurement(joint, timestamp, method,
            AngleConvention.KNEE_FLEXION_FROM_EXTENSION, status,
            if (status == MeasurementStatus.VALID) 65.0 else null)
        val measurements = listOf(joint(JointType.LEFT_KNEE, left), joint(JointType.RIGHT_KNEE, right))
        return BiomechanicalFrameResult(timestamp, method, measurements.map { it.joint }.toSet(), measurements)
    }
    private fun rejects(action: () -> Unit) {
        check(runCatching(action).exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun cameraModeDoesNotRequestImu() {
        check(!SessionMode.CAMERA_ONLY.imuRequested)
        check(SessionMode.CAMERA_AND_IMU.imuRequested)
        val quality = FusionQuality(VisionDataQuality.VALID, ImuDataQuality.NOT_REQUESTED, TemporalAlignment.NOT_APPLICABLE)
        check(quality.vision == VisionDataQuality.VALID)
    }

    @Test fun keepsExistingVisualMeasurement() {
        val original = frame(MeasurementStatus.VALID, MeasurementStatus.VALID)
        val observation = VisionFusionObservation(original, "camera-1")
        check(observation.frame === original)
        check(observation.frame.measurementFor(JointType.LEFT_KNEE)?.angleDegrees == 65.0)
        check(observation.captureTime == FusionTimestamp(100L, FusionClock.CAMERA_CAPTURE))
        check(observation.captureQuality == VisionDataQuality.VALID)
    }

    @Test fun distinguishesPartialAndUnavailableVision() {
        check(VisionFusionObservation(frame(MeasurementStatus.VALID, MeasurementStatus.MISSING_LANDMARK), "camera-1")
            .captureQuality == VisionDataQuality.PARTIAL)
        val absent = VisionFusionObservation(frame(MeasurementStatus.TRACKING_LOST, MeasurementStatus.MISSING_LANDMARK), "camera-1")
        check(absent.captureQuality == VisionDataQuality.INSUFFICIENT)
        check(absent.frame.measurements.all { it.angleDegrees == null })
        check(VisionFusionObservation(frame(MeasurementStatus.LOW_CONFIDENCE, MeasurementStatus.UNKNOWN_CONFIDENCE), "camera-1")
            .captureQuality == VisionDataQuality.LOW_CONFIDENCE)
    }

    @Test fun keepsDeviceCaptureAndAndroidArrivalSeparate() {
        val observation = ImuFusionObservation(sample(), stream(), 20L)
        check(observation.captureTime.milliseconds == observation.arrivalTime.milliseconds)
        check(observation.captureTime != observation.arrivalTime)
        check(observation.captureTime.clock == FusionClock.WEARABLE_DEVICE_UINT32)
        check(observation.arrivalTime.clock == FusionClock.ANDROID_ELAPSED_REALTIME)
        check(FusionTimestamp(20L, FusionClock.CAMERA_CAPTURE) != observation.arrivalTime)
    }

    @Test fun allowsUnsignedCounterBoundaryAndWrap() {
        val end = ImuFusionObservation(sample().copy(sequence = 65535, timestampMs = 0xffff_ffffL), stream(), 1_000L)
        val start = ImuFusionObservation(sample().copy(sequence = 0, timestampMs = 0L), stream(), 1_020L)
        check(end.captureTime.milliseconds == 0xffff_ffffL)
        check(start.captureTime.milliseconds == 0L)
        // Accepting both raw values is not a claim that rollover has been unwrapped or synchronized.
    }

    @Test fun rejectsInvalidClockValues() {
        rejects { FusionTimestamp(-1L, FusionClock.CAMERA_CAPTURE) }
        rejects { FusionTimestamp(0x1_0000_0000L, FusionClock.WEARABLE_DEVICE_UINT32) }
        check(FusionTimestamp(0x1_0000_0000L, FusionClock.ANDROID_ELAPSED_REALTIME).milliseconds > 0xffff_ffffL)
    }

    @Test fun rejectsInvalidSampleMetadataAndAxes() {
        rejects { ImuFusionObservation(sample().copy(node = 2), stream(), 20L) }
        rejects { ImuFusionObservation(sample().copy(sequence = -1), stream(), 20L) }
        rejects { ImuFusionObservation(sample().copy(sequence = 65536), stream(), 20L) }
        rejects { ImuFusionObservation(sample().copy(timestampMs = -1), stream(), 20L) }
        rejects { ImuFusionObservation(sample().copy(timestampMs = 0x1_0000_0000L), stream(), 20L) }
        rejects { ImuFusionObservation(sample().copy(ax = Double.NaN), stream(), 20L) }
        rejects { ImuFusionObservation(sample().copy(gz = Double.POSITIVE_INFINITY), stream(), 20L) }
        rejects { ImuFusionObservation(sample(), stream(), -1L) }
    }

    @Test fun connectionIdentitiesAreDistinct() {
        val first = stream()
        val second = first.copy(connectionId = "connection-2")
        check(first != second)
        rejects { ImuStreamIdentity("", "connection-1", 1) }
        rejects { ImuStreamIdentity("device-1", "", 1) }
        rejects { ImuStreamIdentity("device-1", "connection-1", 0) }
        rejects { ImuStreamIdentity("device-1", "connection-1", 256) }
        rejects { VisionFusionObservation(frame(MeasurementStatus.VALID, MeasurementStatus.VALID), "") }
    }

    @Test fun preservesDecodedPacketAndCalibrationFlag() {
        val bytes = "1101341204030201D2043CF652262EFB3800B2FF".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val decoded = checkNotNull(WearablePacketV1.decode(bytes))
        val observed = ImuFusionObservation(decoded, stream(), 50_000L)
        check(observed.sample === decoded)
        check(observed.sample.az == 9.81)
        check(observed.sample.gx == -12.34)
        val uncalibrated = ImuFusionObservation(decoded.copy(calibrated = false), stream(), 50_020L)
        check(!uncalibrated.sample.calibrated)
    }

    @Test fun qualityAndAlignmentRemainIndependent() {
        val mismatched = FusionQuality(VisionDataQuality.VALID, ImuDataQuality.VALID, TemporalAlignment.UNSYNCHRONIZED)
        check(mismatched.vision == VisionDataQuality.VALID && mismatched.imu == ImuDataQuality.VALID)
        check(mismatched.alignment == TemporalAlignment.UNSYNCHRONIZED)
        val disconnected = FusionQuality(VisionDataQuality.VALID, ImuDataQuality.DISCONNECTED, TemporalAlignment.NOT_APPLICABLE)
        check(disconnected.vision == VisionDataQuality.VALID)
        check(FusionQuality(VisionDataQuality.INSUFFICIENT, ImuDataQuality.VALID).alignment == TemporalAlignment.NOT_EVALUATED)
    }
}
