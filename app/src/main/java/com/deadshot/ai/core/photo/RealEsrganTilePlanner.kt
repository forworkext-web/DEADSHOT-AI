package com.deadshot.ai.core.photo

import kotlin.math.ceil
import kotlin.math.roundToInt

data class EdsrTile(
    val left: Int,
    val top: Int,
    val cropLeft: Int,
    val cropTop: Int,
    val cropRight: Int,
    val cropBottom: Int
)

/** Plans overlapping 128px source tiles and non-overlapping copy regions for EDSR x4. */
object EdsrTilePlanner {
    const val TILE_SIZE = 128
    const val TILE_OVERLAP = 16
    const val TILE_STRIDE = TILE_SIZE - TILE_OVERLAP
    const val SCALE = 4

    fun plan(width: Int, height: Int): List<EdsrTile> {
        require(width > 0 && height > 0) { "Image dimensions must be positive." }
        val xs = starts(width)
        val ys = starts(height)
        return buildList {
            ys.forEachIndexed { yi, top ->
                xs.forEachIndexed { xi, left ->
                    val cropLeft = if (xi == 0) 0 else {
                        (xs[xi - 1] + TILE_SIZE - left) / 2
                    }
                    val cropRight = if (xi == xs.lastIndex) 0 else {
                        val overlap = left + TILE_SIZE - xs[xi + 1]
                        overlap - overlap / 2
                    }
                    val cropTop = if (yi == 0) 0 else {
                        (ys[yi - 1] + TILE_SIZE - top) / 2
                    }
                    val cropBottom = if (yi == ys.lastIndex) 0 else {
                        val overlap = top + TILE_SIZE - ys[yi + 1]
                        overlap - overlap / 2
                    }
                    require(cropLeft + cropRight < TILE_SIZE && cropTop + cropBottom < TILE_SIZE)
                    add(EdsrTile(left, top, cropLeft, cropTop, cropRight, cropBottom))
                }
            }
        }
    }

    private fun starts(length: Int): List<Int> {
        if (length <= TILE_SIZE) return listOf(0)
        val range = length - TILE_SIZE
        val segments = ceil(range.toDouble() / TILE_STRIDE.toDouble()).toInt().coerceAtLeast(1)
        return (0..segments).map { index ->
            (index.toDouble() * range.toDouble() / segments.toDouble()).roundToInt()
        }.distinct()
    }
}

/** @deprecated Kept as a source-compatible alias; the bundled model is EDSR, not Real-ESRGAN. */
@Deprecated("Use EdsrTile and EdsrTilePlanner; DEADSHOT bundles EDSR x4.")
typealias RealEsrganTile = EdsrTile

/** @deprecated Kept for existing callers while all runtime code migrates to EDSR naming. */
@Deprecated("Use EdsrTilePlanner; DEADSHOT bundles EDSR x4.")
object RealEsrganTilePlanner {
    const val TILE_SIZE = EdsrTilePlanner.TILE_SIZE
    const val TILE_OVERLAP = EdsrTilePlanner.TILE_OVERLAP
    const val TILE_STRIDE = EdsrTilePlanner.TILE_STRIDE
    const val SCALE = EdsrTilePlanner.SCALE
    fun plan(width: Int, height: Int): List<EdsrTile> = EdsrTilePlanner.plan(width, height)
}
