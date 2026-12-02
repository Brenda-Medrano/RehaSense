package com.rehasense.app.domain.repository

import com.rehasense.app.domain.pose.PoseFrame

/** Read-only observation contract; camera and detector lifecycle belong to infrastructure.
 * Callbacks may run off the main thread. Closing the returned subscription stops delivery
 * to that observer; implementation must document threading and error delivery.
 * No frames are persisted by this contract.
 */
interface PoseDetectionRepository {
    fun observe(onFrame: (PoseFrame) -> Unit, onError: (Throwable) -> Unit): AutoCloseable
}
