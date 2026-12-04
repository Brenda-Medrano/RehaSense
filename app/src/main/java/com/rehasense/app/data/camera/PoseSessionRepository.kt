package com.rehasense.app.data.camera

import com.rehasense.app.domain.pose.PoseFrame
import com.rehasense.app.domain.repository.PoseDetectionRepository

/** One ephemeral session. All methods and callbacks run on the creating thread
 * (main in CameraXController). No replay, persistence or image retention.
 * Observers must not throw; they may unsubscribe during delivery.
 */
internal class PoseSessionRepository : PoseDetectionRepository, AutoCloseable {
    private class Observer(val onFrame: (PoseFrame) -> Unit, val onError: (Throwable) -> Unit)
    private val ownerThread = Thread.currentThread()
    private val observers = linkedSetOf<Observer>()
    private var closed = false
    private var lastTimestamp = -1L

    private fun checkThread() = check(Thread.currentThread() === ownerThread) {
        "Pose session must be accessed on its owning thread"
    }

    override fun observe(onFrame: (PoseFrame) -> Unit, onError: (Throwable) -> Unit): AutoCloseable {
        checkThread(); check(!closed) { "Pose session is closed" }
        val observer = Observer(onFrame, onError)
        observers.add(observer)
        return AutoCloseable { checkThread(); observers.remove(observer) }
    }

    fun publish(frame: PoseFrame) {
        checkThread()
        if (closed || frame.timestampMs <= lastTimestamp) return
        lastTimestamp = frame.timestampMs
        for (observer in observers.toList()) {
            if (!closed && observer in observers) observer.onFrame(frame)
        }
    }

    fun fail(error: Throwable) {
        checkThread()
        if (closed) return
        closed = true
        try {
            for (observer in observers.toList()) {
                if (observer in observers) observer.onError(error)
            }
        } finally { observers.clear() }
    }

    override fun close() {
        checkThread()
        closed = true
        observers.clear()
    }
}
