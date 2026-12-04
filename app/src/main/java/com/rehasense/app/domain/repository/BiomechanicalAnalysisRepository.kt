package com.rehasense.app.domain.repository

import com.rehasense.app.domain.biomechanics.session.BiomechanicalSessionSummary
import com.rehasense.app.domain.programs.RehabProgram

/** A server-confirmed, client-generated descriptive analysis, not a clinical or completion record. */
data class StoredBiomechanicalAnalysis(
    val id: String,
    val savedAtEpochMillis: Long,
    val summary: Map<String, Any?>
)

interface BiomechanicalAnalysisRepository {
    suspend fun save(uid: String, program: RehabProgram, summary: BiomechanicalSessionSummary): StoredBiomechanicalAnalysis
    suspend fun listForProgram(uid: String, patientUid: String, programId: String): List<StoredBiomechanicalAnalysis>
}
