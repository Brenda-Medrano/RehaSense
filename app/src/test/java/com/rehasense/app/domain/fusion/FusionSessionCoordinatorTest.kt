package com.rehasense.app.domain.fusion

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.wearable.WearableSample
import org.junit.Test

class FusionSessionCoordinatorTest {
    private fun frame(time: Long, status: MeasurementStatus = MeasurementStatus.VALID): BiomechanicalFrameResult {
        val joint = JointType.LEFT_KNEE
        val method = MeasurementMethod.IMAGE_2D
        return BiomechanicalFrameResult(time, method, setOf(joint), listOf(JointMeasurement(joint, time,
            method, AngleConvention.KNEE_FLEXION_FROM_EXTENSION, status,
            if (status == MeasurementStatus.VALID) 60.0 else null)))
    }
    private fun sample(i: Int) = WearableSample(1, true, i, 480L + i * 20, i.toDouble(), 0.0, 9.81, i * 10.0, 0.0, 0.0)
    private class Fixture(mode: SessionMode = SessionMode.CAMERA_AND_IMU) {
        val coordinator = FusionSessionCoordinator(mode, 900)
        val sources = coordinator.sources
        val camera = coordinator.beginCamera()
    }
    private fun series(f: Fixture, imu: ImuSourceToken) {
        for (i in 1..3) check(f.sources.acceptImu(imu, sample(i), 990L + i * 20))
    }
    private fun enableAssociation(f: Fixture) {
        val s = f.sources.snapshot(1050)
        val stream = checkNotNull(s.imu).stream
        f.coordinator.setTimingEvidence(TemporalSyncEvidence(checkNotNull(s.vision).cameraStreamId,
            stream, true, 100, 20, 100, 20))
        f.coordinator.setPlacement(ImuPlacementSelection(stream, WearablePlacement.LEFT_SHANK))
    }
    private fun prepareHybrid(f: Fixture): ImuSourceToken {
        val imu = checkNotNull(f.sources.beginImu("device"))
        series(f, imu)
        // First real frame establishes the camera stream; no timing evidence yet.
        check(f.coordinator.recordFrame(f.camera, frame(1000), 0, 1010, 1050)?.sources == AnalysisSources.VISION_ONLY)
        enableAssociation(f)
        return imu
    }
    @Test fun cameraOnlyRunsWithoutSensorAndCopiesUpstreamTotal() {
        val f = Fixture(SessionMode.CAMERA_ONLY)
        check(f.sources.beginImu("device") == null)
        check(f.coordinator.recordFrame(f.camera, frame(1000), 2, 1010, 1015)?.decision == FusionDecision.CAMERA_ONLY)
        val summary = f.coordinator.finish(1100)
        check(summary.completedRepetitions == 2 && summary.coverage.visionOnly == 1L)
        check(summary.elapsedDurationMs == 200L && summary.analysisMode == SessionAnalysisMode.CAMERA_ONLY)
    }
    @Test fun requestedModeDoesNotRequireConnection() {
        val f = Fixture()
        check(f.coordinator.recordFrame(f.camera, frame(1000), 1, 1010, 1015)?.decision == FusionDecision.VISION_FALLBACK)
        val s = f.coordinator.finish(1100)
        check(s.requestedMode == SessionMode.CAMERA_AND_IMU && s.analysisMode == SessionAnalysisMode.CAMERA_ONLY)
    }
    @Test fun connectionWithoutSamplesIsNotFusion() {
        val f = Fixture(); checkNotNull(f.sources.beginImu("device"))
        f.coordinator.recordFrame(f.camera, frame(1000), 0, 1010, 1015)
        val s = checkNotNull(f.coordinator.snapshot(1015))
        check(s.imuConnected && s.analysis.quality.imu == ImuDataQuality.WAITING_FOR_DATA)
        check(s.coverage.complemented == 0L && s.coverage.total == 1L)
    }
    @Test fun historicalAssociationAndDisconnectPreserveRepetitions() {
        val f = Fixture(); val imu = prepareHybrid(f)
        val r = f.coordinator.recordFrame(f.camera, frame(1020), 3, 1050, 1050)
        check(r?.associatedImu?.match?.observation?.sample?.sequence == 2)
        f.sources.endImu(imu)
        val after = checkNotNull(f.coordinator.snapshot(1051))
        check(after.analysis.sources == AnalysisSources.VISION_ONLY && after.completedRepetitions == 3)
        check(after.endedImuSubscriptions == 1L && !after.imuConnected)
        f.coordinator.recordFrame(f.camera, frame(1060), 4, 1065, 1066)
        val summary = f.coordinator.finish(1100)
        check(summary.completedRepetitions == 4 && summary.coverage.complemented == 1L && summary.coverage.visionOnly == 2L)
        check(summary.analysisMode == SessionAnalysisMode.CAMERA_WITH_PARTIAL_IMU)
        check(summary.usableImuFrames == 2L)
        check(summary.peakAssociatedSegmentSpeed == 20.0)
        check(kotlin.math.abs(checkNotNull(summary.peakAssociatedAcceleration) - kotlin.math.sqrt(4.0 + 9.81 * 9.81)) < 1e-8)
    }
    @Test fun noEvidenceDoesNotCountIndependentImuAsComplement() {
        val f = Fixture(); val imu = checkNotNull(f.sources.beginImu("device")); series(f, imu)
        val r = f.coordinator.recordFrame(f.camera, frame(1020), 0, 1050, 1050)
        check(r?.independentImu != null && r.associatedImu == null)
        val summary = f.coordinator.finish(1060)
        check(summary.coverage.complemented == 0L && summary.usableImuFrames == 1L)
        check(summary.peakAssociatedAcceleration == null && summary.peakAssociatedSegmentSpeed == null)
    }
    @Test fun repeatedPollsDoNotInflateCoverage() {
        val f = Fixture(); prepareHybrid(f)
        repeat(10) { checkNotNull(f.coordinator.snapshot(1050)) }
        check(f.coordinator.finish(1060).coverage.total == 1L)
    }
    @Test fun duplicateOldAndRegressingFramesAreRejected() {
        val f = Fixture(); f.coordinator.recordFrame(f.camera, frame(1000), 3, 1010, 1015)
        check(f.coordinator.recordFrame(f.camera, frame(1000), 4, 1011, 1016) == null)
        check(f.coordinator.recordFrame(f.camera, frame(999), 4, 1011, 1016) == null)
        check(f.coordinator.recordFrame(f.camera, frame(1020), 2, 1025, 1026) == null)
        val s = f.coordinator.finish(1100)
        check(s.coverage.total == 1L && s.completedRepetitions == 3)
    }
    @Test fun invalidHostTimeAndForeignCameraRejected() {
        val f = Fixture(); val other = Fixture()
        check(f.coordinator.recordFrame(other.camera, frame(1000), 0, 1010, 1015) == null)
        check(f.coordinator.recordFrame(f.camera, frame(1000), 0, 899, 1015) == null)
        check(f.coordinator.recordFrame(f.camera, frame(1000), 0, 1015, 1010) == null)
        check(f.coordinator.recordFrame(f.camera, frame(1000), -1, 1010, 1015) == null)
        check(f.coordinator.finish(1100).coverage.total == 0L)
    }
    @Test fun lostVisionDoesNotCreateRepetitionsOrAngles() {
        val f = Fixture(); val imu = checkNotNull(f.sources.beginImu("device")); series(f, imu)
        f.coordinator.recordFrame(f.camera, frame(1000), 2, 1010, 1050)
        val r = f.coordinator.recordFrame(f.camera, frame(1020, MeasurementStatus.LOW_CONFIDENCE), 2, 1050, 1050)
        check(r?.sources == AnalysisSources.IMU_ONLY && r.vision == null)
        val s = f.coordinator.finish(1100)
        check(s.completedRepetitions == 2 && s.coverage.imuOnly == 1L)
    }
    @Test fun lossOfBothSourcesIsUnavailable() {
        val f = Fixture()
        check(f.coordinator.recordFrame(f.camera, frame(1000, MeasurementStatus.TRACKING_LOST), 0, 1010, 1015)?.sources == AnalysisSources.NONE)
        check(f.coordinator.finish(1100).coverage.unavailable == 1L)
    }
    @Test fun expiredImuChangesLiveStateWithoutReset() {
        val f = Fixture(); prepareHybrid(f)
        f.coordinator.recordFrame(f.camera, frame(1020), 5, 1050, 1050)
        val s = checkNotNull(f.coordinator.snapshot(1550))
        check(s.analysis.quality.imu == ImuDataQuality.STALE && s.analysis.sources == AnalysisSources.VISION_ONLY)
        check(s.completedRepetitions == 5 && s.coverage.total == 2L)
    }
    @Test fun reconnectRequiresNewEvidenceAndPlacement() {
        val f = Fixture(); val old = prepareHybrid(f)
        f.sources.endImu(old); val fresh = checkNotNull(f.sources.beginImu("device")); series(f, fresh)
        val r = f.coordinator.recordFrame(f.camera, frame(1020), 2, 1050, 1050)
        check(r?.decision == FusionDecision.TIMING_UNAVAILABLE && r.associatedImu == null)
        check(!f.sources.acceptImu(old, sample(4), 1070))
        f.sources.endImu(old)
        check(f.coordinator.finish(1100).endedImuSubscriptions == 1L)
    }
    @Test fun finalizationSealsSourcesAndIsIdempotent() {
        val f = Fixture(); val imu = prepareHybrid(f)
        val summary = f.coordinator.finish(1100)
        check(f.coordinator.finish(1200) === summary)
        check(f.coordinator.snapshot(1200) == null)
        check(f.coordinator.recordFrame(f.camera, frame(1060), 3, 1070, 1080) == null)
        check(!f.sources.acceptImu(imu, sample(4), 1070) && f.sources.beginImu("device") == null)
        check(runCatching { f.sources.beginCamera() }.isFailure)
        f.sources.endImu(imu)
        check(summary.endedImuSubscriptions == 0L)
    }
    @Test fun noFrameDoesNotInventRepetitionTotal() {
        val f = Fixture(); val s = f.coordinator.finish(900)
        check(s.completedRepetitions == null && s.coverage.total == 0L)
    }
    @Test fun cameraRebindingRequiresNewAnalysis() {
        val f = Fixture(); f.sources.endCamera(f.camera)
        check(runCatching { f.coordinator.beginCamera() }.isFailure)
        check(f.coordinator.recordFrame(f.camera, frame(1000), 0, 1010, 1015) == null)
    }
    @Test fun coverageClassificationIsBasedOnActualContribution() {
        val a = FusionFrameCoverage().including(AnalysisSources.VISION_AND_IMU)
        check(a.analysisMode == SessionAnalysisMode.CAMERA_AND_IMU)
        check(a.including(AnalysisSources.NONE).analysisMode == SessionAnalysisMode.CAMERA_WITH_PARTIAL_IMU)
        check(FusionFrameCoverage().including(AnalysisSources.IMU_ONLY).analysisMode == SessionAnalysisMode.CAMERA_ONLY)
    }
}
