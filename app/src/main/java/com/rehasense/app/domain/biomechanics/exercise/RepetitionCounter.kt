package com.rehasense.app.domain.biomechanics.exercise

/** Time values are monotonic session-source milliseconds, not wall-clock dates. */
data class RepetitionRecord(
    val number: Int,
    val exerciseId: String,
    val startedAtMs: Long,
    val completedAtMs: Long
) {
    init {
        require(number > 0 && exerciseId.isNotBlank())
        require(startedAtMs >= 0 && completedAtMs > startedAtMs)
    }
    val durationMs: Long get() = completedAtMs - startedAtMs
}

data class RepetitionUpdate(
    val exerciseId: String,
    val timestampMs: Long,
    val phase: ExercisePhase,
    val completedRepetitions: Int,
    val newRepetition: RepetitionRecord?,
    val interruption: PhaseInterruption?
)

/**
 * Single sequential consumer of trusted ExerciseStateMachine outputs for one exercise/session.
 * Feed every non-null phase result before conflating UI updates. No phase detection is repeated.
 * Retains only the total and last completed record; callers can consume each newRepetition.
 */
class RepetitionCounter(private val exerciseId: String) {
    init { require(exerciseId.isNotBlank()) }

    var completedRepetitions: Int = 0
        private set
    var lastRepetition: RepetitionRecord? = null
        private set
    private var lastTimestampMs: Long? = null
    private var lastInterruptionMs: Long? = null

    /** Reset together with the upstream session components; discard old queued events first. */
    fun reset() {
        completedRepetitions = 0
        lastRepetition = null
        lastTimestampMs = null
        lastInterruptionMs = null
    }

    /** Null indicates a missing, old, repeated or overlapping event; state is unchanged. */
    fun process(result: ExercisePhaseResult?): RepetitionUpdate? {
        if (result == null) return null
        require(result.exerciseId == exerciseId) { "Incompatible exercise" }
        val time = result.timestampMs
        require(time >= 0)
        if (lastTimestampMs?.let { time <= it } == true) return null
        val start = result.cycleStartedAtMs
        require(start == null || start in 0..time)
        require(result.completedCycle == (result.phase == ExercisePhase.COMPLETED)) {
            "Inconsistent completion flag"
        }
        require(result.interruption == null || (!result.completedCycle &&
            result.phase == ExercisePhase.WAITING_INITIAL && start == null)) { "Invalid interruption" }

        val record = if (result.completedCycle) {
            require(start != null && start < time) { "Completion requires positive duration" }
            if (lastRepetition?.let { start <= it.completedAtMs } == true ||
                lastInterruptionMs?.let { start <= it } == true) return null
            check(completedRepetitions < Int.MAX_VALUE) { "Repetition count overflow" }
            RepetitionRecord(completedRepetitions + 1, exerciseId, start, time)
        } else null

        lastTimestampMs = time
        if (result.interruption != null) lastInterruptionMs = time
        if (record != null) {
            completedRepetitions = record.number
            lastRepetition = record
        }
        return RepetitionUpdate(exerciseId, time, result.phase, completedRepetitions, record, result.interruption)
    }
}
