package com.deadshot.ai.core.audio

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MithiTinyPosTaggerInstrumentedTest {
    @Test fun loadsPinnedMisakiPosWeightsAndTagsContextTokens() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = MithiTinyAssetInstaller(context).install()
        val tagger = PosTagger.loadFromFiles(
            java.io.File(directory, "en_pos_tagger.bin"),
            java.io.File(directory, "en_pos_meta.json")
        )
        val tokens = listOf(
            PosTagger.TagToken("I", hasSpace = true),
            PosTagger.TagToken(" ", hasSpace = false, isSpace = true),
            PosTagger.TagToken("read", hasSpace = true),
            PosTagger.TagToken(" ", hasSpace = false, isSpace = true),
            PosTagger.TagToken("a", hasSpace = true),
            PosTagger.TagToken(" ", hasSpace = false, isSpace = true),
            PosTagger.TagToken("book", hasSpace = false),
            PosTagger.TagToken(".", hasSpace = false)
        )
        val tags = tagger.tag(tokens)
        assertEquals(tokens.size, tags.size)
        assertEquals("PRP", tags[0])
        assertEquals("DT", tags[4])
        assertTrue(tags[6].isNotBlank())
    }
}
