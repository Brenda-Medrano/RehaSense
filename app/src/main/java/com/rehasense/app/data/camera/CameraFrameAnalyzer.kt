package com.rehasense.app.data.camera
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
/** The consumer is synchronous; ImageProxy ownership stays here. */
class CameraFrameAnalyzer(
    private val onFrame: (CameraFrame) -> Unit,
    private val onError: (Exception) -> Unit,
    private val onImage: (ImageProxy) -> Unit = {}
) : ImageAnalysis.Analyzer {
    override fun analyze(image: ImageProxy) {
        try {
            onFrame(CameraFrame(image.width, image.height,
                image.imageInfo.rotationDegrees, image.imageInfo.timestamp))
            onImage(image)
        } catch (error: Exception) {
            onError(error)
        } finally {
            image.close()
        }
    }
}
