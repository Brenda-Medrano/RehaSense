package com.rehasense.app.domain.evolution

import com.rehasense.app.domain.patients.LinkedPatient
import com.rehasense.app.domain.programs.RehabProgram
import com.rehasense.app.domain.repository.PatientDirectoryRepository
import com.rehasense.app.domain.repository.RehabProgramRepository
import com.rehasense.app.domain.repository.RehabSessionRepository
import com.rehasense.app.domain.sessions.RehabSession
import com.rehasense.app.domain.sessions.RehabSessionPolicy
import java.time.Clock
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class RecentActivity(
    val programTitle: String,
    val durationMinutes: Int,
    val completedAtEpochMillis: Long
)

data class LoadedActivityEvolution(
    val patients: List<LinkedPatient>,
    val selectedPatientUid: String?,
    val summary: ActivitySummary,
    val recent: List<RecentActivity>
)

/** Reuses P08/P09 server-confirmed repos; no new cross-patient Firestore query. */
class ActivityEvolutionLoader(
    private val programs: RehabProgramRepository,
    private val sessions: RehabSessionRepository,
    private val directory: PatientDirectoryRepository,
    private val clock: Clock = Clock.systemDefaultZone()
) {
    suspend fun load(
        uid: String,
        therapist: Boolean,
        requestedPatientUid: String? = null
    ): LoadedActivityEvolution {
        require(RehabSessionPolicy.validId(uid)) { "Identidad inválida" }
        val patients = if (therapist) directory.listLinkedPatients() else emptyList()
        val patientUid = if (therapist) {
            if (requestedPatientUid == null) patients.firstOrNull()?.patientUid
            else {
                check(patients.any { it.patientUid == requestedPatientUid }) {
                    "El paciente no tiene vinculación activa"
                }
                requestedPatientUid
            }
        } else uid
        val now = clock.millis()
        if (patientUid == null) return LoadedActivityEvolution(
            patients, null, ActivityEvolutionPolicy.summarize(emptyList(), now, clock.zone), emptyList()
        )
        // The repositories independently recheck identity and authorization with Firestore.
        val authorizedPrograms = programs.listForPatient(patientUid)
        check(authorizedPrograms.size <= 30 && authorizedPrograms.all { it.patientUid == patientUid }) {
            "La consulta de programas no cumple el alcance autorizado"
        }
        val limiter = Semaphore(3)
        // Fail closed: if any single program or session query fails, no partial summary is returned.
        val sessionRows: List<List<RehabSession>> = coroutineScope {
            authorizedPrograms.map { program ->
                async { limiter.withPermit { sessions.listForProgram(patientUid, program.id) } }
            }.awaitAll()
        }
        check(sessionRows.zip(authorizedPrograms).all { (rows, program) ->
            rows.size <= 30 && rows.all { it.patientUid == patientUid && it.programId == program.id }
        }) { "Los resultados no corresponden al paciente autorizado" }
        val limited = authorizedPrograms.size >= 30 || sessionRows.any { it.size >= 30 }
        val validRows = sessionRows.flatten()
        val summary = ActivityEvolutionPolicy.summarize(validRows, now, clock.zone, limited)
        val titles = authorizedPrograms.associateBy(RehabProgram::id)
        val start = java.time.Instant.ofEpochMilli(now).atZone(clock.zone).toLocalDate()
            .minusDays(27).atStartOfDay(clock.zone).toInstant().toEpochMilli()
        val recent = validRows.filter { it.completedAtEpochMillis in start..now }
            .distinctBy { Triple(it.patientUid, it.programId, it.id) }
            .sortedByDescending { it.completedAtEpochMillis }.take(5).map { row ->
                RecentActivity(
                    programTitle = titles[row.programId]?.title ?: "Programa",
                    durationMinutes = row.durationMinutes,
                    completedAtEpochMillis = row.completedAtEpochMillis
                )
            }
        return LoadedActivityEvolution(patients, patientUid, summary, recent)
    }
}
