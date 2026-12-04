package com.rehasense.app.data.camera

import android.content.Context
import android.os.SystemClock
import androidx.camera.view.transform.OutputTransform
import com.rehasense.app.data.pose.MediaPipePoseDetector
import com.rehasense.app.domain.pose.PoseFrame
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
    private val onError: (String) -> Unit,
    private val onPose: (PoseFrame) -> Unit = {},
    private val onPreviewPose: (PreviewPoseFrame?) -> Unit = {},
    private val onPerformance: (InferencePerformance) -> Unit = {}
) : AutoCloseable {
    private val executor = Executors.newSingleThreadExecutor()
    private val main = ContextCompat.getMainExecutor(context)
    private val closed = AtomicBoolean(false)
    private data class PendingPose(
        val pose: PoseFrame,
        val metadata: CameraFrame,
        val source: OutputTransform,
        val performance: InferencePerformance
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
        }
    }
    private var provider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null
    private var cameraState: LiveData<CameraState>? = null
    private var observer: Observer<CameraState>? = null
    private var started = false
    // Only accessed on the single analysis executor.
    private var detector: MediaPipePoseDetector? = null

    fun start(front: Boolean) {
        check(!started && !closed.get())
        started = true
        onStatus("Abriendo cámara…")
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (!closed.get()) {
                try {
                    val p = future.get()
                    provider = p
                    val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                    if (!p.hasCamera(selector)) {
                        onError("La cámara seleccionada no está disponible.")
                        close()
                    } else {
                        val rotation = view.display?.rotation ?: android.view.Surface.ROTATION_0
                        val pv = Preview.Builder().setTargetRotation(rotation).build()
                        val an = ImageAnalysis.Builder()
                            .setTargetRotation(rotation)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                                ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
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
                            main.execute { if (!closed.get()) { onError("Error al procesar el fotograma con MediaPipe."); close() } }
                        }, onImage = { image ->
                            if (!closed.get()) {
                                val engine = detector ?: MediaPipePoseDetector(context).also { detector = it }
                                val start = SystemClock.elapsedRealtimeNanos()
                                val pose = engine.detect(image)
                                val end = SystemClock.elapsedRealtimeNanos()
                                val stats = performanceTracker.record(start, end, engine.lastModelDurationNs)
                                if (pose != null && stats != null) {
                                    val metadata = CameraFrame(image.width, image.height,
                                        image.imageInfo.rotationDegrees, image.imageInfo.timestamp)
                                    val source = transformFactory.getOutputTransform(image)
                                    delivery.submit(PendingPose(pose, metadata, source, stats))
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
                                    onError("Error de cámara (${value.error?.code}).")
                                    close()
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
                    onError("No se pudo abrir la cámara.")
                    close()
                }
            }
        }, main)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        delivery.close()
        observer?.let { cameraState?.removeObserver(it) }
        analysis?.clearAnalyzer()
        val cases = listOfNotNull(preview, analysis).toTypedArray()
        try {
            if (cases.isNotEmpty()) provider?.unbind(*cases)
        } finally {
            // Queue cleanup after any in-flight inference; no concurrent native close.
            executor.execute {
                try { detector?.close() } finally { detector = null }
            }
            executor.shutdown()
        }
    }
}
