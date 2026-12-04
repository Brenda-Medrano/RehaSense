package com.rehasense.app.presentation.pose

import com.rehasense.app.domain.pose.*
import com.rehasense.app.data.camera.*
import org.junit.Assert.*
import org.junit.Test

class LowerBodyGuidanceTest {
    private fun point(body: BodyLandmark, x: Float = .5f, confidence: Float? = .9f) =
        PoseLandmark(body, NormalizedPosition(x, .5f, null), null, confidence, confidence)
    private fun pose(points: List<PoseLandmark> = BodyLandmark.lowerBody.map { point(it) }) =
        PoseFrame(10, 100, 100, points)
    private fun preview(pose: PoseFrame, time: Long = 10, width: Int = 100) =
        PreviewPoseFrame(time, width, 100, pose.landmarks.map { PreviewPosePoint(it.body, 50f, 50f) })
    @Test fun waiting() = assertEquals(GuidanceState.WAITING, LowerBodyGuidance.evaluate(null, null, 100, 100).state)
    @Test fun noPose() = assertEquals(GuidanceState.NO_POSE, LowerBodyGuidance.evaluate(pose(emptyList()), null, 100, 100).state)
    @Test fun complete() {
        val p = pose(); val result = LowerBodyGuidance.evaluate(p, preview(p), 100, 100)
        assertEquals(GuidanceState.COMPLETE, result.state); assertEquals(6, result.usableCount)
    }
    @Test fun outside() {
        val p = pose(listOf(point(BodyLandmark.LEFT_HIP, -0.1f)))
        val result = LowerBodyGuidance.evaluate(p, preview(p), 100, 100)
        assertEquals(JointObservation.OUTSIDE, result.joints[BodyLandmark.LEFT_HIP]); assertEquals(GuidanceState.PARTIAL, result.state)
    }
    @Test fun missingAndUnknownConfidence() {
        val p = pose(listOf(point(BodyLandmark.LEFT_HIP, confidence = null)))
        val result = LowerBodyGuidance.evaluate(p, preview(p), 100, 100)
        assertEquals(JointObservation.LOW_CONFIDENCE, result.joints[BodyLandmark.LEFT_HIP])
        assertEquals(JointObservation.MISSING, result.joints[BodyLandmark.RIGHT_HIP])
    }
    @Test fun staleProjection() {
        val p = pose(); val result = LowerBodyGuidance.evaluate(p, preview(p, time = 11), 100, 100)
        assertEquals(GuidanceState.PROJECTION_PENDING, result.state); assertEquals(0, result.usableCount)
    }
    @Test fun resizedProjection() {
        val p = pose(); assertEquals(GuidanceState.PROJECTION_PENDING, LowerBodyGuidance.evaluate(p, preview(p), 200, 100).state)
    }
    @Test fun pointOutsidePreview() {
        val p = pose(); val v = preview(p).copy(points = preview(p).points.map {
            if (it.body == BodyLandmark.LEFT_KNEE) it.copy(x = -1f) else it
        })
        val result = LowerBodyGuidance.evaluate(p, v, 100, 100)
        assertEquals(5, result.usableCount); assertEquals(JointObservation.PROJECTION_UNAVAILABLE, result.joints[BodyLandmark.LEFT_KNEE])
        assertEquals(GuidanceState.PARTIAL, result.state)
    }
}
