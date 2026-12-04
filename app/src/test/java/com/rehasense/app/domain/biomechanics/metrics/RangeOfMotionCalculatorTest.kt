package com.rehasense.app.domain.biomechanics.metrics

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.processing.ProcessedJointFrame
import com.rehasense.app.domain.biomechanics.exercise.*
import com.rehasense.app.domain.biomechanics.movement.*
import org.junit.Test

class RangeOfMotionCalculatorTest {
    private val left = JointType.LEFT_KNEE
    private val right = JointType.RIGHT_KNEE
    private val method = MeasurementMethod.IMAGE_2D
    private val convention = AngleConvention.KNEE_FLEXION_FROM_EXTENSION
    private val id = "squat_demo"
    private fun calc(goal: Double? = null) = RangeOfMotionCalculator(id, method, mapOf(left to convention), if(goal == null) emptyMap() else mapOf(left to goal))
    private fun frame(t: Long, angle: Double?, breaks: Set<JointType> = emptySet(), m: MeasurementMethod = method, c: AngleConvention = convention) =
        ProcessedJointFrame(BiomechanicalFrameResult(t,m,setOf(left),listOf(JointMeasurement(left,t,m,c,if(angle == null) MeasurementStatus.TRACKING_LOST else MeasurementStatus.VALID,angle))),breaks)
    private fun phase(t: Long,p: ExercisePhase,start: Long? = null) = ExercisePhaseResult(id,t,p,start,p == ExercisePhase.COMPLETED)
    private fun loss(t: Long) = ExercisePhaseResult(id,t,ExercisePhase.WAITING_INITIAL,null,false,PhaseInterruption.DISCONTINUITY)
    private fun rep(start: Long,end: Long,n: Int = 1) = RepetitionRecord(n,id,start,end)
    private fun range(c: RangeOfMotionCalculator) = c.sessionRanges().getValue(left)
    @Test fun noDataHasNoRange() { val r=range(calc()); check(r.minimumDegrees==null && r.maximumDegrees==null && r.observedRomDegrees==null && r.validSamples==0L) }
    @Test fun singleSampleDoesNotEstablishRange() { val c=calc(); c.process(frame(0,40.0)); val r=range(c); check(r.minimumDegrees==40.0 && r.maximumDegrees==40.0 && r.observedRomDegrees==null) }
    @Test fun extremaAndRange() { val c=calc(); listOf(20.0,50.0,90.0,40.0).forEachIndexed { i,a -> c.process(frame(i*100L,a)) }; val r=range(c); check(r.minimumDegrees==20.0 && r.maximumDegrees==90.0 && r.observedRomDegrees==70.0) }
    @Test fun constantValidAnglesHaveZeroRange() { val c=calc(); c.process(frame(0,45.0)); c.process(frame(100,45.0)); check(range(c).observedRomDegrees==0.0) }
    @Test fun zeroAnd180AreValid() { val c=calc(); c.process(frame(0,0.0)); c.process(frame(100,180.0)); check(range(c).observedRomDegrees==180.0) }
    @Test fun invalidSamplesDoNotChangeExtrema() { val c=calc(); c.process(frame(0,40.0)); c.process(frame(100,null)); c.process(frame(200,60.0)); val r=range(c); check(r.observedRomDegrees==20.0 && r.validSamples==2L && r.invalidSamples==1L) }
    @Test fun discontinuitiesRemainVisible() { val c=calc(); c.process(frame(0,10.0,setOf(left))); c.process(frame(100,30.0,setOf(left))); check(range(c).discontinuitySamples==2L && range(c).observedRomDegrees==20.0) }
    @Test fun duplicatesAndOlderFramesIgnored() { val c=calc(); c.process(frame(100,40.0)); check(c.process(frame(100,180.0))==null && c.process(frame(50,0.0))==null); check(range(c).validSamples==1L && range(c).maximumDegrees==40.0) }
    @Test fun methodsCannotMix() { val c=calc(); c.process(frame(0,20.0)); check(runCatching { c.process(frame(100,80.0,m=MeasurementMethod.WORLD_3D_ESTIMATE)) }.isFailure); check(range(c).validSamples==1L) }
    @Test fun conventionsCannotMix() { val c=calc(); c.process(frame(0,20.0)); check(runCatching { c.process(frame(100,80.0,c=AngleConvention.SEGMENT_ANGLE)) }.isFailure); check(range(c).validSamples==1L) }
    @Test fun goalIsSeparateFromObservedRange() { val c=calc(70.0); c.process(frame(0,20.0)); check(range(c).goalMet==null); c.process(frame(100,80.0)); check(range(c).observedRomDegrees==60.0 && range(c).goalRomDegrees==70.0 && range(c).goalMet==false); c.process(frame(200,90.0)); check(range(c).goalMet==true) }
    @Test fun noGoalProducesNoGoalVerdict() { val c=calc(); c.process(frame(0,20.0)); c.process(frame(100,90.0)); check(range(c).goalMet==null) }
    @Test fun missingJointIsNotZero() { val c=RangeOfMotionCalculator(id,method,mapOf(left to convention,right to convention)); c.process(frame(0,30.0)); val r=c.sessionRanges().getValue(right); check(r.invalidSamples==1L && r.minimumDegrees==null) }
    @Test fun resetClearsSessionAndTimestamp() { val c=calc(); c.process(frame(200,80.0)); c.reset(); c.process(frame(0,10.0)); check(range(c).validSamples==1L && range(c).maximumDegrees==10.0 && c.lastCompletedRange==null) }
    @Test fun configurationValidation() { for(g in listOf(-1.0,181.0,Double.NaN)) check(runCatching { calc(g) }.isFailure); check(runCatching { RangeOfMotionCalculator(id,method,emptyMap()) }.isFailure); check(runCatching { RangeOfMotionCalculator(id,method,mapOf(JointType.LEFT_ANKLE to convention)) }.isFailure) }
    @Test fun completeCycleHasOwnRange() { val c=calc(); c.process(frame(0,2.0),phase(0,ExercisePhase.INITIAL)); c.process(frame(100,35.0),phase(100,ExercisePhase.OUTBOUND,100)); c.process(frame(200,90.0),phase(200,ExercisePhase.TARGET,100)); c.process(frame(300,40.0),phase(300,ExercisePhase.RETURNING,100)); val u=c.process(frame(400,10.0),phase(400,ExercisePhase.COMPLETED,100),rep(100,400))!!; check(u.completedRange!!.ranges.getValue(left).observedRomDegrees==80.0 && range(c).observedRomDegrees==88.0) }
    @Test fun incompleteCycleIsDiscardedButSessionRetained() { val c=calc(); c.process(frame(100,35.0),phase(100,ExercisePhase.OUTBOUND,100)); c.process(frame(200,null),loss(200)); check(c.lastCompletedRange==null && range(c).validSamples==1L); check(c.process(frame(300,10.0),phase(300,ExercisePhase.COMPLETED,100),rep(100,300))!!.completedRange==null) }
    @Test fun completionRequiresCounterRecord() { val c=calc(); c.process(frame(100,35.0),phase(100,ExercisePhase.OUTBOUND,100)); check(c.process(frame(200,10.0),phase(200,ExercisePhase.COMPLETED,100))!!.completedRange==null) }
    @Test fun lateJoinDoesNotPublishPartialCycleAsComplete() { val c=calc(); c.process(frame(200,90.0),phase(200,ExercisePhase.TARGET,100)); check(c.process(frame(300,10.0),phase(300,ExercisePhase.COMPLETED,100),rep(100,300))!!.completedRange==null) }
    @Test fun duplicateCompletionDoesNotEmitAgain() { val c=calc(); c.process(frame(100,35.0),phase(100,ExercisePhase.OUTBOUND,100)); val f=frame(300,10.0); val p=phase(300,ExercisePhase.COMPLETED,100); val r=rep(100,300); check(c.process(f,p,r)!!.completedRange!=null); check(c.process(f,p,r)==null) }
    @Test fun mismatchedEventRejectedBeforeMutation() { val c=calc(); check(runCatching { c.process(frame(100,30.0),phase(200,ExercisePhase.INITIAL)) }.isFailure); check(range(c).validSamples==0L); check(runCatching { c.process(frame(300,10.0),phase(300,ExercisePhase.COMPLETED,100),rep(110,300)) }.isFailure); check(range(c).validSamples==0L) }
    @Test fun missingPhaseDuringCycleDiscardsCycle() { val c=calc(); c.process(frame(100,35.0),phase(100,ExercisePhase.OUTBOUND,100)); c.process(frame(200,90.0)); check(c.process(frame(300,10.0),phase(300,ExercisePhase.COMPLETED,100),rep(100,300))!!.completedRange==null) }
    @Test fun realPipelineProducesTwoSeparateRanges() {
        val c=calc(); val machine=ExerciseStateMachine(ExerciseDefinition(id,"Test",left,setOf(left),convention),method,ExercisePhaseConfig(15.0,70.0,100,100,100,400,3000)); val movement=MovementAnalyzer(left,method,convention); val counter=RepetitionCounter(id)
        val full=listOf(10,10,10,10,20,35,55,75,80,80,80,65,45,25,10,10,10,10,10)
        val results=(full+full).mapIndexedNotNull { i,a -> val f=frame(i*100L,a.toDouble()); val p=movement.process(f)?.let { machine.process(f,it) }; val r=counter.process(p)?.newRepetition; c.process(f,p,r)?.completedRange }
        check(results.map { it.repetition.number }==listOf(1,2)); check(results.all { it.ranges.getValue(left).observedRomDegrees==70.0 }); check(range(c).observedRomDegrees==70.0)
    }
}
