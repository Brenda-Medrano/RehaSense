package com.rehasense.app.domain.pose

/** Single-person result. Timestamp is monotonic milliseconds from the capture pipeline.
 * Dimensions describe the oriented image actually supplied to inference.
 * An empty result represents no detected pose, not a processing error.
 */
class PoseFrame(
    val timestampMs: Long,
    val imageWidth: Int,
    val imageHeight: Int,
    landmarks: List<PoseLandmark>
) {
    private val byBody = landmarks.associateBy { it.body }
    init {
        require(timestampMs >= 0)
        require(imageWidth > 0 && imageHeight > 0)
        require(byBody.size == landmarks.size) { "Duplicate anatomical landmarks" }
    }
    val landmarks: List<PoseLandmark> get() = byBody.values.toList()
    fun landmark(body: BodyLandmark): PoseLandmark? = byBody[body]
}
