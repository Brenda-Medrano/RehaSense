package com.rehasense.app.data.camera

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executor
import java.util.ArrayDeque

class InferencePerformanceTest {
    private fun ms(value: Long) = value * 1_000_000L

    @Test fun measuresModelAndPipelineSeparately() {
        val tracker = InferencePerformanceTracker()
        val result = tracker.record(ms(10), ms(90), ms(50))!!
        assertEquals(80.0, result.meanPipelineMs, 0.001)
        assertEquals(50.0, result.meanModelMs, 0.001)
        assertNull(result.resultsPerSecond)
    }

    @Test fun countsSkippedWithoutTreatingThemAsResults() {
        val tracker = InferencePerformanceTracker()
        tracker.record(ms(0), ms(20), ms(10))
        assertNull(tracker.record(ms(30), ms(31), null))
        val result = tracker.record(ms(100), ms(120), ms(10))!!
        assertEquals(3L, result.analyzed)
        assertEquals(2L, result.completed)
        assertEquals(1L, result.skipped)
        assertEquals(10.0, result.resultsPerSecond!!, 0.001)
    }

    @Test fun rateUsesRecentCompletionTimes() {
        val tracker = InferencePerformanceTracker()
        tracker.record(ms(0), ms(10), ms(5))
        tracker.record(ms(3000), ms(3010), ms(5))
        val result = tracker.record(ms(3200), ms(3210), ms(5))!!
        assertEquals(5.0, result.resultsPerSecond!!, 0.001)
        assertEquals(3L, result.completed)
    }

    @Test fun freshnessHasAnExplicitExpiry() {
        assertTrue(PoseResultFreshness.isFresh(ms(100), ms(1099)))
        assertFalse(PoseResultFreshness.isFresh(ms(100), ms(1100)))
        assertFalse(PoseResultFreshness.isFresh(ms(100), ms(99)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsImpossibleTiming() {
        InferencePerformanceTracker().record(ms(10), ms(20), ms(11))
    }

    @Test fun newSessionStartsWithoutPreviousCounters() {
        val first = InferencePerformanceTracker()
        first.record(ms(0), ms(10), ms(5))
        val second = InferencePerformanceTracker().record(ms(20), ms(30), ms(5))!!
        assertEquals(1L, second.analyzed)
        assertNull(second.resultsPerSecond)
    }

    @Test fun dispatchesOnlyLatestPendingResult() {
        val queue = ArrayDeque<Runnable>()
        val received = mutableListOf<Int>()
        val dispatcher = LatestResultDispatcher<Int>(Executor { queue.addLast(it) }) { received.add(it) }
        dispatcher.submit(1)
        dispatcher.submit(2)
        dispatcher.submit(3)
        assertEquals(1, queue.size)
        queue.removeFirst().run()
        assertEquals(listOf(3), received)
        dispatcher.submit(4)
        queue.removeFirst().run()
        assertEquals(listOf(3, 4), received)
    }

    @Test fun closingDispatcherDropsPendingAndFutureResults() {
        val queue = ArrayDeque<Runnable>()
        val received = mutableListOf<Int>()
        val dispatcher = LatestResultDispatcher<Int>(Executor { queue.addLast(it) }) { received.add(it) }
        dispatcher.submit(1)
        dispatcher.close()
        dispatcher.submit(2)
        queue.removeFirst().run()
        assertTrue(received.isEmpty())
        assertTrue(queue.isEmpty())
    }
}
