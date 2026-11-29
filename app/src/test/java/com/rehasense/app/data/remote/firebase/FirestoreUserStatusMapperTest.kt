package com.rehasense.app.data.remote.firebase

import com.rehasense.app.domain.model.CloudProfileStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class FirestoreUserStatusMapperTest {
    @Test fun `verified marker is explicit`() {
        val result = FirestoreUserMapper.map(
            "physio123", mapOf("displayName" to "Ana", "role" to "PHYSIOTHERAPIST", "status" to "VERIFIED"),
            false, false
        )
        assertEquals(CloudProfileStatus.VERIFIED, result.profile.status)
    }

    @Test fun `missing or invalid verification is never verified`() {
        val legacy = FirestoreUserMapper.map(
            "physio123", mapOf("displayName" to "Ana", "role" to "PHYSIOTHERAPIST"), false, false
        )
        val invalid = FirestoreUserMapper.map(
            "physio123", mapOf("role" to "PHYSIOTHERAPIST", "status" to "UNKNOWN"), false, false
        )
        assertEquals(CloudProfileStatus.ACTIVE, legacy.profile.status)
        assertEquals(CloudProfileStatus.ACTIVE, invalid.profile.status)
    }
}
