package com.rehasense.app.domain.biomechanics.session

import com.rehasense.app.domain.programs.RehabProgram
import com.rehasense.app.domain.sessions.RehabSessionPolicy
import kotlin.math.abs

/** Schemas v1 and v2 accept only the current 2D demonstration preset; not clinical evidence. */
object AnalysisStoragePolicy {
    const val EXERCISE_ID = "squat_demo"
    const val MAX_DURATION_MS = 10_800_000L
    const val MAX_FRAMES = 200_000L
    private val uuid = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
    private val rootKeys = setOf("schemaVersion","analysisId","exerciseId","method","observedDurationMs",
        "acceptedFrames","validFrames","partialFrames","unavailableFrames","completedRepetitions","joints","bilateral")
    private val jointKeys = setOf("convention","minimumDegrees","maximumDegrees","romDegrees","validSamples",
        "invalidSamples","discontinuitySamples","validIntervals","coveredDurationMs","meanSpeedDegreesPerSecond","peakSpeedDegreesPerSecond")
    private val pairKeys = setOf("convention","pairedAngleSamples","unpairedAngleSamples","leftRomDegrees","rightRomDegrees",
        "romDifferenceDegrees","pairedIntervals","pairedDurationMs","meanSpeedDifferenceDegreesPerSecond","activeDurationDifferenceMs")
    private val joints = setOf("LEFT_HIP","RIGHT_HIP","LEFT_KNEE","RIGHT_KNEE","LEFT_ANKLE","RIGHT_ANKLE")
    private val pairs = setOf("HIP","KNEE","ANKLE")
    fun eligible(program: RehabProgram, uid: String, exerciseId: String): Boolean =
        uid == program.patientUid && RehabSessionPolicy.validId(uid) && RehabSessionPolicy.validId(program.id) &&
            exerciseId == EXERCISE_ID && exerciseId in program.exerciseIds
    private fun integer(value: Any?): Long? = when(value) {
        is Long -> value; is Int -> value.toLong(); else -> null
    }
    private fun count(value: Any?, max: Long): Long? = integer(value)?.takeIf { it in 0..max }
    private fun number(value: Any?, max: Double): Double? = (value as? Number)?.toDouble()?.takeIf { it.isFinite() && it in 0.0..max }
    private fun equalAngle(a: Double, b: Double) = abs(a-b) <= 0.000001
    private fun convention(knee: Boolean) = if(knee) "KNEE_FLEXION_FROM_EXTENSION" else "SEGMENT_ANGLE"

    fun validPayload(data: Map<*, *>, id: String): Boolean {
        val version = integer(data["schemaVersion"])
        if ((version != 1L && version != 2L) ||
            data.keys != (if (version == 2L) rootKeys + "fusion" else rootKeys) ||
            !uuid.matches(id) || data["analysisId"] != id ||
            data["exerciseId"] != EXERCISE_ID || data["method"] != "IMAGE_2D") return false
        val duration = count(data["observedDurationMs"], MAX_DURATION_MS) ?: return false
        val total = count(data["acceptedFrames"], MAX_FRAMES)?.takeIf { it > 0 } ?: return false
        val valid = count(data["validFrames"], total) ?: return false
        val partial = count(data["partialFrames"], total) ?: return false
        val missing = count(data["unavailableFrames"], total) ?: return false
        if(valid+partial == 0L || valid+partial+missing != total || count(data["completedRepetitions"],total)==null) return false
        if (version == 2L && !StoredFusionSummary.valid(data["fusion"], total)) return false
        val j = data["joints"] as? Map<*, *> ?: return false
        val b = data["bilateral"] as? Map<*, *> ?: return false
        return j.keys == joints && b.keys == pairs &&
            joints.all { validJoint(j[it] as? Map<*, *>, it.endsWith("KNEE"),total,duration) } &&
            pairs.all { validPair(b[it] as? Map<*, *>, it=="KNEE",total,duration) }
    }
    private fun validJoint(j: Map<*, *>?, knee: Boolean, total: Long, duration: Long): Boolean {
        if(j==null || j.keys!=jointKeys || j["convention"]!=convention(knee)) return false
        val valid=count(j["validSamples"],total) ?: return false
        val invalid=count(j["invalidSamples"],total) ?: return false
        val intervals=count(j["validIntervals"],valid) ?: return false
        val covered=count(j["coveredDurationMs"],duration) ?: return false
        if(valid+invalid!=total || count(j["discontinuitySamples"],total)==null || (intervals==0L)!=(covered==0L)) return false
        val min=j["minimumDegrees"]; val max=j["maximumDegrees"]; val rom=j["romDegrees"]
        if(valid==0L) { if(min!=null || max!=null) return false }
        else {
            val lo=number(min,180.0) ?: return false; val hi=number(max,180.0) ?: return false
            if(lo>hi || (valid==1L && lo!=hi)) return false
            if(valid>=2 && !equalAngle(number(rom,180.0) ?: return false,hi-lo)) return false
        }
        if(valid<2 && rom!=null) return false
        val mean=j["meanSpeedDegreesPerSecond"]; val peak=j["peakSpeedDegreesPerSecond"]
        if(intervals==0L) return mean==null && peak==null
        val m=number(mean,720.000001) ?: return false; val p=number(peak,720.000001) ?: return false
        return m<=p+0.000001
    }
    private fun validPair(b: Map<*, *>?, knee: Boolean,total: Long,duration: Long): Boolean {
        if(b==null || b.keys!=pairKeys || b["convention"]!=convention(knee)) return false
        val paired=count(b["pairedAngleSamples"],total) ?: return false
        val unpaired=count(b["unpairedAngleSamples"],total) ?: return false
        val intervals=count(b["pairedIntervals"],paired) ?: return false
        val covered=count(b["pairedDurationMs"],duration) ?: return false
        if(paired+unpaired!=total || (intervals==0L)!=(covered==0L)) return false
        val left=b["leftRomDegrees"]; val right=b["rightRomDegrees"]; val diff=b["romDifferenceDegrees"]
        if(paired<2) { if(left!=null || right!=null || diff!=null) return false }
        else {
            val l=number(left,180.0) ?: return false; val r=number(right,180.0) ?: return false
            if(!equalAngle(number(diff,180.0) ?: return false,abs(l-r))) return false
        }
        val speed=b["meanSpeedDifferenceDegreesPerSecond"]; val active=b["activeDurationDifferenceMs"]
        return if(intervals==0L) speed==null && active==null
            else number(speed,720.000001)!=null && count(active,covered)!=null
    }
    /** Firestore integers return as Long even if the client sent Int. All numbers here are bounded. */
    fun samePayload(a: Any?, b: Any?): Boolean = when {
        a is Map<*, *> && b is Map<*, *> -> a.keys==b.keys && a.keys.all { samePayload(a[it],b[it]) }
        a is Number && b is Number -> a.toDouble()==b.toDouble()
        else -> a==b
    }
}
