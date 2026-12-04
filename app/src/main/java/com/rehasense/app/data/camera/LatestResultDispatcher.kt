package com.rehasense.app.data.camera

import java.util.concurrent.Executor
import java.util.ArrayDeque

/** At most one queued delivery and one latest pending value. Never owns image buffers. */
internal class LatestResultDispatcher<T : Any>(
    private val executor: Executor,
    private val consumer: (T) -> Unit
) : AutoCloseable {
    private val lock = Any()
    private var pending: T? = null
    private var scheduled = false
    private var closed = false

    fun submit(value: T) {
        val schedule = synchronized(lock) {
            if (closed) return
            pending = value
            if (scheduled) false else {
                scheduled = true
                true
            }
        }
        if (schedule) {
            try {
                executor.execute { deliver() }
            } catch (error: RuntimeException) {
                synchronized(lock) { scheduled = false; pending = null }
                throw error
            }
        }
    }

    private fun deliver() {
        val value = synchronized(lock) {
            scheduled = false
            val next = if (closed) null else pending
            pending = null
            next
        }
        // Owner closes and consumes on the same serial UI executor.
        if (value != null) consumer(value)
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            pending = null
        }
    }
}
