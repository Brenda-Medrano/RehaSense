package com.rehasense.app.pose

import android.Manifest
import android.content.pm.FeatureInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VisionIntegrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Suppress("DEPRECATION")
    @Test fun cameraPermissionIsDeclaredAndHardwareIsOptional() {
        val info = context.packageManager.getPackageInfo(context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_CONFIGURATIONS)
        assertTrue(info.requestedPermissions.orEmpty().contains(Manifest.permission.CAMERA))
        val cameraFeatures = setOf("android.hardware.camera", "android.hardware.camera.any",
            "android.hardware.camera.front", "android.hardware.camera.autofocus")
        assertTrue(info.reqFeatures.orEmpty().none {
            it.name in cameraFeatures && (it.flags and FeatureInfo.FLAG_REQUIRED) != 0
        })
    }

    /** Synthetic blank images exercise the native VIDEO pipeline, not positive pose accuracy. */
    @Test fun bundledModelProcessesSequentialFramesLocally() {
        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("pose_landmarker_lite.task").build())
            .setRunningMode(RunningMode.VIDEO).setNumPoses(1).build()
        val detector = PoseLandmarker.createFromOptions(context, options)
        try {
            for (timestamp in listOf(1L, 101L)) {
                val bitmap = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
                val image = BitmapImageBuilder(bitmap).build()
                try {
                    val result = detector.detectForVideo(image, timestamp)
                    assertEquals(timestamp, result.timestampMs())
                    assertTrue(result.landmarks().size in 0..1)
                    assertEquals(result.landmarks().size, result.worldLandmarks().size)
                    result.landmarks().forEach { assertEquals(33, it.size) }
                    result.worldLandmarks().forEach { assertEquals(33, it.size) }
                } finally { image.close() }
            }
        } finally { detector.close() }
    }
}
