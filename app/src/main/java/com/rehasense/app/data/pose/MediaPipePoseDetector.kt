package com.rehasense.app.data.pose

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.rehasense.app.domain.pose.PoseFrame
import com.rehasense.app.domain.pose.WorldPosition

/** Create, invoke and close on the same camera analysis executor. No image is retained by this class. */
internal class MediaPipePoseDetector(context: Context, private val minIntervalMs: Long = 100L) : AutoCloseable {
    init { require(minIntervalMs > 0) }
    private val detector = PoseLandmarker.createFromOptions(context.applicationContext,
        PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("pose_landmarker_lite.task").build())
            .setRunningMode(RunningMode.VIDEO)
            .setNumPoses(1)
            .setMinPoseDetectionConfidence(0.5f)
            .setMinPosePresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .build())
    private var lastTimestamp = -1L
    var lastModelDurationNs: Long? = null
        private set

    /** Null means skipped frame, not absence of a pose. */
    fun detect(image: ImageProxy): PoseFrame? {
        lastModelDurationNs = null
        val timestamp = image.imageInfo.timestamp / 1_000_000L
        if (timestamp <= lastTimestamp || (lastTimestamp >= 0 && timestamp - lastTimestamp < minIntervalMs)) return null
        lastTimestamp = timestamp
        val original = image.toBitmap()
        val rotated = try {
            val degrees = image.imageInfo.rotationDegrees
            if (degrees == 0) original else Bitmap.createBitmap(original, 0, 0, original.width, original.height,
                Matrix().apply { postRotate(degrees.toFloat()) }, true)
        } catch (error: Exception) {
            original.recycle()
            throw error
        }
        if (rotated !== original) original.recycle()
        val width = rotated.width
        val height = rotated.height
        val mpImage = try { BitmapImageBuilder(rotated).build() } catch (error: Exception) {
            rotated.recycle()
            throw error
        }
        try {
            val modelStart = SystemClock.elapsedRealtimeNanos()
            val result = detector.detectForVideo(mpImage, timestamp)
            lastModelDurationNs = SystemClock.elapsedRealtimeNanos() - modelStart
            val points = result.landmarks().firstOrNull().orEmpty().map {
                RawPosePoint(it.x(), it.y(), it.z(), it.visibility().orElse(null), it.presence().orElse(null))
            }
            val world = result.worldLandmarks().firstOrNull().orEmpty().map { WorldPosition(it.x(), it.y(), it.z()) }
            return PoseResultMapper.map(timestamp, width, height, points, world)
        } finally {
            mpImage.close()
        }
    }
    override fun close() { detector.close() }
}
