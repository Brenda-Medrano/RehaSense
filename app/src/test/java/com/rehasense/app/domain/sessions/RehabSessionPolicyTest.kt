package com.rehasense.app.domain.sessions

import com.rehasense.app.domain.model.CloudProfileStatus
import com.rehasense.app.domain.model.CloudUserProfile
import com.rehasense.app.domain.model.CloudUserRole
import com.rehasense.app.domain.model.CloudUserSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RehabSessionPolicyTest {
    private fun snapshot(uid: String, role: CloudUserRole, status: CloudProfileStatus,
                         cached: Boolean = false, pending: Boolean = false) =
        CloudUserSnapshot(CloudUserProfile(uid, "Usuario", role, status), cached, pending)

    @Test fun `patient may self-report only with confirmed active profile`() {
        val active = snapshot("p1", CloudUserRole.PATIENT, CloudProfileStatus.ACTIVE)
        assertTrue(RehabSessionPolicy.canRecord("p1", active))
        assertFalse(RehabSessionPolicy.canRecord("other", active))
        assertFalse(RehabSessionPolicy.canRecord("p1", active.copy(fromCache = true)))
        assertFalse(RehabSessionPolicy.canRecord("p1", active.copy(hasPendingWrites = true)))
        assertFalse(RehabSessionPolicy.canRecord("p1", snapshot("p1", CloudUserRole.PHYSIOTHERAPIST, CloudProfileStatus.VERIFIED)))
    }

    @Test fun `duration and identifiers are bounded`() {
        assertTrue(RehabSessionPolicy.validDuration(1))
        assertTrue(RehabSessionPolicy.validDuration(180))
        assertFalse(RehabSessionPolicy.validDuration(0))
        assertFalse(RehabSessionPolicy.validDuration(181))
        assertFalse(RehabSessionPolicy.validId("../malicious"))
        assertTrue(RehabSessionPolicy.validId("plan-01"))
    }

    @Test fun `completed server records parse only with valid immutable fields`() {
        val ok = RehabSessionPolicy.parse("session-1", "p1", "prog1", 30, 1700000000000L, "COMPLETED")
        assertEquals(30, ok?.durationMinutes)
        assertNull(RehabSessionPolicy.parse("session-1", "p1", "prog1", 0, 1700000000000L, "COMPLETED"))
        assertNull(RehabSessionPolicy.parse("session-1", "p1", "prog1", 30, 0L, "COMPLETED"))
        assertNull(RehabSessionPolicy.parse("session-1", "p1", "prog1", 30, 1700000000000L, "PENDING"))
        assertNull(RehabSessionPolicy.parse("session-1", "p1", "bad/id", 30, 1700000000000L, "COMPLETED"))
    }

    @Test fun `a session never reports sensor-derived results`() {
        val value = RehabSessionPolicy.parse("s-1", "p1", "prog1", 20, 1700000000000L, "COMPLETED")!!
        assertEquals("p1", value.patientUid)
        assertEquals("prog1", value.programId)
        assertEquals(1700000000000L, value.completedAtEpochMillis)
    }
}
