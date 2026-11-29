package com.rehasense.app.domain.patients

/** Minimal administrative projection only. Do not put clinical data here. */
data class LinkedPatient(
    val patientUid: String,
    val displayName: String
)
