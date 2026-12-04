package com.rehasense.app.domain.biomechanics.metrics

import com.rehasense.app.domain.biomechanics.model.*
import com.rehasense.app.domain.biomechanics.processing.ProcessedJointFrame
import kotlin.math.abs

/** Anatomical sides, independent of preview mirroring. */
enum class BilateralJoint(val left: JointType, val right: JointType) {
    HIP(JointType.LEFT_HIP, JointType.RIGHT_HIP),
    KNEE(JointType.LEFT_KNEE, JointType.RIGHT_KNEE),
    ANKLE(JointType.LEFT_ANKLE, JointType.RIGHT_ANKLE)
}

/** Observed differences, not a diagnosis of functional asymmetry. */
data class BilateralSummary(
    val pair: BilateralJoint,
    val method: MeasurementMethod,
    val convention: AngleConvention,
    val pairedAngleSamples: Long,
    val unpairedAngleSamples: Long,
    val leftRomDegrees: Double?,
    val rightRomDegrees: Double?,
    val pairedIntervals: Long,
    val pairedDurationMs: Long,
    val leftMeanSpeedDegreesPerSecond: Double?,
    val rightMeanSpeedDegreesPerSecond: Double?,
    val leftActiveDurationMs: Long?,
    val rightActiveDurationMs: Long?
) {
    val romDifferenceDegrees: Double? get() = leftRomDegrees?.let { l -> rightRomDegrees?.let { abs(l-it) } }
    val meanSpeedDifferenceDegreesPerSecond: Double? get() = leftMeanSpeedDegreesPerSecond?.let { l -> rightMeanSpeedDegreesPerSecond?.let { abs(l-it) } }
    val activeDurationDifferenceMs: Long? get() = leftActiveDurationMs?.let { l -> rightActiveDurationMs?.let { abs(l-it) } }
}

data class BilateralMeasurement(
    val pair: BilateralJoint,
    val angleDifferenceDegrees: Double?,
    val signedVelocityDifferenceDegreesPerSecond: Double?,
    val speedDifferenceDegreesPerSecond: Double?,
    val summary: BilateralSummary
)

data class SymmetryUpdate(val timestampMs: Long, val pairs: Map<BilateralJoint, BilateralMeasurement>)

/** Paired ROM uses only simultaneous valid angles; velocity uses exactly matched intervals.
 * Single sequential consumer. Active duration is a descriptive speed-threshold estimate.
 */
class SymmetryAnalyzer(private val method: MeasurementMethod, conventions: Map<JointType, AngleConvention>,
    private val activeRateDegreesPerSecond: Double = 5.0) {
    private val conventions = conventions.toMap()
    init {
        require(this.conventions.all { (joint, convention) -> convention.supports(joint) })
        require(activeRateDegreesPerSecond.isFinite() && activeRateDegreesPerSecond > 0)
    }
    private val pairs = BilateralJoint.values().filter { pair ->
        this.conventions[pair.left] != null && this.conventions[pair.left] == this.conventions[pair.right]
    }
    private class Accumulator {
        var paired = 0L; var unpaired = 0L
        var lMin = Double.POSITIVE_INFINITY; var lMax = Double.NEGATIVE_INFINITY
        var rMin = Double.POSITIVE_INFINITY; var rMax = Double.NEGATIVE_INFINITY
        var intervals = 0L; var duration = 0L
        var lTravel = 0.0; var rTravel = 0.0
        var lActive = 0L; var rActive = 0L
        var lastIntervalEnd: Long? = null
        fun angles(l: Double, r: Double) {
            paired++; lMin=minOf(lMin,l); lMax=maxOf(lMax,l); rMin=minOf(rMin,r); rMax=maxOf(rMax,r)
        }
    }
    private var stats = pairs.associateWith { Accumulator() }
    private var lastTime: Long? = null
    fun reset() { stats = pairs.associateWith { Accumulator() }; lastTime = null }
    private fun summary(pair: BilateralJoint, a: Accumulator) = BilateralSummary(pair,method,conventions.getValue(pair.left),a.paired,a.unpaired,
        if(a.paired>=2) a.lMax-a.lMin else null, if(a.paired>=2) a.rMax-a.rMin else null,
        a.intervals,a.duration,if(a.duration>0) a.lTravel/(a.duration/1000.0) else null,
        if(a.duration>0) a.rTravel/(a.duration/1000.0) else null,
        if(a.intervals>0) a.lActive else null, if(a.intervals>0) a.rActive else null)
    fun summaries(): Map<BilateralJoint,BilateralSummary> = stats.mapValues { (p,a) -> summary(p,a) }

    fun process(input: ProcessedJointFrame, velocity: AngularVelocityUpdate): SymmetryUpdate? {
        val frame = input.frame
        val time = frame.timestampMs
        if (lastTime?.let { time <= it } == true) return null
        require(frame.method == method && velocity.timestampMs == time)
        require(frame.measurements.all { m -> conventions[m.joint]?.let { it==m.convention } ?: true })
        require(velocity.samples.all { (joint,v) -> v.joint==joint && v.method==method && v.timestampMs==time &&
            (conventions[joint]?.let { it==v.convention } ?: true) })
        lastTime=time
        return SymmetryUpdate(time,stats.mapValues { (p,a) ->
            val l=frame.measurementFor(p.left)?.takeIf { it.isValid }?.angleDegrees
            val r=frame.measurementFor(p.right)?.takeIf { it.isValid }?.angleDegrees
            val lv=velocity.samples[p.left]; val rv=velocity.samples[p.right]
            // P09 outliers are not used as paired angle observations.
            val angleDiff=if(l!=null && r!=null && lv?.status!=VelocityStatus.OUTLIER && rv?.status!=VelocityStatus.OUTLIER) {
                a.angles(l,r); abs(l-r)
            } else { a.unpaired++; null }
            var signed: Double?=null; var speed: Double?=null
            if(angleDiff!=null && p.left !in input.discontinuities && p.right !in input.discontinuities &&
                lv?.status==VelocityStatus.VALID && rv?.status==VelocityStatus.VALID && lv.fromTimestampMs==rv.fromTimestampMs &&
                (a.lastIntervalEnd?.let { lv.fromTimestampMs!! >= it } ?: true)) {
                val dt=lv.intervalMs!!; val x=lv.degreesPerSecond!!; val y=rv.degreesPerSecond!!
                signed=abs(x-y); speed=abs(abs(x)-abs(y))
                a.intervals++; a.duration+=dt; a.lastIntervalEnd=time
                a.lTravel+=abs(x)*(dt/1000.0); a.rTravel+=abs(y)*(dt/1000.0)
                if(abs(x)>activeRateDegreesPerSecond) a.lActive+=dt
                if(abs(y)>activeRateDegreesPerSecond) a.rActive+=dt
            }
            BilateralMeasurement(p,angleDiff,signed,speed,summary(p,a))
        })
    }
}
