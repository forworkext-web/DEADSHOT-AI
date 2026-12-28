package com.deadshot.ai.core.device

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlin.math.abs

data class ScreenFrameChange(val changed: Boolean, val score: Float, val changedCells: Int, val totalCells: Int)

object FrameChangePolicy {
    fun score(previous: ByteArray?, current: ByteArray, luminanceThreshold: Int = 18): Float {
        if (previous == null || previous.size != current.size || current.isEmpty()) return 1f
        var changed = 0
        for (index in current.indices) {
            if (abs((current[index].toInt() and 0xff) - (previous[index].toInt() and 0xff)) >= luminanceThreshold) changed++
        }
        return changed.toFloat() / current.size.toFloat()
    }
    fun isSignificant(score: Float, minimumChangedRatio: Float = 0.03f): Boolean =
        score.isFinite() && score.coerceIn(0f, 1f) >= minimumChangedRatio
}

/** Stores only a compact luma signature between captures. */
class ScreenFrameChangeDetector(
    private val columns: Int = 12, private val rows: Int = 8,
    private val luminanceThreshold: Int = 18, private val minimumChangedRatio: Float = 0.03f
) {
    private var previousSignature: ByteArray? = null
    init {
        require(columns in 4..24 && rows in 3..16)
        require(luminanceThreshold in 1..255 && minimumChangedRatio in 0.01f..0.5f)
    }
    @Synchronized fun inspect(jpeg: ByteArray): ScreenFrameChange {
        require(jpeg.isNotEmpty() && jpeg.size <= MAX_FRAME_BYTES)
        val bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply {
            inSampleSize = 4
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }) ?: return ScreenFrameChange(true, 1f, columns * rows, columns * rows)
        val signature = try { sampleLuminance(bitmap) } finally { bitmap.recycle() }
        val previous = previousSignature
        val score = FrameChangePolicy.score(previous, signature, luminanceThreshold)
        previousSignature?.fill(0)
        previousSignature = signature
        return ScreenFrameChange(
            changed = previous == null || FrameChangePolicy.isSignificant(score, minimumChangedRatio),
            score = score, changedCells = (score * signature.size).toInt(), totalCells = signature.size
        )
    }
    @Synchronized fun reset() {
        previousSignature?.fill(0)
        previousSignature = null
    }
    private fun sampleLuminance(bitmap: Bitmap): ByteArray {
        val signature = ByteArray(columns * rows)
        for (row in 0 until rows) for (column in 0 until columns) {
            val x = (((column + 0.5f) * bitmap.width) / columns).toInt().coerceIn(0, bitmap.width - 1)
            val y = (((row + 0.5f) * bitmap.height) / rows).toInt().coerceIn(0, bitmap.height - 1)
            var total = 0
            for (dy in -1..1) for (dx in -1..1) {
                val color = bitmap.getPixel((x + dx).coerceIn(0, bitmap.width - 1), (y + dy).coerceIn(0, bitmap.height - 1))
                val r = (color shr 16) and 0xff
                val g = (color shr 8) and 0xff
                val b = color and 0xff
                total += (r * 299 + g * 587 + b * 114) / 1000
            }
            signature[row * columns + column] = (total / 9).toByte()
        }
        return signature
    }
    companion object { private const val MAX_FRAME_BYTES = 2 * 1024 * 1024 }
}
