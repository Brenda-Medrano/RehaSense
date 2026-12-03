package com.rehasense.app.data.camera

/** Inverse of the clockwise bitmap rotation applied before inference. */
internal object PoseRotation {
    fun toBuffer(x: Float, y: Float, width: Int, height: Int, rotation: Int): Pair<Float, Float> {
        require(width > 0 && height > 0 && x.isFinite() && y.isFinite())
        return when (rotation) {
            0 -> x to y
            90 -> y to (height - x)
            180 -> (width - x) to (height - y)
            270 -> (width - y) to x
            else -> throw IllegalArgumentException("Unsupported rotation")
        }
    }
}
