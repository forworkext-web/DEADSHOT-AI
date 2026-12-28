package com.deadshot.ai.core.device

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlin.math.max

enum class ScreenFrameChangeReason { INITIAL_FRAME, CONTENT_CHANGED, FINGERPRINT_UNAVAILABLE }

data class ScreenFrameChangeDecision(
    val changed: Boolean,
    val differenceBits: Int,
    val reason: ScreenFrameChangeReason
)

/**
 * Down-sampled difference-hash gate for MediaProjection frames.
 * Only a 9x8 grayscale thumbnail and a 64-bit fingerprint are retained.
 * Decode failure fails open so a fingerprint issue cannot silently suppress a real update.
 */
class ScreenFrameChangeDetector(
    private val thresholdBits: Int = DEFAULT_THRESHOLD_BITS,
    private val fingerprint: (ByteArray) -> Long? = ::differenceHash
) {
    private var previousFingerprint: Long? = null

    init {
        require(thresholdBits in 1..64) { "Screen-change threshold must be between 1 and 64 bits." }
    }

    @Synchronized
    fun evaluate(jpeg: ByteArray, nowElapsedMillis: Long = android.os.SystemClock.elapsedRealtime()): ScreenFrameChangeDecision {
        require(jpeg.isNotEmpty() && jpeg.size <= MAX_FRAME_BYTES) {
            "Screen frame is empty or exceeds the 2 MiB limit."
        }
        @Suppress("UNUSED_VARIABLE")
        val monotonicTimestamp = nowElapsedMillis
        val next = runCatching { fingerprint(jpeg) }.getOrNull()
            ?: return ScreenFrameChangeDecision(true, 64, ScreenFrameChangeReason.FINGERPRINT_UNAVAILABLE)
        val previous = previousFingerprint
        if (previous == null) {
            previousFingerprint = next
            return ScreenFrameChangeDecision(true, 64, ScreenFrameChangeReason.INITIAL_FRAME)
        }
        val distance = java.lang.Long.bitCount(previous xor next)
        if (distance < thresholdBits) {
            return ScreenFrameChangeDecision(false, distance, ScreenFrameChangeReason.CONTENT_CHANGED)
        }
        previousFingerprint = next
        return ScreenFrameChangeDecision(true, distance, ScreenFrameChangeReason.CONTENT_CHANGED)
    }

    @Synchronized
    fun reset() {
        previousFingerprint = null
    }

    companion object {
        const val DEFAULT_THRESHOLD_BITS = 6
        private const val MAX_FRAME_BYTES = 2 * 1024 * 1024

        private fun differenceHash(jpeg: ByteArray): Long? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val sample = max(1, max(bounds.outWidth / 160, bounds.outHeight / 160))
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val source = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options) ?: return null
            val thumbnail = Bitmap.createScaledBitmap(source, 9, 8, true)
            if (thumbnail !== source) source.recycle()
            try {
                var hash = 0L
                for (y in 0 until 8) {
                    for (x in 0 until 8) {
                        val left = luma(thumbnail.getPixel(x, y))
                        val right = luma(thumbnail.getPixel(x + 1, y))
                        hash = (hash shl 1) or if (left > right) 1L else 0L
                    }
                }
                return hash
            } finally {
                thumbnail.recycle()
            }
        }

        private fun luma(color: Int): Int {
            val red = (color shr 16) and 0xff
            val green = (color shr 8) and 0xff
            val blue = color and 0xff
            return (red * 299 + green * 587 + blue * 114) / 1_000
        }
    }
}
