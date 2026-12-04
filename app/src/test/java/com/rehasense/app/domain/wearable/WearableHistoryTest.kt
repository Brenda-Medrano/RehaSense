package com.rehasense.app.domain.wearable

import org.junit.Assert.*
import org.junit.Test

class WearableHistoryTest {
    private fun sample(seq: Int = 0, stamp: Long = 0) =
        WearableSample(1, true, seq, stamp, -1.5, 2.5, 9.81, -12.34, 5.0, 0.0)

    @Test fun emptyAndReset() {
        val h = WearableHistory()
        assertTrue(h.snapshot().isEmpty())
        h.add(sample(), 0)
        h.clear()
        assertTrue(h.snapshot().isEmpty())
        h.add(sample(7), 1)
        assertEquals(7, h.snapshot().single().sample.sequence)
    }
    @Test fun retainsFiveSecondWindowInclusive() {
        val h = WearableHistory()
        h.add(sample(0), 0)
        h.add(sample(1), 1)
        h.add(sample(2), 5000)
        assertEquals(listOf(0, 1, 2), h.snapshot().map { it.sample.sequence })
        h.add(sample(3), 5001)
        assertEquals(listOf(1, 2, 3), h.snapshot().map { it.sample.sequence })
    }
    @Test fun boundsBurstMemory() {
        val h = WearableHistory()
        repeat(1000) { h.add(sample(it), 100L) }
        val points = h.snapshot()
        assertEquals(300, points.size)
        assertEquals(700, points.first().sample.sequence)
        assertEquals(999, points.last().sample.sequence)
    }
    @Test fun snapshotIsIndependentOfLaterChanges() {
        val h = WearableHistory()
        h.add(sample(), 10)
        val first = h.snapshot()
        h.add(sample(1), 20)
        h.clear()
        assertEquals(1, first.size)
        assertEquals(10L, first.single().arrivalMs)
        assertEquals(-12.34, first.single().sample.gx, 0.0)
    }
    @Test fun espClockAndSequenceWrapDoNotResetHistory() {
        val h = WearableHistory()
        h.add(sample(65535, 0xffffffffL), 200)
        h.add(sample(0, 0), 220)
        assertEquals(listOf(65535, 0), h.snapshot().map { it.sample.sequence })
        assertTrue(h.snapshot()[1].connectToPrevious)
    }
    @Test fun gapsDoNotDrawArtificialSegments() {
        val h = WearableHistory()
        h.add(sample(1), 0)
        h.add(sample(3), 20)
        h.add(sample(4), 40)
        h.add(sample(5), 400)
        h.add(sample(5), 420)
        assertEquals(listOf(false, false, true, false, false), h.snapshot().map { it.connectToPrevious })
    }
    @Test fun backwardsArrivalStartsFreshWindow() {
        val h = WearableHistory()
        h.add(sample(1), 500)
        h.add(sample(2), 100)
        assertEquals(2, h.snapshot().single().sample.sequence)
        assertFalse(h.snapshot().single().connectToPrevious)
    }
    @Test fun normalFiftyHertzRetainsAllRecentSamples() {
        val h = WearableHistory()
        repeat(500) { h.add(sample(it), it * 20L) }
        assertEquals(251, h.snapshot().size)
        assertEquals(249, h.snapshot().first().sample.sequence)
    }
}
