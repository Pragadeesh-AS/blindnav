package com.blindnavai.app.ml

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MidasDepthEstimatorInstrumentedTest {
    @Test
    fun bundledModelProducesNonUniformDepthMap() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val source = instrumentation.context.assets.open("sample_images/grace_hopper.jpg").use {
            checkNotNull(BitmapFactory.decodeStream(it))
        }
        try {
            val input = MidasDepthEstimator.copyInputPixels(source)
            MidasDepthEstimator(instrumentation.targetContext).use { estimator ->
                val preview = checkNotNull(estimator.estimatePreview(input))
                try {
                    assertEquals(256, preview.width)
                    assertEquals(256, preview.height)
                    val pixels = IntArray(preview.width * preview.height)
                    preview.getPixels(pixels, 0, preview.width, 0, 0, preview.width, preview.height)
                    assertTrue("Expected a range of estimated depths", pixels.toSet().size > 32)
                } finally {
                    preview.recycle()
                }
            }
        } finally {
            source.recycle()
        }
    }
}
