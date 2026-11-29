package com.rehasense.app.presentation.patients

import com.rehasense.app.domain.patients.LinkedPatient

data class PatientDirectoryUiState(
    val loadedUid: String? = null,
    val isLoading: Boolean = false,
    val isDetailLoading: Boolean = false,
    val isLoaded: Boolean = false,
    val patients: List<LinkedPatient> = emptyList(),
    val selected: LinkedPatient? = null,
    val error: String? = null
)
