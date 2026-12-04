package com.rehasense.app.domain.fusion

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.wearable.WearableSample
import org.junit.Test

class FusionSourcesTest {
    private fun frame(timestamp: Long = 100, status: MeasurementStatus = MeasurementStatus.VALID): BiomechanicalFrameResult {
        val joint = JointType.LEFT_KNEE
        val method = MeasurementMethod.IMAGE_2D
        val measurement = JointMeasurement(joint, timestamp, method, AngleConvention.KNEE_FLEXION_FROM_EXTENSION,
            status, if (status == MeasurementStatus.VALID) 60.0 else null)
        return BiomechanicalFrameResult(timestamp, method, setOf(joint), listOf(measurement))
    }
    private fun sample(sequence: Int = 1, timestamp: Long = 42, calibrated: Boolean = true) =
        WearableSample(1, calibrated, sequence, timestamp, 0.0, 0.0, 9.81, 1.0, 2.0, 3.0)
    private fun hybrid() = FusionSources(SessionMode.CAMERA_AND_IMU)

    @Test fun cameraOnlyDoesNotRegisterWearable() {
        val sources = FusionSources(SessionMode.CAMERA_ONLY)
        check(!sources.imuRequested && sources.beginImu("device") == null)
        val camera = sources.beginCamera()
        check(sources.acceptVision(camera, frame(), 1000))
        val snapshot = sources.snapshot(1000)
        check(snapshot.vision?.frame?.measurements?.single()?.angleDegrees == 60.0)
        check(snapshot.quality == FusionQuality(VisionDataQuality.VALID, ImuDataQuality.NOT_REQUESTED, TemporalAlignment.NOT_APPLICABLE))
        check(!snapshot.imuConnected && snapshot.imu == null)
    }

    @Test fun hybridWithoutConnectionStillAcceptsVision() {
        val sources = hybrid()
        check(sources.acceptVision(sources.beginCamera(), frame(), 1000))
        val snapshot = sources.snapshot(1000)
        check(snapshot.quality.vision == VisionDataQuality.VALID)
        check(snapshot.quality.imu == ImuDataQuality.DISCONNECTED)
    }

    @Test fun subscriptionAloneIsNotValidData() {
        val sources = hybrid()
        check(sources.imuRequested)
        checkNotNull(sources.beginImu("device"))
        val snapshot = sources.snapshot(1000)
        check(snapshot.imuConnected && snapshot.imu == null)
        check(snapshot.quality.imu == ImuDataQuality.WAITING_FOR_DATA)
    }

    @Test fun bothSourcesAreIndependentAndNeverDeclaredSynchronized() {
        val sources = hybrid()
        val original = frame(42)
        val raw = sample()
        check(sources.acceptVision(sources.beginCamera(), original, 1000))
        check(sources.acceptImu(checkNotNull(sources.beginImu("device")), raw, 1000))
        val snapshot = sources.snapshot(1001)
        check(snapshot.vision?.frame === original && snapshot.imu?.sample === raw)
        check(snapshot.visionIngressElapsedMs == 1000L && snapshot.imu?.arrivalElapsedMs == 1000L)
        check(snapshot.quality == FusionQuality(VisionDataQuality.VALID, ImuDataQuality.VALID, TemporalAlignment.NOT_EVALUATED))
    }

    @Test fun disconnectClearsOnlyImu() {
        val sources = hybrid()
        val camera = sources.beginCamera()
        val imu = checkNotNull(sources.beginImu("device"))
        check(sources.acceptVision(camera, frame(), 1000))
        check(sources.acceptImu(imu, sample(), 1000))
        sources.endImu(imu)
        check(!sources.acceptImu(imu, sample(2), 1020))
        check(sources.acceptVision(camera, frame(120), 1020))
        val snapshot = sources.snapshot(1020)
        check(snapshot.vision?.frame?.timestampMs == 120L)
        check(snapshot.imu == null && !snapshot.imuConnected && snapshot.quality.imu == ImuDataQuality.DISCONNECTED)
    }

    @Test fun reconnectCreatesNewIdentityAndRejectsOldCallbacks() {
        val sources = hybrid()
        val first = checkNotNull(sources.beginImu("device"))
        check(sources.acceptImu(first, sample(65535, 0xffff_ffffL), 1000))
        val old = checkNotNull(sources.snapshot(1000).imu).stream
        val second = checkNotNull(sources.beginImu("device"))
        check(!sources.acceptImu(first, sample(), 1020))
        sources.endImu(first)
        sources.markImuInvalid(first, 1020)
        check(sources.acceptImu(second, sample(0, 0), 1020))
        val current = checkNotNull(sources.snapshot(1020).imu).stream
        check(old.deviceId == current.deviceId && old.connectionId != current.connectionId)
    }

    @Test fun cameraRebindingRejectsOldFramesAndClose() {
        val sources = hybrid()
        val first = sources.beginCamera()
        check(sources.acceptVision(first, frame(200), 1000))
        val previous = checkNotNull(sources.snapshot(1000).vision).cameraStreamId
        val second = sources.beginCamera()
        check(sources.snapshot(1000).vision == null)
        check(!sources.acceptVision(first, frame(201), 1001))
        sources.endCamera(first)
        check(sources.acceptVision(second, frame(10), 1002))
        check(sources.snapshot(1002).vision?.cameraStreamId != previous)
        sources.endCamera(second)
        check(sources.snapshot(1003).vision == null)
    }

    @Test fun freshnessUsesHostTimeNotRawDeviceOrCameraClocks() {
        val sources = hybrid()
        check(sources.acceptVision(sources.beginCamera(), frame(999_999), 1000))
        check(sources.acceptImu(checkNotNull(sources.beginImu("device")), sample(timestamp = 0xffff_ffffL), 1000))
        check(sources.snapshot(1499).quality.imu == ImuDataQuality.VALID)
        val imuStale = sources.snapshot(1500)
        check(imuStale.quality.imu == ImuDataQuality.STALE && imuStale.imu == null)
        check(imuStale.vision != null && imuStale.imuConnected)
        val bothStale = sources.snapshot(2000)
        check(bothStale.quality.vision == VisionDataQuality.STALE && bothStale.vision == null)
    }

    @Test fun invalidClockCannotMakeDataFresh() {
        val sources = hybrid()
        check(sources.acceptVision(sources.beginCamera(), frame(), 1000))
        check(sources.acceptImu(checkNotNull(sources.beginImu("device")), sample(), 1000))
        val snapshot = sources.snapshot(999)
        check(snapshot.quality.vision == VisionDataQuality.INVALID && snapshot.vision == null)
        check(snapshot.quality.imu == ImuDataQuality.INVALID && snapshot.imu == null)
    }

    @Test fun uncalibratedPacketIsNotUsableAndValidPacketRecovers() {
        val sources = hybrid()
        val token = checkNotNull(sources.beginImu("device"))
        check(sources.acceptImu(token, sample(calibrated = false), 1000))
        check(sources.snapshot(1000).quality.imu == ImuDataQuality.UNCALIBRATED)
        check(sources.snapshot(1000).imu == null)
        check(sources.acceptImu(token, sample(2), 1020))
        check(sources.snapshot(1020).quality.imu == ImuDataQuality.VALID)
    }

    @Test fun invalidPacketClearsImuButNotVisionAndNextValidPacketRecovers() {
        val sources = hybrid()
        check(sources.acceptVision(sources.beginCamera(), frame(), 1000))
        val token = checkNotNull(sources.beginImu("device"))
        check(sources.acceptImu(token, sample(), 1000))
        sources.markImuInvalid(token, 1010)
        check(sources.snapshot(1010).imu == null)
        check(sources.snapshot(1010).quality.imu == ImuDataQuality.INVALID)
        check(sources.snapshot(1010).quality.vision == VisionDataQuality.VALID)
        check(sources.acceptImu(token, sample(2), 1020))
        check(sources.snapshot(1020).imu != null)
    }

    @Test fun rejectsInvalidModelAndUnexpectedNode() {
        val sources = hybrid()
        val token = checkNotNull(sources.beginImu("device"))
        check(!sources.acceptImu(token, sample().copy(ax = Double.NaN), 1000))
        check(sources.snapshot(1000).quality.imu == ImuDataQuality.INVALID)
        check(sources.acceptImu(token, sample(2), 1020))
        check(!sources.acceptImu(token, sample(3).copy(node = 2), 1040))
        check(sources.snapshot(1040).imu == null)
        check(sources.acceptImu(token, sample(4), 1060))
    }

    @Test fun trackingLossIsRealAndDoesNotCreateAngles() {
        val sources = hybrid()
        val camera = sources.beginCamera()
        check(sources.acceptVision(camera, frame(), 1000))
        val token = checkNotNull(sources.beginImu("device"))
        check(sources.acceptImu(token, sample(), 1000))
        check(sources.acceptVision(camera, frame(120, MeasurementStatus.TRACKING_LOST), 1020))
        val snapshot = sources.snapshot(1020)
        check(snapshot.vision?.frame?.measurements?.single()?.angleDegrees == null)
        check(snapshot.quality.vision == VisionDataQuality.INSUFFICIENT)
        check(snapshot.quality.imu == ImuDataQuality.VALID)
    }

    @Test fun rejectsOutOfOrderHostEventsAndCameraCaptureTimes() {
        val sources = hybrid()
        val camera = sources.beginCamera()
        val token = checkNotNull(sources.beginImu("device"))
        check(sources.acceptVision(camera, frame(100), 1000))
        check(!sources.acceptVision(camera, frame(99), 1020))
        check(!sources.acceptVision(camera, frame(120), 999))
        check(sources.acceptImu(token, sample(), 1000))
        check(!sources.acceptImu(token, sample(2), 999))
        sources.markImuInvalid(token, 999)
        check(sources.snapshot(1000).vision?.frame?.timestampMs == 100L)
        check(sources.snapshot(1000).imu?.sample?.sequence == 1)
    }

    @Test fun sourceUpdatesDoNotRequireNetworkOrAndroidRuntime() {
        val sources = FusionSources(SessionMode.CAMERA_ONLY, SourceFreshnessPolicy(20, 10))
        check(sources.acceptVision(sources.beginCamera(), frame(), 1000))
        check(sources.snapshot(1019).vision != null)
        check(sources.snapshot(1020).vision == null)
        check(runCatching { SourceFreshnessPolicy(0, 10) }.isFailure)
    }
}
