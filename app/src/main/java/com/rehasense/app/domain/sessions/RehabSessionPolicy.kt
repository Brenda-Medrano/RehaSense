package com.rehasense.app.domain.sessions

import com.rehasense.app.domain.model.CloudProfileStatus
import com.rehasense.app.domain.model.CloudUserRole
import com.rehasense.app.domain.model.CloudUserSnapshot

/** Presentation guard; Firestore Rules are the source of authorization. */
object RehabSessionPolicy {
    private val safeId = Regex("^[A-Za-z0-9_-]{1,80}$")
    fun validId(value: String): Boolean = safeId.matches(value)
    fun validDuration(minutes: Int): Boolean = minutes in 1..180

    fun canRecord(uid: String?, snapshot: CloudUserSnapshot?): Boolean =
        uid != null && snapshot?.profile?.uid == uid &&
            snapshot.profile.role == CloudUserRole.PATIENT &&
            snapshot.profile.status == CloudProfileStatus.ACTIVE &&
            !snapshot.fromCache && !snapshot.hasPendingWrites

    fun parse(id: String, patientUid: String?, programId: String?, minutes: Int?,
              completedAtEpochMillis: Long?, status: String?): RehabSession? {
        if (!validId(id) || !validId(patientUid.orEmpty()) || !validId(programId.orEmpty()) ||
            minutes == null || !validDuration(minutes) ||
            completedAtEpochMillis == null || completedAtEpochMillis <= 0L || status != "COMPLETED") return null
        return RehabSession(id, patientUid!!, programId!!, minutes, completedAtEpochMillis)
    }
}
