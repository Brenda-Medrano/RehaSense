package com.rehasense.app.data.biomechanics

import com.rehasense.app.domain.pose.PoseFrame
import com.rehasense.app.domain.biomechanics.session.BiomechanicalSessionSummary
import com.rehasense.app.domain.biomechanics.session.SessionSummaryAccumulator
import com.rehasense.app.presentation.biomechanics.LiveBiomechanicsUpdate
import com.rehasense.app.presentation.biomechanics.RealtimeBiomechanicsSession

/** Construct, process and close on the camera's single inference executor.
 * Process every completed inference before any UI conflation; skipped inference is null.
 * One instance per camera binding; never reused after close.
 */
internal class CameraBiomechanicsProcessor(
    private val adapter: Stage3PoseInputAdapter = Stage3PoseInputAdapter(),
    private val session: RealtimeBiomechanicsSession = RealtimeBiomechanicsSession()
) : AutoCloseable {
    private val owner = Thread.currentThread()
    private val token = session.start()
    private var closed = false
    private val summary = SessionSummaryAccumulator()

    private fun checkOwner() = check(Thread.currentThread() === owner) { "Biomechanics must run on the inference executor" }

    fun process(frame: PoseFrame?): LiveBiomechanicsUpdate? {
        checkOwner()
        if (closed || frame == null) return null
        return session.submit(token, adapter.adapt(frame))?.also { summary.observe(it.result) }
    }

    fun finishSummary(): BiomechanicalSessionSummary? {
        checkOwner()
        if (closed) return null
        closed = true
        return summary.finish(session.finish(token))
    }

    override fun close() {
        checkOwner()
        if (closed) return
        closed = true
        session.finish(token)
    }
}
