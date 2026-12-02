package com.rehasense.app.domain.pose

import org.junit.Test
import org.junit.Assert.*

class BodyLandmarkTest {
    @Test fun idsAreCompleteAndUnique() {
        assertEquals((0..32).toList(), BodyLandmark.values().map { it.id }.sorted())
        assertEquals(BodyLandmark.LEFT_HIP, BodyLandmark.fromId(23))
        assertEquals(BodyLandmark.RIGHT_ANKLE, BodyLandmark.fromId(28))
        assertNull(BodyLandmark.fromId(-1))
        assertNull(BodyLandmark.fromId(33))
    }
    @Test fun lowerBodyHasSixAnatomicalPoints() {
        assertEquals(setOf(23, 24, 25, 26, 27, 28), BodyLandmark.lowerBody.map { it.id }.toSet())
        assertEquals(BodySide.LEFT, BodyLandmark.LEFT_KNEE.side)
        assertEquals(BodySide.RIGHT, BodyLandmark.RIGHT_KNEE.side)
        assertEquals(BodySide.CENTER, BodyLandmark.NOSE.side)
    }
}
