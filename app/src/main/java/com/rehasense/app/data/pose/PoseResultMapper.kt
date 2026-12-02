package com.rehasense.app.data.pose

import com.rehasense.app.domain.pose.*

/** SDK-neutral input. Optional scores are not fabricated. */
internal data class RawPosePoint(val x: Float, val y: Float, val z: Float?, val visibility: Float?, val presence: Float?)

internal object PoseResultMapper {
    fun map(timestampMs: Long, width: Int, height: Int, points: List<RawPosePoint>, world: List<WorldPosition>): PoseFrame {
        require(points.isEmpty() || points.size == 33) { "Unexpected pose landmark count" }
        require(world.isEmpty() || world.size == points.size) { "Unexpected world landmark count" }
        val landmarks = points.mapIndexed { id, point ->
            PoseLandmark(requireNotNull(BodyLandmark.fromId(id)),
                NormalizedPosition(point.x, point.y, point.z), world.getOrNull(id), point.visibility, point.presence)
        }
        return PoseFrame(timestampMs, width, height, landmarks)
    }
}
