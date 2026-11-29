package com.rehasense.app.domain.repository

import com.rehasense.app.domain.programs.ProgramDraft
import com.rehasense.app.domain.programs.RehabProgram

interface RehabProgramRepository {
    /** For patient: own programs; for clinician: programs of a currently linked patient. */
    suspend fun listForPatient(patientUid: String): List<RehabProgram>
    /** Confirmed server write only; no offline optimistic-success UI. */
    suspend fun assign(draft: ProgramDraft): RehabProgram
}
