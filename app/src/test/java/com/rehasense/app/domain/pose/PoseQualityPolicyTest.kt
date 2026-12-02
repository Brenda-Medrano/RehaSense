package com.rehasense.app.domain.pose

import org.junit.Test
import org.junit.Assert.*

class PoseQualityPolicyTest {
    private fun frame(points: List<PoseLandmark>) = PoseFrame(1, 640, 480, points)
    private fun point(body: BodyLandmark, visibility: Float? = 0.8f, presence: Float? = 0.8f,
                      x: Float = 0.5f) = PoseLandmark(body, NormalizedPosition(x, 0.5f, null), null, visibility, presence)
    private val policy = PoseQualityPolicy()
    @Test fun emptyResultMeansNoPose() {
        assertEquals(PoseQualityState.NO_POSE, policy.evaluate(frame(emptyList())).state)
    }
    @Test fun sixUsablePointsMeanCompleteLowerBody() {
        val quality = policy.evaluate(frame(BodyLandmark.lowerBody.map { point(it) }))
        assertEquals(PoseQualityState.COMPLETE, quality.state)
        assertEquals(6, quality.usableCount)
        assertEquals(6, quality.expectedCount)
    }
    @Test fun missingUnknownLowAndOutsideAreNotUsable() {
        val quality = policy.evaluate(frame(listOf(
            point(BodyLandmark.LEFT_HIP),
            point(BodyLandmark.RIGHT_HIP, visibility = null),
            point(BodyLandmark.LEFT_KNEE, presence = 0.1f),
            point(BodyLandmark.RIGHT_KNEE, x = 1.1f),
            point(BodyLandmark.LEFT_ANKLE, visibility = 0.2f)
        )))
        assertEquals(PoseQualityState.PARTIAL, quality.state)
        assertEquals(1, quality.usableCount)
        assertEquals(5, quality.unusableLandmarks.size)
    }
    @Test fun detectedPoseWithoutUsableLowerBodyIsPartial() {
        val quality = policy.evaluate(frame(listOf(point(BodyLandmark.NOSE))))
        assertEquals(PoseQualityState.PARTIAL, quality.state)
        assertEquals(0, quality.usableCount)
    }
    @Test(expected = IllegalArgumentException::class) fun invalidThresholdRejected() {
        PoseQualityPolicy(minVisibility = -0.1f)
    }
    @Test fun thresholdBoundaryIsIncluded() {
        assertEquals(1, policy.evaluate(frame(listOf(point(BodyLandmark.LEFT_HIP, 0.5f, 0.5f)))).usableCount)
    }
}
