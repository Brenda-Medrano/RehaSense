package com.rehasense.app.domain.evolution

import com.rehasense.app.domain.sessions.RehabSession
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityEvolutionPolicyTest {
    private val zone = ZoneId.of("America/La_Paz")
    private val today = LocalDate.of(2026, 11, 29)
    private val now = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private fun session(id: String, day: LocalDate, program: String = "prog1", minutes: Int = 30) =
        RehabSession(id, "patient1", program, minutes,
            day.atTime(10, 0).atZone(zone).toInstant().toEpochMilli())

    @Test fun `four weekly buckets cover the last 28 local calendar days`() {
        val rows = listOf(
            session("s1", today.minusDays(27), minutes = 10),
            session("s2", today.minusDays(20), minutes = 20),
            session("s3", today.minusDays(13), minutes = 30),
            session("s4", today, minutes = 40),
            session("old", today.minusDays(28)),
            session("future", today.plusDays(1))
        )
        val result = ActivityEvolutionPolicy.summarize(rows, now, zone)
        assertEquals(listOf(1, 1, 1, 1), result.weeks.map { it.sessions })
        assertEquals(4, result.sessionCount)
        assertEquals(100, result.totalMinutes)
        assertEquals(1, result.programsWithActivity)
        assertEquals(40, result.weeks.last().minutes)
    }

    @Test fun `duplicate documents are counted only once per program`() {
        val one = session("s1", today, "prog1", 30)
        val another = session("s1", today, "prog2", 20)
        val result = ActivityEvolutionPolicy.summarize(listOf(one, one, another), now, zone)
        assertEquals(2, result.sessionCount)
        assertEquals(50, result.totalMinutes)
        assertEquals(2, result.programsWithActivity)
    }

    @Test fun `an empty history produces four zero buckets`() {
        val result = ActivityEvolutionPolicy.summarize(emptyList(), now, zone)
        assertEquals(0, result.sessionCount)
        assertEquals(0, result.totalMinutes)
        assertEquals(listOf(0, 0, 0, 0), result.weeks.map { it.sessions })
    }

    @Test fun `invalid or future records never inflate reported activity`() {
        val rows = listOf(
            session("valid", today, minutes = 60),
            session("bad", today, minutes = 181),
            session("future", today.plusDays(5)),
            session("badDate", today, minutes = 0)
        )
        val result = ActivityEvolutionPolicy.summarize(rows, now, zone)
        assertEquals(1, result.sessionCount)
        assertEquals(60, result.totalMinutes)
        assertTrue(result.latestCompletionEpochMillis != null)
        assertFalse(result.weeks.any { it.sessions < 0 })
    }

    @Test fun `coverage warning is retained when a server query hits its limit`() {
        val result = ActivityEvolutionPolicy.summarize(emptyList(), now, zone, hasQueryLimit = true)
        assertTrue(result.hasQueryLimit)
    }
}
