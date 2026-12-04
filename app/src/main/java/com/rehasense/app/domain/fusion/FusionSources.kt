package com.rehasense.app.domain.fusion

import com.rehasense.app.domain.biomechanics.model.BiomechanicalFrameResult
import com.rehasense.app.domain.wearable.WearableSample
import java.util.UUID

/** Runtime-only policy for host-side freshness, not capture alignment or clinical accuracy. */
data class SourceFreshnessPolicy(val visionMaxAgeMs: Long = 1_000, val imuMaxAgeMs: Long = 500) {
    init { require(visionMaxAgeMs > 0 && imuMaxAgeMs > 0) }
}

class CameraSourceToken internal constructor(internal val id: String)
class ImuSourceToken internal constructor(internal val deviceId: String, internal val connectionId: String)

/** A bounded, read-only view. Missing/stale/invalid IMU data never becomes a synthetic sample.
 * Host ingress times are NOT capture times and cannot establish synchronization.
 */
data class FusionSourceSnapshot(
    val requestedMode: SessionMode,
    val vision: VisionFusionObservation?,
    val imu: ImuFusionObservation?,
    val quality: FusionQuality,
    val visionIngressElapsedMs: Long?,
    val imuConnected: Boolean
)

/** One instance per future rehabilitation session. Camera worker and BLE main thread may both
 * submit; short synchronized operations make snapshots atomic. No Android, I/O, UI or BLE
 * dependency. The latest source snapshot remains independent of bounded temporal history.
 * This class never starts or stops the existing camera, BLE client or repetition engine.
 */
class FusionSources(
    private val requestedMode: SessionMode,
    private val freshness: SourceFreshnessPolicy = SourceFreshnessPolicy(),
    preprocessing: ImuPreprocessingPolicy = ImuPreprocessingPolicy()
) {
    val imuRequested: Boolean get() = requestedMode.imuRequested

    private var sealed = false
    private var endedImuSubscriptions = 0L
    private var cameraToken: CameraSourceToken? = null
    private var vision: VisionFusionObservation? = null
    private var visionIngress: Long? = null
    private var imuToken: ImuSourceToken? = null
    private var imuNode: Int? = null
    private var imu: ImuFusionObservation? = null
    private var imuEventTime: Long? = null
    private var imuState = ImuDataQuality.DISCONNECTED
    private val temporal = TemporalSynchronizer()
    private val signals = ImuSignalPreprocessor(preprocessing)

    @Synchronized fun beginCamera(): CameraSourceToken {
        check(!sealed) { "Session sources are closed" }
        return CameraSourceToken(UUID.randomUUID().toString()).also {
            cameraToken = it; vision = null; visionIngress = null
        }
    }

    @Synchronized fun endCamera(token: CameraSourceToken) {
        if (cameraToken !== token) return
        cameraToken = null; vision = null; visionIngress = null
    }

    /** Null/skipped inference is not a new observation. Empty tracking results are real frames. */
    @Synchronized fun acceptVision(token: CameraSourceToken, frame: BiomechanicalFrameResult, ingressElapsedMs: Long): Boolean {
        if (cameraToken !== token || ingressElapsedMs < 0 ||
            visionIngress?.let { ingressElapsedMs < it } == true ||
            vision?.let { frame.timestampMs <= it.frame.timestampMs } == true) return false
        vision = VisionFusionObservation(frame, token.id)
        visionIngress = ingressElapsedMs
        return true
    }

    /** Called only after the real GATT subscription succeeds. No token in camera-only mode. */
    @Synchronized fun beginImu(deviceId: String): ImuSourceToken? {
        if (sealed || !requestedMode.imuRequested || deviceId.isBlank()) return null
        return ImuSourceToken(deviceId, UUID.randomUUID().toString()).also {
            imuToken = it; imuNode = null; imu = null; imuEventTime = null
            imuState = ImuDataQuality.WAITING_FOR_DATA
            temporal.clear(); signals.clear()
        }
    }

    @Synchronized fun endImu(token: ImuSourceToken) {
        if (imuToken !== token) return
        endedImuSubscriptions++
        imuToken = null; imuNode = null; imu = null; imuEventTime = null
        imuState = ImuDataQuality.DISCONNECTED
        temporal.clear(); signals.clear()
    }

    /** GATT has already decoded the V1 packet and applied its sequence/gap policy. The source
     * boundary additionally checks model invariants, node identity and host ingress order.
     */
    @Synchronized fun acceptImu(token: ImuSourceToken, sample: WearableSample, arrivalElapsedMs: Long): Boolean {
        if (imuToken !== token || arrivalElapsedMs < 0 || imuEventTime?.let { arrivalElapsedMs < it } == true) return false
        // A replay of the latest usable packet must not extend freshness or reset history.
        val previous = imu?.sample
        if (previous != null && previous.node == sample.node &&
            previous.sequence == sample.sequence && previous.timestampMs == sample.timestampMs) return false
        val observation = try {
            ImuFusionObservation(sample, ImuStreamIdentity(token.deviceId, token.connectionId, imuNode ?: sample.node), arrivalElapsedMs)
        } catch (_: IllegalArgumentException) {
            markImuInvalid(token, arrivalElapsedMs)
            return false
        }
        if (!ImuWireRange.accepts(sample)) {
            markImuInvalid(token, arrivalElapsedMs)
            return false
        }
        imuNode = sample.node
        imuEventTime = arrivalElapsedMs
        imuState = if (sample.calibrated) ImuDataQuality.VALID else ImuDataQuality.UNCALIBRATED
        // Uncalibrated packets cannot enter the usable observation path.
        imu = observation.takeIf { sample.calibrated }
        if (sample.calibrated) {
            temporal.record(observation)
            signals.record(observation)
        } else {
            temporal.clear(); signals.clear()
        }
        return true
    }

    /** Count ended accepted subscriptions, not physical disconnections inferred from packets. */
    @Synchronized internal fun endedSubscriptionCount(): Long = endedImuSubscriptions

    /** Final session boundary: late callbacks and new GATT subscriptions cannot revive it.
     * Normal final cleanup does not count as an interruption. The owner still closes Android resources.
     */
    @Synchronized internal fun seal() {
        sealed = true
        cameraToken = null; vision = null; visionIngress = null
        imuToken = null; imuNode = null; imu = null; imuEventTime = null
        imuState = ImuDataQuality.DISCONNECTED
        temporal.clear(); signals.clear()
    }

    /** A malformed packet is not a zero-valued reading. A subsequent good packet recovers. */
    @Synchronized fun markImuInvalid(token: ImuSourceToken, arrivalElapsedMs: Long) {
        if (imuToken !== token || arrivalElapsedMs < 0 || imuEventTime?.let { arrivalElapsedMs < it } == true) return
        imu = null; imuEventTime = arrivalElapsedMs; imuState = ImuDataQuality.INVALID
        temporal.clear(); signals.clear()
    }

    /** Evaluate capture-time association only with verified per-stream evidence.
     * A failed association never changes the source snapshot or the repetition engine.
     */
    @Synchronized fun temporalSnapshot(nowElapsedMs: Long, evidence: TemporalSyncEvidence? = null): TemporalFusionSnapshot =
        temporal.evaluate(snapshot(nowElapsedMs), nowElapsedMs, freshness, evidence)

    /** Atomic lookup of features for the exact raw sample matched by P04. No substitution
     * with the newest reading and no use of stale/disconnected data. */
    @Synchronized fun preprocessedSnapshot(nowElapsedMs: Long, evidence: TemporalSyncEvidence? = null): PreprocessedFusionSnapshot {
        val timed = temporalSnapshot(nowElapsedMs, evidence)
        return PreprocessedFusionSnapshot(timed, signals.find(timed.sources.imu), signals.find(timed.match?.observation))
    }

    /** Evaluate the original visual results and optional segment features atomically.
     * No default timing evidence or placement is manufactured. This never updates repetitions.
     */
    @Synchronized fun analysisSnapshot(
        nowElapsedMs: Long,
        evidence: TemporalSyncEvidence? = null,
        placement: ImuPlacementSelection? = null
    ): MotionFusionResult = SensorFusionEngine.evaluate(preprocessedSnapshot(nowElapsedMs, evidence), placement)

    /** Both ages are evaluated on Android elapsed time supplied by the caller, never by
     * comparing the raw camera timestamp with the ESP32's uint32 clock.
     */
    @Synchronized fun snapshot(nowElapsedMs: Long): FusionSourceSnapshot {
        require(nowElapsedMs >= 0)
        val vTime = visionIngress
        val vQuality = when {
            vision == null || vTime == null -> VisionDataQuality.INSUFFICIENT
            nowElapsedMs < vTime -> VisionDataQuality.INVALID
            nowElapsedMs - vTime >= freshness.visionMaxAgeMs -> VisionDataQuality.STALE
            else -> checkNotNull(vision).captureQuality
        }
        val iTime = imuEventTime
        val iQuality = when {
            !requestedMode.imuRequested -> ImuDataQuality.NOT_REQUESTED
            imuToken == null -> ImuDataQuality.DISCONNECTED
            iTime == null -> ImuDataQuality.WAITING_FOR_DATA
            nowElapsedMs < iTime -> ImuDataQuality.INVALID
            nowElapsedMs - iTime >= freshness.imuMaxAgeMs -> ImuDataQuality.STALE
            else -> imuState
        }
        val currentVision = vision.takeUnless { vQuality == VisionDataQuality.STALE || vQuality == VisionDataQuality.INVALID }
        return FusionSourceSnapshot(requestedMode, currentVision,
            imu.takeIf { iQuality == ImuDataQuality.VALID },
            FusionQuality(vQuality, iQuality, if (!requestedMode.imuRequested || imuToken == null)
                TemporalAlignment.NOT_APPLICABLE else TemporalAlignment.NOT_EVALUATED),
            vTime.takeIf { currentVision != null }, imuToken != null)
    }
}
