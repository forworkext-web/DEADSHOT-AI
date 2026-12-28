package com.deadshot.ai.core.device

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlin.math.abs

/**
 * Low-resolution change gate for owner-shared screen frames.
 *
 * The reference is advanced only after a significant change is detected, so small
 * incremental changes accumulate instead of being lost between periodic captures.
 * The caller must serialize access to frame processing; this class is synchronized
 * as an additional guard.
 */
class ScreenFrameChangeDetector {
    private var referenceSamples: ByteArray? = null

    fun shouldAnalyzeJpeg(jpeg: ByteArray): Boolean {
        val samples = sampleGrayscale(jpeg) ?: return true
        return shouldAnalyzeSamples(samples)
    }

    @Synchronized
    internal fun shouldAnalyzeSamples(samples: ByteArray): Boolean {
        require(samples.isNotEmpty()) { "Screen frame samples must not be empty." }
        val previous = referenceSamples
        if (previous == null || previous.size != samples.size) {
            referenceSamples = samples.copyOf()
            return true
        }

        var changedPixels = 0
        for (index in samples.indices) {
            val current = samples[index].toInt() and 0xff
            val baseline = previous[index].toInt() and 0xff
            if (abs(current - baseline) >= PIXEL_DELTA_THRESHOLD) changedPixels++
        }
        val changedRatio = changedPixels.toDouble() / samples.size.toDouble()
        if (changedRatio < MIN_CHANGED_PIXEL_RATIO) return false

        referenceSamples = samples.copyOf()
        return true
    }

    @Synchronized
    fun reset() {
        referenceSamples?.fill(0)
        referenceSamples = null
    }

    private fun sampleGrayscale(jpeg: ByteArray): ByteArray? {
        if (jpeg.isEmpty() || jpeg.size > MAX_JPEG_BYTES) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sampleSize = maxOf(
            1,
            minOf(bounds.outWidth / SAMPLE_EDGE, bounds.outHeight / SAMPLE_EDGE)
        )
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options) ?: return null
        try {
            val scaled = Bitmap.createScaledBitmap(decoded, SAMPLE_EDGE, SAMPLE_EDGE, false)
            try {
                val pixels = IntArray(SAMPLE_EDGE * SAMPLE_EDGE)
                scaled.getPixels(pixels, 0, SAMPLE_EDGE, 0, 0, SAMPLE_EDGE, SAMPLE_EDGE)
                return ByteArray(pixels.size) { index ->
                    val pixel = pixels[index]
                    val red = (pixel shr 16) and 0xff
                    val green = (pixel shr 8) and 0xff
                    val blue = pixel and 0xff
                    ((red * 299 + green * 587 + blue * 114) / 1_000).toByte()
                }
            } finally {
                if (scaled !== decoded) scaled.recycle()
            }
        } finally {
            decoded.recycle()
        }
    }

    private companion object {
        const val SAMPLE_EDGE = 32
        const val MAX_JPEG_BYTES = 2 * 1024 * 1024
        const val PIXEL_DELTA_THRESHOLD = 24
        const val MIN_CHANGED_PIXEL_RATIO = 0.005
    }
}
