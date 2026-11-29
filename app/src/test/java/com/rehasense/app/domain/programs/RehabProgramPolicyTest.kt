package com.rehasense.app.domain.programs

import com.rehasense.app.domain.model.CloudProfileStatus
import com.rehasense.app.domain.model.CloudUserProfile
import com.rehasense.app.domain.model.CloudUserRole
import com.rehasense.app.domain.model.CloudUserSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RehabProgramPolicyTest {
    private fun profile(role: CloudUserRole, status: CloudProfileStatus, cached: Boolean = false) =
        CloudUserSnapshot(CloudUserProfile("therapist-1", "Profesional", role, status), cached, false)

    @Test fun `only server-confirmed verified therapist may assign`() {
        assertTrue(RehabProgramPolicy.canAssign("therapist-1", profile(CloudUserRole.PHYSIOTHERAPIST, CloudProfileStatus.VERIFIED)))
        assertFalse(RehabProgramPolicy.canAssign("therapist-1", profile(CloudUserRole.PATIENT, CloudProfileStatus.ACTIVE)))
        assertFalse(RehabProgramPolicy.canAssign("therapist-1", profile(CloudUserRole.PHYSIOTHERAPIST, CloudProfileStatus.ACTIVE)))
        assertFalse(RehabProgramPolicy.canAssign("therapist-1", profile(CloudUserRole.PHYSIOTHERAPIST, CloudProfileStatus.VERIFIED, true)))
        assertFalse(RehabProgramPolicy.canAssign("another", profile(CloudUserRole.PHYSIOTHERAPIST, CloudProfileStatus.VERIFIED)))
    }

    @Test fun `draft requires one to three distinct safe exercise ids`() {
        val valid = ProgramDraft("patient-1", "Programa de movilidad", listOf("ex1", "ex2"), 3)
        assertTrue(RehabProgramPolicy.validate(valid))
        assertFalse(RehabProgramPolicy.validate(valid.copy(exerciseIds = emptyList())))
        assertFalse(RehabProgramPolicy.validate(valid.copy(exerciseIds = listOf("a", "b", "c", "d"))))
        assertFalse(RehabProgramPolicy.validate(valid.copy(exerciseIds = listOf("a", "a"))))
        assertFalse(RehabProgramPolicy.validate(valid.copy(exerciseIds = listOf("../secreto"))))
    }

    @Test fun `frequency and required fields must be valid`() {
        val valid = ProgramDraft("patient-1", "Programa gradual", listOf("ex1"), 2)
        assertFalse(RehabProgramPolicy.validate(valid.copy(patientUid = "")))
        assertFalse(RehabProgramPolicy.validate(valid.copy(title = "")))
        assertFalse(RehabProgramPolicy.validate(valid.copy(sessionsPerWeek = 0)))
        assertFalse(RehabProgramPolicy.validate(valid.copy(sessionsPerWeek = 8)))
        assertTrue(RehabProgramPolicy.validate(valid))
    }

    @Test fun `only valid active server records may be mapped`() {
        val ok = RehabProgramPolicy.parse("prog1", "patient-1", "therapist-1", "Programa gradual", listOf("ex1"), 2, "ACTIVE")
        assertEquals("prog1", ok?.id)
        assertNull(RehabProgramPolicy.parse("prog1", "patient-1", "therapist-1", "Programa gradual", listOf("ex1"), 2, "DRAFT"))
        assertNull(RehabProgramPolicy.parse("prog1", "patient-1", "therapist-1", "Programa gradual", listOf("ex1", "ex1"), 2, "ACTIVE"))
        assertNull(RehabProgramPolicy.parse("prog1", "patient-1", "therapist-1", "Programa gradual", listOf("ex1"), 9, "ACTIVE"))
    }
}
