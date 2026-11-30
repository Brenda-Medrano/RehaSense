package com.rehasense.app.domain.evolution

import com.rehasense.app.domain.patients.LinkedPatient
import com.rehasense.app.domain.programs.ProgramDraft
import com.rehasense.app.domain.programs.RehabProgram
import com.rehasense.app.domain.repository.PatientDirectoryRepository
import com.rehasense.app.domain.repository.RehabProgramRepository
import com.rehasense.app.domain.repository.RehabSessionRepository
import com.rehasense.app.domain.sessions.RehabSession
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityEvolutionLoaderTest {
    private val clock = Clock.fixed(Instant.parse("2026-11-29T15:00:00Z"), ZoneOffset.UTC)

    private class FakeDirectory : PatientDirectoryRepository {
        override suspend fun listLinkedPatients() = listOf(LinkedPatient("patient1", "Paciente de prueba"))
        override suspend fun getLinkedPatient(patientUid: String) =
            listLinkedPatients().firstOrNull { it.patientUid == patientUid }
    }
    private class FakePrograms : RehabProgramRepository {
        override suspend fun listForPatient(patientUid: String) =
            listOf(RehabProgram("prog1", patientUid, "physio1", "Caminar", listOf("ex1"), 3))
        override suspend fun assign(draft: ProgramDraft): RehabProgram = error("No writes in evolution")
    }
    private class FakeSessions(private val blocked: Boolean = false, private val limit: Boolean = false)
        : RehabSessionRepository {
        override suspend fun listForProgram(patientUid: String, programId: String): List<RehabSession> {
            if (blocked) error("PERMISSION_DENIED")
            return if (limit) List(30) { i ->
                RehabSession("s$i", patientUid, programId, 15,
                    Instant.parse("2026-11-29T14:00:00Z").toEpochMilli())
            } else listOf(RehabSession("s1", patientUid, programId, 35,
                Instant.parse("2026-11-29T14:00:00Z").toEpochMilli()))
        }
        override suspend fun recordCompletion(program: RehabProgram, durationMinutes: Int): RehabSession =
            error("No writes in evolution")
    }

    @Test fun `patient overview is based on their own confirmed program data`() = runBlocking {
        val result = ActivityEvolutionLoader(FakePrograms(), FakeSessions(), FakeDirectory(), clock)
            .load("patient1", therapist = false)
        assertEquals("patient1", result.selectedPatientUid)
        assertTrue(result.patients.isEmpty())
        assertEquals(1, result.summary.sessionCount)
        assertEquals(35, result.summary.totalMinutes)
        assertEquals("Caminar", result.recent.first().programTitle)
    }

    @Test fun `professional cannot select an unlinked patient`() = runBlocking {
        val loader = ActivityEvolutionLoader(FakePrograms(), FakeSessions(), FakeDirectory(), clock)
        var rejected = false
        try { loader.load("physio1", therapist = true, requestedPatientUid = "stranger") }
        catch (_: IllegalStateException) { rejected = true }
        assertTrue(rejected)
    }

    @Test fun `permission failure never returns partial activity`() = runBlocking {
        val loader = ActivityEvolutionLoader(FakePrograms(), FakeSessions(blocked = true), FakeDirectory(), clock)
        var rejected = false
        try { loader.load("physio1", therapist = true) }
        catch (_: IllegalStateException) { rejected = true }
        assertTrue(rejected)
    }

    @Test fun `patient cannot switch their overview to another uid`() = runBlocking {
        val result = ActivityEvolutionLoader(FakePrograms(), FakeSessions(), FakeDirectory(), clock)
            .load("patient1", therapist = false, requestedPatientUid = "stranger")
        assertEquals("patient1", result.selectedPatientUid)
        assertEquals(1, result.summary.sessionCount)
    }

    @Test fun `a wrong-patient program list is rejected`() = runBlocking {
        val inconsistentPrograms = object : RehabProgramRepository {
            override suspend fun listForPatient(patientUid: String) =
                listOf(RehabProgram("prog1", "stranger", "physio1", "Caminar", listOf("ex1"), 3))
            override suspend fun assign(draft: ProgramDraft): RehabProgram = error("No writes")
        }
        val loader = ActivityEvolutionLoader(inconsistentPrograms, FakeSessions(), FakeDirectory(), clock)
        var rejected = false
        try { loader.load("patient1", therapist = false) }
        catch (_: IllegalStateException) { rejected = true }
        assertTrue(rejected)
    }

    @Test fun `reaching the per-program limit is reported as incomplete coverage`() = runBlocking {
        val result = ActivityEvolutionLoader(FakePrograms(), FakeSessions(limit = true), FakeDirectory(), clock)
            .load("patient1", therapist = false)
        assertTrue(result.summary.hasQueryLimit)
        assertEquals(30, result.summary.sessionCount)
    }
}
