package com.rehasense.app.data.camera

import com.rehasense.app.domain.pose.ImagePosition
import org.junit.Assert.*
import org.junit.Test

class PoseCoordinateTransformerTest {
    private fun checkPoint(expectedX: Float, expectedY: Float, actual: ImagePosition) {
        assertEquals(expectedX, actual.x, 0.001f)
        assertEquals(expectedY, actual.y, 0.001f)
    }
    @Test fun zeroRotation() = checkPoint(100f, 50f, InferenceGeometry(640, 480, 0).toBuffer(100f, 50f))
    @Test fun clockwise90() = checkPoint(100f, 50f, InferenceGeometry(640, 480, 90).toBuffer(430f, 100f))
    @Test fun clockwise180() = checkPoint(100f, 50f, InferenceGeometry(640, 480, 180).toBuffer(540f, 430f))
    @Test fun clockwise270() = checkPoint(100f, 50f, InferenceGeometry(640, 480, 270).toBuffer(50f, 540f))
    @Test fun rotatedDimensions() {
        val geometry = InferenceGeometry(640, 480, 90)
        assertEquals(480, geometry.orientedWidth)
        assertEquals(640, geometry.orientedHeight)
    }
    @Test fun scaleAndOffset() = checkPoint(50f, 45f, ViewTransform(floatArrayOf(.5f,0f,0f,0f,.5f,20f,0f,0f,1f)).map(ImagePosition(100f,50f)))
    @Test fun mirrorComesFromMatrix() = checkPoint(540f, 50f, ViewTransform(floatArrayOf(-1f,0f,640f,0f,1f,0f,0f,0f,1f)).map(ImagePosition(100f,50f)))
    @Test fun outsideCoordinatesAreNotClamped() = checkPoint(-10f, 500f, InferenceGeometry(640,480,0).toBuffer(-10f,500f))
    @Test(expected = IllegalArgumentException::class) fun invalidRotation() { InferenceGeometry(640,480,45) }
    @Test(expected = IllegalArgumentException::class) fun invalidMatrix() { ViewTransform(FloatArray(8)) }
}
