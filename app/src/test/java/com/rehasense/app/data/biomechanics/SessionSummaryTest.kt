package com.rehasense.app.data.biomechanics

import com.rehasense.app.domain.pose.*
import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.metrics.BilateralJoint
import com.rehasense.app.domain.biomechanics.session.toStorageFields
import org.junit.Test
import kotlin.math.*

class SessionSummaryTest {
    private fun pose(time: Long, angle: Int = 10): PoseFrame {
        val a = angle * PI / 180
        val points = mutableListOf<PoseLandmark>()
        for ((side,x) in listOf(0 to .25, 1 to .65)) {
            for ((id,xy) in listOf(11 to (x to .1), 23 to (x to .3), 25 to (x to .5),
                27 to (x+.15*sin(a) to .5+.15*cos(a)), 31 to (x+.15*sin(a)+.05 to .5+.15*cos(a)))) {
                points.add(PoseLandmark(BodyLandmark.fromId(id+side)!!,
                    NormalizedPosition(xy.first.toFloat(),xy.second.toFloat(),null),null,.9f,.9f))
            }
        }
        return PoseFrame(time,1000,1000,points)
    }
    private fun empty(time: Long) = PoseFrame(time,1000,1000,emptyList())
    @Test fun noAcceptedFramesCannotProduceSummary() {
        val p=CameraBiomechanicsProcessor(); check(p.finishSummary()==null)
    }
    @Test fun onlyMissingFramesCannotProduceSummary() {
        val p=CameraBiomechanicsProcessor(); p.process(empty(10)); p.process(empty(110)); check(p.finishSummary()==null)
    }
    @Test fun oneValidFrameDoesNotInventRomOrSpeed() {
        val p=CameraBiomechanicsProcessor(); p.process(pose(100)); val s=p.finishSummary()!!
        check(s.observedDurationMs==0L && s.completedRepetitions==0 && s.acceptedFrames==1L)
        check(s.ranges.getValue(JointType.LEFT_KNEE).observedRomDegrees==null)
        check(s.velocities.getValue(JointType.LEFT_KNEE).meanAbsoluteDegreesPerSecond==null)
    }
    @Test fun skippedDuplicateAndOldFramesDoNotChangeCoverage() {
        val p=CameraBiomechanicsProcessor(); p.process(pose(100)); p.process(null)
        p.process(pose(100)); p.process(pose(50)); p.process(empty(200)); p.process(pose(300))
        val s=p.finishSummary()!!
        check(s.acceptedFrames==3L && s.validFrames==2L && s.unavailableFrames==1L && s.partialFrames==0L)
        check(s.observedDurationMs==200L && s.velocities.getValue(JointType.LEFT_KNEE).validIntervals==0L)
    }
    @Test fun finalSummaryIncludesEarlierCompletedCycleEvenWhenLastFrameHasNoPose() {
        val p=CameraBiomechanicsProcessor(); var t=0L
        val angles=List(7){10}+listOf(20,30,40,50,60,70,80,90)+List(8){90}+
            listOf(80,70,60,50,40,30,20,10)+List(10){10}
        angles.forEach { p.process(pose(t,it)); t+=100 }
        p.process(empty(t))
        val s=p.finishSummary()!!
        check(s.completedRepetitions==1 && s.acceptedFrames==angles.size.toLong()+1 && s.unavailableFrames==1L)
        check(s.ranges.getValue(JointType.LEFT_KNEE).observedRomDegrees!!>60)
        check(s.velocities.getValue(JointType.LEFT_KNEE).validIntervals>0)
        check(s.bilateral.getValue(BilateralJoint.KNEE).pairedAngleSamples>1)
    }
    @Test fun finishIsOneShotAndNewSessionHasDifferentId() {
        val p=CameraBiomechanicsProcessor(); p.process(pose(0)); val first=p.finishSummary()!!
        check(p.finishSummary()==null && p.process(pose(100))==null); p.close()
        val q=CameraBiomechanicsProcessor(); q.process(pose(0)); val second=q.finishSummary()!!
        check(first.analysisId!=second.analysisId && second.completedRepetitions==0)
    }
    @Test fun storageFieldsAreExplicitAndDoNotContainCoordinatesOrCaptureTimestamps() {
        val p=CameraBiomechanicsProcessor(); p.process(pose(42000)); val s=p.finishSummary()!!; val fields=s.toStorageFields()
        check(fields.keys==setOf("schemaVersion","analysisId","exerciseId","method","observedDurationMs","acceptedFrames","validFrames","partialFrames","unavailableFrames","completedRepetitions","joints","bilateral"))
        check(fields["analysisId"]==s.analysisId && fields["exerciseId"]=="squat_demo")
        val joints=fields["joints"] as Map<*,*>; check(joints.size==6)
        val knee=joints["LEFT_KNEE"] as Map<*,*>
        check(knee["romDegrees"]==null && knee["meanSpeedDegreesPerSecond"]==null)
        check(knee.keys==setOf("convention","minimumDegrees","maximumDegrees","romDegrees","validSamples","invalidSamples","discontinuitySamples","validIntervals","coveredDurationMs","meanSpeedDegreesPerSecond","peakSpeedDegreesPerSecond"))
        check(!fields.toString().contains("42000"))
    }
    @Test fun partialFramesAreCountedSeparately() {
        val p=CameraBiomechanicsProcessor(); val f=pose(0)
        p.process(PoseFrame(0,1000,1000,f.landmarks.filter { it.body!=BodyLandmark.LEFT_SHOULDER }))
        val s=p.finishSummary()!!; check(s.partialFrames==1L && s.validFrames==0L)
        check(s.ranges.getValue(JointType.LEFT_HIP).validSamples==0L)
    }
    @Test fun productionSummaryPassesVersionedStoragePolicy() {
        val p=CameraBiomechanicsProcessor(); var t=0L
        val angles=List(7){10}+listOf(20,30,40,50,60,70,80,90)+List(8){90}+
            listOf(80,70,60,50,40,30,20,10)+List(10){10}
        angles.forEach { p.process(pose(t,it)); t+=100 }
        p.process(empty(t))
        val s=p.finishSummary()!!
        check(s.completedRepetitions==1)
        check(com.rehasense.app.domain.biomechanics.session.AnalysisStoragePolicy.validPayload(s.toStorageFields(),s.analysisId))
    }
    @Test fun partialAndSingleSampleSummaryPassesVersionedStoragePolicy() {
        val p=CameraBiomechanicsProcessor(); val f=pose(0)
        p.process(PoseFrame(0,1000,1000,f.landmarks.filter { it.body!=BodyLandmark.LEFT_SHOULDER }))
        val s=p.finishSummary()!!
        check(com.rehasense.app.domain.biomechanics.session.AnalysisStoragePolicy.validPayload(s.toStorageFields(),s.analysisId))
    }
}
