package com.rehasense.app.domain.programs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P12: las pruebas del contrato se ejecutan antes del cambio transaccional. */
class ProgramAssignmentCommitPolicyTest {
    private val draft = ProgramDraft("patient-1", "Movilidad segura", listOf("ex-1", "ex-2"), 3)
    private fun allowed() = ProgramAssignmentEvidence(
        sessionUid = "physio-1", therapistDocumentUid = "physio-1",
        therapistRole = "PHYSIOTHERAPIST", therapistStatus = "VERIFIED",
        patientDocumentUid = "patient-1", patientRole = "PATIENT", patientStatus = "ACTIVE",
        linkPatientUid = "patient-1", linkTherapistUid = "physio-1", linkStatus = "ACTIVE",
        publishedExerciseIds = listOf("ex-1", "ex-2")
    )

    @Test fun `valid active patient link professional and published exercises allow commit`() {
        assertTrue(ProgramAssignmentCommitPolicy.canCommit(draft, allowed()))
    }

    @Test fun `role or verification loss denies transaction commit`() {
        assertFalse(ProgramAssignmentCommitPolicy.canCommit(draft, allowed().copy(therapistRole = "PATIENT")))
        assertFalse(ProgramAssignmentCommitPolicy.canCommit(draft, allowed().copy(therapistStatus = "PENDING")))
        assertFalse(ProgramAssignmentCommitPolicy.canCommit(draft, allowed().copy(sessionUid = "attacker")))
        assertFalse(ProgramAssignmentCommitPolicy.canCommit(draft, allowed().copy(therapistDocumentUid = "other")))
    }

    @Test fun `revoked or foreign consent denies transaction commit`() {
        assertFalse(ProgramAssignmentCommitPolicy.canCommit(draft, allowed().copy(linkStatus = "DECLINED")))
        assertFalse(ProgramAssignmentCommitPolicy.canCommit(draft, allowed().copy(linkStatus = null)))
        assertFalse(ProgramAssignmentCommitPolicy.canCommit(draft, allowed().copy(linkPatientUid = "other")))
        assertFalse(ProgramAssignmentCommitPolicy.canCommit(draft, allowed().copy(linkTherapistUid = "other")))
    }

    @Test fun `inactive or mismatched patient denies transaction commit`() {
        assertFalse(ProgramAssignmentCommitPolicy.canCommit(draft, allowed().copy(patientStatus = "INACTIVE")))
        assertFalse(ProgramAssignmentCommitPolicy.canCommit(draft, allowed().copy(patientRole = "PHYSIOTHERAPIST")))
        assertFalse(ProgramAssignmentCommitPolicy.canCommit(draft, allowed().copy(patientDocumentUid = "other")))
    }

    @Test fun `deleted unpublished or wrong exercises cannot be assigned`() {
        assertFalse(ProgramAssignmentCommitPolicy.canCommit(draft, allowed().copy(publishedExerciseIds = listOf("ex-1"))))
        assertFalse(ProgramAssignmentCommitPolicy.canCommit(draft, allowed().copy(publishedExerciseIds = listOf("ex-1", "ex-2", "ex-3"))))
        assertFalse(ProgramAssignmentCommitPolicy.canCommit(draft.copy(sessionsPerWeek = 8), allowed()))
        assertFalse(ProgramAssignmentCommitPolicy.canCommit(draft.copy(exerciseIds = listOf("ex-1", "ex-1")), allowed()))
    }
}
