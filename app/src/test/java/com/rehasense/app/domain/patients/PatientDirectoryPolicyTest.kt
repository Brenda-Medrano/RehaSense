package com.rehasense.app.domain.patients

import com.rehasense.app.domain.model.CloudProfileStatus
import com.rehasense.app.domain.model.CloudUserProfile
import com.rehasense.app.domain.model.CloudUserRole
import com.rehasense.app.domain.model.CloudUserSnapshot
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PatientDirectoryPolicyTest {
    private fun therapist(cache: Boolean = false, pending: Boolean = false) =
        CloudUserSnapshot(
            CloudUserProfile("physio-123", "Fisio", CloudUserRole.PHYSIOTHERAPIST, CloudProfileStatus.VERIFIED),
            fromCache = cache, hasPendingWrites = pending
        )

    @Test fun `verified therapist with server snapshot can open directory`() {
        assertTrue(PatientDirectoryPolicy.canRead("physio-123", therapist()))
    }

    @Test fun `offline or pending verification cannot authorize directory`() {
        assertFalse(PatientDirectoryPolicy.canRead("physio-123", therapist(cache = true)))
        assertFalse(PatientDirectoryPolicy.canRead("physio-123", therapist(pending = true)))
    }

    @Test fun `different identity cannot reuse verified profile`() {
        assertFalse(PatientDirectoryPolicy.canRead("other-uid", therapist()))
        assertFalse(PatientDirectoryPolicy.canRead(null, therapist()))
    }

    @Test fun `patient or unverified professional cannot access directory`() {
        assertFalse(PatientDirectoryPolicy.canRead("physio-123", therapist().copy(
            profile = therapist().profile.copy(role = CloudUserRole.PATIENT))))
        assertFalse(PatientDirectoryPolicy.canRead("physio-123", therapist().copy(
            profile = therapist().profile.copy(status = CloudProfileStatus.ACTIVE))))
    }

    @Test fun `only active link with both matching identifiers is valid`() {
        assertTrue(PatientDirectoryPolicy.acceptsLink("physio-123", "patient-123", "patient-123", "physio-123", "ACTIVE"))
        assertFalse(PatientDirectoryPolicy.acceptsLink("physio-123", "patient-123", "patient-123", "physio-123", "PENDING"))
        assertFalse(PatientDirectoryPolicy.acceptsLink("physio-123", "patient-123", "patient-123", "other", "ACTIVE"))
        assertFalse(PatientDirectoryPolicy.acceptsLink("physio-123", "patient-123", "other", "physio-123", "ACTIVE"))
    }

    @Test fun `invalid patient ids are rejected`() {
        assertFalse(PatientDirectoryPolicy.validPatientUid(""))
        assertFalse(PatientDirectoryPolicy.validPatientUid("a/b"))
        assertFalse(PatientDirectoryPolicy.validPatientUid(" "))
        assertTrue(PatientDirectoryPolicy.validPatientUid("patient-123"))
    }
}
