package com.deadshot.ai.core.photo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RealEsrganTilePlannerTest {
    @Test
    fun tilesCoverEverySourcePixelExactlyOnce() {
        listOf(1 to 1, 63 to 87, 128 to 128, 241 to 173, 513 to 769, 768 to 768)
            .forEach { (width, height) ->
                val coverage = IntArray(width * height)
                RealEsrganTilePlanner.plan(width, height).forEach { tile ->
                    val left = tile.left + tile.cropLeft
                    val top = tile.top + tile.cropTop
                    val right = minOf(width, tile.left + 128 - tile.cropRight)
                    val bottom = minOf(height, tile.top + 128 - tile.cropBottom)
                    for (y in top until bottom) {
                        for (x in left until right) coverage[y * width + x]++
                    }
                }
                assertTrue("Coverage must be complete for $width x $height", coverage.all { it == 1 })
            }
    }

    @Test
    fun tileOutputScaleIsFourAndRegionsRemainValid() {
        val tiles = RealEsrganTilePlanner.plan(1024, 900)
        assertTrue(tiles.isNotEmpty())
        assertTrue(tiles.all {
            it.cropLeft >= 0 && it.cropTop >= 0 && it.cropRight >= 0 && it.cropBottom >= 0 &&
                it.cropLeft + it.cropRight < 128 && it.cropTop + it.cropBottom < 128
        })
        assertEquals(4, RealEsrganTilePlanner.SCALE)
    }
}
