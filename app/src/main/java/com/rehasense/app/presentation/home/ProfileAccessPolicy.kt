package com.rehasense.app.presentation.home

import com.rehasense.app.domain.model.CloudProfileStatus
import com.rehasense.app.domain.model.CloudUserRole
import com.rehasense.app.presentation.profile.CloudProfileUiState

/** A UI route decision, NOT a substitute for Firestore authorization rules. */
enum class ProfileAccess {
    NO_SESSION,
    LOADING,
    CREATE_PROFILE,
    PATIENT,
    PHYSIOTHERAPIST,
    PROFESSIONAL_PENDING,
    RETRY
}

/** Fail closed when identity, server origin or confirmation cannot be verified. */
object ProfileAccessPolicy {
    fun resolve(authUid: String?, state: CloudProfileUiState): ProfileAccess {
        if (authUid.isNullOrBlank()) return ProfileAccess.NO_SESSION
        if (state.loadedUid != authUid || !state.isLoaded || state.isBusy) {
            return ProfileAccess.LOADING
        }
        if (state.error != null) return ProfileAccess.RETRY

        val snapshot = state.profile ?: return ProfileAccess.CREATE_PROFILE
        if (snapshot.profile.uid != authUid || snapshot.fromCache || snapshot.hasPendingWrites) {
            return ProfileAccess.RETRY
        }

        return when (snapshot.profile.role) {
            CloudUserRole.PATIENT -> ProfileAccess.PATIENT
            CloudUserRole.PHYSIOTHERAPIST -> {
                if (snapshot.profile.status == CloudProfileStatus.VERIFIED) {
                    ProfileAccess.PHYSIOTHERAPIST
                } else {
                    ProfileAccess.PROFESSIONAL_PENDING
                }
            }
        }
    }
}
