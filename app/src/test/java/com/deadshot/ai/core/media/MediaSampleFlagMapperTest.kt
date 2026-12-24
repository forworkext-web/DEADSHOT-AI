package com.deadshot.ai.core.media

import android.media.MediaCodec
import android.media.MediaExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSampleFlagMapperTest {
    @Test fun mapsSyncSampleToCodecKeyFrameFlag() {
        assertEquals(
            MediaCodec.BUFFER_FLAG_KEY_FRAME,
            MediaSampleFlagMapper.toCodecBufferFlags(MediaExtractor.SAMPLE_FLAG_SYNC)
        )
    }

    @Test fun mapsPartialFrameWithoutCopyingExtractorBitValue() {
        val flags = MediaSampleFlagMapper.toCodecBufferFlags(MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME)
        assertEquals(MediaCodec.BUFFER_FLAG_PARTIAL_FRAME, flags)
        assertFalse(flags and MediaCodec.BUFFER_FLAG_PARTIAL_FRAME == 0)
        assertTrue(flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0)
    }

    @Test fun combinesSyncAndPartialFrameFlags() {
        assertEquals(
            MediaCodec.BUFFER_FLAG_KEY_FRAME or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME,
            MediaSampleFlagMapper.toCodecBufferFlags(
                MediaExtractor.SAMPLE_FLAG_SYNC or MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME
            )
        )
    }

    @Test fun rejectsEncryptedSamplesInsteadOfMarkingThemCodecConfiguration() {
        assertTrue(
            runCatching {
                MediaSampleFlagMapper.toCodecBufferFlags(MediaExtractor.SAMPLE_FLAG_ENCRYPTED)
            }.isFailure
        )
    }

    @Test fun rejectsUnknownExtractorFlags() {
        assertTrue(runCatching { MediaSampleFlagMapper.toCodecBufferFlags(0x40) }.isFailure)
    }
}
