package com.rehasense.app.domain.fusion

import com.rehasense.app.data.biomechanics.CameraBiomechanicsProcessor
import com.rehasense.app.domain.biomechanics.session.AnalysisDocumentCodec
import com.rehasense.app.domain.biomechanics.session.AnalysisStoragePolicy
import com.rehasense.app.domain.biomechanics.session.toStorageFields
import com.rehasense.app.domain.pose.*
import com.rehasense.app.domain.wearable.WearableSample
import kotlin.math.*
import org.junit.Test

/** Real domain pipeline, synthetic poses and packets. No hardware accuracy is asserted. */
class FusionEndToEndTest {
    private fun pose(time: Long, angle: Int): PoseFrame {
        val a = angle * PI / 180
        val points = mutableListOf<PoseLandmark>()
        for ((side, x) in listOf(0 to .25, 1 to .65)) {
            for ((id, xy) in listOf(11 to (x to .1), 23 to (x to .3), 25 to (x to .5),
                27 to (x + .15 * sin(a) to .5 + .15 * cos(a)),
                31 to (x + .15 * sin(a) + .05 to .5 + .15 * cos(a)))) {
                points.add(PoseLandmark(BodyLandmark.fromId(id + side)!!,
                    NormalizedPosition(xy.first.toFloat(), xy.second.toFloat(), null), null, .9f, .9f))
            }
        }
        return PoseFrame(time, 1000, 1000, points)
    }
    private fun sample(i: Int, tick: Long = i * 20L) = WearableSample(
        1, true, i and 0xffff, tick and 0xffff_ffffL, 1.0, 0.0, 9.81, 20.0, 0.0, 0.0)

    private fun exercise(mode: SessionMode, connect: Boolean, disconnect: Boolean, syntheticEvidence: Boolean = false): Map<*, *> {
        val coordinator = FusionSessionCoordinator(mode, 0)
        val camera = coordinator.beginCamera()
        val processor = CameraBiomechanicsProcessor()
        val imu = if (connect) checkNotNull(coordinator.sources.beginImu("synthetic")) else null
        val angles = List(7) { 10 } + listOf(20,30,40,50,60,70,80,90) + List(8) { 90 } +
            listOf(80,70,60,50,40,30,20,10) + List(10) { 10 }
        angles.forEachIndexed { index, angle ->
            val time = index * 100L
            if (imu != null && (!disconnect || index < 20)) {
                check(coordinator.sources.acceptImu(imu, sample(index, time), time))
            }
            if (disconnect && index == 20 && imu != null) coordinator.sources.endImu(imu)
            val update = checkNotNull(processor.process(pose(time, angle)))
            checkNotNull(coordinator.recordFrame(camera, update.result.processed.frame,
                update.result.repetition.completedRepetitions, time, time))
            if (syntheticEvidence && index == 0) {
                val sources = coordinator.sources.snapshot(time)
                val stream = checkNotNull(sources.imu).stream
                coordinator.setTimingEvidence(TemporalSyncEvidence(checkNotNull(sources.vision).cameraStreamId,
                    stream, true, 1, 5, 100, 20))
                coordinator.setPlacement(ImuPlacementSelection(stream, WearablePlacement.LEFT_SHANK))
            }
            repeat(3) { checkNotNull(coordinator.snapshot(time)) }
        }
        val original = checkNotNull(processor.finishSummary())
        val summary = coordinator.finish(angles.size * 100L)
        check(summary.coverage.total == angles.size.toLong())
        check(original.completedRepetitions == 1 && summary.completedRepetitions == 1)
        val enriched = checkNotNull(original.withFusion(summary))
        check(enriched.analysisId == original.analysisId)
        val fields = enriched.toStorageFields()
        check(fields - "fusion" == original.toStorageFields() + ("schemaVersion" to 2))
        val encoded = AnalysisDocumentCodec.encode(fields, enriched.analysisId)
        check(AnalysisStoragePolicy.samePayload(fields,
            AnalysisDocumentCodec.decode(encoded.header, encoded.parts, enriched.analysisId)))
        return fields.getValue("fusion") as Map<*, *>
    }
    @Test fun cameraOnlyFullExerciseAndStorageRoundTrip() {
        val f = exercise(SessionMode.CAMERA_ONLY, false, false)
        check(f["analysisMode"] == "CAMERA_ONLY" && f["usableImuFrames"] == 0L)
        check(f["peakAssociatedAccelerationIncludingGravity"] == null)
    }
    @Test fun optedInWithoutHardwareCanFinishAndSave() {
        val f = exercise(SessionMode.CAMERA_AND_IMU, false, false)
        check(f["requestedMode"] == "CAMERA_AND_IMU" && f["analysisMode"] == "CAMERA_ONLY")
        check(f["complementedFrames"] == 0L && f["usableImuFrames"] == 0L)
    }
    @Test fun realPipelineDisconnectKeepsRepetitionAndDoesNotInventAssociation() {
        val f = exercise(SessionMode.CAMERA_AND_IMU, true, true)
        check(f["endedImuSubscriptions"] == 1L && f["usableImuFrames"] == 20L)
        check(f["complementedFrames"] == 0L && f["peakAssociatedSegmentSpeedDegreesPerSecond"] == null)
    }
    @Test fun syntheticTimingEvidenceAllowsAssociatedMetricsToRoundTrip() {
        val f = exercise(SessionMode.CAMERA_AND_IMU, true, false, syntheticEvidence = true)
        check(f["analysisMode"] == "CAMERA_WITH_PARTIAL_IMU")
        check((f["complementedFrames"] as Long) > 0)
        check(f["peakAssociatedSegmentSpeedDegreesPerSecond"] == 20.0)
    }
    @Test fun replayCannotRefreshOrReplaceLatestMeasurement() {
        val sources = FusionSources(SessionMode.CAMERA_AND_IMU)
        val imu = checkNotNull(sources.beginImu("synthetic"))
        check(sources.acceptImu(imu, sample(1), 1000))
        check(!sources.acceptImu(imu, sample(1).copy(ax = 3.0), 1499))
        check(sources.snapshot(1499).imu?.sample?.ax == 1.0)
        check(sources.snapshot(1500).quality.imu == ImuDataQuality.STALE)
        check(sources.acceptImu(imu, sample(2), 1501))
        check(sources.snapshot(1501).imu?.sample?.sequence == 2)
    }
    @Test fun longStreamEvictsOldFeaturesAndRetainsExactRecentSample() {
        val signals = ImuSignalPreprocessor(ImuPreprocessingPolicy())
        val stream = ImuStreamIdentity("synthetic", "connection", 1)
        fun obs(i: Int) = ImuFusionObservation(sample(i), stream, i * 20L)
        repeat(10_000) { signals.record(obs(it)) }
        check(signals.find(obs(0)) == null)
        check(signals.find(obs(9898)) == null)
        check(signals.find(obs(9899))?.raw == obs(9899))
        check(signals.find(obs(9999))?.raw == obs(9999))
        signals.clear()
        check(signals.find(obs(9999)) == null)
    }
}
