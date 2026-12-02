package com.rehasense.app.pose

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PoseModelSmokeTest {
    @Test
    fun bundledLiteModelCanBeLoaded() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath("pose_landmarker_lite.task")
            .build()
        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setNumPoses(1)
            .build()
        val detector = PoseLandmarker.createFromOptions(context, options)
        detector.close()
    }
}
