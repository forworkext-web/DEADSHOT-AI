package com.deadshot.ai.core.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.deadshot.ai.core.audio.OfflineAsrRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Lightweight, model-free video inspection plus reuse of the already bundled Whisper Tiny.
 * No extra vision/audio weights are downloaded or loaded by this pipeline.
 */
object VideoAnalysisPipeline {
    private const val TARGET_RATE = 16_000
    private const val MAX_AUDIO_SECONDS = 180
    private const val ASR_CHUNK_SECONDS = 15

    data class Result(
        val structuralReport: String,
        val transcript: String,
        val audioStatus: String
    )

    suspend fun analyze(
        context: Context,
        uri: Uri,
        asr: OfflineAsrRuntime
    ): Result = withContext(Dispatchers.IO) {
        val structure = inspectStructure(context, uri)
        if (!asr.isInstalled) {
            return@withContext Result(
                structure,
                "",
                "Local video-audio transcription skipped: the existing Whisper Tiny pack is not installed. No model was downloaded."
            )
        }
        val transcript = try {
            transcribeAudio(context, uri, asr)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return@withContext Result(
                structure,
                "",
                "Local audio transcription unavailable: ${error.message ?: "decoder error"}"
            )
        }
        Result(
            structure,
            transcript,
            if (transcript.isBlank()) "No intelligible speech was detected in the sampled audio."
            else "Audio transcribed locally with the existing Whisper Tiny model."
        )
    }

    private fun inspectStructure(context: Context, uri: Uri): String {
        val retriever = android.media.MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            require(durationMs > 0L && width > 0 && height > 0) { "Video metadata is incomplete or unreadable." }
            val sampleCount = minOf(12, maxOf(2, (durationMs / 5_000L).toInt() + 1))
            val signatures = mutableListOf<Double>()
            for (index in 0 until sampleCount) {
                val timestampUs = (durationMs * 1_000L * index / (sampleCount - 1)).coerceIn(0L, durationMs * 1_000L)
                // Ask Android for a bounded decode instead of allocating a full-resolution
                // 4K/8K frame on the phone just to compute a coarse scene-change signal.
                val bitmap = retriever.getScaledFrameAtTime(
                    timestampUs,
                    android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    128,
                    128
                ) ?: continue
                try {
                    var luminance = 0.0
                    for (y in 0 until 128 step 8) for (x in 0 until 128 step 8) {
                        val pixel = bitmap.getPixel(x, y)
                        val r = (pixel shr 16) and 0xff
                        val g = (pixel shr 8) and 0xff
                        val b = pixel and 0xff
                        luminance += (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0
                    }
                    signatures += luminance / 256.0
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            }
            val changes = signatures.zipWithNext().count { (a, b) -> abs(a - b) >= 0.12 }
            return buildString {
                appendLine("LOCAL VIDEO STRUCTURE ANALYSIS (pixel statistics only; not semantic object recognition):")
                appendLine("Duration: ${durationMs / 1000.0}s; resolution: ${width}x${height}; sampled frames: ${signatures.size}.")
                appendLine("Large average-luminance transitions between sampled frames: $changes.")
                appendLine("This is a lightweight scene-change/brightness cue, not proof of a cut or a description of objects, people, actions, or text.")
            }.trim()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private suspend fun transcribeAudio(context: Context, uri: Uri, asr: OfflineAsrRuntime): String =
        withContext(Dispatchers.IO) {
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                extractor.setDataSource(context, uri, null)
                val audioTrack = (0 until extractor.trackCount).firstOrNull { index ->
                    extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                } ?: return@withContext ""
                extractor.selectTrack(audioTrack)
                val inputFormat = extractor.getTrackFormat(audioTrack)
                val mime = requireNotNull(inputFormat.getString(MediaFormat.KEY_MIME))
                codec = MediaCodec.createDecoderByType(mime)
                codec.configure(inputFormat, null, null, 0)
                codec.start()

                var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                var inputEos = false
                var outputEos = false
                var sourceFrame = 0L
                var nextTargetFrame = 0L
                // Primitive storage avoids boxing millions of Float values on a 6 GB phone.
                val target = FloatArray(TARGET_RATE * MAX_AUDIO_SECONDS)
                var targetCount = 0
                val info = MediaCodec.BufferInfo()
                while (!outputEos && targetCount < target.size) {
                    if (!inputEos) {
                        val inputIndex = codec.dequeueInputBuffer(10_000)
                        if (inputIndex >= 0) {
                            val input = codec.getInputBuffer(inputIndex) ?: error("Audio decoder input buffer unavailable.")
                            input.clear()
                            val size = extractor.readSampleData(input, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputEos = true
                            } else {
                                codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outputIndex = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val format = codec.outputFormat
                            sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        outputIndex >= 0 -> {
                            val output = codec.getOutputBuffer(outputIndex)
                            if (output != null && info.size > 0) {
                                output.position(info.offset)
                                output.limit(info.offset + info.size)
                                val pcm = output.slice().order(ByteOrder.LITTLE_ENDIAN)
                                val outputFormat = codec.outputFormat
                                val encoding = if (outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                    outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                } else android.media.AudioFormat.ENCODING_PCM_16BIT
                                val bytesPerSample = if (encoding == android.media.AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
                                val frameBytes = channels * bytesPerSample
                                val frames = info.size / frameBytes
                                for (frame in 0 until frames) {
                                    var mono = 0.0
                                    for (channel in 0 until channels) {
                                        mono += if (bytesPerSample == 4) pcm.getFloat() else pcm.getShort() / 32768.0
                                    }
                                    mono /= channels.coerceAtLeast(1)
                                    if (sourceFrame >= nextTargetFrame * sampleRate / TARGET_RATE) {
                                        target[targetCount++] = mono.toFloat()
                                        nextTargetFrame++
                                    }
                                    sourceFrame++
                                    if (targetCount >= target.size) break
                                }
                            }
                            outputEos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            codec.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                }

                if (targetCount == 0) return@withContext ""
                val result = StringBuilder()
                val chunkSize = TARGET_RATE * ASR_CHUNK_SECONDS
                var offset = 0
                while (offset < targetCount) {
                    val end = minOf(offset + chunkSize, targetCount)
                    if (end - offset >= TARGET_RATE / 2) {
                        val chunk = target.copyOfRange(offset, end)
                        val decoded = asr.transcribeSamples(chunk)
                        if (decoded.text.isNotBlank()) {
                            if (result.isNotEmpty()) result.append('\n')
                            result.append("[${offset / TARGET_RATE}s] ").append(decoded.text.trim())
                        }
                    }
                    offset = end
                }
                result.toString()
            } finally {
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { extractor.release() }
            }
        }
}
