package com.deadshot.ai.core.media

import android.media.MediaExtractor
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSampleFlagMapperExtendedTest {
    @Test fun rejectsUnknownExtractorFlagsInsteadOfDroppingThem() {
        assertTrue(runCatching { extractorSampleFlagsToMuxerFlags(0x40) }.isFailure)
    }
}
