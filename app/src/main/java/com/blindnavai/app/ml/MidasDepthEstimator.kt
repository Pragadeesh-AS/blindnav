package com.blindnavai.app.ml

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** MiDaS v2.1 Small predicts relative inverse depth, not physical distance. */
internal class MidasDepthEstimator(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private var interpreter: Interpreter? = null
    private val input by lazy { floatBuffer(PIXEL_COUNT * 3) }
    private val output by lazy { floatBuffer(PIXEL_COUNT) }

    /** Call on a single worker. Returns null for invalid or uninformative output. */
    fun estimatePreview(rgbPixels: IntArray): Bitmap? {
        require(rgbPixels.size == PIXEL_COUNT)
        val model = interpreter ?: loadInterpreter().also { interpreter = it }
        input.rewind()
        // Match the normalization used by the upstream Android sample for model_opt.tflite.
        for (pixel in rgbPixels) {
            input.putFloat(normalizeChannel(pixel shr 16))
            input.putFloat(normalizeChannel(pixel shr 8))
            input.putFloat(normalizeChannel(pixel))
        }
        input.rewind()
        output.rewind()
        model.run(input, output)
        output.rewind()

        val inverseDepth = FloatArray(PIXEL_COUNT)
        output.asFloatBuffer().get(inverseDepth)
        val grayscale = toRelativeDepthGrayscale(inverseDepth) ?: return null
        return Bitmap.createBitmap(grayscale, IMAGE_SIZE, IMAGE_SIZE, Bitmap.Config.ARGB_8888)
    }

    private fun loadInterpreter(): Interpreter {
        val model = appContext.assets.openFd(MODEL_ASSET).use { asset ->
            asset.createInputStream().channel.use { channel ->
                channel.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.length)
            }
        }
        val created = Interpreter(model, Interpreter.Options().setNumThreads(2).setUseXNNPACK(true))
        try {
            val inputTensor = created.getInputTensor(0)
            val outputTensor = created.getOutputTensor(0)
            check(inputTensor.dataType() == DataType.FLOAT32 &&
                inputTensor.shape().contentEquals(intArrayOf(1, IMAGE_SIZE, IMAGE_SIZE, 3)))
            check(outputTensor.dataType() == DataType.FLOAT32 &&
                outputTensor.shape().contentEquals(intArrayOf(1, IMAGE_SIZE, IMAGE_SIZE, 1)))
            return created
        } catch (error: Exception) {
            created.close()
            throw error
        }
    }

    override fun close() {
        interpreter?.close()
        interpreter = null
    }

    companion object {
        const val IMAGE_SIZE = 256
        private const val PIXEL_COUNT = IMAGE_SIZE * IMAGE_SIZE
        private const val MODEL_ASSET = "models/midas_v21_small.tflite"

        fun copyInputPixels(bitmap: Bitmap): IntArray {
            val scaled = Bitmap.createScaledBitmap(bitmap, IMAGE_SIZE, IMAGE_SIZE, true)
            try {
                return IntArray(PIXEL_COUNT).also {
                    scaled.getPixels(it, 0, IMAGE_SIZE, 0, 0, IMAGE_SIZE, IMAGE_SIZE)
                }
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        }

        private fun normalizeChannel(value: Int): Float = ((value and 0xff) - 115f) / 58f

        private fun floatBuffer(size: Int): ByteBuffer =
            ByteBuffer.allocateDirect(size * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
    }
}

/** Scale each frame independently; brighter pixels are estimated to be nearer. */
internal fun toRelativeDepthGrayscale(inverseDepth: FloatArray): IntArray? {
    if (inverseDepth.isEmpty() || inverseDepth.any { !it.isFinite() }) return null
    val minimum = inverseDepth.min()
    val span = inverseDepth.max() - minimum
    if (!span.isFinite() || span <= 0f) return null
    return IntArray(inverseDepth.size) { index ->
        val shade = ((inverseDepth[index] - minimum) / span * 255f).toInt()
        (0xff shl 24) or (shade shl 16) or (shade shl 8) or shade
    }
}
