package com.rehasense.app.domain.programs

/** Evidence read from Firestore inside a single server transaction. */
data class ProgramAssignmentEvidence(
    val sessionUid: String?,
    val therapistDocumentUid: String?,
    val therapistRole: String?,
    val therapistStatus: String?,
    val patientDocumentUid: String?,
    val patientRole: String?,
    val patientStatus: String?,
    val linkPatientUid: String?,
    val linkTherapistUid: String?,
    val linkStatus: String?,
    val publishedExerciseIds: List<String>
)

/** Defense in depth: does not replace Firestore Security Rules. */
object ProgramAssignmentCommitPolicy {
    fun canCommit(draft: ProgramDraft, evidence: ProgramAssignmentEvidence): Boolean =
        RehabProgramPolicy.validate(draft) &&
        !evidence.sessionUid.isNullOrBlank() &&
        evidence.sessionUid == evidence.therapistDocumentUid &&
        evidence.therapistRole == "PHYSIOTHERAPIST" &&
        evidence.therapistStatus == "VERIFIED" &&
        evidence.patientDocumentUid == draft.patientUid &&
        evidence.patientRole == "PATIENT" &&
        evidence.patientStatus == "ACTIVE" &&
        evidence.linkPatientUid == draft.patientUid &&
        evidence.linkTherapistUid == evidence.sessionUid &&
        evidence.linkStatus == "ACTIVE" &&
        evidence.publishedExerciseIds == draft.exerciseIds
}
