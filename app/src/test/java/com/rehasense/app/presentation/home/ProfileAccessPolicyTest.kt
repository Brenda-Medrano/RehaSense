package com.rehasense.app.presentation.home

import com.rehasense.app.domain.model.CloudProfileStatus
import com.rehasense.app.domain.model.CloudUserProfile
import com.rehasense.app.domain.model.CloudUserRole
import com.rehasense.app.domain.model.CloudUserSnapshot
import com.rehasense.app.presentation.profile.CloudProfileUiState
import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileAccessPolicyTest {
    private val uid = "patient-test-123"

    private fun loaded(
        role: CloudUserRole = CloudUserRole.PATIENT,
        status: CloudProfileStatus = CloudProfileStatus.ACTIVE,
        documentUid: String = uid,
        cache: Boolean = false,
        pending: Boolean = false
    ) = CloudProfileUiState(
        loadedUid = uid,
        isLoaded = true,
        profile = CloudUserSnapshot(
            CloudUserProfile(documentUid, "Usuario de prueba", role, status),
            fromCache = cache,
            hasPendingWrites = pending
        )
    )

    @Test fun signedOutNeverGetsAProtectedRoute() {
        assertEquals(ProfileAccess.NO_SESSION, ProfileAccessPolicy.resolve(null, loaded()))
    }

    @Test fun unknownStateRemainsLoading() {
        assertEquals(ProfileAccess.LOADING, ProfileAccessPolicy.resolve(uid, CloudProfileUiState()))
    }

    @Test fun switchedAccountCannotReuseThePreviousAccountState() {
        assertEquals(ProfileAccess.LOADING, ProfileAccessPolicy.resolve("other-user", loaded()))
    }

    @Test fun noServerProfileRequiresProfileCreation() {
        assertEquals(
            ProfileAccess.CREATE_PROFILE,
            ProfileAccessPolicy.resolve(uid, CloudProfileUiState(loadedUid = uid, isLoaded = true))
        )
    }

    @Test fun patientCanViewOnlyPatientDashboard() {
        assertEquals(ProfileAccess.PATIENT, ProfileAccessPolicy.resolve(uid, loaded()))
    }

    @Test fun verifiedProfessionalCanViewProfessionalDashboard() {
        assertEquals(
            ProfileAccess.PHYSIOTHERAPIST,
            ProfileAccessPolicy.resolve(uid, loaded(CloudUserRole.PHYSIOTHERAPIST, CloudProfileStatus.VERIFIED))
        )
    }

    @Test fun unverifiedProfessionalCannotViewProfessionalDashboard() {
        assertEquals(
            ProfileAccess.PROFESSIONAL_PENDING,
            ProfileAccessPolicy.resolve(uid, loaded(CloudUserRole.PHYSIOTHERAPIST))
        )
    }

    @Test fun mismatchingUidIsDenied() {
        assertEquals(ProfileAccess.RETRY, ProfileAccessPolicy.resolve(uid, loaded(documentUid = "not-the-owner")))
    }

    @Test fun cachedProfessionalRoleIsDenied() {
        assertEquals(
            ProfileAccess.RETRY,
            ProfileAccessPolicy.resolve(uid, loaded(CloudUserRole.PHYSIOTHERAPIST, CloudProfileStatus.VERIFIED, cache = true))
        )
    }

    @Test fun pendingProfessionalStatusIsDenied() {
        assertEquals(
            ProfileAccess.RETRY,
            ProfileAccessPolicy.resolve(uid, loaded(CloudUserRole.PHYSIOTHERAPIST, CloudProfileStatus.VERIFIED, pending = true))
        )
    }

    @Test fun serverErrorNeverFallsBackToCreatingProfileOrShowingDashboard() {
        val state = loaded().copy(error = "PERMISSION_DENIED")
        assertEquals(ProfileAccess.RETRY, ProfileAccessPolicy.resolve(uid, state))
    }

    @Test fun profileRefreshDoesNotRenderProtectedRoutes() {
        assertEquals(ProfileAccess.LOADING, ProfileAccessPolicy.resolve(uid, loaded().copy(isBusy = true)))
    }
}
