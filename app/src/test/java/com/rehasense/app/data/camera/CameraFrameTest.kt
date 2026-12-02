package com.rehasense.app.data.camera
import org.junit.Assert.*
import org.junit.Test
class CameraFrameTest {
    @Test fun convertsTimestampAndPreservesDimensions() {
        val frame = CameraFrame(640, 480, 90, 123456789L)
        assertEquals(123L, frame.timestampMs)
        assertEquals(640, frame.width)
        assertEquals(480, frame.height)
        assertEquals(90, frame.rotationDegrees)
    }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidDimensions() { CameraFrame(0, 480, 0, 1L) }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidRotation() { CameraFrame(640, 480, 45, 1L) }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeTimestamp() { CameraFrame(640, 480, 0, -1L) }
}
