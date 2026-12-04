package com.rehasense.app.domain.fusion

import com.rehasense.app.domain.biomechanics.model.BiomechanicalFrameResult

/** Counts accepted camera-result events, not UI polls or BLE packets. Coverage is by frame,
 * not by duration. Independent IMU readings do not constitute joint-analysis fusion. */
data class FusionFrameCoverage internal constructor(
    val visionOnly: Long = 0,
    val complemented: Long = 0,
    val imuOnly: Long = 0,
    val unavailable: Long = 0
) {
    val total: Long get() = visionOnly + complemented + imuOnly + unavailable
    val visualFrames: Long get() = visionOnly + complemented
    val analysisMode: SessionAnalysisMode get() = when {
        complemented == 0L -> SessionAnalysisMode.CAMERA_ONLY
        complemented == total -> SessionAnalysisMode.CAMERA_AND_IMU
        else -> SessionAnalysisMode.CAMERA_WITH_PARTIAL_IMU
    }
    internal fun including(source: AnalysisSources): FusionFrameCoverage = when (source) {
        AnalysisSources.VISION_ONLY -> copy(visionOnly = visionOnly + 1)
        AnalysisSources.VISION_AND_IMU -> copy(complemented = complemented + 1)
        AnalysisSources.IMU_ONLY -> copy(imuOnly = imuOnly + 1)
        AnalysisSources.NONE -> copy(unavailable = unavailable + 1)
    }
}

/** Runtime UI state. Preference is immutable; effective sources can change on every read.
 * Repetitions are copied from the existing biomechanical engine, never incremented here. */
data class FusionSessionSnapshot internal constructor(
    val analysis: MotionFusionResult,
    val imuConnected: Boolean,
    val completedRepetitions: Int?,
    val coverage: FusionFrameCoverage,
    val endedImuSubscriptions: Long
)

/** Runtime aggregate for P09, not a persisted record or a replacement for the Stage 4 summary.
 * Zero accepted frames means no analysis; CAMERA_ONLY then only means no complementary data.
 * A null repetition total means no frame was received, not zero completed repetitions. */
data class FusionSessionSummary internal constructor(
    val requestedMode: SessionMode,
    val elapsedDurationMs: Long,
    val completedRepetitions: Int?,
    val coverage: FusionFrameCoverage,
    val endedImuSubscriptions: Long,
    val usableImuFrames: Long,
    val peakAssociatedAcceleration: Double?,
    val peakAssociatedSegmentSpeed: Double?
) {
    val analysisMode: SessionAnalysisMode get() = coverage.analysisMode
}

/** One coordinator per analysis and camera binding. BLE can connect/reconnect independently.
 * The camera's existing worker records every accepted biomechanical result before UI conflation.
 * All state is protected by the same monitor as FusionSources, so source evaluation and
 * recording are atomic with respect to BLE events. No callbacks or Android I/O under the lock.
 * The owner must close camera/GATT resources and finalize the existing biomechanical summary;
 * finish() seals data intake but does not operate hardware or persist anything.
 */
class FusionSessionCoordinator(
    val requestedMode: SessionMode,
    private val startedElapsedMs: Long,
    freshness: SourceFreshnessPolicy = SourceFreshnessPolicy()
) {
    init { require(startedElapsedMs >= 0) }
    val sources = FusionSources(requestedMode, freshness)
    private var camera: CameraSourceToken? = null
    private var evidence: TemporalSyncEvidence? = null
    private var placement: ImuPlacementSelection? = null
    private var coverage = FusionFrameCoverage()
    private var repetitions: Int? = null
    private var usableImuFrames = 0L
    private var peakAcceleration: Double? = null
    private var peakSpeed: Double? = null
    private var lastFrameEvaluationMs: Long = startedElapsedMs
    private var finished: FusionSessionSummary? = null

    /** A new camera binding has a new upstream repetition engine. Finish this analysis first. */
    fun beginCamera(): CameraSourceToken = synchronized(sources) {
        check(finished == null && camera == null) { "Create a new coordinator for a new camera analysis" }
        sources.beginCamera().also { camera = it }
    }

    /** Only supply externally verified timing bounds for the actual stream. Null disables fusion. */
    fun setTimingEvidence(value: TemporalSyncEvidence?) = synchronized(sources) {
        if (finished == null) evidence = value
    }

    /** Explicit user-confirmed placement, scoped to the real connection/node by P06. */
    fun setPlacement(value: ImuPlacementSelection?) = synchronized(sources) {
        if (finished == null) placement = value
    }

    /** Record a real camera result exactly once, with its upstream cumulative repetition count.
     * The two host times refer to processing start and evaluation; neither is substituted for
     * capture time. A rejected frame leaves coverage and repetitions unchanged. */
    fun recordFrame(token: CameraSourceToken, frame: BiomechanicalFrameResult, completedRepetitions: Int,
        ingressElapsedMs: Long, evaluatedElapsedMs: Long): MotionFusionResult? = synchronized(sources) {
        if (finished != null || camera !== token || ingressElapsedMs < startedElapsedMs ||
            evaluatedElapsedMs < ingressElapsedMs || evaluatedElapsedMs < lastFrameEvaluationMs ||
            completedRepetitions < 0 || repetitions?.let { completedRepetitions < it } == true)
            return@synchronized null
        if (!sources.acceptVision(token, frame, ingressElapsedMs)) return@synchronized null
        val analysis = sources.analysisSnapshot(evaluatedElapsedMs, evidence, placement)
        repetitions = completedRepetitions
        coverage = coverage.including(analysis.sources)
        if (analysis.independentImu != null) usableImuFrames++
        analysis.associatedImu?.let {
            peakAcceleration = maxOf(peakAcceleration ?: it.accelerationMagnitude, it.accelerationMagnitude)
            peakSpeed = maxOf(peakSpeed ?: it.segmentAngularSpeedDegreesPerSecond, it.segmentAngularSpeedDegreesPerSecond)
        }
        lastFrameEvaluationMs = evaluatedElapsedMs
        analysis
    }

    /** A poll can expose disconnect/stale states immediately, without counting another frame. */
    fun snapshot(nowElapsedMs: Long): FusionSessionSnapshot? = synchronized(sources) {
        if (finished != null || nowElapsedMs < lastFrameEvaluationMs) return@synchronized null
        FusionSessionSnapshot(sources.analysisSnapshot(nowElapsedMs, evidence, placement),
            sources.snapshot(nowElapsedMs).imuConnected, repetitions, coverage, sources.endedSubscriptionCount())
    }

    /** Idempotent; late samples cannot change the returned summary. Call before normal GATT
     * teardown if that teardown should not be counted as an ended subscription. */
    fun finish(nowElapsedMs: Long): FusionSessionSummary = synchronized(sources) {
        finished?.let { return@synchronized it }
        require(nowElapsedMs >= lastFrameEvaluationMs)
        FusionSessionSummary(requestedMode, nowElapsedMs - startedElapsedMs, repetitions,
            coverage, sources.endedSubscriptionCount(), usableImuFrames, peakAcceleration, peakSpeed).also {
            finished = it
            evidence = null; placement = null
            sources.seal()
        }
    }
}
