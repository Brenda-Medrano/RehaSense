package com.rehasense.app.domain.exercises

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineCatalogPolicyTest {
    @Test fun `only same signed in account with prior server verification can read cached catalogue`() {
        assertTrue(OfflineCatalogPolicy.canUseCached("patient1", "patient1", true, false))
        assertFalse(OfflineCatalogPolicy.canUseCached("patient2", "patient1", true, false))
        assertFalse(OfflineCatalogPolicy.canUseCached(null, "patient1", true, false))
        assertFalse(OfflineCatalogPolicy.canUseCached("patient1", null, true, false))
    }

    @Test fun `unconfirmed changes are never displayed as server-confirmed`() {
        assertFalse(OfflineCatalogPolicy.canUseCached("patient1", "patient1", true, true))
        assertFalse(OfflineCatalogPolicy.canUseCached("patient1", "patient1", false, false))
    }

    @Test fun `unknown and switched accounts never inherit a cached role`() {
        assertFalse(OfflineCatalogPolicy.canUseCached("", "", true, false))
        assertFalse(OfflineCatalogPolicy.canUseCached("therapist1", "patient1", true, false))
    }
}
