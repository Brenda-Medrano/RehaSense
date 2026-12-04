package com.rehasense.app.domain.biomechanics.engine

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.geometry.AnglePoint
import com.rehasense.app.domain.biomechanics.processing.*
import com.rehasense.app.domain.biomechanics.metrics.*
import com.rehasense.app.domain.biomechanics.exercise.*
import org.junit.Test
import kotlin.math.*

class BiomechanicalEngineTest {
    private val l = JointType.LEFT_KNEE
    private val r = JointType.RIGHT_KNEE
    private val method = MeasurementMethod.IMAGE_2D
    private val conv = AngleConvention.KNEE_FLEXION_FROM_EXTENSION
    private val conventions = mapOf(l to conv, r to conv)
    private fun near(a: Double?, b: Double) { check(a != null && abs(a-b)<1e-6) { "$a != $b" } }
    private fun frame(t: Long, left: Double?, right: Double?, breaks: Set<JointType> = emptySet()): ProcessedJointFrame {
        val ms = listOf(l to left, r to right).map { (j,a) -> JointMeasurement(j,t,method,conv,if(a==null) MeasurementStatus.UNAVAILABLE else MeasurementStatus.VALID,a) }
        return ProcessedJointFrame(BiomechanicalFrameResult(t,method,conventions.keys,ms),breaks)
    }
    private fun symmetry() = SymmetryAnalyzer(method, conventions)
    private fun sample(s: SymmetryAnalyzer, v: AngularVelocityCalculator, f: ProcessedJointFrame) = s.process(f,v.process(f)!!)!!.pairs.getValue(BilateralJoint.KNEE)
    @Test fun equalAndDifferentAngles() { val s=symmetry(); val v=AngularVelocityCalculator(method,conventions); near(sample(s,v,frame(0,20.0,20.0)).angleDifferenceDegrees,0.0); near(sample(s,v,frame(100,20.0,35.0)).angleDifferenceDegrees,15.0) }
    @Test fun absentSideDoesNotProduceZero() { val s=symmetry(); val v=AngularVelocityCalculator(method,conventions); val p=sample(s,v,frame(0,20.0,null)); check(p.angleDifferenceDegrees==null); check(p.summary.pairedAngleSamples==0L) }
    @Test fun pairedRomExcludesUnpairedExtremes() { val s=symmetry(); val v=AngularVelocityCalculator(method,conventions); check(sample(s,v,frame(0,20.0,25.0)).summary.romDifferenceDegrees==null); sample(s,v,frame(100,100.0,null)); val p=sample(s,v,frame(200,50.0,45.0)); near(p.summary.leftRomDegrees,30.0); near(p.summary.rightRomDegrees,20.0); near(p.summary.romDifferenceDegrees,10.0); check(p.summary.pairedAngleSamples==2L) }
    @Test fun pairedRatesKeepSignAndMagnitudeDistinct() { val s=symmetry(); val v=AngularVelocityCalculator(method,conventions); sample(s,v,frame(0,20.0,40.0)); val p=sample(s,v,frame(100,30.0,30.0)); near(p.signedVelocityDifferenceDegreesPerSecond,200.0); near(p.speedDifferenceDegreesPerSecond,0.0) }
    @Test fun intervalMismatchIsNotCompared() { val s=symmetry(); val f=frame(200,30.0,30.0); val samples=mapOf(l to JointAngularVelocity(l,method,conv,200,VelocityStatus.VALID,0,100.0),r to JointAngularVelocity(r,method,conv,200,VelocityStatus.VALID,100,100.0)); val p=s.process(f,AngularVelocityUpdate(200,samples,emptyMap()))!!.pairs.getValue(BilateralJoint.KNEE); check(p.speedDifferenceDegreesPerSecond==null); check(p.summary.pairedDurationMs==0L) }
    @Test fun lossDoesNotBridgeVelocity() { val s=symmetry(); val v=AngularVelocityCalculator(method,conventions); sample(s,v,frame(0,20.0,20.0)); sample(s,v,frame(100,30.0,null)); val p=sample(s,v,frame(200,40.0,40.0,setOf(r))); check(p.speedDifferenceDegreesPerSecond==null); check(p.summary.pairedIntervals==0L); check(sample(s,v,frame(300,50.0,50.0)).summary.pairedIntervals==1L) }
    @Test fun weightedSpeedAndActiveDuration() { val s=symmetry(); val v=AngularVelocityCalculator(method,conventions); sample(s,v,frame(0,10.0,10.0)); sample(s,v,frame(100,30.0,10.0)); val p=sample(s,v,frame(400,60.0,40.0)); near(p.summary.leftMeanSpeedDegreesPerSecond,125.0); near(p.summary.rightMeanSpeedDegreesPerSecond,75.0); check(p.summary.pairedDurationMs==400L); check(p.summary.leftActiveDurationMs==400L); check(p.summary.rightActiveDurationMs==300L) }
    @Test fun timestampMismatchRejected() { val s=symmetry(); check(runCatching { s.process(frame(0,20.0,20.0),AngularVelocityUpdate(1,emptyMap(),emptyMap())) }.isFailure) }
    @Test fun duplicateAndReset() { val s=symmetry(); val v=AngularVelocityCalculator(method,conventions); val f=frame(0,20.0,20.0); val u=v.process(f)!!; s.process(f,u); check(s.process(f,u)==null); check(s.summaries().getValue(BilateralJoint.KNEE).pairedAngleSamples==1L); s.reset(); check(s.summaries().getValue(BilateralJoint.KNEE).pairedAngleSamples==0L) }
    @Test fun onlyConfiguredPairsAreCompared() { check(SymmetryAnalyzer(method,mapOf(l to conv)).summaries().isEmpty()); check(SymmetryAnalyzer(method,mapOf(l to conv,r to AngleConvention.SEGMENT_ANGLE)).summaries().isEmpty()) }
    private val mappings=listOf(JointLandmarkMapping(l,"lh","lk","la",conv),JointLandmarkMapping(r,"rh","rk","ra",conv))
    private fun engine() = BiomechanicalEngine(mappings, method, ExercisePhasePresets.squat(), CoordinateFilterConfig(timeConstantMs=1.0))
    private fun observations(angle: Double): Map<String,CoordinateObservation> {
        val a=angle*PI/180; val result=mutableMapOf<String,CoordinateObservation>()
        for ((prefix,x) in listOf("l" to .3,"r" to .65)) { result[prefix+"h"]=CoordinateObservation(AnglePoint(x,.3),MeasurementStatus.VALID); result[prefix+"k"]=CoordinateObservation(AnglePoint(x,.5),MeasurementStatus.VALID); result[prefix+"a"]=CoordinateObservation(AnglePoint(x+.2*sin(a),.5+.2*cos(a)),MeasurementStatus.VALID) }; return result
    }
    @Test fun engineComposesAllOutputs() { val e=engine(); val a=e.process(0,observations(10.0),1000,1000)!!; val b=e.process(100,observations(20.0),1000,1000)!!; near(b.processed.frame.measurementFor(l)!!.angleDegrees,20.0); check(b.movements.keys==conventions.keys); check(b.phase.timestampMs==100L); check(b.repetition.completedRepetitions==0); near(b.rom.sessionRanges.getValue(l).observedRomDegrees,10.0); near(b.velocity.samples.getValue(l).degreesPerSecond,100.0); near(b.symmetry.pairs.getValue(BilateralJoint.KNEE).angleDifferenceDegrees,0.0); check(a.velocity.samples.getValue(l).degreesPerSecond==null) }
    @Test fun engineCountsCompleteCycleAndRom() { val e=engine(); var t=0L; var last: BiomechanicalEngineResult?=null; var completions=0; for(a in listOf(10,10,10,10,10,25,45,65,75,85,90,90,90,90,75,55,35,10,10,10,10,10,10)) { last=e.process(t,observations(a.toDouble()),1000,1000)!!; t+=100; if(last.repetition.newRepetition!=null){completions++; check(last.rom.completedRange!=null)} }; check(completions==1); check(last!!.repetition.completedRepetitions==1) }
    @Test fun engineLossAndDuplicateAreDistinct() { val e=engine(); e.process(0,observations(10.0),1000,1000); check(e.process(0,observations(30.0),1000,1000)==null); val lost=e.process(100,emptyMap(),1000,1000)!!; check(lost.processed.frame.quality==FrameMeasurementQuality.UNAVAILABLE); check(lost.phase.interruption!=null); val recovered=e.process(200,observations(30.0),1000,1000)!!; check(recovered.velocity.samples.getValue(l).degreesPerSecond==null); check(recovered.repetition.completedRepetitions==0) }
    @Test fun engineResetClearsEveryComponent() { val e=engine(); e.process(100,observations(10.0),1000,1000); e.process(200,observations(20.0),1000,1000); e.reset(); val r=e.process(0,observations(40.0),1000,1000)!!; check(r.rom.sessionRanges.getValue(l).validSamples==1L); check(r.velocity.sessionSummaries.getValue(l).validIntervals==0L); check(r.symmetry.pairs.getValue(BilateralJoint.KNEE).summary.pairedAngleSamples==1L); check(r.repetition.completedRepetitions==0) }
    @Test fun engineRejectsMissingRequiredMapping() { check(runCatching { BiomechanicalEngine(mappings.take(1),method,ExercisePhasePresets.squat()) }.isFailure) }
}
