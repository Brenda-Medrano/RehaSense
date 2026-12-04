package com.rehasense.app.domain.biomechanics.processing

import com.rehasense.app.domain.biomechanics.geometry.AnglePoint
import com.rehasense.app.domain.biomechanics.model.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp

class CoordinateProcessingTest {
    private val config = CoordinateFilterConfig(100.0, 400, 10.0, 10.0)
    private fun obs(x: Double, y: Double = 0.5, z: Double? = null, status: MeasurementStatus = MeasurementStatus.VALID) = CoordinateObservation(AnglePoint(x,y,z),status)
    private fun filter(c: CoordinateFilterConfig = config, m: MeasurementMethod = MeasurementMethod.IMAGE_2D) = CoordinateFrameFilter(setOf("a","b"),m,c)
    private fun frame(f: CoordinateFrameFilter<String>, t: Long, a: CoordinateObservation? = obs(0.2), b: CoordinateObservation? = obs(0.8), w: Int = 100, h: Int = 100) = f.process(t,listOfNotNull(a?.let { "a" to it },b?.let { "b" to it }).toMap(),w,h)
    private fun x(r: FilteredCoordinateFrame<String>?) = r!!.points.getValue("a").point!!.x
    private fun status(r: FilteredCoordinateFrame<String>?, key: String = "a") = r!!.points.getValue(key).status
    private fun near(a: Double,b: Double) { check(abs(a-b)<1e-8) { "$a != $b" } }
    @Test fun stableCoordinates() { val f=filter(); near(x(frame(f,0)),20.0); near(x(frame(f,100)),20.0) }
    @Test fun variableTimeSmoothing() { val f=filter(); frame(f,0); near(x(frame(f,100,obs(0.4))),20+20*(1-exp(-1.0))); val g=filter(); frame(g,0); near(x(frame(g,200,obs(0.4))),20+20*(1-exp(-2.0))) }
    @Test fun noiseAttenuation() { val f=filter(); frame(f,0,obs(0.5)); for(i in 1..8) check(abs(x(frame(f,i*50L,obs(if(i%2==0) 0.4 else 0.6)))-50)<10) }
    @Test fun sustainedMovement() { val f=filter(); frame(f,0); var previous=20.0; for(i in 1..10) { val current=x(frame(f,i*100L,obs(0.2+i*0.05))); check(current>previous); previous=current }; check(previous>65) }
    @Test fun rectangularImageUsesPixels() { val r=frame(filter(),0,obs(0.5,0.5),w=1280,h=720)!!; near(x(r),640.0); near(r.points.getValue("a").point!!.y,360.0) }
    @Test fun invalidCoordinates() { for(p in listOf(obs(-0.1),obs(1.1),obs(Double.NaN),obs(0.2,Double.POSITIVE_INFINITY),obs(0.2,z=0.1))) { val r=frame(filter(),0,p)!!; check(status(r)==MeasurementStatus.INVALID_COORDINATES && r.points.getValue("a").point==null) } }
    @Test fun invalidDimensions() { check(status(frame(filter(),0,w=0))==MeasurementStatus.INVALID_COORDINATES) }
    @Test fun qualityIsNeverPromoted() { for(s in MeasurementStatus.values().filter { it!=MeasurementStatus.VALID }) { val r=frame(filter(),0,obs(0.2,status=s))!!; check(status(r)==s && r.points.getValue("a").point==null) }; check(status(frame(filter(),0,CoordinateObservation(AnglePoint(0.2,0.5))))==MeasurementStatus.UNKNOWN_CONFIDENCE) }
    @Test fun missingPointIsLocal() { val r=frame(filter(),0,a=null); check(status(r)==MeasurementStatus.MISSING_LANDMARK && status(r,"b")==MeasurementStatus.VALID) }
    @Test fun emptyDetectionMeansTrackingLost() { val r=frame(filter(),0,a=null,b=null)!!; check(r.points.values.all { it.status==MeasurementStatus.TRACKING_LOST }) }
    @Test fun invalidTimesDoNotMutateState() { val f=filter(); frame(f,100); check(frame(f,100,obs(0.9))==null); check(frame(f,99)==null); check(frame(f,-1)==null); near(x(frame(f,200,obs(0.4))),20+20*(1-exp(-1.0))) }
    @Test fun lostPointReseeds() { val f=filter(); frame(f,0); frame(f,100,a=null); val r=frame(f,200,obs(0.6))!!; near(x(r),60.0); check("a" in r.discontinuities) }
    @Test fun longGapResets() { val f=filter(); frame(f,0); val r=frame(f,401,obs(0.9))!!; near(x(r),90.0); check(r.discontinuities==setOf("a","b")) }
    @Test fun jumpDoesNotPoisonAnchor() { val f=filter(config.copy(maxImageDiagonalsPerSecond=1.0)); frame(f,0); val bad=frame(f,100,obs(0.95))!!; check(status(bad)==MeasurementStatus.INVALID_COORDINATES && "a" in bad.discontinuities); check(status(frame(f,200,obs(0.95)))==MeasurementStatus.INVALID_COORDINATES); val r=frame(f,300,obs(0.25))!!; near(x(r),25.0); check("a" in r.discontinuities) }
    @Test fun recoversAfterJumpGap() { val f=filter(config.copy(maxImageDiagonalsPerSecond=1.0)); frame(f,0); frame(f,100,obs(0.95)); val r=frame(f,401,obs(0.95))!!; near(x(r),95.0); check("a" in r.discontinuities) }
    @Test fun dimensionsChangeResets() { val f=filter(); frame(f,0); val r=frame(f,100,w=200,h=300)!!; near(x(r),40.0); check(r.discontinuities.size==2) }
    @Test fun resetBetweenSessions() { val f=filter(); frame(f,1000); f.reset(); near(x(frame(f,0,obs(0.8))),80.0) }
    @Test fun worldCoordinatesRequireDepth() { val r=frame(filter(m=MeasurementMethod.WORLD_3D_ESTIMATE),0,obs(-0.2,0.5,0.7),obs(0.1))!!; near(x(r),-0.2); near(r.points.getValue("a").point!!.z!!,0.7); check(status(r,"b")==MeasurementStatus.INVALID_COORDINATES) }
    @Test fun worldJumpUsesMetersPerSecond() { val f=filter(config.copy(maxWorldMetersPerSecond=1.0),MeasurementMethod.WORLD_3D_ESTIMATE); frame(f,0,obs(0.0,0.0,0.0)); check(status(frame(f,100,obs(0.0,0.0,1.0)))==MeasurementStatus.INVALID_COORDINATES) }
    @Test fun rejectsBadConfig() { check(runCatching { config.copy(timeConstantMs=0.0) }.isFailure); check(runCatching { config.copy(maxGapMs=0) }.isFailure); check(runCatching { config.copy(maxImageDiagonalsPerSecond=Double.NaN) }.isFailure) }
    private fun processor() = JointCoordinateProcessor(listOf(JointLandmarkMapping(JointType.LEFT_KNEE,"a","b","c",AngleConvention.KNEE_FLEXION_FROM_EXTENSION),JointLandmarkMapping(JointType.RIGHT_KNEE,"d","e","f",AngleConvention.KNEE_FLEXION_FROM_EXTENSION)),MeasurementMethod.IMAGE_2D,config)
    @Test fun actualCalculatorProducesPartialFrame() { val p=processor(); val r=p.process(100,mapOf("a" to obs(0.5,0.1),"b" to obs(0.5,0.5),"c" to obs(0.9,0.5)),100,100)!!; check(r.frame.quality==FrameMeasurementQuality.PARTIAL); near(r.frame.measurementFor(JointType.LEFT_KNEE)!!.angleDegrees!!,90.0); check(r.frame.measurementFor(JointType.RIGHT_KNEE)!!.status==MeasurementStatus.MISSING_LANDMARK); check(p.process(100,emptyMap(),100,100)==null) }
    @Test fun onlyAffectedJointBreaksContinuity() { val p=processor(); val all=mapOf("a" to obs(0.2,0.1),"b" to obs(0.2,0.5),"c" to obs(0.2,0.9),"d" to obs(0.8,0.1),"e" to obs(0.8,0.5),"f" to obs(0.8,0.9)); p.process(0,all,100,100); check(p.process(100,all-"a",100,100)!!.discontinuities==setOf(JointType.LEFT_KNEE)); check(p.process(200,all,100,100)!!.discontinuities==setOf(JointType.LEFT_KNEE)) }
}
