package com.rehasense.app.domain.fusion

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.wearable.WearableSample
import org.junit.Test

class TemporalSynchronizerTest {
    private fun frame(time: Long, status: MeasurementStatus = MeasurementStatus.VALID): BiomechanicalFrameResult {
        val joint = JointType.LEFT_KNEE
        val method = MeasurementMethod.IMAGE_2D
        return BiomechanicalFrameResult(time, method, setOf(joint), listOf(JointMeasurement(joint, time, method,
            AngleConvention.KNEE_FLEXION_FROM_EXTENSION, status, if (status == MeasurementStatus.VALID) 60.0 else null)))
    }
    private fun sample(seq: Int, ticks: Long, calibrated: Boolean = true) =
        WearableSample(1, calibrated, seq, ticks, 0.0, 0.0, 9.81, 1.0, 2.0, 3.0)
    private inner class Fixture {
        val sources = FusionSources(SessionMode.CAMERA_AND_IMU)
        val camera = sources.beginCamera()
        val imu = checkNotNull(sources.beginImu("device"))
        fun vision(time: Long = 1020, ingress: Long = 1050, status: MeasurementStatus = MeasurementStatus.VALID) {
            check(sources.acceptVision(camera, frame(time, status), ingress))
        }
        fun record(seq: Int, tick: Long, arrival: Long, calibrated: Boolean = true) {
            check(sources.acceptImu(imu, sample(seq, tick, calibrated), arrival))
        }
        fun series() { record(1, 500, 1010); record(2, 520, 1030); record(3, 540, 1050) }
        fun evidence(now: Long = 1050): TemporalSyncEvidence {
            val snapshot = sources.snapshot(now)
            return TemporalSyncEvidence(checkNotNull(snapshot.vision).cameraStreamId,
                checkNotNull(snapshot.imu).stream, true, 100, 20, 100, 20)
        }
    }
    @Test fun cameraOnlyNeverNeedsTimingEvidence() {
        val sources = FusionSources(SessionMode.CAMERA_ONLY)
        check(sources.acceptVision(sources.beginCamera(), frame(1000), 1010))
        val result = sources.temporalSnapshot(1010)
        check(result.alignment == TemporalAlignment.NOT_APPLICABLE && result.match == null)
        check(result.sources.vision != null)
    }
    @Test fun sameNumericTimestampDoesNotProveAlignment() {
        val f = Fixture(); f.vision(540); f.series()
        val result = f.sources.temporalSnapshot(1050)
        check(result.decision == TemporalDecision.EVIDENCE_REQUIRED && result.match == null)
        check(result.sources.imu != null && result.sources.vision != null)
    }
    @Test fun historicalSampleChosenInsteadOfLatest() {
        val f = Fixture(); f.vision(); f.series()
        val result = f.sources.temporalSnapshot(1050, f.evidence())
        val match = checkNotNull(result.match)
        check(result.alignment == TemporalAlignment.SYNCHRONIZED && result.decision == TemporalDecision.MATCHED)
        check(match.observation.sample.sequence == 2 && result.sources.imu?.sample?.sequence == 3)
        check(match.earliestCaptureElapsedMs <= 1020 && match.latestCaptureElapsedMs >= 1020)
        check(match.worstCaseSeparationMs <= 20)
    }
    @Test fun uncertainDelayCannotPassNarrowWindow() {
        val f = Fixture(); f.vision(); f.series()
        val result = f.sources.temporalSnapshot(1050, f.evidence().copy(maxImuCaptureToArrivalMs = 100, maxSeparationMs = 10))
        check(result.decision == TemporalDecision.OUTSIDE_WINDOW && result.match == null)
    }
    @Test fun unwrapUint32AndSequenceRolloverWithRealGaps() {
        val f = Fixture(); f.vision(1020, 1070)
        f.record(65534, 0xffff_fff0L, 1010); f.record(65535, 4, 1030); f.record(1, 44, 1070)
        val result = f.sources.temporalSnapshot(1070, f.evidence(1070))
        check(result.match?.observation?.sample?.sequence == 65535)
    }
    @Test fun invalidOrUnknownCameraTimeDoesNotMatch() {
        val f = Fixture(); f.vision(1020, 1050); f.series()
        check(f.sources.temporalSnapshot(1050, f.evidence().copy(cameraTimestampIsElapsedRealtime = false)).decision == TemporalDecision.CAMERA_CLOCK_UNKNOWN)
        check(f.sources.temporalSnapshot(1050, f.evidence().copy(maxCameraCaptureToIngressMs = 5)).decision == TemporalDecision.CAMERA_TIME_INVALID)
    }
    @Test fun futureCameraTimestampIsRejected() {
        val f = Fixture(); f.vision(1051, 1050); f.series()
        check(f.sources.temporalSnapshot(1050, f.evidence()).decision == TemporalDecision.CAMERA_TIME_INVALID)
    }
    @Test fun incompatibleClockProgressIsRejected() {
        val f = Fixture(); f.vision(); f.record(1, 500, 1010); f.record(2, 700, 1030); f.record(3, 900, 1050)
        check(f.sources.temporalSnapshot(1050, f.evidence()).decision == TemporalDecision.CLOCK_INCONSISTENT)
    }
    @Test fun insufficientHistoryAfterDuplicateOrBackwardTick() {
        val f = Fixture(); f.vision(); f.series(); f.record(4, 539, 1060)
        check(f.sources.temporalSnapshot(1060, f.evidence(1060)).decision == TemporalDecision.INSUFFICIENT_HISTORY)
        f.record(5, 539, 1061); f.record(5, 540, 1062)
        check(f.sources.temporalSnapshot(1062, f.evidence(1062)).decision == TemporalDecision.INSUFFICIENT_HISTORY)
    }
    @Test fun disconnectAndReconnectDiscardHistoryAndEvidence() {
        val f = Fixture(); f.vision(); f.series(); val old = f.evidence()
        f.sources.endImu(f.imu)
        check(f.sources.temporalSnapshot(1050, old).decision == TemporalDecision.NOT_APPLICABLE)
        val replacement = checkNotNull(f.sources.beginImu("device"))
        check(f.sources.acceptImu(replacement, sample(1, 1), 1060))
        check(f.sources.temporalSnapshot(1060, old).decision == TemporalDecision.EVIDENCE_REQUIRED)
        check(f.sources.temporalSnapshot(1060, f.evidence(1060)).decision == TemporalDecision.INSUFFICIENT_HISTORY)
    }
    @Test fun cameraRebindInvalidatesEvidence() {
        val f = Fixture(); f.vision(); f.series(); val old = f.evidence()
        val camera = f.sources.beginCamera()
        check(f.sources.acceptVision(camera, frame(1020), 1050))
        check(f.sources.temporalSnapshot(1050, old).decision == TemporalDecision.EVIDENCE_REQUIRED)
    }
    @Test fun invalidAndUncalibratedPacketsClearHistory() {
        val f = Fixture(); f.vision(); f.series(); val old = f.evidence()
        f.sources.markImuInvalid(f.imu, 1051)
        check(f.sources.temporalSnapshot(1051, old).decision == TemporalDecision.SOURCE_UNAVAILABLE)
        f.record(4, 560, 1070, false); f.record(5, 580, 1090)
        check(f.sources.temporalSnapshot(1090, old).decision == TemporalDecision.INSUFFICIENT_HISTORY)
    }
    @Test fun oldSamplesAndTrackingLossNeverMatch() {
        val f = Fixture(); f.vision(); f.series(); val old = f.evidence()
        check(f.sources.temporalSnapshot(1550, old).decision == TemporalDecision.SOURCE_UNAVAILABLE)
        f.vision(1060, 1070, MeasurementStatus.TRACKING_LOST)
        check(f.sources.temporalSnapshot(1070, old).decision == TemporalDecision.SOURCE_UNAVAILABLE)
    }
    @Test fun captureAgeNotJustArrivalAgeIsEnforced() {
        val f = Fixture(); f.vision(600, 650)
        f.record(1, 500, 1010); f.record(2, 520, 1030); f.record(3, 540, 1050)
        val result = f.sources.temporalSnapshot(1050, f.evidence().copy(maxImuCaptureToArrivalMs = 500, maxSeparationMs = 200))
        check(result.match == null)
    }
    @Test fun distantCaptureNotMatchedEvenWithFreshIngress() {
        val f = Fixture(); f.vision(950, 1050); f.series()
        check(f.sources.temporalSnapshot(1050, f.evidence()).decision == TemporalDecision.OUTSIDE_WINDOW)
    }
    @Test fun historyRemainsBoundedAfterLongStream() {
        val f = Fixture()
        for (i in 0..300) f.record(i, i * 20L, 1000 + i * 20L)
        f.vision(6980, 7000)
        check(f.sources.temporalSnapshot(7000, f.evidence(7000)).match != null)
    }
}
