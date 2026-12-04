package com.rehasense.app.data.camera

import android.content.Context
import android.os.SystemClock
import androidx.camera.view.transform.OutputTransform
import com.rehasense.app.data.pose.MediaPipePoseDetector
import com.rehasense.app.data.biomechanics.CameraBiomechanicsProcessor
import com.rehasense.app.presentation.biomechanics.LiveBiomechanicsSnapshot
import com.rehasense.app.domain.pose.PoseFrame
import com.rehasense.app.domain.fusion.CameraSourceToken
import com.rehasense.app.domain.fusion.FusionSources
import com.rehasense.app.domain.fusion.FusionSessionCoordinator
import com.rehasense.app.domain.biomechanics.session.BiomechanicalSessionSummary
import com.rehasense.app.domain.repository.PoseDetectionRepository
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.UseCaseGroup
import androidx.camera.view.TransformExperimental
import androidx.camera.view.transform.ImageProxyTransformFactory
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** One controller per visible session. Start/close must run on the main thread. */
@androidx.annotation.OptIn(markerClass = [TransformExperimental::class])
class CameraXController(
    private val context: Context,
    private val owner: LifecycleOwner,
    private val view: PreviewView,
    private val onFrame: (CameraFrame) -> Unit,
    private val onStatus: (String) -> Unit,
    private val onError: (String) -> Unit = {},
    private val onPose: (PoseFrame) -> Unit = {},
    private val onPreviewPose: (PreviewPoseFrame?) -> Unit = {},
    private val onPerformance: (InferencePerformance) -> Unit = {},
    private val mode: VisionCaptureMode = VisionCaptureMode.STANDARD,
    private val onBiomechanics: (LiveBiomechanicsSnapshot?) -> Unit = {},
    fusionSources: FusionSources? = null,
    private val fusionSession: FusionSessionCoordinator? = null
) : AutoCloseable, PoseDetectionRepository {
    init { require(fusionSession == null || fusionSources == null || fusionSources === fusionSession.sources) }
    private val fusionSources = fusionSession?.sources ?: fusionSources
    private val session = PoseSessionRepository()
    private val executor = Executors.newSingleThreadExecutor()
    private val main = ContextCompat.getMainExecutor(context)
    private val closed = AtomicBoolean(false)
    private data class PendingPose(
        val pose: PoseFrame,
        val metadata: CameraFrame,
        val source: OutputTransform,
        val performance: InferencePerformance,
        val biomechanics: LiveBiomechanicsSnapshot?
    )
    private val performanceTracker = InferencePerformanceTracker()
    private val delivery = LatestResultDispatcher<PendingPose>(main) { result ->
        if (!closed.get() && PoseResultFreshness.isFresh(
                result.performance.completedAtNs, SystemClock.elapsedRealtimeNanos())) {
            val target = view.outputTransform
            val mapped = if (target == null) null else runCatching {
                PosePreviewMapper.map(result.pose, result.metadata, result.source,
                    target, view.width, view.height)
            }.getOrNull()
            onPose(result.pose)
            onPreviewPose(mapped)
            onPerformance(result.performance)
            onBiomechanics(result.biomechanics)
            session.publish(result.pose)
        }
    }
    private var provider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null
    private var cameraState: LiveData<CameraState>? = null
    private var observer: Observer<CameraState>? = null
    private var started = false
    @Volatile private var fusionToken: CameraSourceToken? = null
    // Only accessed on the single analysis executor.
    private var detector: MediaPipePoseDetector? = null
    private var biomechanics: CameraBiomechanicsProcessor? = null

    override fun observe(onFrame: (PoseFrame) -> Unit, onError: (Throwable) -> Unit): AutoCloseable =
        session.observe(onFrame, onError)

    private fun fail(message: String) {
        if (closed.get()) return
        try { session.fail(IllegalStateException(message)) }
        finally {
            try { onError(message) } finally { close() }
        }
    }

    fun start(front: Boolean) {
        check(!started && !closed.get())
        started = true
        fusionToken = fusionSession?.beginCamera() ?: fusionSources?.beginCamera()
        onStatus("Abriendo cámara…")
        val future = try { ProcessCameraProvider.getInstance(context) } catch (error: Exception) {
            fail("No se pudo inicializar la cámara.")
            return
        }
        future.addListener({
            if (!closed.get()) {
                try {
                    val p = future.get()
                    provider = p
                    val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                    if (!p.hasCamera(selector)) {
                        fail("La cámara seleccionada no está disponible.")
                    } else {
                        val rotation = view.display?.rotation ?: android.view.Surface.ROTATION_0
                        val pv = Preview.Builder().setTargetRotation(rotation).build()
                        val an = ImageAnalysis.Builder()
                            .setTargetRotation(rotation)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                                ResolutionStrategy(Size(mode.width, mode.height), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
                            ).build()).build()
                        preview = pv
                        analysis = an
                        val transformFactory = ImageProxyTransformFactory().apply {
                            setUsingCropRect(false)
                            setUsingRotationDegrees(false)
                        }
                        var lastReport = -1L
                        an.setAnalyzer(executor, CameraFrameAnalyzer({ frame ->
                            if (lastReport < 0 || frame.timestampNs - lastReport >= 250_000_000L) {
                                lastReport = frame.timestampNs
                                main.execute { if (!closed.get()) onFrame(frame) }
                            }
                        }, {
                            main.execute { fail("Error al procesar el fotograma con MediaPipe.") }
                        }, onImage = { image ->
                            if (!closed.get()) {
                                val engine = detector ?: MediaPipePoseDetector(context, mode.minIntervalMs).also { detector = it }
                                val start = SystemClock.elapsedRealtimeNanos()
                                val pose = engine.detect(image)
                                // Every actual inference (including empty poses) enters the motor
                                // before latest-only UI delivery. Null means intentionally skipped.
                                val snapshot = if (pose == null || closed.get()) null else {
                                    val processor = biomechanics ?: CameraBiomechanicsProcessor().also { biomechanics = it }
                                    processor.process(pose)?.also { update ->
                                        // Every accepted frame, before UI latest-only delivery.
                                        fusionToken?.let { token ->
                                            if (fusionSession != null) {
                                                fusionSession.recordFrame(token, update.result.processed.frame,
                                                    update.result.repetition.completedRepetitions, start / 1_000_000L,
                                                    SystemClock.elapsedRealtime())
                                            } else {
                                                fusionSources?.acceptVision(token, update.result.processed.frame, start / 1_000_000L)
                                            }
                                        }
                                    }?.snapshot
                                }
                                val end = SystemClock.elapsedRealtimeNanos()
                                val stats = performanceTracker.record(start, end, engine.lastModelDurationNs)
                                if (!closed.get() && pose != null && stats != null) {
                                    val metadata = CameraFrame(image.width, image.height,
                                        image.imageInfo.rotationDegrees, image.imageInfo.timestamp)
                                    val source = transformFactory.getOutputTransform(image)
                                    delivery.submit(PendingPose(pose, metadata, source, stats, snapshot))
                                }
                            }
                        }))
                        pv.setSurfaceProvider(view.surfaceProvider)
                        val viewport = requireNotNull(view.viewPort) { "Preview not laid out" }
                        val group = UseCaseGroup.Builder().setViewPort(viewport)
                            .addUseCase(pv).addUseCase(an).build()
                        val camera = p.bindToLifecycle(owner, selector, group)
                        val state = camera.cameraInfo.cameraState
                        val listener = Observer<CameraState> { value ->
                            if (!closed.get() && value != null) {
                                if (value.error != null) {
                                    fail("Error de cámara (${value.error?.code}).")
                                } else {
                                    onStatus(if (value.type == CameraState.Type.OPEN) "Cámara activa" else "Cámara: ${value.type}")
                                }
                            }
                        }
                        cameraState = state
                        observer = listener
                        state.observe(owner, listener)
                    }
                } catch (error: Exception) {
                    fail("No se pudo abrir la cámara.")
                }
            }
        }, main)
    }

    /** Explicit user action only. The final aggregate is delivered on main after worker cleanup. */
    fun finishAnalysis(onFinished: (BiomechanicalSessionSummary?) -> Unit): Boolean =
        closeInternal(onFinished)

    override fun close() { closeInternal(null) }

    private fun closeInternal(onFinished: ((BiomechanicalSessionSummary?) -> Unit)?): Boolean {
        if (!closed.compareAndSet(false, true)) return false
        // A coordinated session drains its in-flight accepted frame on the worker before
        // invalidating the token, so coverage and the original summary see the same events.
        if (fusionSession == null) {
            fusionToken?.let { fusionSources?.endCamera(it) }
            fusionToken = null
        }
        session.close()
        delivery.close()
        observer?.let { cameraState?.removeObserver(it) }
        analysis?.clearAnalyzer()
        val cases = listOfNotNull(preview, analysis).toTypedArray()
        try {
            if (cases.isNotEmpty()) provider?.unbind(*cases)
        } finally {
            // Queue cleanup after any in-flight inference; no concurrent native close.
            executor.execute {
                var summary: BiomechanicalSessionSummary? = null
                try {
                    if (onFinished != null) summary = biomechanics?.finishSummary()
                    else biomechanics?.close()
                } finally {
                    biomechanics = null
                    if (fusionSession != null) {
                        fusionToken?.let { fusionSources?.endCamera(it) }
                        fusionToken = null
                    }
                    try { detector?.close() } finally {
                        detector = null
                        if (onFinished != null) {
                            val finalized = summary
                            main.execute { onFinished(finalized) }
                        }
                    }
                }
            }
            executor.shutdown()
        }
        return true
    }
}
