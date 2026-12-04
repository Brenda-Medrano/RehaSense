package com.rehasense.app.presentation.fusion

import com.rehasense.app.domain.fusion.*

/** Patient-facing status never treats a BLE subscription as successful fusion. */
internal object FusionPresentationPolicy {
    fun analysisLabel(sources: AnalysisSources): String = when (sources) {
        AnalysisSources.VISION_ONLY -> "Análisis con cámara"
        AnalysisSources.VISION_AND_IMU -> "Análisis visual complementado por IMU"
        AnalysisSources.IMU_ONLY -> "Datos IMU independientes; sin medición visual"
        AnalysisSources.NONE -> "Esperando mediciones válidas"
    }

    fun imuLabel(quality: ImuDataQuality): String = when (quality) {
        ImuDataQuality.NOT_REQUESTED -> "Sensores no solicitados"
        ImuDataQuality.DISCONNECTED -> "Wearable no conectado"
        ImuDataQuality.WAITING_FOR_DATA -> "Conectado; esperando datos"
        ImuDataQuality.UNCALIBRATED -> "Sensor sin calibración indicada"
        ImuDataQuality.STALE -> "Datos IMU desactualizados"
        ImuDataQuality.INVALID -> "Datos IMU inválidos"
        ImuDataQuality.INSUFFICIENT, ImuDataQuality.PARTIAL -> "Datos IMU insuficientes o parciales"
        ImuDataQuality.VALID -> "Datos IMU disponibles"
    }

    fun visionLabel(quality: VisionDataQuality): String = when (quality) {
        VisionDataQuality.VALID -> "Mediciones visuales disponibles"
        VisionDataQuality.PARTIAL -> "Mediciones visuales parciales"
        VisionDataQuality.INSUFFICIENT, VisionDataQuality.LOW_CONFIDENCE -> "Detección visual insuficiente"
        VisionDataQuality.STALE -> "Sin mediciones visuales recientes"
        VisionDataQuality.INVALID -> "Medición visual no disponible"
    }

    fun associationLabel(decision: FusionDecision): String? = when (decision) {
        FusionDecision.TIMING_UNAVAILABLE -> "IMU independiente: sincronización temporal no validada o no disponible."
        FusionDecision.PLACEMENT_REQUIRED -> "Confirma la ubicación del sensor para esta conexión."
        FusionDecision.NO_COMPATIBLE_JOINT -> "El segmento no coincide con una articulación visual válida."
        FusionDecision.MATCHED_FEATURE_UNAVAILABLE -> "No hay una muestra IMU compatible con este fotograma."
        FusionDecision.COMPLEMENTED -> "Muestra asociada; el ángulo visual no se modifica."
        else -> null
    }

    fun showFallback(mode: SessionMode, connected: Boolean, endedSubscriptions: Long): Boolean =
        mode.imuRequested && !connected && endedSubscriptions > 0

    fun summaryLabel(coverage: FusionFrameCoverage): String = when {
        coverage.total == 0L -> "Sin fotogramas analizados"
        coverage.visualFrames == 0L -> "Sin mediciones visuales válidas"
        coverage.analysisMode == SessionAnalysisMode.CAMERA_ONLY -> "Solo cámara (sin asociación IMU)"
        coverage.analysisMode == SessionAnalysisMode.CAMERA_AND_IMU -> "Cámara + IMU"
        else -> "Cámara con asociación IMU parcial"
    }
}
