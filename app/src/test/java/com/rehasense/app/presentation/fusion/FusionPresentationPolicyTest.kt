package com.rehasense.app.presentation.fusion

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.fusion.*
import com.rehasense.app.domain.wearable.WearableSample
import org.junit.Test

class FusionPresentationPolicyTest {
    private fun frame(time: Long, valid: Boolean = true): BiomechanicalFrameResult {
        val joint = JointType.LEFT_KNEE
        val method = MeasurementMethod.IMAGE_2D
        return BiomechanicalFrameResult(time, method, setOf(joint), listOf(JointMeasurement(joint, time,
            method, AngleConvention.KNEE_FLEXION_FROM_EXTENSION,
            if (valid) MeasurementStatus.VALID else MeasurementStatus.LOW_CONFIDENCE,
            if (valid) 60.0 else null)))
    }
    private fun sample() = WearableSample(1, true, 1, 20, 0.0, 0.0, 9.81, 20.0, 0.0, 0.0)

    @Test fun cameraOnlyDoesNotRequestBluetooth() {
        val session = FusionSessionCoordinator(SessionMode.CAMERA_ONLY, 0)
        check(!session.requestedMode.imuRequested && session.sources.beginImu("device") == null)
        val camera = session.beginCamera()
        session.recordFrame(camera, frame(100), 1, 100, 110)
        val state = checkNotNull(session.snapshot(110))
        check(FusionPresentationPolicy.analysisLabel(state.analysis.sources) == "Análisis con cámara")
        check(FusionPresentationPolicy.imuLabel(state.analysis.quality.imu) == "Sensores no solicitados")
    }

    @Test fun optedInWithoutConnectionStillUsesCamera() {
        val session = FusionSessionCoordinator(SessionMode.CAMERA_AND_IMU, 0)
        val camera = session.beginCamera()
        session.recordFrame(camera, frame(100), 2, 100, 110)
        val state = checkNotNull(session.snapshot(110))
        check(state.analysis.sources == AnalysisSources.VISION_ONLY)
        check(!FusionPresentationPolicy.showFallback(session.requestedMode, state.imuConnected, state.endedImuSubscriptions))
        check(FusionPresentationPolicy.imuLabel(state.analysis.quality.imu) == "Wearable no conectado")
    }

    @Test fun connectionAndValidPacketsDoNotClaimAssociationWithoutEvidence() {
        val session = FusionSessionCoordinator(SessionMode.CAMERA_AND_IMU, 0)
        val camera = session.beginCamera()
        val imu = checkNotNull(session.sources.beginImu("device"))
        session.recordFrame(camera, frame(100), 0, 100, 110)
        check(FusionPresentationPolicy.imuLabel(checkNotNull(session.snapshot(110)).analysis.quality.imu) == "Conectado; esperando datos")
        check(session.sources.acceptImu(imu, sample(), 120))
        val state = checkNotNull(session.snapshot(120))
        check(state.analysis.independentImu != null && state.analysis.associatedImu == null)
        check(FusionPresentationPolicy.associationLabel(state.analysis.decision)?.contains("no validada") == true)
        check(FusionPresentationPolicy.analysisLabel(state.analysis.sources) == "Análisis con cámara")
    }

    @Test fun disconnectedSessionKeepsUpstreamRepetitions() {
        val session = FusionSessionCoordinator(SessionMode.CAMERA_AND_IMU, 0)
        val camera = session.beginCamera()
        val imu = checkNotNull(session.sources.beginImu("device"))
        session.recordFrame(camera, frame(100), 3, 100, 110)
        session.sources.endImu(imu)
        val state = checkNotNull(session.snapshot(120))
        check(FusionPresentationPolicy.showFallback(session.requestedMode, state.imuConnected, state.endedImuSubscriptions))
        check(state.completedRepetitions == 3)
        check(session.recordFrame(camera, frame(130), 4, 130, 140)?.sources == AnalysisSources.VISION_ONLY)
        check(session.finish(150).completedRepetitions == 4)
    }

    @Test fun staleImuAndLossOfVisionAreExplicit() {
        val session = FusionSessionCoordinator(SessionMode.CAMERA_AND_IMU, 0)
        val camera = session.beginCamera()
        val imu = checkNotNull(session.sources.beginImu("device"))
        session.sources.acceptImu(imu, sample(), 100)
        session.recordFrame(camera, frame(100, false), 0, 100, 110)
        val first = checkNotNull(session.snapshot(110))
        check(first.analysis.sources == AnalysisSources.IMU_ONLY)
        check(FusionPresentationPolicy.analysisLabel(first.analysis.sources).contains("sin medición visual"))
        val later = checkNotNull(session.snapshot(600))
        check(later.analysis.independentImu == null)
        check(FusionPresentationPolicy.imuLabel(later.analysis.quality.imu) == "Datos IMU desactualizados")
        check(FusionPresentationPolicy.analysisLabel(later.analysis.sources) == "Esperando mediciones válidas")
    }

    @Test fun summariesDoNotCallEmptyOrImuOnlySessionsCameraAnalysis() {
        check(FusionPresentationPolicy.summaryLabel(FusionFrameCoverage()) == "Sin fotogramas analizados")
        check(FusionPresentationPolicy.summaryLabel(FusionFrameCoverage(imuOnly = 3)) == "Sin mediciones visuales válidas")
        check(FusionPresentationPolicy.summaryLabel(FusionFrameCoverage(visionOnly = 1)).contains("sin asociación IMU"))
        check(FusionPresentationPolicy.summaryLabel(FusionFrameCoverage(complemented = 2)) == "Cámara + IMU")
        check(FusionPresentationPolicy.summaryLabel(FusionFrameCoverage(visionOnly = 1, complemented = 1)).contains("parcial"))
    }

    @Test fun normalFinalizationDoesNotCountBluetoothCleanupAsInterruption() {
        val session = FusionSessionCoordinator(SessionMode.CAMERA_AND_IMU, 0)
        val camera = session.beginCamera()
        val imu = checkNotNull(session.sources.beginImu("device"))
        session.recordFrame(camera, frame(100), 3, 100, 110)
        val summary = session.finish(120)
        session.sources.endImu(imu)
        check(summary.endedImuSubscriptions == 0L && summary.completedRepetitions == 3)
        check(session.snapshot(130) == null)
    }

    @Test fun repeatedPresentationReadsDoNotCountFrames() {
        val session = FusionSessionCoordinator(SessionMode.CAMERA_ONLY, 0)
        val camera = session.beginCamera()
        session.recordFrame(camera, frame(100), 0, 100, 110)
        repeat(20) { checkNotNull(session.snapshot(110)) }
        check(session.finish(120).coverage.total == 1L)
    }
}
