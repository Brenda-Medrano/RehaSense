package com.rehasense.app.domain.biomechanics.processing

import com.rehasense.app.domain.biomechanics.geometry.AnglePoint
import com.rehasense.app.domain.biomechanics.model.MeasurementMethod
import com.rehasense.app.domain.biomechanics.model.MeasurementStatus
import kotlin.math.expm1

/** Source quality policy classifies confidence. Unknown is fail-closed. */
data class CoordinateObservation(val point: AnglePoint?, val status: MeasurementStatus = MeasurementStatus.UNKNOWN_CONFIDENCE)

/** Provisional engineering parameters, not clinical cutoffs. */
data class CoordinateFilterConfig(
    val timeConstantMs: Double = 100.0,
    val maxGapMs: Long = 400L,
    val maxImageDiagonalsPerSecond: Double = 3.0,
    val maxWorldMetersPerSecond: Double = 5.0
) {
    init {
        require(timeConstantMs.isFinite() && timeConstantMs > 0.0)
        require(maxGapMs > 0L)
        require(maxImageDiagonalsPerSecond.isFinite() && maxImageDiagonalsPerSecond > 0.0)
        require(maxWorldMetersPerSecond.isFinite() && maxWorldMetersPerSecond > 0.0)
    }
}

data class FilteredCoordinate(val point: AnglePoint?, val status: MeasurementStatus) {
    init { require((point != null) == (status == MeasurementStatus.VALID)) }
}

data class FilteredCoordinateFrame<K>(val timestampMs: Long, val method: MeasurementMethod,
    val points: Map<K, FilteredCoordinate>, val discontinuities: Set<K>)

/** Session-scoped, single-consumer filter. K is the source's anatomical identifier.
 * IMAGE_2D input: normalized x/y only; output: image pixels. WORLD input/output: estimated meters.
 * Null means rejected timestamp, not a lost pose. Do not call for skipped inference.
 */
class CoordinateFrameFilter<K>(keys: Set<K>, private val method: MeasurementMethod,
    private val config: CoordinateFilterConfig = CoordinateFilterConfig()) {
    private val keys = keys.toSet()
    init { require(this.keys.isNotEmpty()) }
    private data class History(val raw: AnglePoint, val filtered: AnglePoint, val time: Long, val interrupted: Boolean = false)
    private val history = mutableMapOf<K, History>()
    private var lastTimestamp: Long? = null
    private var dimensions: Pair<Int, Int>? = null

    fun reset() { history.clear(); lastTimestamp = null; dimensions = null }

    fun process(timestampMs: Long, observations: Map<K, CoordinateObservation>,
        imageWidth: Int? = null, imageHeight: Int? = null): FilteredCoordinateFrame<K>? {
        val previousTime = lastTimestamp
        if (timestampMs < 0 || (previousTime != null && timestampMs <= previousTime)) return null
        lastTimestamp = timestampMs
        val size = if (method == MeasurementMethod.IMAGE_2D && imageWidth != null && imageHeight != null && imageWidth > 0 && imageHeight > 0)
            imageWidth to imageHeight else null
        val changedSize = method == MeasurementMethod.IMAGE_2D && dimensions != size
        if (changedSize || (previousTime != null && timestampMs - previousTime > config.maxGapMs)) history.clear()
        dimensions = size
        val breaks = mutableSetOf<K>()
        val results = keys.associateWith { key ->
            val observed = observations[key]
            val status = when {
                observations.isEmpty() -> MeasurementStatus.TRACKING_LOST
                observed == null -> MeasurementStatus.MISSING_LANDMARK
                observed.status != MeasurementStatus.VALID -> observed.status
                observed.point == null -> MeasurementStatus.MISSING_LANDMARK
                else -> MeasurementStatus.VALID
            }
            val raw = if (status == MeasurementStatus.VALID) convert(observed!!.point!!, size) else null
            val old = history[key]
            when {
                status != MeasurementStatus.VALID || raw == null -> {
                    history.remove(key); breaks.add(key)
                    FilteredCoordinate(null, if (status == MeasurementStatus.VALID) MeasurementStatus.INVALID_COORDINATES else status)
                }
                old == null || timestampMs - old.time > config.maxGapMs -> {
                    breaks.add(key); history[key] = History(raw, raw, timestampMs)
                    FilteredCoordinate(raw, MeasurementStatus.VALID)
                }
                excessiveJump(old.raw, raw, timestampMs - old.time, size) -> {
                    // Rejected outliers do not move the accepted raw anchor.
                    history[key] = old.copy(interrupted = true); breaks.add(key)
                    FilteredCoordinate(null, MeasurementStatus.INVALID_COORDINATES)
                }
                else -> {
                    val filtered = if (old.interrupted) { breaks.add(key); raw }
                        else smooth(old.filtered, raw, timestampMs - old.time)
                    if (!finite(filtered)) {
                        history.remove(key); breaks.add(key); FilteredCoordinate(null, MeasurementStatus.INVALID_COORDINATES)
                    } else {
                        history[key] = History(raw, filtered, timestampMs)
                        FilteredCoordinate(filtered, MeasurementStatus.VALID)
                    }
                }
            }
        }
        return FilteredCoordinateFrame(timestampMs, method, results.toMap(), breaks.toSet())
    }

    private fun finite(p: AnglePoint) = p.x.isFinite() && p.y.isFinite() && (p.z == null || p.z.isFinite())
    private fun convert(p: AnglePoint, size: Pair<Int, Int>?): AnglePoint? {
        if (!finite(p)) return null
        return when (method) {
            MeasurementMethod.IMAGE_2D -> if (size != null && p.z == null && p.x in 0.0..1.0 && p.y in 0.0..1.0)
                AnglePoint(p.x * size.first, p.y * size.second) else null
            MeasurementMethod.WORLD_3D_ESTIMATE -> if (p.z != null) p else null
        }
    }
    private fun excessiveJump(a: AnglePoint, b: AnglePoint, elapsedMs: Long, size: Pair<Int, Int>?): Boolean {
        val distance = Math.hypot(Math.hypot(b.x - a.x, b.y - a.y), (b.z ?: 0.0) - (a.z ?: 0.0))
        val speed = when (method) {
            MeasurementMethod.IMAGE_2D -> distance / Math.hypot(size!!.first.toDouble(), size.second.toDouble()) / (elapsedMs / 1000.0)
            MeasurementMethod.WORLD_3D_ESTIMATE -> distance / (elapsedMs / 1000.0)
        }
        val limit = when (method) {
            MeasurementMethod.IMAGE_2D -> config.maxImageDiagonalsPerSecond
            MeasurementMethod.WORLD_3D_ESTIMATE -> config.maxWorldMetersPerSecond
        }
        return !speed.isFinite() || speed > limit
    }
    private fun smooth(old: AnglePoint, raw: AnglePoint, elapsedMs: Long): AnglePoint {
        val alpha = -expm1(-elapsedMs / config.timeConstantMs)
        fun mix(a: Double, b: Double) = (1.0 - alpha) * a + alpha * b
        return AnglePoint(mix(old.x, raw.x), mix(old.y, raw.y), if (raw.z == null) null else mix(old.z!!, raw.z))
    }
}
