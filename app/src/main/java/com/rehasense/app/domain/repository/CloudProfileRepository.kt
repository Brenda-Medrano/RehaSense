package com.rehasense.app.domain.repository

import com.rehasense.app.domain.model.CareLink
import com.rehasense.app.domain.model.CloudUserSnapshot

/** Domain operations. Every authorization is enforced again by Firestore rules. */
interface CloudProfileRepository {
    suspend fun getMine(): CloudUserSnapshot?
    suspend fun createPatientProfile(displayName: String): CloudUserSnapshot
    suspend fun changeName(displayName: String): CloudUserSnapshot
    suspend fun requestProfessionalVerification(licenseNumber: String)
    suspend fun getProfessionalRequestStatus(): String?
    suspend fun requestTherapist(therapistUid: String)
    suspend fun myCareLinks(): List<CareLink>
    suspend fun findIncomingRequest(patientUid: String): CareLink?
    suspend fun respondIncomingRequest(patientUid: String, accept: Boolean)
    suspend fun revokeTherapist(therapistUid: String)
}
