package com.rehasense.app.data.camera

import com.rehasense.app.domain.pose.ImagePosition

internal class ViewTransform(values: FloatArray) {

    private val matrix = values.copyOf()

    init {
        require(matrix.size == 9) {
            "Transformation matrix must contain 9 values"
        }

        require(matrix.all { it.isFinite() }) {
            "Transformation matrix must contain finite values"
        }
    }

    fun map(point: ImagePosition): ImagePosition {
        val x = point.x
        val y = point.y

        require(x.isFinite() && y.isFinite())

        val mappedX =
            matrix[0] * x +
            matrix[1] * y +
            matrix[2]

        val mappedY =
            matrix[3] * x +
            matrix[4] * y +
            matrix[5]

        val w =
            matrix[6] * x +
            matrix[7] * y +
            matrix[8]

        require(w.isFinite() && w != 0f)

        val resultX = mappedX / w
        val resultY = mappedY / w

        require(resultX.isFinite() && resultY.isFinite())

        return ImagePosition(resultX, resultY)
    }
}
