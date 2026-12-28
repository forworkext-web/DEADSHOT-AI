package com.deadshot.ai.core.media

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

internal interface CreatorRnnoiseEngine {
    fun create(): Long
    fun processFrame(handle: Long, input: FloatArray, output: FloatArray): Boolean
    fun destroy(handle: Long)
}

/** JNI entry point backed by the pinned Xiph RNNoise BSD-3-Clause implementation/model. */
internal class CreatorRnnoiseNative : CreatorRnnoiseEngine {
    private external fun nativeCreate(): Long
    private external fun nativeProcessFrame(handle: Long, input: FloatArray, output: FloatArray): Boolean
    private external fun nativeDestroy(handle: Long)

    override fun create(): Long {
        // Load lazily so a missing optional native dependency cannot crash app startup.
        System.loadLibrary("ai-chat")
        return nativeCreate()
    }
    override fun processFrame(handle: Long, input: FloatArray, output: FloatArray): Boolean =
        nativeProcessFrame(handle, input, output)
    override fun destroy(handle: Long) = nativeDestroy(handle)
}

data class CreatorRnnoiseResult(
    val output: File,
    val sampleRate: Int,
    val channels: Int,
    val frameCount: Long,
    val durationMillis: Long
)

fun interface CreatorSpeechDenoiser {
    fun process(source: File, destination: File, checkActive: () -> Unit = {}): CreatorRnnoiseResult
}

/**
 * Offline RNNoise WAV adapter. Inputs are resampled to 48 kHz mono for RNNoise inference;
 * the denoised mono signal is written as 48 kHz stereo PCM for the existing media mixer.
 * Processing is bounded to one 10 ms RNNoise frame and cooperatively cancellable.
 */
class CreatorRnnoiseProcessor internal constructor(
    private val native: CreatorRnnoiseEngine = CreatorRnnoiseNative()
) : CreatorSpeechDenoiser {
    override fun process(
        source: File,
        destination: File,
        checkActive: () -> Unit
    ): CreatorRnnoiseResult {
        val reader = CreatorPcmWavReader(source)
        var state = 0L
        var temporary: File? = null
        try {
            val input = reader.format
            require(input.frameCount > 0L) { "RNNoise input contains no PCM frames." }
            val outputFrames = ceil(input.frameCount.toDouble() * TARGET_SAMPLE_RATE / input.sampleRate).toLong()
            val outputBytes = Math.multiplyExact(outputFrames, OUTPUT_CHANNELS.toLong() * 2L)
            require(outputBytes <= MAX_RIFF_DATA_BYTES) {
                "RNNoise output exceeds the classic RIFF 4 GB WAV limit."
            }
            val output = destination.canonicalFile
            require(reader.file != output) { "RNNoise output cannot overwrite its source." }
            val parent = output.parentFile ?: throw IOException("Invalid RNNoise output path.")
            if (!parent.exists() && !parent.mkdirs()) throw IOException("Could not create RNNoise output directory.")
            require(parent.usableSpace >= outputBytes + MIN_FREE_SPACE_BYTES) {
                "Not enough free space to stage RNNoise output safely."
            }

            state = native.create()
            if (state == 0L) throw IOException("RNNoise could not initialize its bundled model.")
            val temp = File.createTempFile(".${output.name}.", ".part", parent)
            temporary = temp
            val inputFrame = FloatArray(RNNOISE_FRAME_SIZE)
            val outputFrame = FloatArray(RNNOISE_FRAME_SIZE)
            val encoded = ByteArray(RNNOISE_FRAME_SIZE * OUTPUT_CHANNELS * 2)
            val encodedBuffer = ByteBuffer.wrap(encoded).order(ByteOrder.LITTLE_ENDIAN)
            var inputFramesProcessed = 0L
            var writtenFrames = 0L
            var pendingFrames = 0

            FileOutputStream(temp).use { stream ->
                stream.write(wavHeader(outputBytes))
                // RNNoise has one 10 ms look-ahead frame. Its first output is priming
                // silence; retain the final input frame by flushing one zero frame below.
                while (inputFramesProcessed < outputFrames) {
                    checkActive()
                    val validInputFrames = min(
                        RNNOISE_FRAME_SIZE.toLong(), outputFrames - inputFramesProcessed
                    ).toInt()
                    for (sampleIndex in 0 until RNNOISE_FRAME_SIZE) {
                        val outputIndex = inputFramesProcessed + sampleIndex
                        if (outputIndex >= outputFrames) {
                            inputFrame[sampleIndex] = 0f
                        } else {
                            val sourcePosition = outputIndex.toDouble() * input.sampleRate / TARGET_SAMPLE_RATE
                            val leftIndex = floor(sourcePosition).toLong().coerceAtMost(input.frameCount - 1L)
                            val rightIndex = min(leftIndex + 1L, input.frameCount - 1L)
                            val fraction = (sourcePosition - leftIndex).toFloat().coerceIn(0f, 1f)
                            val left = reader.sampleAt(leftIndex, 0)
                            val rightChannel = if (input.channels == 2) 1 else 0
                            val right = reader.sampleAt(leftIndex, rightChannel)
                            val leftNext = reader.sampleAt(rightIndex, 0)
                            val rightNext = reader.sampleAt(rightIndex, rightChannel)
                            val mono = ((left + right) * 0.5f) * (1f - fraction) +
                                ((leftNext + rightNext) * 0.5f) * fraction
                            // Xiph's reference API consumes signed 16-bit amplitude in float form.
                            inputFrame[sampleIndex] = mono * 32768f
                        }
                    }
                    if (!native.processFrame(state, inputFrame, outputFrame)) {
                        throw IOException("RNNoise frame processing failed.")
                    }
                    if (pendingFrames > 0) {
                        encodeOutputFrame(outputFrame, pendingFrames, encodedBuffer)
                        stream.write(encoded, 0, pendingFrames * OUTPUT_CHANNELS * 2)
                        writtenFrames += pendingFrames
                    }
                    pendingFrames = validInputFrames
                    inputFramesProcessed += validInputFrames
                }
                checkActive()
                inputFrame.fill(0f)
                if (!native.processFrame(state, inputFrame, outputFrame)) {
                    throw IOException("RNNoise final look-ahead flush failed.")
                }
                encodeOutputFrame(outputFrame, pendingFrames, encodedBuffer)
                stream.write(encoded, 0, pendingFrames * OUTPUT_CHANNELS * 2)
                writtenFrames += pendingFrames
                require(writtenFrames == outputFrames) { "RNNoise did not preserve the exact input duration." }
                stream.flush()
            }
            java.io.RandomAccessFile(temp, "rw").use { it.fd.sync() }
            checkActive()
            try {
                Files.move(temp.toPath(), output.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), output.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            temporary = null
            return CreatorRnnoiseResult(
                output, TARGET_SAMPLE_RATE, OUTPUT_CHANNELS, outputFrames,
                outputFrames * 1_000L / TARGET_SAMPLE_RATE
            )
        } finally {
            if (state != 0L) native.destroy(state)
            temporary?.delete()
            reader.close()
        }
    }

    private fun encodeOutputFrame(
        samples: FloatArray,
        validFrames: Int,
        buffer: ByteBuffer
    ) {
        buffer.clear()
        for (index in 0 until validFrames) {
            val sample = samples[index].roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            buffer.putShort(sample.toShort())
            buffer.putShort(sample.toShort())
        }
    }

    private fun wavHeader(dataBytes: Long): ByteArray =
        ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt((36L + dataBytes).toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(OUTPUT_CHANNELS.toShort())
            putInt(TARGET_SAMPLE_RATE)
            putInt(TARGET_SAMPLE_RATE * OUTPUT_CHANNELS * 2)
            putShort((OUTPUT_CHANNELS * 2).toShort())
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes.toInt())
        }.array()

    private companion object {
        const val TARGET_SAMPLE_RATE = 48_000
        const val OUTPUT_CHANNELS = 2
        const val RNNOISE_FRAME_SIZE = 480
        const val MIN_FREE_SPACE_BYTES = 8L * 1024L * 1024L
        const val MAX_RIFF_DATA_BYTES = 0xffff_ffffL - 36L
    }
}
