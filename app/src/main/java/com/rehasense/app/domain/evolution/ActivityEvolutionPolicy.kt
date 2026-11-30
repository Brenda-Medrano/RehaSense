package com.rehasense.app.domain.evolution

import com.rehasense.app.domain.sessions.RehabSession
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Weekly self-reported activity, not a measure of recovery, adherence or clinical progress. */
data class ActivityWeek(val index: Int, val sessions: Int, val minutes: Int)

data class ActivitySummary(
    val sessionCount: Int,
    val totalMinutes: Int,
    val programsWithActivity: Int,
    val latestCompletionEpochMillis: Long?,
    val weeks: List<ActivityWeek>,
    val hasQueryLimit: Boolean
)

object ActivityEvolutionPolicy {
    /** Includes today plus the 27 preceding local calendar days. Pure and deterministic. */
    fun summarize(
        sessions: List<RehabSession>,
        nowEpochMillis: Long,
        zoneId: ZoneId,
        hasQueryLimit: Boolean = false
    ): ActivitySummary {
        val endDay = Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId).toLocalDate()
        val startDay = endDay.minusDays(27)
        val seen = hashSetOf<Triple<String, String, String>>()
        val counts = IntArray(4)
        val minutes = IntArray(4)
        val uniquePrograms = hashSetOf<String>()
        var latest: Long? = null

        sessions.forEach { row ->
            if (row.durationMinutes !in 1..180 || row.completedAtEpochMillis <= 0 ||
                row.completedAtEpochMillis > nowEpochMillis) return@forEach
            val day: LocalDate = Instant.ofEpochMilli(row.completedAtEpochMillis)
                .atZone(zoneId).toLocalDate()
            val distance = ChronoUnit.DAYS.between(startDay, day)
            if (distance !in 0L..27L || !seen.add(Triple(row.patientUid, row.programId, row.id)))
                return@forEach
            val bucket = (distance / 7).toInt()
            counts[bucket]++
            minutes[bucket] += row.durationMinutes
            uniquePrograms.add(row.programId)
            if (latest == null || row.completedAtEpochMillis > latest!!) {
                latest = row.completedAtEpochMillis
            }
        }
        return ActivitySummary(
            sessionCount = counts.sum(),
            totalMinutes = minutes.sum(),
            programsWithActivity = uniquePrograms.size,
            latestCompletionEpochMillis = latest,
            weeks = (0..3).map { ActivityWeek(it + 1, counts[it], minutes[it]) },
            hasQueryLimit = hasQueryLimit
        )
    }
}
