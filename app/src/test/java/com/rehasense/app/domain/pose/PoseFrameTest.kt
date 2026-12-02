package com.rehasense.app.domain.pose

import org.junit.Test
import org.junit.Assert.*

class PoseFrameTest {
    private fun point(id: BodyLandmark = BodyLandmark.LEFT_KNEE) =
        PoseLandmark(id, NormalizedPosition(0.25f, 0.5f, -0.1f), null, 0.8f, null)

    @Test fun imageCoordinatesUseInferenceDimensions() {
        val pixel = point().normalized.toImage(640, 480)
        assertEquals(160f, pixel.x, 0.001f)
        assertEquals(240f, pixel.y, 0.001f)
    }
    @Test fun outsideImageCoordinatesArePreserved() {
        assertEquals(-0.1f, NormalizedPosition(-0.1f, 1.1f, null).x, 0f)
    }
    @Test fun frameKeepsTimestampAndOwnsSnapshot() {
        val points = mutableListOf(point())
        val frame = PoseFrame(42L, 640, 480, points)
        points.clear()
        assertEquals(42L, frame.timestampMs)
        assertEquals(point(), frame.landmark(BodyLandmark.LEFT_KNEE))
        assertNull(frame.landmark(BodyLandmark.RIGHT_KNEE))
    }
    @Test fun emptyFrameIsValid() {
        assertTrue(PoseFrame(0, 640, 480, emptyList()).landmarks.isEmpty())
    }
    @Test(expected = IllegalArgumentException::class) fun duplicateIdsRejected() {
        PoseFrame(1, 640, 480, listOf(point(), point()))
    }
    @Test(expected = IllegalArgumentException::class) fun invalidDimensionsRejected() {
        PoseFrame(1, 0, 480, emptyList())
    }
    @Test(expected = IllegalArgumentException::class) fun nonFiniteCoordinatesRejected() {
        NormalizedPosition(Float.NaN, 0f, null)
    }
    @Test(expected = IllegalArgumentException::class) fun invalidConfidenceRejected() {
        point().copy(visibility = 1.1f)
    }
    @Test(expected = IllegalArgumentException::class) fun negativeTimestampRejected() {
        PoseFrame(-1, 640, 480, emptyList())
    }
}
