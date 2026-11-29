package com.rehasense.app.domain.repository

import com.rehasense.app.domain.patients.LinkedPatient

/** Only patients with ACTIVE, patient-consented links are visible. */
interface PatientDirectoryRepository {
    suspend fun listLinkedPatients(): List<LinkedPatient>
    suspend fun getLinkedPatient(patientUid: String): LinkedPatient?
}
