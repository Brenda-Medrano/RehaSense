package com.rehasense.app.domain.repository

import com.rehasense.app.domain.programs.RehabProgram
import com.rehasense.app.domain.sessions.RehabSession

interface RehabSessionRepository {
    /** At most 30 recent server-confirmed sessions for one authorized program. */
    suspend fun listForProgram(patientUid: String, programId: String): List<RehabSession>

    /** Patient self-report; transaction fails offline instead of queueing an unconfirmed write. */
    suspend fun recordCompletion(program: RehabProgram, durationMinutes: Int): RehabSession
}
