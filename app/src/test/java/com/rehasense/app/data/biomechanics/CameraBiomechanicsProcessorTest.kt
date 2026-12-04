package com.rehasense.app.data.biomechanics

import com.rehasense.app.data.camera.LatestResultDispatcher
import com.rehasense.app.domain.pose.*
import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.processing.CoordinateFilterConfig
import com.rehasense.app.presentation.biomechanics.LiveBiomechanicsSnapshot
import com.rehasense.app.presentation.biomechanics.RealtimeBiomechanicsSession
import org.junit.Test
import java.util.ArrayDeque
import kotlin.math.*

class CameraBiomechanicsProcessorTest {
    private fun point(body: BodyLandmark, x: Float = .5f, y: Float = .5f,
                      visibility: Float? = .9f, presence: Float? = .9f) =
        PoseLandmark(body, NormalizedPosition(x,y,.4f), WorldPosition(1f,2f,3f), visibility,presence)
    private fun pose(time: Long, angle: Int = 10): PoseFrame {
        val a = angle * PI / 180
        val points = mutableListOf<PoseLandmark>()
        for ((side,x) in listOf(0 to .25, 1 to .65)) {
            for ((id,xy) in listOf(11 to (x to .1), 23 to (x to .3), 25 to (x to .5),
                27 to (x+.15*sin(a) to .5+.15*cos(a)), 31 to (x+.15*sin(a)+.05 to .5+.15*cos(a)))) {
                points.add(point(BodyLandmark.fromId(id+side)!!,xy.first.toFloat(),xy.second.toFloat()))
            }
        }
        return PoseFrame(time,1000,1000,points)
    }
    private fun worker() = CameraBiomechanicsProcessor(session = RealtimeBiomechanicsSession(
        filterConfig = CoordinateFilterConfig(timeConstantMs = 1.0)))
    private val knee = JointType.LEFT_KNEE
    @Test fun sharedPolicyClassifiesAllLandmarksWithoutChangingLowerBodyScope() {
        val policy = PoseQualityPolicy()
        val shoulder = point(BodyLandmark.LEFT_SHOULDER)
        check(policy.classify(shoulder) == PoseLandmarkQuality.USABLE)
        check(policy.classify(null) == PoseLandmarkQuality.MISSING)
        check(policy.classify(shoulder.copy(presence=null)) == PoseLandmarkQuality.UNKNOWN_CONFIDENCE)
        check(policy.classify(shoulder.copy(visibility=.1f)) == PoseLandmarkQuality.LOW_CONFIDENCE)
        check(policy.classify(shoulder.copy(normalized=NormalizedPosition(-.1f,.5f,null))) == PoseLandmarkQuality.OUTSIDE_IMAGE)
        check(policy.evaluate(PoseFrame(0,100,100,listOf(shoulder))).usableCount == 0)
    }
    @Test fun customThresholdsAreReusedForAuxiliaryLandmarks() {
        val adapter = Stage3PoseInputAdapter(PoseQualityPolicy(minVisibility=.95f))
        val input = adapter.adapt(pose(10))
        check(input.observations.getValue(11).status == MeasurementStatus.LOW_CONFIDENCE)
        check(input.observations.getValue(31).point == null)
    }
    @Test fun realPoseAdapterRetainsAnatomicalIdsDimensionsAndDropsDepth() {
        val f = PoseFrame(22,640,480,listOf(point(BodyLandmark.LEFT_KNEE,.2f,.7f)))
        val input = Stage3PoseInputAdapter().adapt(f)
        check(input.timestampMs == 22L && input.imageWidth == 640 && input.imageHeight == 480)
        val p = input.observations.getValue(25).point!!
        check(abs(p.x-.2)<1e-6 && abs(p.y-.7)<1e-6 && p.z==null)
        check(26 !in input.observations)
    }
    @Test fun unknownAndOutsideNeverBecomeValid() {
        val f = PoseFrame(0,100,100,listOf(point(BodyLandmark.LEFT_SHOULDER,presence=null),
            point(BodyLandmark.RIGHT_FOOT_INDEX,x=1.1f)))
        val input = Stage3PoseInputAdapter().adapt(f)
        check(input.observations.getValue(11).status==MeasurementStatus.UNKNOWN_CONFIDENCE)
        check(input.observations.getValue(32).status==MeasurementStatus.INVALID_COORDINATES)
        check(input.observations.values.all { it.point==null })
    }
    @Test fun emptyPoseIsLossButSkippedFrameDoesNotUpdate() {
        val w=worker(); val a=w.process(pose(0))!!
        check(a.snapshot.joints.size==6 && abs(a.snapshot.joints.getValue(knee).angleDegrees!!-10)<1e-3)
        check(w.process(null)==null && w.process(pose(0))==null)
        val b=w.process(PoseFrame(100,1000,1000,emptyList()))!!
        check(b.snapshot.quality==FrameMeasurementQuality.UNAVAILABLE)
        check(b.snapshot.joints.values.all { it.angleDegrees==null })
        val c=w.process(pose(200))!!
        check(c.snapshot.joints.getValue(knee).velocityDegreesPerSecond==null)
        w.close()
    }
    @Test fun lowConfidenceShoulderInvalidatesHipNotKnee() {
        val p=pose(0); val f=PoseFrame(0,1000,1000,p.landmarks.map {
            if(it.body==BodyLandmark.LEFT_SHOULDER) it.copy(visibility=.1f) else it })
        val w=worker(); val u=w.process(f)!!
        check(u.snapshot.joints.getValue(JointType.LEFT_HIP).status==MeasurementStatus.LOW_CONFIDENCE)
        check(u.snapshot.joints.getValue(knee).status==MeasurementStatus.VALID); w.close()
    }
    @Test fun countSurvivesConflatedUiDelivery() {
        val w=worker(); val queue=ArrayDeque<Runnable>(); val delivered=mutableListOf<LiveBiomechanicsSnapshot>()
        val dispatcher=LatestResultDispatcher<LiveBiomechanicsSnapshot>({ queue.add(it) }, { delivered.add(it) })
        var events=0; var time=0L
        for(a in listOf(10,10,10,10,10,25,45,65,75,85,90,90,90,90,75,55,35,10,10,10,10,10,10)) {
            val u=w.process(pose(time,a))!!
            if(u.result.repetition.newRepetition!=null) events++
            dispatcher.submit(u.snapshot); time+=100
        }
        check(events==1 && queue.size==1 && delivered.isEmpty())
        queue.remove().run()
        check(delivered.single().completedRepetitions==1)
        dispatcher.close(); w.close()
    }
    @Test fun defaultProductionConfigCompletesSlowSyntheticCycle() {
        val w=CameraBiomechanicsProcessor()
        var t=0L; var events=0; var last: LiveBiomechanicsSnapshot?=null
        val angles = List(7) { 10 } + listOf(20,30,40,50,60,70,80,90) +
            List(8) { 90 } + listOf(80,70,60,50,40,30,20,10) + List(10) { 10 }
        for(a in angles) {
            val u=w.process(pose(t,a))!!
            if(u.result.repetition.newRepetition!=null) events++
            last=u.snapshot; t+=100
        }
        check(events==1 && last!!.completedRepetitions==1)
        w.close()
    }
    @Test fun closedWorkerRejectsLateFramesAndNewWorkerStartsClean() {
        val w=worker(); w.process(pose(100)); w.close(); w.close()
        check(w.process(pose(200))==null)
        val next=worker(); val u=next.process(pose(0))!!
        check(u.snapshot.completedRepetitions==0 && u.result.rom.sessionRanges.getValue(knee).validSamples==1L)
        next.close()
    }
    @Test fun accessFromAnotherThreadIsRejected() {
        val w=worker(); var rejected=false
        val t=Thread { rejected=runCatching { w.process(pose(0)) }.isFailure }
        t.start(); t.join(); check(rejected); w.close()
    }
}
