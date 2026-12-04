package com.rehasense.app.domain.biomechanics.exercise

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.movement.*
import com.rehasense.app.domain.biomechanics.processing.ProcessedJointFrame
import org.junit.Test

class RepetitionCounterTest {
    private val id = "squat_demo"
    private fun counter() = RepetitionCounter(id)
    private fun phase(t: Long, p: ExercisePhase, start: Long? = null) =
        ExercisePhaseResult(id, t, p, start)
    private fun complete(start: Long = 200, end: Long = 800) =
        ExercisePhaseResult(id, end, ExercisePhase.COMPLETED, start, true)
    private fun loss(t: Long) = ExercisePhaseResult(id, t, ExercisePhase.WAITING_INITIAL,
        null, interruption = PhaseInterruption.DISCONTINUITY)

    @Test fun startsAtZeroWithoutInventedRecord() { val c=counter(); check(c.completedRepetitions==0 && c.lastRepetition==null) }
    @Test fun completeCycleIncrementsAndRecordsTimes() { val c=counter(); val r=c.process(complete())!!; check(r.completedRepetitions==1); val rep=r.newRepetition!!; check(rep.number==1 && rep.exerciseId==id && rep.startedAtMs==200L && rep.completedAtMs==800L && rep.durationMs==600L && c.lastRepetition==rep) }
    @Test fun nonCompletionPhasesNeverCount() { val c=counter(); listOf(ExercisePhase.WAITING_INITIAL,ExercisePhase.INITIAL,ExercisePhase.OUTBOUND,ExercisePhase.TARGET,ExercisePhase.RETURNING).forEachIndexed { i,p -> val t=i*100L; check(c.process(phase(t,p,if(i>=2) 200 else null))!!.newRepetition==null) }; check(c.completedRepetitions==0) }
    @Test fun multipleCompleteCyclesCountOnceEach() { val c=counter(); repeat(3) { i -> check(c.process(complete(200+i*1000L,800+i*1000L))!!.newRepetition!!.number==i+1) }; check(c.completedRepetitions==3) }
    @Test fun duplicateCompletionIgnored() { val c=counter(); val e=complete(); c.process(e); check(c.process(e)==null && c.completedRepetitions==1) }
    @Test fun duplicateWithDifferentEndStillIgnored() { val c=counter(); c.process(complete()); check(c.process(complete(200,1000))==null); check(c.process(complete(900,950))!!.completedRepetitions==2) }
    @Test fun overlappingCycleRejected() { val c=counter(); c.process(complete()); check(c.process(complete(700,1000))==null && c.completedRepetitions==1) }
    @Test fun adjacentCycleMustStartAfterPreviousCompletion() { val c=counter(); c.process(complete()); check(c.process(complete(800,900))==null); check(c.process(complete(801,900))!!.completedRepetitions==2) }
    @Test fun olderEventsIgnoredWithoutChangingState() { val c=counter(); c.process(phase(1000,ExercisePhase.INITIAL)); check(c.process(complete())==null && c.completedRepetitions==0) }
    @Test fun nullUpdateDoesNotMutateState() { val c=counter(); c.process(complete()); check(c.process(null)==null && c.completedRepetitions==1) }
    @Test fun interruptionPreservesCompletedRepetitions() { val c=counter(); c.process(complete()); val r=c.process(loss(1000))!!; check(r.completedRepetitions==1 && r.newRepetition==null && r.phase==ExercisePhase.WAITING_INITIAL && r.interruption==PhaseInterruption.DISCONTINUITY && c.lastRepetition!!.number==1) }
    @Test fun interruptedCycleCannotCompleteLater() { val c=counter(); c.process(phase(200,ExercisePhase.OUTBOUND,200)); c.process(loss(300)); check(c.process(complete(200,700))==null && c.completedRepetitions==0) }
    @Test fun newCycleAfterLossCountsNormally() { val c=counter(); c.process(loss(300)); check(c.process(complete(400,800))!!.completedRepetitions==1) }
    @Test fun oldInterruptionCannotInvalidateNewCycle() { val c=counter(); c.process(phase(500,ExercisePhase.OUTBOUND,400)); check(c.process(loss(450))==null); check(c.process(complete(400,800))!!.completedRepetitions==1) }
    @Test fun mismatchedExerciseRejectedBeforeMutation() { val c=counter(); check(runCatching { c.process(complete().copy(exerciseId="other")) }.isFailure); check(c.process(complete())!!.completedRepetitions==1) }
    @Test fun malformedCompletionRejectedBeforeMutation() { val c=counter(); for(e in listOf(complete().copy(completedCycle=false),complete().copy(phase=ExercisePhase.TARGET),complete().copy(cycleStartedAtMs=null),complete().copy(cycleStartedAtMs=800),complete().copy(interruption=PhaseInterruption.GAP))) check(runCatching { c.process(e) }.isFailure); check(c.process(complete())!!.completedRepetitions==1) }
    @Test fun invalidTimesRejected() { val c=counter(); check(runCatching { c.process(phase(-1,ExercisePhase.INITIAL)) }.isFailure); check(runCatching { c.process(complete(-1,800)) }.isFailure); check(runCatching { c.process(complete(900,800)) }.isFailure); check(c.completedRepetitions==0) }
    @Test fun resetClearsCountAndClock() { val c=counter(); c.process(complete()); c.process(loss(1000)); c.reset(); check(c.completedRepetitions==0 && c.lastRepetition==null); check(c.process(complete(0,100))!!.newRepetition!!.number==1) }
    @Test fun exerciseIdCannotBeBlank() { check(runCatching { RepetitionCounter(" ") }.isFailure) }
    @Test fun recordRejectsInvalidFields() { check(runCatching { RepetitionRecord(0,id,100,200) }.isFailure); check(runCatching { RepetitionRecord(1,id,100,100) }.isFailure); check(runCatching { RepetitionRecord(1,"",100,200) }.isFailure) }

    private val joint=JointType.LEFT_KNEE
    private val method=MeasurementMethod.IMAGE_2D
    private val convention=AngleConvention.KNEE_FLEXION_FROM_EXTENSION
    private class Pipeline(val machine: ExerciseStateMachine, val movement: MovementAnalyzer, val counter: RepetitionCounter)
    private fun pipeline()=Pipeline(ExerciseStateMachine(ExerciseDefinition(id,"Test",joint,setOf(joint),convention),method,
        ExercisePhaseConfig(15.0,70.0,100,100,100,400,3000)),MovementAnalyzer(joint,method,convention),counter())
    private fun feed(p: Pipeline, values: List<Int?>, offset: Long=0): List<RepetitionUpdate> = values.mapIndexedNotNull { i,v ->
        val t=offset+i*100L
        val m=JointMeasurement(joint,t,method,convention,if(v==null) MeasurementStatus.TRACKING_LOST else MeasurementStatus.VALID,v?.toDouble())
        val f=ProcessedJointFrame(BiomechanicalFrameResult(t,method,setOf(joint),listOf(m)),emptySet())
        p.movement.process(f)?.let { p.counter.process(p.machine.process(f,it)) }
    }
    private val full=listOf(10,10,10,10,20,35,55,75,80,80,80,65,45,25,10,10,10,10,10)
    @Test fun realPipelineCountsOneCycle() { val p=pipeline(); val results=feed(p,full); check(results.count { it.newRepetition!=null }==1 && p.counter.completedRepetitions==1) }
    @Test fun realPipelineCountsTwoCycles() { val p=pipeline(); val results=feed(p,full+full); check(results.mapNotNull { it.newRepetition?.number }==listOf(1,2)) }
    @Test fun realPipelineRejectsIncompleteMotion() { val p=pipeline(); feed(p,listOf(10,10,10,10,20,35,40,35,20,10,10,10,10,10)); check(p.counter.completedRepetitions==0) }
    @Test fun realPipelineRejectsLossDuringReturnAndRecovers() { val p=pipeline(); feed(p,full.take(12)+listOf(null,45,25,10,10,10,10,10)); check(p.counter.completedRepetitions==0); feed(p,full,2000); check(p.counter.completedRepetitions==1) }
}
