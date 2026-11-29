package com.rehasense.app.domain.programs

import com.rehasense.app.domain.model.CloudProfileStatus
import com.rehasense.app.domain.model.CloudUserRole
import com.rehasense.app.domain.model.CloudUserSnapshot

/** UI/domain checks supplement, but never replace, server Firestore rules. */
object RehabProgramPolicy {
    private val safeId = Regex("^[A-Za-z0-9_-]{1,80}$")

    fun validId(value: String) = safeId.matches(value)

    fun canAssign(uid: String?, snapshot: CloudUserSnapshot?): Boolean =
        uid != null && snapshot?.profile?.uid == uid &&
            snapshot.profile.role == CloudUserRole.PHYSIOTHERAPIST &&
            snapshot.profile.status == CloudProfileStatus.VERIFIED &&
            !snapshot.fromCache && !snapshot.hasPendingWrites

    fun validate(draft: ProgramDraft): Boolean =
        validId(draft.patientUid) &&
            draft.title.trim().length in 4..100 &&
            draft.title == draft.title.trim() &&
            draft.sessionsPerWeek in 1..7 &&
            draft.exerciseIds.size in 1..3 &&
            draft.exerciseIds.all(::validId) &&
            draft.exerciseIds.distinct().size == draft.exerciseIds.size

    fun parse(id: String, patientUid: String?, therapistUid: String?, title: String?,
              exerciseIds: List<String>?, sessionsPerWeek: Int?, status: String?): RehabProgram? {
        if (!validId(id) || !validId(therapistUid.orEmpty()) || status != "ACTIVE" ||
            patientUid == null || title == null || exerciseIds == null || sessionsPerWeek == null) return null
        val draft = ProgramDraft(patientUid, title, exerciseIds, sessionsPerWeek)
        if (!validate(draft)) return null
        return RehabProgram(id, patientUid, therapistUid!!, title, exerciseIds, sessionsPerWeek)
    }
}
