package com.rehasense.app.domain.biomechanics.exercise

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.movement.*
import com.rehasense.app.domain.biomechanics.processing.ProcessedJointFrame
import org.junit.Test

class ExerciseStateMachineTest {
    private val joint = JointType.LEFT_KNEE
    private val other = JointType.RIGHT_KNEE
    private val method = MeasurementMethod.IMAGE_2D
    private val convention = AngleConvention.KNEE_FLEXION_FROM_EXTENSION
    private val config = ExercisePhaseConfig(15.0, 70.0, 100, 100, 100, 400, 3000)
    private fun definition(required: Set<JointType> = setOf(joint)) = ExerciseDefinition("test", "Test", joint, required, convention)
    private fun machine(required: Set<JointType> = setOf(joint)) = ExerciseStateMachine(definition(required), method, config)
    private fun measurement(t: Long, angle: Double?, j: JointType = joint) = JointMeasurement(j, t, method, convention,
        if (angle == null) MeasurementStatus.TRACKING_LOST else MeasurementStatus.VALID, angle)
    private fun frame(m: JointMeasurement, companion: JointMeasurement? = null, breaks: Set<JointType> = emptySet()): ProcessedJointFrame {
        val list = listOfNotNull(m, companion)
        return ProcessedJointFrame(BiomechanicalFrameResult(m.timestampMs, method, list.map { it.joint }.toSet(), list), breaks)
    }
    private fun step(s: ExerciseStateMachine, t: Long, angle: Double?, d: MovementDirection = MovementDirection.STABLE,
        broken: Boolean = false, reason: MovementReason = if (d == MovementDirection.UNKNOWN) MovementReason.PENDING else MovementReason.CONFIRMED,
        companion: JointMeasurement? = null, breaks: Set<JointType> = emptySet()): ExercisePhaseResult? {
        val m = measurement(t, angle)
        return s.process(frame(m, companion, breaks), MovementResult(m, d, reason, broken))
    }
    private fun arm(s: ExerciseStateMachine, t: Long = 0) {
        check(step(s,t,10.0)!!.phase == ExercisePhase.WAITING_INITIAL)
        check(step(s,t+100,10.0)!!.phase == ExercisePhase.INITIAL)
    }
    private fun outbound(s: ExerciseStateMachine) { arm(s); check(step(s,200,30.0,MovementDirection.FLEXING)!!.phase == ExercisePhase.OUTBOUND) }
    private fun target(s: ExerciseStateMachine) { outbound(s); step(s,300,75.0,MovementDirection.FLEXING); check(step(s,400,80.0,MovementDirection.FLEXING)!!.phase == ExercisePhase.TARGET) }
    private fun returning(s: ExerciseStateMachine) { target(s); check(step(s,500,55.0,MovementDirection.EXTENDING)!!.phase == ExercisePhase.RETURNING) }
    private fun complete(s: ExerciseStateMachine): ExercisePhaseResult { returning(s); step(s,600,10.0,MovementDirection.EXTENDING); step(s,700,10.0); return step(s,800,10.0)!! }
    @Test fun initialNeedsStableDwell() { val s=machine(); step(s,0,10.0); check(step(s,50,10.0)!!.phase==ExercisePhase.WAITING_INITIAL); check(step(s,100,10.0)!!.phase==ExercisePhase.INITIAL) }
    @Test fun cannotStartMidExercise() { val s=machine(); step(s,0,80.0); check(step(s,200,60.0,MovementDirection.EXTENDING)!!.phase==ExercisePhase.WAITING_INITIAL) }
    @Test fun completeSequenceEmitsOneEvent() { val s=machine(); val r=complete(s); check(r.phase==ExercisePhase.COMPLETED && r.completedCycle && r.cycleStartedAtMs==200L); val n=step(s,900,10.0)!!; check(n.phase==ExercisePhase.INITIAL && !n.completedCycle) }
    @Test fun secondCycleCanStartAfterCompletion() { val s=machine(); complete(s); check(step(s,900,30.0,MovementDirection.FLEXING)!!.phase==ExercisePhase.OUTBOUND) }
    @Test fun incompleteOutboundReversalAborts() { val s=machine(); outbound(s); val r=step(s,300,20.0,MovementDirection.EXTENDING)!!; check(r.phase==ExercisePhase.WAITING_INITIAL && r.interruption==PhaseInterruption.PREMATURE_REVERSAL && !r.completedCycle) }
    @Test fun targetRequiresTwoSamplesAndTime() { val s=machine(); outbound(s); check(step(s,300,75.0,MovementDirection.FLEXING)!!.phase==ExercisePhase.OUTBOUND); check(step(s,350,76.0,MovementDirection.FLEXING)!!.phase==ExercisePhase.OUTBOUND); check(step(s,400,77.0,MovementDirection.FLEXING)!!.phase==ExercisePhase.TARGET) }
    @Test fun leavingTargetResetsDwell() { val s=machine(); outbound(s); step(s,300,75.0,MovementDirection.FLEXING); step(s,400,65.0,MovementDirection.STABLE); check(step(s,500,75.0,MovementDirection.FLEXING)!!.phase==ExercisePhase.OUTBOUND) }
    @Test fun pendingSignalDoesNotConfirmTarget() { val s=machine(); outbound(s); step(s,300,75.0,MovementDirection.FLEXING); step(s,400,80.0,MovementDirection.UNKNOWN); check(step(s,500,80.0)!!.phase==ExercisePhase.OUTBOUND) }
    @Test fun targetWithoutReturnNeverCompletes() { val s=machine(); target(s); check(!step(s,500,80.0)!!.completedCycle); check(step(s,600,80.0)!!.phase==ExercisePhase.TARGET) }
    @Test fun returningReversalAborts() { val s=machine(); returning(s); check(step(s,600,75.0,MovementDirection.FLEXING)!!.interruption==PhaseInterruption.PREMATURE_REVERSAL) }
    @Test fun returnMustStabilizeInInitialZone() { val s=machine(); returning(s); check(step(s,600,10.0,MovementDirection.EXTENDING)!!.phase==ExercisePhase.RETURNING); check(step(s,700,10.0)!!.phase==ExercisePhase.RETURNING); check(step(s,800,10.0)!!.completedCycle) }
    @Test fun trackingLossAbortsAndRequiresNewInitial() { val s=machine(); target(s); val r=step(s,500,null,MovementDirection.UNKNOWN,true,MovementReason.INVALID_MEASUREMENT)!!; check(r.interruption==PhaseInterruption.INVALID_REQUIRED_MEASUREMENT); check(!step(s,600,10.0,MovementDirection.EXTENDING)!!.completedCycle); check(step(s,700,10.0)!!.phase==ExercisePhase.WAITING_INITIAL); check(step(s,800,10.0)!!.phase==ExercisePhase.INITIAL) }
    @Test fun explicitDiscontinuityAborts() { val s=machine(); target(s); check(step(s,500,50.0,MovementDirection.UNKNOWN,true,MovementReason.DISCONTINUITY)!!.interruption==PhaseInterruption.DISCONTINUITY) }
    @Test fun outlierAbortsDespiteValidAngle() { val s=machine(); target(s); check(step(s,500,50.0,MovementDirection.UNKNOWN,true,MovementReason.OUTLIER)!!.interruption==PhaseInterruption.DISCONTINUITY) }
    @Test fun missingRequiredJointAborts() { val s=machine(setOf(joint,other)); step(s,0,10.0,companion=measurement(0,10.0,other)); step(s,100,10.0,companion=measurement(100,10.0,other)); check(step(s,200,30.0,MovementDirection.FLEXING)!!.interruption==PhaseInterruption.INVALID_REQUIRED_MEASUREMENT) }
    @Test fun requiredCompanionDiscontinuityAborts() { val s=machine(setOf(joint,other)); step(s,0,10.0,companion=measurement(0,10.0,other)); step(s,100,10.0,companion=measurement(100,10.0,other)); val r=step(s,200,30.0,MovementDirection.FLEXING,companion=measurement(200,30.0,other),breaks=setOf(other))!!; check(r.interruption==PhaseInterruption.DISCONTINUITY) }
    @Test fun unrelatedJointDoesNotAbort() { val s=machine(); arm(s); check(step(s,200,30.0,MovementDirection.FLEXING,breaks=setOf(other))!!.phase==ExercisePhase.OUTBOUND) }
    @Test fun duplicateAndOlderFramesIgnored() { val s=machine(); target(s); check(step(s,400,null)==null); check(step(s,399,10.0)==null); check(step(s,500,55.0,MovementDirection.EXTENDING)!!.phase==ExercisePhase.RETURNING) }
    @Test fun gapAbortsEvenIfCallerMissesFlag() { val s=machine(); target(s); check(step(s,801,55.0,MovementDirection.EXTENDING)!!.interruption==PhaseInterruption.GAP) }
    @Test fun timeoutAbortsCycle() { val s=machine(); target(s); for(t in 500L..3200L step 100) check(!step(s,t,80.0)!!.completedCycle); check(step(s,3300,80.0)!!.interruption==PhaseInterruption.TIMEOUT) }
    @Test fun resetAllowsNewClock() { val s=machine(); target(s); s.reset(); arm(s); }
    @Test fun mismatchedMovementRejectedBeforeStateChange() { val s=machine(); arm(s); val m=measurement(200,30.0); check(runCatching { s.process(frame(m),MovementResult(measurement(201,30.0),MovementDirection.FLEXING,MovementReason.CONFIRMED,false)) }.isFailure); check(step(s,200,30.0,MovementDirection.FLEXING)!!.phase==ExercisePhase.OUTBOUND) }
    @Test fun lowerTargetSupportsExtensionExercise() {
        val s=ExerciseStateMachine(definition(),method,ExercisePhaseConfig(85.0,25.0,100,100,100,400,3000))
        step(s,0,90.0); check(step(s,100,90.0)!!.phase==ExercisePhase.INITIAL)
        step(s,200,60.0,MovementDirection.EXTENDING); step(s,300,20.0,MovementDirection.EXTENDING); check(step(s,400,20.0)!!.phase==ExercisePhase.TARGET)
        step(s,500,50.0,MovementDirection.FLEXING); step(s,600,90.0,MovementDirection.FLEXING); step(s,700,90.0); check(step(s,800,90.0)!!.completedCycle)
    }
    @Test fun invalidConfigRejected() { check(runCatching { ExercisePhaseConfig(20.0,20.0) }.isFailure); check(runCatching { ExercisePhaseConfig(Double.NaN,70.0) }.isFailure); check(runCatching { ExercisePhaseConfig(15.0,70.0,initialHoldMs=0) }.isFailure); check(runCatching { ExercisePhaseConfig(15.0,70.0,maxGapMs=0) }.isFailure) }
    @Test fun realMovementAnalyzerFeedsCompleteCycle() {
        val s=machine(); val analyzer=MovementAnalyzer(joint,method,convention)
        val values=listOf(10,10,10,10,20,35,55,75,80,80,80,65,45,25,10,10,10,10,10)
        val results=values.mapIndexed { i,v -> val m=measurement(i*100L,v.toDouble()); val f=frame(m); s.process(f,analyzer.process(f)!!)!! }
        check(results.count { it.completedCycle }==1)
    }
    @Test fun demoSquatRequiresBothKnees() { val p=ExercisePhasePresets.squat(JointType.RIGHT_KNEE); check(p.definition.primaryJoint==other && p.definition.requiredJoints==setOf(joint,other)); check(p.config.initialAngleDegrees < p.config.targetAngleDegrees); check(runCatching { ExercisePhasePresets.squat(JointType.LEFT_HIP) }.isFailure) }
}
