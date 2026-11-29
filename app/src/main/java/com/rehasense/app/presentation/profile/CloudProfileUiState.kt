package com.rehasense.app.presentation.profile

import com.rehasense.app.domain.model.CareLink
import com.rehasense.app.domain.model.CloudUserSnapshot

data class CloudProfileUiState(
    val loadedUid: String? = null,
    val isLoaded: Boolean = false,
    val isBusy: Boolean = false,
    val profile: CloudUserSnapshot? = null,
    val professionalRequestStatus: String? = null,
    val links: List<CareLink> = emptyList(),
    val incoming: CareLink? = null,
    val error: String? = null,
    val notice: String? = null
)
