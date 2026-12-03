package com.rehasense.app.data.camera

import com.rehasense.app.domain.pose.ImagePosition

internal data class InferenceGeometry(
    val width: Int,
    val height: Int,
    val rotationDegrees: Int
) {
    init {
        require(width > 0 && height > 0) {
            "Image dimensions must be positive"
        }

        require(rotationDegrees in setOf(0, 90, 180, 270)) {
            "Unsupported image rotation"
        }
    }

    val orientedWidth: Int
        get() = when (rotationDegrees) {
            90, 270 -> height
            else -> width
        }

    val orientedHeight: Int
        get() = when (rotationDegrees) {
            90, 270 -> width
            else -> height
        }

    fun toBuffer(x: Float, y: Float): ImagePosition {
        val (bufferX, bufferY) = PoseRotation.toBuffer(
            x = x,
            y = y,
            width = width,
            height = height,
            rotation = rotationDegrees
        )

        return ImagePosition(bufferX, bufferY)
    }
}
