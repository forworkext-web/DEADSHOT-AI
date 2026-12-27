package com.deadshot.ai

import com.deadshot.ai.core.audio.LibraTtsModelCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraTtsModelCatalogTest {
    @Test
    fun everyAssetIsPinnedAndHasIntegrityMetadata() {
        assertEquals(
            LibraTtsModelCatalog.assets.size,
            LibraTtsModelCatalog.assets.map { it.fileName }.distinct().size
        )
        LibraTtsModelCatalog.assets.forEach { asset ->
            assertTrue(asset.url.startsWith("https://"))
            assertEquals(64, asset.sha256.length)
            assertTrue(asset.sizeBytes > 0L)
            assertTrue(asset.url.contains(LibraTtsModelCatalog.MODEL_REVISION))
        }
    }

    @Test
    fun graphSizesMatchPublishedInt8Package() {
        assertEquals(759_530_722L, LibraTtsModelCatalog.totalModelGraphBytes)
        assertTrue(LibraTtsModelCatalog.totalDownloadBytes > LibraTtsModelCatalog.totalModelGraphBytes)
    }
}
