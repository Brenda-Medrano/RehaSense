package com.rehasense.app.domain.patients

import com.rehasense.app.domain.model.CloudProfileStatus
import com.rehasense.app.domain.model.CloudUserRole
import com.rehasense.app.domain.model.CloudUserSnapshot

/** Defense in depth: Firestore rules must enforce the same authorization remotely. */
object PatientDirectoryPolicy {
    fun canRead(authUid: String?, snapshot: CloudUserSnapshot?): Boolean =
        !authUid.isNullOrBlank() && snapshot != null && snapshot.profile.uid == authUid &&
            snapshot.profile.role == CloudUserRole.PHYSIOTHERAPIST &&
            snapshot.profile.status == CloudProfileStatus.VERIFIED &&
            !snapshot.fromCache && !snapshot.hasPendingWrites

    fun validPatientUid(uid: String): Boolean =
        uid.isNotBlank() && uid == uid.trim() && uid.length <= 128 && '/' !in uid

    fun acceptsLink(
        therapistUid: String, documentPatientUid: String,
        linkPatientUid: String?, linkTherapistUid: String?, status: String?
    ): Boolean = validPatientUid(documentPatientUid) && therapistUid.isNotBlank() &&
        documentPatientUid == linkPatientUid && therapistUid == linkTherapistUid && status == "ACTIVE"
}
