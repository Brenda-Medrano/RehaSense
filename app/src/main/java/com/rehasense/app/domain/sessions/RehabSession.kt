package com.rehasense.app.domain.sessions

/** Self-reported completion only. No diagnosis, pain score or sensor reading. */
data class RehabSession(
    val id: String,
    val patientUid: String,
    val programId: String,
    val durationMinutes: Int,
    val completedAtEpochMillis: Long
)
