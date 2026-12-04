package com.rehasense.app.presentation.pose

import com.rehasense.app.data.camera.PreviewPoseFrame
import com.rehasense.app.data.camera.PreviewPosePoint
import com.rehasense.app.domain.pose.BodyLandmark
import com.rehasense.app.domain.pose.PoseFrame

internal data class SkeletonRenderData(
    val points: Map<BodyLandmark, PreviewPosePoint> = emptyMap(),
    val edges: List<Pair<BodyLandmark, BodyLandmark>> = emptyList()
)

internal object SkeletonRenderPolicy {
    fun build(pose: PoseFrame?, preview: PreviewPoseFrame?, width: Int, height: Int): SkeletonRenderData {
        if (pose == null || preview == null || width <= 0 || height <= 0 ||
            pose.timestampMs != preview.timestampMs || preview.width != width || preview.height != height) return SkeletonRenderData()
        val points = preview.points.filter { projected ->
            val point = pose.landmark(projected.body)
            point != null && point.normalized.x in 0f..1f && point.normalized.y in 0f..1f &&
                (point.visibility ?: -1f) >= .5f && (point.presence ?: -1f) >= .5f &&
                projected.x in 0f..width.toFloat() && projected.y in 0f..height.toFloat()
        }.associateBy { it.body }
        return SkeletonRenderData(points, SkeletonTopology.edges.filter { it.first in points && it.second in points })
    }
}
