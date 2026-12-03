package com.rehasense.app.data.camera

import androidx.camera.view.TransformExperimental
import androidx.camera.view.transform.CoordinateTransform
import androidx.camera.view.transform.OutputTransform
import com.rehasense.app.domain.pose.BodyLandmark
import com.rehasense.app.domain.pose.PoseFrame

/** Coordinates in local PreviewView pixels, never physical measurements. */
data class PreviewPosePoint(val body: BodyLandmark, val x: Float, val y: Float)
data class PreviewPoseFrame(val timestampMs: Long, val width: Int, val height: Int,
    val points: List<PreviewPosePoint>)

@androidx.annotation.OptIn(markerClass = [TransformExperimental::class])
internal object PosePreviewMapper {
    fun map(pose: PoseFrame, frame: CameraFrame, source: OutputTransform,
        target: OutputTransform, width: Int, height: Int): PreviewPoseFrame? {
        if (width <= 0 || height <= 0 || pose.timestampMs != frame.timestampMs) return null
        val swapped = frame.rotationDegrees == 90 || frame.rotationDegrees == 270
        if (pose.imageWidth != (if (swapped) frame.height else frame.width) ||
            pose.imageHeight != (if (swapped) frame.width else frame.height)) return null
        val transform = CoordinateTransform(source, target)
        val points = pose.landmarks.mapNotNull { point ->
            val pixel = point.normalized.toImage(pose.imageWidth, pose.imageHeight)
            val raw = PoseRotation.toBuffer(pixel.x, pixel.y, frame.width, frame.height, frame.rotationDegrees)
            val xy = floatArrayOf(raw.first, raw.second)
            transform.mapPoints(xy)
            if (xy[0].isFinite() && xy[1].isFinite()) PreviewPosePoint(point.body, xy[0], xy[1]) else null
        }
        return PreviewPoseFrame(pose.timestampMs, width, height, points)
    }
}
