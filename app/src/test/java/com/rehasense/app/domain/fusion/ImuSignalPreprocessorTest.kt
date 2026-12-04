package com.rehasense.app.domain.fusion

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.wearable.WearableSample
import kotlin.math.abs
import kotlin.math.exp
import org.junit.Test

class ImuSignalPreprocessorTest {
    private fun sample(seq: Int = 1, ticks: Long = 100, ax: Double = 0.0, calibrated: Boolean = true) =
        WearableSample(1, calibrated, seq, ticks, ax, 0.0, 9.81, 1.0, 2.0, 3.0)
    private val stream = ImuStreamIdentity("device", "connection", 1)
    private fun obs(s: WearableSample, arrival: Long = 1000, identity: ImuStreamIdentity = stream) =
        ImuFusionObservation(s, identity, arrival)
    private fun frame(time: Long = 1020): BiomechanicalFrameResult {
        val joint = JointType.LEFT_KNEE
        val method = MeasurementMethod.IMAGE_2D
        return BiomechanicalFrameResult(time, method, setOf(joint), listOf(JointMeasurement(joint, time, method,
            AngleConvention.KNEE_FLEXION_FROM_EXTENSION, MeasurementStatus.VALID, 60.0)))
    }
    @Test fun wireLimitsAndPotentialClipping() {
        check(ImuWireRange.accepts(sample(ax = 32.766).copy(gx = -327.67)))
        for (s in listOf(sample(ax = 32.767), sample(ax = -32.768), sample(ax = 40.0),
            sample().copy(gz = -327.68), sample().copy(gy = 327.67), sample().copy(gy = Double.NaN))) {
            check(!ImuWireRange.accepts(s))
        }
    }
    @Test fun firstSampleKeepsGravityAndRawObservation() {
        val p = ImuSignalPreprocessor(ImuPreprocessingPolicy()); val raw = obs(sample())
        p.record(raw); val v = checkNotNull(p.find(raw))
        check(v.raw === raw && v.acceleration.z == 9.81 && v.smoothedAcceleration == v.acceleration)
        check(abs(v.angularVelocity.magnitude - kotlin.math.sqrt(14.0)) < 1e-9)
        check(v.filterState == ImuFilterState.INITIAL && v.missingSamplesBefore == null)
    }
    @Test fun exponentialFilterUsesCaptureDeltaNotArrivalDelta() {
        val p = ImuSignalPreprocessor(ImuPreprocessingPolicy(40)); p.record(obs(sample()))
        val next = obs(sample(2, 120, 10.0), 1035); p.record(next)
        val v = checkNotNull(p.find(next))
        check(v.acceleration.x == 10.0 && abs(v.smoothedAcceleration.x - 10.0 * (1 - exp(-0.5))) < 1e-9)
        check(v.filterState == ImuFilterState.CONTINUOUS && v.missingSamplesBefore == 0)
    }
    @Test fun filterCanBeDisabled() {
        val p = ImuSignalPreprocessor(ImuPreprocessingPolicy(0)); p.record(obs(sample()))
        val next = obs(sample(2, 120, 10.0), 1020); p.record(next)
        val v = checkNotNull(p.find(next)); check(v.filterState == ImuFilterState.BYPASSED && v.smoothedAcceleration == v.acceleration)
    }
    @Test fun sequenceGapResetsFilterWithoutFillingMissingSamples() {
        val p = ImuSignalPreprocessor(ImuPreprocessingPolicy()); p.record(obs(sample()))
        val next = obs(sample(4, 160, 10.0), 1060); p.record(next)
        val v = checkNotNull(p.find(next)); check(v.filterState == ImuFilterState.RESET_AFTER_GAP && v.missingSamplesBefore == 2)
        check(v.smoothedAcceleration == v.acceleration && p.find(obs(sample(2, 120), 1020)) == null)
    }
    @Test fun longCaptureOrArrivalGapResetsFilter() {
        for ((ticks, arrival) in listOf(220L to 1020L, 120L to 1120L)) {
            val p = ImuSignalPreprocessor(ImuPreprocessingPolicy()); p.record(obs(sample()))
            val next = obs(sample(2, ticks, 10.0), arrival); p.record(next)
            check(p.find(next)?.filterState == ImuFilterState.RESET_AFTER_GAP)
        }
    }
    @Test fun sequenceAndClockWrapPreserveContinuity() {
        val p = ImuSignalPreprocessor(ImuPreprocessingPolicy()); p.record(obs(sample(65535, 0xffff_fff0L)))
        val next = obs(sample(0, 4, 10.0), 1020); p.record(next)
        check(p.find(next)?.filterState == ImuFilterState.CONTINUOUS)
    }
    @Test fun duplicateOrBackwardClockClearsAmbiguousHistory() {
        val p = ImuSignalPreprocessor(ImuPreprocessingPolicy()); val first = obs(sample()); p.record(first)
        val next = obs(sample(2, 99, 10.0), 1020); p.record(next)
        check(p.find(first) == null && p.find(next)?.filterState == ImuFilterState.RESET_AFTER_DISCONTINUITY)
    }
    @Test fun newConnectionCannotReuseFilterState() {
        val p = ImuSignalPreprocessor(ImuPreprocessingPolicy()); val first = obs(sample()); p.record(first)
        val next = obs(sample(ax = 10.0), 1020, stream.copy(connectionId = "new")); p.record(next)
        check(p.find(first) == null && p.find(next)?.smoothedAcceleration?.x == 10.0)
    }
    @Test fun historyIsBounded() {
        val p = ImuSignalPreprocessor(ImuPreprocessingPolicy()); val first = obs(sample()); p.record(first)
        for (i in 2..150) p.record(obs(sample(i, 100L + i * 10), 1000L + i * 10))
        check(p.find(first) == null && p.find(obs(sample(150, 1600), 2500)) != null)
    }
    @Test fun invalidAndUncalibratedSamplesClearFeatures() {
        val p = ImuSignalPreprocessor(ImuPreprocessingPolicy()); val first = obs(sample()); p.record(first)
        p.record(obs(sample(2, 120, calibrated = false), 1020)); check(p.find(first) == null)
        p.record(first); p.record(obs(sample(2, 120, ax = 32.767), 1020)); check(p.find(first) == null)
    }
    @Test fun cameraOnlyDoesNotNeedPreprocessorData() {
        val sources = FusionSources(SessionMode.CAMERA_ONLY)
        check(sources.acceptVision(sources.beginCamera(), frame(), 1050))
        val snap = sources.preprocessedSnapshot(1050)
        check(snap.latestImu == null && snap.matchedImu == null && snap.temporal.sources.vision != null)
    }
    @Test fun clippingDoesNotInvalidateCameraAndRecoveryStartsFresh() {
        val sources = FusionSources(SessionMode.CAMERA_AND_IMU); val token = checkNotNull(sources.beginImu("device"))
        check(sources.acceptVision(sources.beginCamera(), frame(), 1050))
        check(sources.acceptImu(token, sample(), 1050))
        check(!sources.acceptImu(token, sample(2, 120, 32.767), 1070))
        val bad = sources.preprocessedSnapshot(1070)
        check(bad.latestImu == null && bad.temporal.sources.quality.imu == ImuDataQuality.INVALID && bad.temporal.sources.vision != null)
        check(sources.acceptImu(token, sample(3, 140, 10.0), 1090))
        check(sources.preprocessedSnapshot(1090).latestImu?.filterState == ImuFilterState.INITIAL)
    }
    @Test fun matchedFeatureIsHistoricalAndNotLatest() {
        val sources = FusionSources(SessionMode.CAMERA_AND_IMU); val token = checkNotNull(sources.beginImu("device"))
        check(sources.acceptVision(sources.beginCamera(), frame(), 1050))
        for (i in 1..3) check(sources.acceptImu(token, sample(i, 480L + i * 20, i.toDouble()), 990L + i * 20))
        val raw = sources.snapshot(1050)
        val evidence = TemporalSyncEvidence(checkNotNull(raw.vision).cameraStreamId, checkNotNull(raw.imu).stream, true, 100, 20, 100, 20)
        val independent = sources.preprocessedSnapshot(1050)
        check(independent.latestImu != null && independent.matchedImu == null)
        val matched = sources.preprocessedSnapshot(1050, evidence)
        check(matched.matchedImu?.raw == matched.temporal.match?.observation && matched.matchedImu?.raw?.sample?.sequence == 2)
        check(matched.latestImu?.raw?.sample?.sequence == 3)
    }
    @Test fun staleOrDisconnectedDataCannotLeakIntoProcessedSnapshot() {
        val sources = FusionSources(SessionMode.CAMERA_AND_IMU); val token = checkNotNull(sources.beginImu("device"))
        check(sources.acceptImu(token, sample(), 1000))
        check(sources.preprocessedSnapshot(1499).latestImu != null)
        check(sources.preprocessedSnapshot(1500).latestImu == null)
        sources.endImu(token); check(sources.preprocessedSnapshot(1500).latestImu == null)
        val next = checkNotNull(sources.beginImu("device")); check(sources.acceptImu(next, sample(ax = 10.0), 1510))
        check(sources.preprocessedSnapshot(1510).latestImu?.smoothedAcceleration?.x == 10.0)
    }
    @Test fun policyRejectsInvalidParameters() {
        check(runCatching { ImuPreprocessingPolicy(-1) }.isFailure)
        check(runCatching { ImuPreprocessingPolicy(maxContinuousGapMs = 0) }.isFailure)
    }
}
