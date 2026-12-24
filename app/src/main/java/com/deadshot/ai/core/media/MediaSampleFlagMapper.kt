package com.deadshot.ai.core.media

import android.media.MediaCodec
import android.media.MediaExtractor

/**
 * MediaExtractor and MediaCodec use different flag sets even where the bit
 * values look similar. In particular SAMPLE_FLAG_ENCRYPTED is not a
 * MediaCodec.BufferInfo flag and must never be copied into a muxer buffer.
 */
internal object MediaSampleFlagMapper {
    fun toCodecBufferFlags(sampleFlags: Int): Int {
        require((sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED) == 0) {
            "Encrypted MP4 samples require CryptoInfo/DRM handling and cannot be copied by the clear-content muxer."
        }
        val knownMask = MediaExtractor.SAMPLE_FLAG_SYNC or MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME
        require((sampleFlags and knownMask.inv()) == 0) {
            "MediaExtractor returned unsupported sample flags: 0x${sampleFlags.toString(16)}"
        }

        var codecFlags = 0
        if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
            codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
        }
        return codecFlags
    }
}
