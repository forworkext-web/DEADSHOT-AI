package com.deadshot.ai.core.photo

/**
 * Converts a model foreground-confidence mask into per-pixel source alpha.
 * Input colors are ARGB; confidence values are clamped to [0,1].
 */
internal object SubjectMaskAlphaComposer {
    fun apply(sourceArgb: IntArray, confidence: FloatArray): IntArray {
        require(sourceArgb.isNotEmpty() && sourceArgb.size == confidence.size) {
            "Subject mask dimensions do not match the source image."
        }
        return IntArray(sourceArgb.size) { index ->
            val alpha = (confidence[index].takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f)
            val alphaByte = (alpha * 255f + 0.5f).toInt()
            (alphaByte shl 24) or (sourceArgb[index] and 0x00FFFFFF)
        }
    }
}
