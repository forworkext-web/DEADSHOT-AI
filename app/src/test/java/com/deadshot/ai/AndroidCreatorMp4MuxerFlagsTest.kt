package com.deadshot.ai

import android.media.MediaCodec
import android.media.MediaExtractor
import com.deadshot.ai.core.media.extractorSampleFlagsToMuxerFlags
import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidCreatorMp4MuxerFlagsTest {
    @Test
    fun mapsSyncSamplesToCodecKeyFrames() {
        assertEquals(
            MediaCodec.BUFFER_FLAG_KEY_FRAME,
            extractorSampleFlagsToMuxerFlags(MediaExtractor.SAMPLE_FLAG_SYNC)
        )
    }

    @Test
    fun mapsPartialSamplesWithoutLeakingExtractorFlagBits() {
        assertEquals(
            MediaCodec.BUFFER_FLAG_PARTIAL_FRAME,
            extractorSampleFlagsToMuxerFlags(MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME)
        )
    }

    @Test
    fun mapsCombinedSupportedFlags() {
        assertEquals(
            MediaCodec.BUFFER_FLAG_KEY_FRAME or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME,
            extractorSampleFlagsToMuxerFlags(
                MediaExtractor.SAMPLE_FLAG_SYNC or MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME
            )
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEncryptedSamplesInsteadOfPassingInvalidFlagsToMuxer() {
        extractorSampleFlagsToMuxerFlags(MediaExtractor.SAMPLE_FLAG_ENCRYPTED)
    }
}
