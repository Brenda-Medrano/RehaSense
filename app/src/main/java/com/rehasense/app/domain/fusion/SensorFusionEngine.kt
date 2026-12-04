package com.rehasense.app.domain.fusion

import com.rehasense.app.domain.biomechanics.model.JointType

/** Candidate placements for the lower-body joints supported by the existing engine.
 * Selection is a runtime declaration of actual placement, not anatomical calibration.
 * One wearable measures one segment; it does not directly measure any joint angle.
 */
enum class WearablePlacement(val relatedJoints: Set<JointType>) {
    LEFT_THIGH(setOf(JointType.LEFT_HIP, JointType.LEFT_KNEE)),
    RIGHT_THIGH(setOf(JointType.RIGHT_HIP, JointType.RIGHT_KNEE)),
    LEFT_SHANK(setOf(JointType.LEFT_KNEE, JointType.LEFT_ANKLE)),
    RIGHT_SHANK(setOf(JointType.RIGHT_KNEE, JointType.RIGHT_ANKLE)),
    LEFT_FOOT(setOf(JointType.LEFT_ANKLE)),
    RIGHT_FOOT(setOf(JointType.RIGHT_ANKLE))
}

/** Explicit placement for this connection/node only; reconnection requires confirmation again. */
data class ImuPlacementSelection(val stream: ImuStreamIdentity, val placement: WearablePlacement)

enum class FusionDecision {
    CAMERA_ONLY, VISION_FALLBACK, IMU_ONLY, NO_DATA, TIMING_UNAVAILABLE,
    MATCHED_FEATURE_UNAVAILABLE, PLACEMENT_REQUIRED, NO_COMPATIBLE_JOINT, COMPLEMENTED
}

/** Complementary, time-associated raw segment features, NOT a corrected joint angle.
 * Use raw features for association because P05 smoothing adds unbounded phase delay.
 */
data class AssociatedImuFeatures internal constructor(
    val match: TimedImuMatch,
    val placement: WearablePlacement,
    val relatedValidJoints: Set<JointType>,
    val accelerationIncludingGravity: ImuVector,
    val segmentAngularVelocityDegreesPerSecond: ImuVector
) {
    val accelerationMagnitude: Double get() = accelerationIncludingGravity.magnitude
    val segmentAngularSpeedDegreesPerSecond: Double get() = segmentAngularVelocityDegreesPerSecond.magnitude
}

/** Snapshot for presentation/session coordination. No mutable repetition counter here.
 * independentImu is a diagnostic reading, not a contribution to a valid visual result.
 * The visual observation remains the original estimate; partial joints stay unavailable.
 */
data class MotionFusionResult internal constructor(
    val requestedMode: SessionMode,
    val sources: AnalysisSources,
    val quality: FusionQuality,
    val temporalDecision: TemporalDecision,
    val decision: FusionDecision,
    val vision: VisionFusionObservation?,
    val independentImu: ProcessedImuObservation?,
    val associatedImu: AssociatedImuFeatures?
)

/** Feature/result-level fusion. Pure, stateless and independent of UI, BLE and storage. */
internal object SensorFusionEngine {
    fun evaluate(snapshot: PreprocessedFusionSnapshot, placement: ImuPlacementSelection?): MotionFusionResult {
        val timed = snapshot.temporal
        val source = timed.sources
        val requested = source.requestedMode.imuRequested
        val visual = source.vision?.takeIf {
            source.quality.vision in setOf(VisionDataQuality.VALID, VisionDataQuality.PARTIAL) &&
                it.frame.measurements.any { measurement -> measurement.isValid }
        }
        val latest = snapshot.latestImu?.takeIf {
            requested && source.imuConnected && source.quality.imu == ImuDataQuality.VALID &&
                it.raw == source.imu && it.raw.sample.calibrated && ImuWireRange.accepts(it.raw.sample)
        }
        val quality = source.quality.copy(alignment = timed.alignment)
        fun result(decision: FusionDecision, combined: AssociatedImuFeatures? = null): MotionFusionResult {
            val used = when {
                combined != null -> AnalysisSources.VISION_AND_IMU
                visual != null -> AnalysisSources.VISION_ONLY
                latest != null -> AnalysisSources.IMU_ONLY
                else -> AnalysisSources.NONE
            }
            return MotionFusionResult(source.requestedMode, used, quality, timed.decision, decision,
                visual, latest, combined)
        }
        if (visual == null) return result(if (latest != null) FusionDecision.IMU_ONLY else FusionDecision.NO_DATA)
        if (!requested) return result(FusionDecision.CAMERA_ONLY)
        if (latest == null) return result(FusionDecision.VISION_FALLBACK)
        val match = timed.match
        if (timed.alignment != TemporalAlignment.SYNCHRONIZED || timed.decision != TemporalDecision.MATCHED || match == null)
            return result(FusionDecision.TIMING_UNAVAILABLE)
        val matched = snapshot.matchedImu
        if (matched == null || matched.raw != match.observation || matched.raw.stream != latest.raw.stream ||
            !matched.raw.sample.calibrated || !ImuWireRange.accepts(matched.raw.sample))
            return result(FusionDecision.MATCHED_FEATURE_UNAVAILABLE)
        if (placement == null || placement.stream != matched.raw.stream)
            return result(FusionDecision.PLACEMENT_REQUIRED)
        val related = visual.frame.measurements.filter { it.isValid && it.joint in placement.placement.relatedJoints }
            .map { it.joint }.toSet()
        if (related.isEmpty()) return result(FusionDecision.NO_COMPATIBLE_JOINT)
        // Read directly from the matched real packet, not latest or filtered values.
        val s = matched.raw.sample
        return result(FusionDecision.COMPLEMENTED, AssociatedImuFeatures(match, placement.placement, related,
            ImuVector(s.ax, s.ay, s.az), ImuVector(s.gx, s.gy, s.gz)))
    }
}
