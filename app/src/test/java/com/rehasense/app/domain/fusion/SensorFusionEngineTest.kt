package com.rehasense.app.domain.fusion

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.wearable.WearableSample
import org.junit.Test

class SensorFusionEngineTest {
    private fun frame(time: Long = 1020, statuses: Map<JointType, MeasurementStatus> = mapOf(JointType.LEFT_KNEE to MeasurementStatus.VALID)): BiomechanicalFrameResult {
        val method = MeasurementMethod.IMAGE_2D
        return BiomechanicalFrameResult(time, method, statuses.keys, statuses.map { (joint, status) ->
            JointMeasurement(joint, time, method, AngleConvention.SEGMENT_ANGLE, status,
                if (status == MeasurementStatus.VALID) 60.0 else null)
        })
    }
    private fun sample(i: Int, calibrated: Boolean = true) = WearableSample(1, calibrated, i, 480L + i * 20,
        i.toDouble(), 0.0, 9.81, i * 10.0, 0.0, 0.0)
    private inner class Fixture(mode: SessionMode = SessionMode.CAMERA_AND_IMU) {
        val sources = FusionSources(mode)
        val camera = sources.beginCamera()
        val imu = sources.beginImu("device")
        fun vision(frame: BiomechanicalFrameResult = frame()) { check(sources.acceptVision(camera, frame, 1050)) }
        fun series() { for (i in 1..3) check(sources.acceptImu(checkNotNull(imu), sample(i), 990L + i * 20)) }
        fun evidence(): TemporalSyncEvidence {
            val s = sources.snapshot(1050)
            return TemporalSyncEvidence(checkNotNull(s.vision).cameraStreamId, checkNotNull(s.imu).stream, true, 100, 20, 100, 20)
        }
        fun placement(p: WearablePlacement = WearablePlacement.LEFT_SHANK) = ImuPlacementSelection(checkNotNull(sources.snapshot(1050).imu).stream, p)
        fun combined() = sources.analysisSnapshot(1050, evidence(), placement())
    }
    @Test fun cameraOnlyKeepsOriginalFrameWithoutImu() {
        val f = Fixture(SessionMode.CAMERA_ONLY); val original = frame(); f.vision(original)
        val r = f.sources.analysisSnapshot(1050)
        check(r.sources == AnalysisSources.VISION_ONLY && r.decision == FusionDecision.CAMERA_ONLY)
        check(r.vision?.frame === original && r.associatedImu == null && r.independentImu == null)
    }
    @Test fun requestedButDisconnectedStillUsesCamera() {
        val f = Fixture(); f.vision(); f.sources.endImu(checkNotNull(f.imu))
        val r = f.sources.analysisSnapshot(1050)
        check(r.sources == AnalysisSources.VISION_ONLY && r.decision == FusionDecision.VISION_FALLBACK)
    }
    @Test fun connectedWithoutSamplesDoesNotCountAsContribution() {
        val f = Fixture(); f.vision(); val r = f.sources.analysisSnapshot(1050)
        check(r.sources == AnalysisSources.VISION_ONLY && r.quality.imu == ImuDataQuality.WAITING_FOR_DATA)
    }
    @Test fun noTimingEvidenceKeepsImuIndependent() {
        val f = Fixture(); f.vision(); f.series(); val r = f.sources.analysisSnapshot(1050, placement = f.placement())
        check(r.decision == FusionDecision.TIMING_UNAVAILABLE && r.sources == AnalysisSources.VISION_ONLY)
        check(r.independentImu != null && r.associatedImu == null)
    }
    @Test fun narrowWindowRejectsAssociation() {
        val f = Fixture(); f.vision(); f.series()
        val r = f.sources.analysisSnapshot(1050, f.evidence().copy(maxImuCaptureToArrivalMs = 100, maxSeparationMs = 10), f.placement())
        check(r.sources == AnalysisSources.VISION_ONLY && r.associatedImu == null && r.temporalDecision == TemporalDecision.OUTSIDE_WINDOW)
    }
    @Test fun matchingRawHistoricalSampleComplementsOnlyRelatedJoint() {
        val f = Fixture(); val original = frame(); f.vision(original); f.series(); val r = f.combined()
        val a = checkNotNull(r.associatedImu)
        check(r.sources == AnalysisSources.VISION_AND_IMU && r.decision == FusionDecision.COMPLEMENTED)
        check(r.vision?.frame === original && a.relatedValidJoints == setOf(JointType.LEFT_KNEE))
        check(a.match.observation.sample.sequence == 2 && a.accelerationIncludingGravity.x == 2.0)
        check(a.segmentAngularSpeedDegreesPerSecond == 20.0 && r.independentImu?.raw?.sample?.sequence == 3)
    }
    @Test fun missingPlacementDoesNotCombine() {
        val f = Fixture(); f.vision(); f.series(); val r = f.sources.analysisSnapshot(1050, f.evidence())
        check(r.decision == FusionDecision.PLACEMENT_REQUIRED && r.associatedImu == null)
    }
    @Test fun differentSideOrUnrelatedSegmentDoesNotCombine() {
        val f = Fixture(); f.vision(); f.series()
        for (placement in listOf(WearablePlacement.RIGHT_SHANK, WearablePlacement.LEFT_FOOT)) {
            val r = f.sources.analysisSnapshot(1050, f.evidence(), f.placement(placement))
            check(r.decision == FusionDecision.NO_COMPATIBLE_JOINT && r.sources == AnalysisSources.VISION_ONLY)
        }
    }
    @Test fun partialFrameDoesNotInventMissingJoint() {
        val f = Fixture(); f.vision(frame(statuses = mapOf(JointType.LEFT_KNEE to MeasurementStatus.VALID,
            JointType.LEFT_ANKLE to MeasurementStatus.MISSING_LANDMARK))); f.series(); val r = f.combined()
        check(r.associatedImu?.relatedValidJoints == setOf(JointType.LEFT_KNEE))
        check(r.vision?.frame?.measurementFor(JointType.LEFT_ANKLE)?.angleDegrees == null)
        check(r.quality.vision == VisionDataQuality.PARTIAL)
    }
    @Test fun partialFrameWithOnlyUnrelatedValidJointIsNotCombined() {
        val f = Fixture(); f.vision(frame(statuses = mapOf(JointType.LEFT_KNEE to MeasurementStatus.LOW_CONFIDENCE,
            JointType.RIGHT_KNEE to MeasurementStatus.VALID))); f.series(); val r = f.combined()
        check(r.decision == FusionDecision.NO_COMPATIBLE_JOINT && r.associatedImu == null)
    }
    @Test fun trackingLossReportsIndependentImuNotJointEstimates() {
        val f = Fixture(); f.vision(frame(statuses = mapOf(JointType.LEFT_KNEE to MeasurementStatus.LOW_CONFIDENCE))); f.series()
        val r = f.sources.analysisSnapshot(1050)
        check(r.sources == AnalysisSources.IMU_ONLY && r.vision == null && r.associatedImu == null && r.independentImu != null)
    }
    @Test fun noValidSourcesProducesNoMeasurements() {
        val r = FusionSources(SessionMode.CAMERA_ONLY).analysisSnapshot(1050)
        check(r.sources == AnalysisSources.NONE && r.decision == FusionDecision.NO_DATA && r.vision == null && r.independentImu == null)
    }
    @Test fun disconnectClearsComplementWithoutChangingOriginalFrame() {
        val f = Fixture(); val original = frame(); f.vision(original); f.series(); val before = f.combined()
        f.sources.endImu(checkNotNull(f.imu)); val after = f.sources.analysisSnapshot(1050)
        check(before.associatedImu != null && after.associatedImu == null && after.independentImu == null)
        check(after.vision?.frame === original && after.sources == AnalysisSources.VISION_ONLY)
    }
    @Test fun staleImuAndStaleVisionDoNotProduceMeasurements() {
        val f = Fixture(); f.vision(); f.series()
        check(f.sources.analysisSnapshot(1550).sources == AnalysisSources.VISION_ONLY)
        check(f.sources.analysisSnapshot(2050).sources == AnalysisSources.NONE)
    }
    @Test fun placementFromOldConnectionRejected() {
        val f = Fixture(); f.vision(); f.series(); val old = f.placement()
        f.sources.endImu(checkNotNull(f.imu)); val fresh = checkNotNull(f.sources.beginImu("device"))
        for (i in 1..3) check(f.sources.acceptImu(fresh, sample(i), 990L + i * 20))
        val r = f.sources.analysisSnapshot(1050, f.evidence(), old)
        check(r.decision == FusionDecision.PLACEMENT_REQUIRED && r.associatedImu == null)
    }
    @Test fun noHistoricalFeatureNeverSubstitutesLatest() {
        val f = Fixture(); f.vision(); f.series()
        val snapshot = f.sources.preprocessedSnapshot(1050, f.evidence())
        val r = SensorFusionEngine.evaluate(snapshot.copy(matchedImu = snapshot.latestImu), f.placement())
        check(r.decision == FusionDecision.MATCHED_FEATURE_UNAVAILABLE && r.associatedImu == null)
    }
    @Test fun uncalibratedPacketClearsContribution() {
        val f = Fixture(); f.vision(); f.series(); check(f.combined().associatedImu != null)
        check(f.sources.acceptImu(checkNotNull(f.imu), sample(4, false), 1070))
        val r = f.sources.analysisSnapshot(1070)
        check(r.sources == AnalysisSources.VISION_ONLY && r.independentImu == null && r.quality.imu == ImuDataQuality.UNCALIBRATED)
    }
}
