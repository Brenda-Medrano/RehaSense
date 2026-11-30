package com.rehasense.app.presentation.evolution

import com.rehasense.app.domain.evolution.ActivitySummary
import com.rehasense.app.domain.evolution.RecentActivity
import com.rehasense.app.domain.patients.LinkedPatient

data class ActivityEvolutionUiState(
    val loadedUid: String? = null,
    val therapist: Boolean = false,
    val isLoading: Boolean = false,
    val isLoaded: Boolean = false,
    val patients: List<LinkedPatient> = emptyList(),
    val selectedPatientUid: String? = null,
    val summary: ActivitySummary? = null,
    val recent: List<RecentActivity> = emptyList(),
    val error: String? = null
)
