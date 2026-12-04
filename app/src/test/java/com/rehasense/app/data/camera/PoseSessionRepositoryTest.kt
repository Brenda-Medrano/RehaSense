package com.rehasense.app.data.camera

import com.rehasense.app.domain.pose.PoseFrame
import org.junit.Assert.*
import org.junit.Test

class PoseSessionRepositoryTest {
    private fun frame(time: Long) = PoseFrame(time, 640, 480, emptyList())

    @Test fun deliversToCurrentObserversWithoutReplay() {
        val repo = PoseSessionRepository()
        val first = mutableListOf<Long>()
        val second = mutableListOf<Long>()
        repo.observe({ first.add(it.timestampMs) }, { fail("Unexpected error") })
        repo.publish(frame(1))
        repo.observe({ second.add(it.timestampMs) }, { fail("Unexpected error") })
        repo.publish(frame(2))
        assertEquals(listOf(1L, 2L), first)
        assertEquals(listOf(2L), second)
    }

    @Test fun cancellationStopsOnlyThatObserver() {
        val repo = PoseSessionRepository()
        val a = mutableListOf<Long>(); val b = mutableListOf<Long>()
        val subscription = repo.observe({ a.add(it.timestampMs) }, {})
        repo.observe({ b.add(it.timestampMs) }, {})
        subscription.close(); subscription.close()
        repo.publish(frame(1))
        assertTrue(a.isEmpty()); assertEquals(listOf(1L), b)
    }

    @Test fun ignoresRepeatedAndOlderFrames() {
        val repo = PoseSessionRepository()
        val seen = mutableListOf<Long>()
        repo.observe({ seen.add(it.timestampMs) }, {})
        listOf(3L, 3L, 2L, 4L).forEach { repo.publish(frame(it)) }
        assertEquals(listOf(3L, 4L), seen)
    }

    @Test fun closeDropsFutureFramesAndErrors() {
        val repo = PoseSessionRepository()
        var frames = 0; var errors = 0
        repo.observe({ frames++ }, { errors++ })
        repo.close(); repo.close()
        repo.publish(frame(1)); repo.fail(IllegalStateException("closed"))
        assertEquals(0, frames); assertEquals(0, errors)
    }

    @Test fun errorIsTerminalAndDeliveredOnce() {
        val repo = PoseSessionRepository()
        val errors = mutableListOf<Throwable>(); var frames = 0
        repo.observe({ frames++ }, { errors.add(it) })
        val error = IllegalStateException("camera")
        repo.fail(error); repo.fail(error); repo.publish(frame(2))
        assertEquals(listOf(error), errors); assertEquals(0, frames)
    }

    @Test(expected = IllegalStateException::class)
    fun cannotSubscribeAfterClosure() {
        val repo = PoseSessionRepository(); repo.close()
        repo.observe({}, {})
    }

    @Test fun cancelledObserverIsSkippedDuringDelivery() {
        val repo = PoseSessionRepository()
        var secondCalls = 0
        lateinit var second: AutoCloseable
        repo.observe({ second.close() }, {})
        second = repo.observe({ secondCalls++ }, {})
        repo.publish(frame(1))
        assertEquals(0, secondCalls)
    }

    @Test fun newSessionDoesNotInheritTimestamp() {
        val old = PoseSessionRepository(); old.publish(frame(999)); old.close()
        val fresh = PoseSessionRepository(); val seen = mutableListOf<Long>()
        fresh.observe({ seen.add(it.timestampMs) }, {})
        fresh.publish(frame(1))
        assertEquals(listOf(1L), seen)
    }

    @Test fun captureProfilesHaveExpectedLimits() {
        assertEquals(100L, VisionCaptureMode.STANDARD.minIntervalMs)
        assertEquals(640, VisionCaptureMode.STANDARD.width)
        assertEquals(480, VisionCaptureMode.STANDARD.height)
        assertEquals(200L, VisionCaptureMode.LOW_LOAD.minIntervalMs)
        assertEquals(480, VisionCaptureMode.LOW_LOAD.width)
        assertEquals(360, VisionCaptureMode.LOW_LOAD.height)
    }
}
