package com.rehasense.app.domain.wearable

import org.junit.Assert.*
import org.junit.Test

class WearableReliabilityTest {
    private fun sample(seq: Int, time: Long = seq.toLong() * 20, node: Int = 1) =
        WearableSample(node, true, seq, time, 0.0, 0.0, 9.81, 0.0, 0.0, 0.0)
    @Test fun emptyAndReset() {
        val q = WearableStreamQuality()
        assertEquals(null, q.snapshot().hz)
        q.accept(sample(10), 10); q.accept(sample(13), 70); q.reset()
        assertEquals(WearableQualitySnapshot(0,0,0,0,null,null), q.snapshot())
        assertTrue(q.accept(sample(0), 100))
    }
    @Test fun gapsAndDuplicates() {
        val q = WearableStreamQuality()
        assertTrue(q.accept(sample(10), 0)); assertTrue(q.accept(sample(13), 60))
        assertFalse(q.accept(sample(13), 61)); assertTrue(q.accept(sample(14), 80))
        val r=q.snapshot(); assertEquals(3L,r.accepted); assertEquals(2L,r.missing)
        assertEquals(1L,r.duplicates); assertEquals(50.0,r.missingPercent!!,0.001)
    }
    @Test fun sequenceAndTimestampWrap() {
        val q=WearableStreamQuality()
        assertTrue(q.accept(sample(65535,0xfffffff0), 0))
        assertTrue(q.accept(sample(0,4), 20)); assertEquals(0L,q.snapshot().missing)
    }
    @Test fun rejectsOldAndOtherNode() {
        val q=WearableStreamQuality(); q.accept(sample(10), 100)
        assertFalse(q.accept(sample(9),120)); assertFalse(q.accept(sample(11,node=2),140))
        assertFalse(q.accept(sample(11),90)); assertFalse(q.accept(sample(11,0),160))
        assertTrue(q.accept(sample(11),180)); assertEquals(4L,q.snapshot().rejected)
        assertEquals(0L,q.snapshot().missing)
    }
    @Test fun effectiveRateUsesAcceptedIntervals() {
        val q=WearableStreamQuality()
        for(i in 0..50) q.accept(sample(i), i*20L)
        assertEquals(50.0,q.snapshot().hz!!,0.001)
        assertEquals(0.0,q.snapshot().missingPercent!!,0.001)
    }
    @Test fun noRateForShortWindow() {
        val q=WearableStreamQuality(); q.accept(sample(0), 0); q.accept(sample(1), 20)
        assertEquals(null,q.snapshot().hz)
    }
    @Test fun retryLimitAndManualReset() {
        val r=WearableRetryPolicy()
        assertEquals(WearableRetry(1,2000),r.next()); assertEquals(WearableRetry(2,4000),r.next())
        assertEquals(WearableRetry(3,8000),r.next()); assertEquals(null,r.next())
        r.reset(); assertEquals(WearableRetry(1,2000),r.next())
    }
    @Test fun stableStreamRestoresBudgetButSinglePacketDoesNot() {
        val r=WearableRetryPolicy(); r.next(); r.next(); r.onAccepted(0)
        assertEquals(WearableRetry(3,8000),r.next())
        for(i in 0..500) r.onAccepted(i*20L)
        assertEquals(WearableRetry(1,2000),r.next())
    }
    @Test fun longGapDoesNotRestoreBudget() {
        val r=WearableRetryPolicy(); r.next(); r.onAccepted(0); r.onAccepted(10000)
        assertEquals(WearableRetry(2,4000),r.next())
    }
}
