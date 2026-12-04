package com.rehasense.app.presentation.pose

import com.rehasense.app.data.camera.PreviewPoseFrame
import com.rehasense.app.domain.pose.BodyLandmark
import com.rehasense.app.domain.pose.PoseFrame
import com.rehasense.app.domain.pose.PoseQualityPolicy

internal enum class GuidanceState { WAITING, NO_POSE, PARTIAL, PROJECTION_PENDING, COMPLETE }
internal enum class JointObservation { MISSING, OUTSIDE, LOW_CONFIDENCE, PROJECTION_UNAVAILABLE, USABLE }
internal data class LowerBodyObservation(val state: GuidanceState, val joints: Map<BodyLandmark, JointObservation>) {
    val usableCount: Int get() = joints.values.count { it == JointObservation.USABLE }
}

/** Observation readiness only, not clinical accuracy or movement correctness. */
internal object LowerBodyGuidance {
    private val policy = PoseQualityPolicy()
    fun evaluate(pose: PoseFrame?, preview: PreviewPoseFrame?, width: Int, height: Int): LowerBodyObservation {
        val expected = BodyLandmark.lowerBody.sortedBy { it.id }
        if (pose == null || pose.landmarks.isEmpty()) return LowerBodyObservation(
            if (pose == null) GuidanceState.WAITING else GuidanceState.NO_POSE,
            expected.associateWith { JointObservation.MISSING })
        val quality = policy.evaluate(pose)
        val synced = preview != null && width > 0 && height > 0 &&
            preview.timestampMs == pose.timestampMs && preview.width == width && preview.height == height
        val rendered = SkeletonRenderPolicy.build(pose, preview, width, height).points
        val joints = expected.associateWith { body ->
            val point = pose.landmark(body)
            when {
                point == null -> JointObservation.MISSING
                point.normalized.x !in 0f..1f || point.normalized.y !in 0f..1f -> JointObservation.OUTSIDE
                body !in quality.usableLandmarks -> JointObservation.LOW_CONFIDENCE
                body !in rendered -> JointObservation.PROJECTION_UNAVAILABLE
                else -> JointObservation.USABLE
            }
        }
        val state = when {
            !synced -> GuidanceState.PROJECTION_PENDING
            joints.values.all { it == JointObservation.USABLE } -> GuidanceState.COMPLETE
            else -> GuidanceState.PARTIAL
        }
        return LowerBodyObservation(state, joints)
    }
}
