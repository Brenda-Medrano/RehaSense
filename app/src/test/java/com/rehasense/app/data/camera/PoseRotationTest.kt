package com.rehasense.app.data.camera
import org.junit.Test
import org.junit.Assert.assertEquals
class PoseRotationTest {
    @Test fun inverseRotations() {
        val expected = listOf(20f to 30f, 30f to 80f, 180f to 70f, 170f to 20f)
        val input = listOf(20f to 30f, 20f to 30f, 20f to 30f, 20f to 30f)
        listOf(0,90,180,270).forEachIndexed { i, rotation ->
            val p = PoseRotation.toBuffer(input[i].first, input[i].second, 200, 100, rotation)
            assertEquals(expected[i].first, p.first, 0.001f)
            assertEquals(expected[i].second, p.second, 0.001f)
        }
    }
    @Test fun outsideIsNotClamped() {
        assertEquals(-5f, PoseRotation.toBuffer(-5f, 20f, 200, 100, 0).first, 0f)
    }
    @Test(expected = IllegalArgumentException::class) fun invalidRotation() {
        PoseRotation.toBuffer(0f, 0f, 200, 100, 45)
    }
}
