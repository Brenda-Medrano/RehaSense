package com.rehasense.app.domain.programs

/** Basic exercise assignment without diagnoses, measurements or clinical notes. */
data class ProgramDraft(
    val patientUid: String,
    val title: String,
    val exerciseIds: List<String>,
    val sessionsPerWeek: Int
)

data class RehabProgram(
    val id: String,
    val patientUid: String,
    val therapistUid: String,
    val title: String,
    val exerciseIds: List<String>,
    val sessionsPerWeek: Int
)
