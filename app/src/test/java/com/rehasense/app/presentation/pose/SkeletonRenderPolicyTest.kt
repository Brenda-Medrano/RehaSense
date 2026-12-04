package com.rehasense.app.presentation.pose

import com.rehasense.app.domain.pose.BodyLandmark.*
import com.rehasense.app.domain.pose.*
import com.rehasense.app.data.camera.*
import org.junit.Assert.*
import org.junit.Test

class SkeletonRenderPolicyTest {
    private fun pose(vararg points: PoseLandmark) = PoseFrame(10, 100, 100, points.toList())
    private fun point(body: BodyLandmark, confidence: Float? = .9f) =
        PoseLandmark(body, NormalizedPosition(.5f, .5f, null), null, confidence, confidence)
    private fun preview(vararg points: PreviewPosePoint) = PreviewPoseFrame(10, 100, 100, points.toList())
    @Test fun topologyHasUniqueConnectionsAndLegs() {
        val edges = SkeletonTopology.edges
        assertEquals(edges.size, edges.map { setOf(it.first, it.second) }.toSet().size)
        assertTrue(edges.none { it.first == it.second })
        assertTrue(edges.contains(LEFT_HIP to LEFT_KNEE))
        assertTrue(edges.contains(RIGHT_KNEE to RIGHT_ANKLE))
    }
    @Test fun drawsOnlyReliableEndpoints() {
        val result = SkeletonRenderPolicy.build(pose(point(LEFT_HIP), point(LEFT_KNEE), point(LEFT_ANKLE, .2f)),
            preview(PreviewPosePoint(LEFT_HIP, 20f, 20f), PreviewPosePoint(LEFT_KNEE, 30f, 50f), PreviewPosePoint(LEFT_ANKLE, 40f, 80f)), 100, 100)
        assertEquals(setOf(LEFT_HIP, LEFT_KNEE), result.points.keys)
        assertEquals(listOf(LEFT_HIP to LEFT_KNEE), result.edges)
    }
    @Test fun rejectsUnknownAndOutsidePoints() {
        val result = SkeletonRenderPolicy.build(pose(point(LEFT_HIP, null), point(LEFT_KNEE)),
            preview(PreviewPosePoint(LEFT_HIP, 20f, 20f), PreviewPosePoint(LEFT_KNEE, -1f, 50f)), 100, 100)
        assertTrue(result.points.isEmpty())
    }
    @Test fun rejectsStaleOrResizedFrames() {
        val frame = preview(PreviewPosePoint(LEFT_HIP, 20f, 20f))
        assertTrue(SkeletonRenderPolicy.build(PoseFrame(11,100,100,listOf(point(LEFT_HIP))), frame,100,100).points.isEmpty())
        assertTrue(SkeletonRenderPolicy.build(pose(point(LEFT_HIP)), frame,200,100).points.isEmpty())
    }
    @Test fun clearsWithoutPose() {
        assertTrue(SkeletonRenderPolicy.build(null, preview(PreviewPosePoint(LEFT_HIP, 20f, 20f)),100,100).points.isEmpty())
    }
}
