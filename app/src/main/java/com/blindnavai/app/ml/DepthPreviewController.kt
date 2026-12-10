package com.blindnavai.app.ml

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal data class DepthPreviewFrame(
    val bitmap: Bitmap,
    val sourceAspectRatio: Float,
    val capturedAtMs: Long
)

internal data class DepthPreviewState(
    val enabled: Boolean = false,
    val frame: DepthPreviewFrame? = null,
    val failed: Boolean = false,
    val revision: Int = 0
)

/** Independently samples the existing camera feed without delaying object inference. */
internal class DepthPreviewController(context: Context, scope: CoroutineScope) {
    private data class Sample(
        val pixels: IntArray,
        val aspectRatio: Float,
        val capturedAtMs: Long,
        val revision: Int
    )

    private val samples = Channel<Sample>(Channel.CONFLATED)
    private val mutableState = MutableStateFlow(DepthPreviewState())
    val state = mutableState.asStateFlow()

    // Accessed only by the camera analysis executor.
    private var lastSampleAtMs = -SAMPLE_INTERVAL_MS

    init {
        scope.launch(Dispatchers.Default) {
            MidasDepthEstimator(context).use { estimator ->
                for (sample in samples) {
                    val current = state.value
                    if (!current.enabled || current.failed || current.revision != sample.revision) continue
                    if (isExpired(sample.capturedAtMs)) continue
                    try {
                        val bitmap = estimator.estimatePreview(sample.pixels)
                        if (!isActive) break
                        val frame = bitmap?.let {
                            DepthPreviewFrame(it, sample.aspectRatio, sample.capturedAtMs)
                        }
                        mutableState.update {
                            if (it.revision != sample.revision) it
                            else it.copy(frame = frame?.takeIf { !isExpired(it.capturedAtMs) })
                        }
                    } catch (error: Exception) {
                        reportFailure(sample.revision, error)
                    }
                }
            }
        }.invokeOnCompletion { samples.cancel() }
    }

    fun toggle() {
        mutableState.update { DepthPreviewState(enabled = !it.enabled, revision = it.revision + 1) }
    }

    fun clearFrame() {
        mutableState.update {
            if (!it.enabled) it else it.copy(frame = null, revision = it.revision + 1)
        }
    }

    fun expireFrame() {
        mutableState.update {
            val frame = it.frame
            if (frame != null && isExpired(frame.capturedAtMs)) it.copy(frame = null) else it
        }
    }

    fun submit(bitmap: Bitmap, capturedAtMs: Long) {
        val current = state.value
        if (!current.enabled || current.failed || capturedAtMs - lastSampleAtMs < SAMPLE_INTERVAL_MS) return
        lastSampleAtMs = capturedAtMs
        try {
            samples.trySend(
                Sample(
                    pixels = MidasDepthEstimator.copyInputPixels(bitmap),
                    aspectRatio = bitmap.width.toFloat() / bitmap.height,
                    capturedAtMs = capturedAtMs,
                    revision = current.revision
                )
            )
        } catch (error: Exception) {
            reportFailure(current.revision, error)
        }
    }

    private fun reportFailure(revision: Int, error: Exception) {
        Log.w("DepthPreview", "Could not generate relative depth preview", error)
        mutableState.update {
            if (it.revision != revision) it else it.copy(frame = null, failed = true)
        }
    }

    private fun isExpired(capturedAtMs: Long): Boolean =
        SystemClock.uptimeMillis() - capturedAtMs > FRAME_MAX_AGE_MS

    private companion object {
        const val SAMPLE_INTERVAL_MS = 1_000L
        const val FRAME_MAX_AGE_MS = 4_000L
    }
}
