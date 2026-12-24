package com.deadshot.ai.core.photo

import kotlin.math.sqrt

/**
 * Bounded, deterministic non-neural inpainting for small foreground masks.
 *
 * This propagates nearest known boundary colours inward using an eight-neighbour
 * weighted average. It is useful for small isolated objects on relatively smooth
 * backgrounds, but it is not generative fill and cannot reconstruct hidden detail.
 */
object LocalPhotoInpaintingEngine {
    data class Result(val pixels: IntArray, val removedPixelCount: Int)

    fun removeMaskedRegion(
        sourceArgb: IntArray,
        foregroundConfidence: FloatArray,
        width: Int,
        height: Int,
        threshold: Float = 0.68f,
        maximumMaskedFraction: Float = 0.45f
    ): Result {
        require(width > 0 && height > 0)
        val count = Math.multiplyExact(width, height)
        require(sourceArgb.size == count && foregroundConfidence.size == count) {
            "Source image and foreground mask dimensions do not match."
        }
        require(threshold in 0.05f..0.99f && maximumMaskedFraction in 0.01f..0.8f)
        val state = ByteArray(count) // 0 = unknown, 1 = queued, 2 = known/filled
        var masked = 0
        for (index in 0 until count) {
            val confidence = foregroundConfidence[index]
            if (confidence.isFinite() && confidence >= threshold) {
                state[index] = 0
                masked++
            } else {
                state[index] = 2
            }
        }
        require(masked > 0) { "No foreground pixels were confidently detected for removal." }
        require(masked.toFloat() / count.toFloat() <= maximumMaskedFraction) {
            "Detected foreground covers too much of the frame; refusing a destructive automatic fill."
        }

        val result = sourceArgb.copyOf()
        val queue = IntArray(masked)
        var head = 0
        var tail = 0

        fun forEachNeighbour(index: Int, block: (Int, Float) -> Unit) {
            val x = index % width
            val y = index / width
            for (dy in -1..1) {
                val ny = y + dy
                if (ny !in 0 until height) continue
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx
                    if (nx !in 0 until width) continue
                    val weight = if (dx == 0 || dy == 0) 1f else DIAGONAL_WEIGHT
                    block(ny * width + nx, weight)
                }
            }
        }

        // Seed only the one-pixel perimeter. Each masked pixel is enqueued once.
        for (index in 0 until count) {
            if (state[index].toInt() != 0) continue
            var touchesKnown = false
            forEachNeighbour(index) { neighbour, _ ->
                if (state[neighbour].toInt() == 2) touchesKnown = true
            }
            if (touchesKnown) {
                state[index] = 1
                queue[tail++] = index
            }
        }
        require(tail > 0) { "Foreground mask has no known background boundary to inpaint from." }

        var filled = 0
        while (head < tail) {
            val index = queue[head++]
            var weightSum = 0f
            var alpha = 0f
            var red = 0f
            var green = 0f
            var blue = 0f
            forEachNeighbour(index) { neighbour, weight ->
                if (state[neighbour].toInt() == 2) {
                    val color = result[neighbour]
                    alpha += ((color ushr 24) and 0xff) * weight
                    red += ((color ushr 16) and 0xff) * weight
                    green += ((color ushr 8) and 0xff) * weight
                    blue += (color and 0xff) * weight
                    weightSum += weight
                }
            }
            if (weightSum > 0f) {
                val a = (alpha / weightSum + 0.5f).toInt().coerceIn(0, 255)
                val r = (red / weightSum + 0.5f).toInt().coerceIn(0, 255)
                val g = (green / weightSum + 0.5f).toInt().coerceIn(0, 255)
                val b = (blue / weightSum + 0.5f).toInt().coerceIn(0, 255)
                result[index] = (a shl 24) or (r shl 16) or (g shl 8) or b
                state[index] = 2
                filled++

                forEachNeighbour(index) { neighbour, _ ->
                    if (state[neighbour].toInt() == 0) {
                        state[neighbour] = 1
                        queue[tail++] = neighbour
                    }
                }
            }
        }
        require(filled == masked) {
            "The foreground mask could not be fully inpainted from surrounding background pixels."
        }
        return Result(result, filled)
    }

    private const val DIAGONAL_WEIGHT = 0.70710677f
}
