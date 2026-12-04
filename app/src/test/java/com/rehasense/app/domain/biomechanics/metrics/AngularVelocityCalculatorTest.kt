package com.rehasense.app.domain.biomechanics.metrics

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.processing.ProcessedJointFrame
import com.rehasense.app.domain.biomechanics.movement.*
import org.junit.Test
import kotlin.math.abs

class AngularVelocityCalculatorTest {
    private val left = JointType.LEFT_KNEE
    private val right = JointType.RIGHT_KNEE
    private val method = MeasurementMethod.IMAGE_2D
    private val convention = AngleConvention.KNEE_FLEXION_FROM_EXTENSION
    private fun calc(config: AngularVelocityConfig = AngularVelocityConfig(), bilateral: Boolean = false) =
        AngularVelocityCalculator(method, if (bilateral) mapOf(left to convention, right to convention) else mapOf(left to convention), config)
    private fun frame(t: Long, angle: Double?, breaks: Set<JointType> = emptySet(), m: MeasurementMethod = method,
        c: AngleConvention = convention, other: Double? = null, both: Boolean = false): ProcessedJointFrame {
        fun measure(joint: JointType, a: Double?) = JointMeasurement(joint,t,m,c,
            if (a == null) MeasurementStatus.TRACKING_LOST else MeasurementStatus.VALID,a)
        val values = listOf(measure(left,angle)) + if (both) listOf(measure(right,other)) else emptyList()
        return ProcessedJointFrame(BiomechanicalFrameResult(t,m,values.map { it.joint }.toSet(),values),breaks)
    }
    private fun sample(c: AngularVelocityCalculator, t: Long, a: Double?, breaks: Set<JointType> = emptySet()) =
        c.process(frame(t,a,breaks))!!.samples.getValue(left)
    private fun stats(c: AngularVelocityCalculator) = c.sessionSummaries().getValue(left)
    private fun near(actual: Double?, expected: Double) { check(actual != null && abs(actual-expected)<1e-8) { "$actual != $expected" } }

    @Test fun emptySessionHasNoStatistics() { val s=stats(calc()); check(s.validIntervals==0L && s.meanSignedDegreesPerSecond==null && s.meanAbsoluteDegreesPerSecond==null && s.peakAbsoluteDegreesPerSecond==null && s.coveredDurationMs==0L) }
    @Test fun firstSampleCannotEstablishVelocity() { val r=sample(calc(),0,30.0); check(r.status==VelocityStatus.INITIAL_SAMPLE && r.degreesPerSecond==null && r.fromTimestampMs==null) }
    @Test fun positiveVelocityUsesMilliseconds() { val c=calc(); sample(c,1000,30.0); val r=sample(c,1200,50.0); near(r.degreesPerSecond,100.0); check(r.fromTimestampMs==1000L && r.timestampMs==1200L && r.intervalMs==200L) }
    @Test fun negativeVelocity() { val c=calc(); sample(c,0,80.0); near(sample(c,200,50.0).degreesPerSecond,-150.0) }
    @Test fun stableAngleHasRealZero() { val c=calc(); sample(c,0,40.0); near(sample(c,100,40.0).degreesPerSecond,0.0); near(stats(c).peakAbsoluteDegreesPerSecond,0.0) }
    @Test fun variableIntervalsAndTimeWeightedMeans() { val c=calc(); sample(c,0,30.0); near(sample(c,100,50.0).degreesPerSecond,200.0); near(sample(c,400,80.0).degreesPerSecond,100.0); val s=stats(c); near(s.meanSignedDegreesPerSecond,125.0); near(s.meanAbsoluteDegreesPerSecond,125.0); near(s.peakAbsoluteDegreesPerSecond,200.0); check(s.coveredDurationMs==400L && s.validIntervals==2L) }
    @Test fun reversingMotionDoesNotCancelAbsoluteMean() { val c=calc(); sample(c,0,10.0); sample(c,200,50.0); sample(c,400,10.0); val s=stats(c); near(s.meanSignedDegreesPerSecond,0.0); near(s.meanAbsoluteDegreesPerSecond,200.0); near(s.peakAbsoluteDegreesPerSecond,200.0) }
    @Test fun peakUsesMagnitudeOfNegativeRates() { val c=calc(); sample(c,0,50.0); sample(c,100,60.0); sample(c,200,30.0); near(stats(c).peakAbsoluteDegreesPerSecond,300.0) }
    @Test fun invalidMeasurementBreaksSeries() { val c=calc(); sample(c,0,10.0); sample(c,100,20.0); val bad=sample(c,200,null); check(bad.status==VelocityStatus.INVALID_MEASUREMENT && bad.degreesPerSecond==null); check(sample(c,300,90.0).status==VelocityStatus.INITIAL_SAMPLE); near(sample(c,400,80.0).degreesPerSecond,-100.0); check(stats(c).coveredDurationMs==200L && stats(c).invalidSamples==1L) }
    @Test fun explicitDiscontinuityReseedsWithoutBridging() { val c=calc(); sample(c,0,10.0); val r=sample(c,100,90.0,setOf(left)); check(r.status==VelocityStatus.DISCONTINUITY && r.degreesPerSecond==null); near(sample(c,200,80.0).degreesPerSecond,-100.0); check(stats(c).discontinuitySamples==1L) }
    @Test fun gapReseedsAndExcludedFromDuration() { val c=calc(); sample(c,0,10.0); check(sample(c,401,80.0).status==VelocityStatus.GAP); near(sample(c,501,90.0).degreesPerSecond,100.0); check(stats(c).coveredDurationMs==100L && stats(c).gapSamples==1L) }
    @Test fun exactGapBoundaryAccepted() { val c=calc(); sample(c,0,10.0); near(sample(c,400,50.0).degreesPerSecond,100.0) }
    @Test fun duplicateAndOlderFramesDoNotMutate() { val c=calc(); sample(c,100,20.0); check(c.process(frame(100,180.0))==null && c.process(frame(99,0.0))==null); near(sample(c,200,30.0).degreesPerSecond,100.0); check(stats(c).validIntervals==1L) }
    @Test fun omittedFrameDoesNotBreakContinuity() { val c=calc(); sample(c,0,10.0); check(c.process(null)==null); near(sample(c,200,30.0).degreesPerSecond,100.0) }
    @Test fun outlierIsNotUsedAsNewAnchor() { val c=calc(); sample(c,0,10.0); val r=sample(c,100,170.0); check(r.status==VelocityStatus.OUTLIER && r.degreesPerSecond==null); check(sample(c,200,30.0).status==VelocityStatus.INITIAL_SAMPLE); near(sample(c,300,40.0).degreesPerSecond,100.0); check(stats(c).outlierSamples==1L && stats(c).validIntervals==1L) }
    @Test fun rateExactlyAtLimitAccepted() { val c=calc(AngularVelocityConfig(maxRateDegreesPerSecond=100.0)); sample(c,0,10.0); near(sample(c,100,20.0).degreesPerSecond,100.0) }
    @Test fun methodMismatchFailsBeforeMutation() { val c=calc(); sample(c,0,20.0); check(runCatching { c.process(frame(100,90.0,m=MeasurementMethod.WORLD_3D_ESTIMATE)) }.isFailure); near(sample(c,100,30.0).degreesPerSecond,100.0) }
    @Test fun conventionMismatchFailsBeforeMutation() { val c=calc(); sample(c,0,20.0); check(runCatching { c.process(frame(100,90.0,c=AngleConvention.SEGMENT_ANGLE)) }.isFailure); near(sample(c,100,30.0).degreesPerSecond,100.0) }
    @Test fun bilateralTrackingIsIndependent() { val c=calc(bilateral=true); c.process(frame(0,10.0,other=20.0,both=true)); val r=c.process(frame(100,null,other=25.0,both=true))!!; check(r.samples.getValue(left).degreesPerSecond==null); near(r.samples.getValue(right).degreesPerSecond,50.0); check(c.sessionSummaries().getValue(right).validIntervals==1L) }
    @Test fun missingJointIsNotZero() { val c=calc(bilateral=true); c.process(frame(0,10.0,other=20.0,both=true)); val r=c.process(frame(100,20.0))!!; check(r.samples.getValue(right).status==VelocityStatus.INVALID_MEASUREMENT); check(c.sessionSummaries().getValue(right).meanAbsoluteDegreesPerSecond==null) }
    @Test fun resetClearsTimeAndStatistics() { val c=calc(); sample(c,1000,20.0); sample(c,1100,30.0); c.reset(); check(stats(c).validIntervals==0L); check(sample(c,0,90.0).status==VelocityStatus.INITIAL_SAMPLE); near(sample(c,100,80.0).degreesPerSecond,-100.0) }
    @Test fun snapshotsDoNotChangeAfterFutureFrames() { val c=calc(); sample(c,0,10.0); val old=c.process(frame(100,20.0))!!; sample(c,200,40.0); near(old.sessionSummaries.getValue(left).peakAbsoluteDegreesPerSecond,100.0); near(stats(c).peakAbsoluteDegreesPerSecond,200.0) }
    @Test fun badConfigurationsAreRejected() { check(runCatching { AngularVelocityConfig(maxGapMs=0) }.isFailure); for (rate in listOf(0.0,-1.0,Double.NaN,Double.POSITIVE_INFINITY)) check(runCatching { AngularVelocityConfig(maxRateDegreesPerSecond=rate) }.isFailure); check(runCatching { AngularVelocityCalculator(method,emptyMap()) }.isFailure); check(runCatching { AngularVelocityCalculator(method,mapOf(JointType.LEFT_HIP to convention)) }.isFailure) }
    @Test fun matchesMovementAnalyzerContinuityAndOutlierPolicy() { val config=MovementConfig(maxGapMs=300,maxRateDegreesPerSecond=200.0); val c=calc(AngularVelocityConfig.fromMovement(config)); val m=MovementAnalyzer(left,method,convention,config); for ((t,a) in listOf(0L to 10.0,100L to 20.0,200L to 90.0,300L to 25.0,400L to 35.0,750L to 60.0)) { val f=frame(t,a); val v=c.process(f)!!.samples.getValue(left); val r=m.process(f)!!; if(r.reason in setOf(MovementReason.OUTLIER,MovementReason.GAP,MovementReason.INITIAL_SAMPLE)) check(v.degreesPerSecond==null) else near(v.degreesPerSecond,100.0) }; check(stats(c).validIntervals==2L) }
}
