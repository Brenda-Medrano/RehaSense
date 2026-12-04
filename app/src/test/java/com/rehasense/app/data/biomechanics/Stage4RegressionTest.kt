package com.rehasense.app.data.biomechanics

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.session.AnalysisStoragePolicy
import com.rehasense.app.domain.biomechanics.session.toStorageFields
import com.rehasense.app.domain.pose.*
import org.junit.Test
import kotlin.math.*

/** Synthetic image-space geometry. No physical movement or device timing is inferred. */
class Stage4RegressionTest {
    private val cycle = List(7) { 10 } + (20..90 step 10).toList() + List(8) { 90 } +
        (80 downTo 10 step 10).toList() + List(10) { 10 }
    private fun pose(t: Long, a: Int = 10, width: Int = 1000, height: Int = 1000): PoseFrame {
        val rad = Math.toRadians(a.toDouble())
        val points = mutableListOf<PoseLandmark>()
        val scale = min(width, height).toDouble()
        for ((side, x) in listOf(0 to .25, 1 to .65)) {
            for ((id, xy) in listOf(11 to (x to .1), 23 to (x to .3), 25 to (x to .5),
                27 to (x + .15*sin(rad) to .5 + .15*cos(rad)),
                31 to (x + .15*sin(rad) + .05 to .5 + .15*cos(rad)))) {
                points += PoseLandmark(BodyLandmark.fromId(id+side)!!,
                    NormalizedPosition((xy.first*scale/width).toFloat(), (xy.second*scale/height).toFloat(), null),
                    null, .95f, .95f)
            }
        }
        return PoseFrame(t,width,height,points)
    }
    private fun empty(t: Long) = PoseFrame(t,1000,1000,emptyList())

    @Test fun multipleCyclesAtIrregularCaptureIntervalsKeepExactCount() {
        val worker = CameraBiomechanicsProcessor(); var t = 0L; var events = 0
        repeat(4) {
            cycle.forEachIndexed { i, a ->
                val update = worker.process(pose(t,a))!!
                if (update.result.repetition.newRepetition != null) events++
                t += listOf(90L,100L,110L)[i%3]
            }
        }
        val result = worker.finishSummary()!!
        check(events == 4 && result.completedRepetitions == 4)
        check(result.acceptedFrames == cycle.size*4L)
        check(AnalysisStoragePolicy.validPayload(result.toStorageFields(), result.analysisId))
    }

    @Test fun imageAspectRatioAndUniformScaleDoNotChangeGeometry() {
        val sizes = listOf(1000 to 1000, 1920 to 1080, 480 to 640)
        val angles = sizes.map { (w,h) ->
            val worker = CameraBiomechanicsProcessor()
            val result = worker.process(pose(0,60,w,h))!!.snapshot.joints.mapValues { it.value.angleDegrees!! }
            worker.close(); result
        }
        check(abs(angles.first().getValue(JointType.LEFT_KNEE)-60.0)<.001)
        check(angles.all { a -> a.all { (j,v) -> abs(v-angles.first().getValue(j))<.001 } })
    }

    @Test fun trackingLossAndResolutionChangeBreakVelocityContinuity() {
        val worker = CameraBiomechanicsProcessor()
        worker.process(pose(0)); worker.process(pose(100,20))
        val lost = worker.process(empty(200))!!
        check(lost.snapshot.quality == FrameMeasurementQuality.UNAVAILABLE)
        check(lost.snapshot.joints.values.all { it.angleDegrees == null && it.velocityDegreesPerSecond == null })
        val recovered = worker.process(pose(300,25))!!
        check(recovered.snapshot.joints.values.all { it.velocityDegreesPerSecond == null })
        val resized = worker.process(pose(400,30,1920,1080))!!
        check(resized.snapshot.joints.values.all { it.velocityDegreesPerSecond == null })
        check(worker.finishSummary()!!.completedRepetitions == 0)
    }

    @Test fun firstInvalidLandmarkStatusIsPreservedInAnatomicalOrder() {
        val worker = CameraBiomechanicsProcessor(); val f = pose(0)
        val landmarks = f.landmarks.map {
            when(it.body) {
                BodyLandmark.LEFT_HIP -> it.copy(presence = null)
                BodyLandmark.LEFT_KNEE -> it.copy(visibility = .1f)
                else -> it
            }
        }
        val result = worker.process(PoseFrame(0,1000,1000,landmarks))!!
        check(result.snapshot.joints.getValue(JointType.LEFT_KNEE).status == MeasurementStatus.UNKNOWN_CONFIDENCE)
        check(result.snapshot.joints.getValue(JointType.LEFT_ANKLE).status == MeasurementStatus.LOW_CONFIDENCE)
        check(result.snapshot.joints.getValue(JointType.RIGHT_KNEE).status == MeasurementStatus.VALID)
        worker.close()
    }

    @Test fun incompleteCycleInterruptedByLossNeverCounts() {
        val worker = CameraBiomechanicsProcessor(); var t = 0L
        (List(7){10} + listOf(20,30,40,50,60,70,80)).forEach { worker.process(pose(t,it)); t+=100 }
        worker.process(empty(t)); t+=100
        (listOf(80,70,60,50,40,30,20,10)+List(12){10}).forEach { worker.process(pose(t,it)); t+=100 }
        check(worker.finishSummary()!!.completedRepetitions == 0)
    }

    @Test fun prolongedSyntheticInputRemainsConsistentAndPersistable() {
        val worker = CameraBiomechanicsProcessor()
        val count = 3600
        val start = System.nanoTime()
        repeat(count) { i ->
            val t = i*100L
            val update = worker.process(if(i%101==100) empty(t) else pose(t))!!
            check(update.snapshot.completedRepetitions==0)
        }
        val elapsed = (System.nanoTime()-start)/1e6
        val s = worker.finishSummary()!!
        check(s.acceptedFrames==count.toLong() && s.unavailableFrames==35L && s.validFrames==3565L)
        check(s.observedDurationMs==359900L && s.completedRepetitions==0)
        check(AnalysisStoragePolicy.validPayload(s.toStorageFields(),s.analysisId))
        println("S4 synthetic stress: $count frames; elapsed JVM ms=$elapsed (informational, not device benchmark)")
    }
}
