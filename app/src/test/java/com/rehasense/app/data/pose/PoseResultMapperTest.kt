package com.rehasense.app.data.pose
import com.rehasense.app.domain.pose.*
import org.junit.Assert.*
import org.junit.Test
class PoseResultMapperTest {
    private val points = List(33) { i -> RawPosePoint(i / 100f, 0.5f, -0.1f, 0.9f, null) }
    @Test fun mapsAnatomicalIdsAndPreservesOptionalValues() {
        val result = PoseResultMapper.map(7, 480, 640, points, emptyList())
        assertEquals(33, result.landmarks.size)
        assertEquals(7L, result.timestampMs)
        assertEquals(480, result.imageWidth)
        assertEquals(640, result.imageHeight)
        val knee = requireNotNull(result.landmark(BodyLandmark.LEFT_KNEE))
        assertEquals(0.25f, knee.normalized.x, 0.0001f)
        assertEquals(0.9f, requireNotNull(knee.visibility), 0.0001f)
        assertNull(knee.presence)
        assertNull(knee.world)
    }
    @Test fun mapsWorldCoordinatesWithoutChangingUnits() {
        val world = List(33) { WorldPosition(0.1f, 0.2f, -0.3f) }
        val frame = PoseResultMapper.map(8, 640, 480, points, world)
        assertEquals(world[28], frame.landmark(BodyLandmark.RIGHT_ANKLE)?.world)
    }
    @Test fun emptyDetectionClearsAllPoints() {
        assertTrue(PoseResultMapper.map(9, 640, 480, emptyList(), emptyList()).landmarks.isEmpty())
    }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnexpectedPointCount() { PoseResultMapper.map(1, 640, 480, points.take(32), emptyList()) }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsMismatchedWorldCount() { PoseResultMapper.map(1, 640, 480, points, listOf(WorldPosition(0f, 0f, 0f))) }
}
