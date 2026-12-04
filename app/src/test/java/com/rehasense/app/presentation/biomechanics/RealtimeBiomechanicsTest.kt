package com.rehasense.app.presentation.biomechanics

import com.rehasense.app.data.biomechanics.*
import com.rehasense.app.domain.biomechanics.geometry.AnglePoint
import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.processing.CoordinateFilterConfig
import org.junit.Test
import kotlin.math.*

class RealtimeBiomechanicsTest {
    private data class Point(val id: Int, val x: Double, val y: Double, val status: MeasurementStatus)
    private data class Frame(val time: Long, val points: List<Point>)
    private val adapter = PoseInputAdapter<Frame, Point>(
        timestampMs = { it.time }, imageWidth = { 1000 }, imageHeight = { 1000 },
        landmarks = { it.points }, landmarkId = { it.id },
        normalizedPoint = { AnglePoint(it.x, it.y) }, quality = { it.status }
    )
    private fun frame(t: Long, angle: Double = 10.0): Frame {
        val a = angle * PI / 180
        val points = mutableListOf<Point>()
        for ((side, x) in listOf(0 to .25, 1 to .65)) {
            for ((id, p) in listOf(11 to (x to .1), 23 to (x to .3), 25 to (x to .5),
                27 to (x + .15*sin(a) to .5 + .15*cos(a)), 31 to (x + .15*sin(a)+.05 to .5+.15*cos(a)))) {
                points.add(Point(id+side,p.first,p.second,MeasurementStatus.VALID))
            }
        }
        return Frame(t, points)
    }
    private fun session() = RealtimeBiomechanicsSession(filterConfig = CoordinateFilterConfig(timeConstantMs = 1.0))
    private val knee = JointType.LEFT_KNEE
    @Test fun adapterKeepsCoordinatesAndTimestamp() { val a = adapter.adapt(frame(7)); check(a.timestampMs == 7L && a.imageWidth == 1000 && a.observations.getValue(23).point == AnglePoint(.25,.3)) }
    @Test fun unknownConfidenceNeverPromoted() { val f=frame(0); val p=f.points.first { it.id==25 }; val a=adapter.adapt(f.copy(points=f.points.map { if(it.id==25) p.copy(status=MeasurementStatus.UNKNOWN_CONFIDENCE) else it })); check(a.observations.getValue(25).status==MeasurementStatus.UNKNOWN_CONFIDENCE); check(a.observations.getValue(25).point==null) }
    @Test fun duplicateAnatomicalIdsRejected() { val f=frame(0); check(runCatching { adapter.adapt(f.copy(points=f.points+f.points.first())) }.isFailure) }
    @Test fun noPoseStaysEmpty() { check(adapter.adapt(Frame(10,emptyList())).observations.isEmpty()) }
    @Test fun snapshotUsesRealEngineAndAllSixJoints() { val s=session(); val token=s.start(); val u=s.submit(token,adapter.adapt(frame(0)))!!; check(u.snapshot.joints.size==6); check(abs(u.snapshot.joints.getValue(knee).angleDegrees!!-10)<1e-6); check(u.snapshot.completedRepetitions==0); check(u.snapshot.joints.getValue(knee).velocityDegreesPerSecond==null) }
    @Test fun duplicateAndSkippedInputDoNotPublish() { val s=session(); val token=s.start(); s.submit(token,adapter.adapt(frame(0))); check(s.submit(token,null)==null); check(s.submit(token,adapter.adapt(frame(0,50.0)))==null); check(s.latest(token)!!.timestampMs==0L) }
    @Test fun realLossClearsCurrentAnglesAndVelocity() { val s=session(); val token=s.start(); s.submit(token,adapter.adapt(frame(0))); val u=s.submit(token,adapter.adapt(Frame(100,emptyList())))!!; check(u.snapshot.quality==FrameMeasurementQuality.UNAVAILABLE); check(u.snapshot.joints.values.all { it.angleDegrees==null && it.velocityDegreesPerSecond==null }); val r=s.submit(token,adapter.adapt(frame(200,30.0)))!!; check(r.snapshot.joints.getValue(knee).velocityDegreesPerSecond==null) }
    @Test fun stoppedTokenCannotEnterNewSession() { val s=session(); val a=s.start(); s.submit(a,adapter.adapt(frame(100))); check(s.finish(a)!!.processed.frame.timestampMs==100L); val b=s.start(); check(s.submit(a,adapter.adapt(frame(200)))==null); check(s.finish(a)==null); check(s.latest(b)==null); val u=s.submit(b,adapter.adapt(frame(0)))!!; check(u.result.rom.sessionRanges.getValue(knee).validSamples==1L) }
    @Test fun startWhileActiveRejected() { val s=session(); s.start(); check(runCatching { s.start() }.isFailure) }
    @Test fun completeCycleEmitsRawEventBeforeUiReduction() { val s=session(); val token=s.start(); var events=0; var t=0L; for(a in listOf(10,10,10,10,10,25,45,65,75,85,90,90,90,90,75,55,35,10,10,10,10,10,10)) { val u=s.submit(token,adapter.adapt(frame(t,a.toDouble())))!!; if(u.result.repetition.newRepetition!=null) { events++; check(u.result.rom.completedRange!=null) }; t+=100 }; check(events==1); check(s.latest(token)!!.completedRepetitions==1) }
    @Test fun unavailableIsNotDisplayedAsZero() { val s=session(); val token=s.start(); val u=s.submit(token,adapter.adapt(Frame(0,emptyList())))!!; check(u.snapshot.joints.values.all { it.angleDegrees==null && it.romDegrees==null }); check(u.snapshot.bilateral.values.all { it.angleDifferenceDegrees==null }) }
    @Test fun sessionTokenIsNotInterchangeableBetweenOwners() { val s=session(); val other=session(); val a=s.start(); val b=other.start(); check(s.submit(b,adapter.adapt(frame(0)))==null); check(other.submit(a,adapter.adapt(frame(0)))==null) }
}
