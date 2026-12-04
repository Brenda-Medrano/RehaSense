package com.rehasense.app.domain.biomechanics.movement

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.processing.ProcessedJointFrame
import org.junit.Test

class MovementAnalyzerTest {
    private val joint = JointType.LEFT_KNEE
    private val method = MeasurementMethod.IMAGE_2D
    private val convention = AngleConvention.KNEE_FLEXION_FROM_EXTENSION
    private fun analyzer(config: MovementConfig = MovementConfig(), j: JointType = joint,
        c: AngleConvention = convention) = MovementAnalyzer(j, method, c, config)
    private fun sample(t: Long, a: Double?, j: JointType = joint, c: AngleConvention = convention,
        m: MeasurementMethod = method) = JointMeasurement(j,t,m,c,
        if (a == null) MeasurementStatus.TRACKING_LOST else MeasurementStatus.VALID,a)
    private fun step(a: MovementAnalyzer,t: Long,v: Double?, broken: Boolean = false) = a.process(sample(t,v),broken)!!
    private fun flex(a: MovementAnalyzer) { step(a,0,10.0); step(a,100,15.0); check(step(a,200,20.0).direction == MovementDirection.FLEXING) }
    @Test fun initialSampleIsNotMotion() { val r=step(analyzer(),0,10.0); check(r.direction==MovementDirection.UNKNOWN && r.reason==MovementReason.INITIAL_SAMPLE && r.continuityBroken) }
    @Test fun sustainedFlexion() { val a=analyzer(); flex(a); check(step(a,300,25.0).direction==MovementDirection.FLEXING) }
    @Test fun sustainedExtension() { val a=analyzer(); step(a,0,30.0); step(a,100,25.0); check(step(a,200,20.0).direction==MovementDirection.EXTENDING) }
    @Test fun singleIntervalDoesNotConfirm() { val a=analyzer(); step(a,0,10.0); check(step(a,300,30.0).direction==MovementDirection.UNKNOWN) }
    @Test fun smallDisplacementDoesNotConfirm() { val a=analyzer(MovementConfig(minConfirmationMs=50,minDisplacementDegrees=3.0)); step(a,0,10.0); step(a,50,11.0); check(step(a,100,12.0).direction==MovementDirection.UNKNOWN) }
    @Test fun steadyPoseBecomesStable() { val a=analyzer(); step(a,0,30.0); step(a,100,30.0); check(step(a,200,30.0).direction==MovementDirection.STABLE) }
    @Test fun alternatingNoiseCannotConfirmMotion() { val a=analyzer(); step(a,0,30.0); for(i in 1..12) { val r=step(a,i*100L,if(i%2==0) 30.0 else 31.0); check(r.direction !in setOf(MovementDirection.FLEXING,MovementDirection.EXTENDING)); check(!r.directionChanged) } }
    @Test fun rateDeadbandAllowsSmallNoise() { val a=analyzer(); step(a,0,30.0); step(a,100,30.2); check(step(a,200,30.0).direction==MovementDirection.STABLE) }
    @Test fun hysteresisRetainsConfirmedDirection() { val a=analyzer(); flex(a); check(step(a,300,20.7).direction==MovementDirection.FLEXING) }
    @Test fun ambiguousRateDoesNotStartMovement() { val a=analyzer(); step(a,0,10.0); step(a,100,10.7); check(step(a,200,11.4).direction==MovementDirection.UNKNOWN) }
    @Test fun reversalConfirmedOnlyOnce() { val a=analyzer(); flex(a); check(!step(a,300,15.0).directionChanged); val r=step(a,400,10.0); check(r.direction==MovementDirection.EXTENDING && r.directionChanged); check(!step(a,500,5.0).directionChanged) }
    @Test fun reversalAfterStable() { val a=analyzer(); flex(a); step(a,300,20.0); check(step(a,400,20.0).direction==MovementDirection.STABLE); step(a,500,15.0); check(step(a,600,10.0).directionChanged) }
    @Test fun invalidMeasurementBreaksContinuity() { val a=analyzer(); flex(a); val bad=step(a,300,null); check(bad.continuityBroken && bad.reason==MovementReason.INVALID_MEASUREMENT); check(step(a,400,15.0).direction==MovementDirection.UNKNOWN); step(a,500,10.0); check(!step(a,600,5.0).directionChanged) }
    @Test fun explicitDiscontinuityClearsDirection() { val a=analyzer(); flex(a); check(step(a,300,15.0,true).reason==MovementReason.DISCONTINUITY); step(a,400,10.0); val r=step(a,500,5.0); check(r.direction==MovementDirection.EXTENDING && !r.directionChanged) }
    @Test fun longGapReseeds() { val a=analyzer(); flex(a); val r=step(a,601,50.0); check(r.reason==MovementReason.GAP && r.continuityBroken && r.direction==MovementDirection.UNKNOWN) }
    @Test fun duplicateAndOldTimesIgnored() { val a=analyzer(); flex(a); check(a.process(sample(200,null))==null); check(a.process(sample(199,100.0),true)==null); check(step(a,300,25.0).direction==MovementDirection.FLEXING) }
    @Test fun variableIntervalsUseRealTime() { val a=analyzer(); step(a,0,10.0); step(a,80,14.0); check(step(a,210,20.5).direction==MovementDirection.FLEXING) }
    @Test fun excessiveAngularJumpBreaksSeries() { val a=analyzer(); flex(a); val r=step(a,210,100.0); check(r.reason==MovementReason.OUTLIER && r.continuityBroken); check(step(a,300,25.0).reason==MovementReason.INITIAL_SAMPLE) }
    @Test fun segmentAnglesAreNotAnatomicalFlexion() {
        val a=analyzer(j=JointType.LEFT_HIP,c=AngleConvention.SEGMENT_ANGLE)
        fun h(t:Long,v:Double)=a.process(sample(t,v,JointType.LEFT_HIP,AngleConvention.SEGMENT_ANGLE))!!
        h(0,10.0); h(100,15.0); check(h(200,20.0).direction==MovementDirection.ANGLE_INCREASING); h(300,15.0); check(h(400,10.0).direction==MovementDirection.ANGLE_DECREASING)
    }
    @Test fun methodAndConventionCannotMix() { val a=analyzer(); step(a,0,10.0); check(runCatching { a.process(sample(100,20.0,m=MeasurementMethod.WORLD_3D_ESTIMATE)) }.isFailure); check(runCatching { a.process(sample(100,20.0,c=AngleConvention.SEGMENT_ANGLE)) }.isFailure); check(runCatching { a.process(sample(100,20.0,j=JointType.RIGHT_KNEE)) }.isFailure); step(a,100,15.0); check(step(a,200,20.0).direction==MovementDirection.FLEXING) }
    @Test fun p04FrameUsesOnlyOwnDiscontinuity() {
        val a=analyzer()
        fun frame(t:Long,v:Double,b:Set<JointType>)=ProcessedJointFrame(BiomechanicalFrameResult(t,method,setOf(joint),listOf(sample(t,v))),b)
        a.process(frame(0,10.0,setOf(joint))); a.process(frame(100,15.0,emptySet())); check(a.process(frame(200,20.0,setOf(JointType.RIGHT_KNEE)))!!.direction==MovementDirection.FLEXING); check(a.process(frame(300,25.0,setOf(joint)))!!.continuityBroken)
    }
    @Test fun missingJointInFrameBreaksSeries() { val a=analyzer(); flex(a); val other=sample(300,20.0,JointType.RIGHT_KNEE); val r=a.process(ProcessedJointFrame(BiomechanicalFrameResult(300,method,setOf(other.joint),listOf(other)),emptySet()))!!; check(r.reason==MovementReason.INVALID_MEASUREMENT && r.continuityBroken) }
    @Test fun resetAllowsNewSessionClock() { val a=analyzer(); flex(a); a.reset(); check(step(a,0,10.0).reason==MovementReason.INITIAL_SAMPLE) }
    @Test fun badConfigRejected() { check(runCatching { MovementConfig(enterRateDegreesPerSecond=4.0,exitRateDegreesPerSecond=5.0) }.isFailure); check(runCatching { MovementConfig(minConfirmationMs=0) }.isFailure); check(runCatching { MovementConfig(minDisplacementDegrees=Double.NaN) }.isFailure); check(runCatching { MovementConfig(maxGapMs=0) }.isFailure); check(runCatching { MovementConfig(maxRateDegreesPerSecond=10.0) }.isFailure) }
}
