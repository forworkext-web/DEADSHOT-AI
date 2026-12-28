package com.deadshot.ai.core.media

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class CreatorNoiseGateResult(
    val output: File,
    val frames: Long,
    val attenuatedFrames: Long,
    val thresholdDbfs: Float
)

/**
 * Lightweight offline level-based noise gate for 16-bit PCM narration.
 * This is NOT RNNoise or spectral denoising. It attenuates low-level sections only.
 * Processing is streamed in bounded blocks to suit low-memory Android devices.
 */
class CreatorPcmNoiseGate {
    fun process(
        source: File,
        destination: File,
        thresholdDbfs: Float = -48f,
        floorGain: Float = 0.18f,
        attackMs: Int = 20,
        releaseMs: Int = 120,
        checkActive: () -> Unit = {}
    ): CreatorNoiseGateResult {
        require(thresholdDbfs in -80f..-20f && floorGain in 0f..1f)
        require(attackMs in 1..500 && releaseMs in 1..2_000)
        val input = CreatorPcmWavReader(source)
        try {
            val format = input.format
            val output = destination.canonicalFile
            require(output != input.file) { "Noise-gate output must not overwrite its source." }
            val parent = output.parentFile ?: error("Output directory is missing.")
            require(parent.exists() || parent.mkdirs()) { "Could not create noise-gate output directory." }
            require(parent.usableSpace >= format.dataBytes + 1024L * 1024L) {
                "Insufficient free space for noise-gate output."
            }
            val temp = File.createTempFile("." + output.name + ".", ".part", parent)
            val threshold = Math.pow(10.0, thresholdDbfs.toDouble() / 20.0).toFloat()
            val attack = 1f / max(1f, attackMs * format.sampleRate / 1000f)
            val release = 1f / max(1f, releaseMs * format.sampleRate / 1000f)
            var gain = 1f
            var attenuated = 0L
            val blockFrames = 4_096
            try {
                FileOutputStream(temp).use { stream ->
                    stream.write(header(format.sampleRate, format.channels, format.dataBytes))
                    var frame = 0L
                    while (frame < format.frameCount) {
                        checkActive()
                        val count = min(blockFrames.toLong(), format.frameCount - frame).toInt()
                        val bytes = input.readRawFrames(frame, count)
                        val samples = ShortArray(bytes.size / 2)
                        var p = 0
                        for (i in samples.indices) {
                            samples[i] = ((bytes[p + 1].toInt() shl 8) or (bytes[p].toInt() and 0xff)).toShort()
                            p += 2
                        }
                        for (f in 0 until count) {
                            var energy = 0f
                            for (channel in 0 until format.channels) {
                                val sample = samples[f * format.channels + channel].toFloat() / 32768f
                                energy += sample * sample
                            }
                            val rms = sqrt(energy / format.channels)
                            val target = if (rms >= threshold) 1f else floorGain
                            val coefficient = if (target < gain) attack else release
                            gain += (target - gain) * coefficient
                            if (gain < 0.999f) attenuated++
                            for (channel in 0 until format.channels) {
                                val index = f * format.channels + channel
                                val scaled = (samples[index].toFloat() * gain).toInt().coerceIn(-32768, 32767)
                                val byteIndex = index * 2
                                bytes[byteIndex] = scaled.toByte()
                                bytes[byteIndex + 1] = (scaled shr 8).toByte()
                            }
                        }
                        stream.write(bytes)
                        frame += count
                    }
                    stream.flush()
                }
                RandomAccessFile(temp, "rw").use { it.fd.sync() }
                checkActive()
                try {
                    java.nio.file.Files.move(temp.toPath(), output.toPath(),
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                } catch (_: Exception) {
                    java.nio.file.Files.move(temp.toPath(), output.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                }
                return CreatorNoiseGateResult(output, format.frameCount, attenuated, thresholdDbfs)
            } catch (error: Exception) {
                temp.delete()
                throw error
            }
        } finally {
            input.close()
        }
    }

    private fun header(rate: Int, channels: Int, dataBytes: Long): ByteArray {
        val align = channels * 2
        return ByteArray(44).also { b ->
            fun ascii(at: Int, value: String) { value.toByteArray(Charsets.US_ASCII).copyInto(b, at) }
            fun u16(at: Int, value: Int) { b[at] = value.toByte(); b[at + 1] = (value shr 8).toByte() }
            fun u32(at: Int, value: Long) { for (i in 0..3) b[at + i] = (value shr (8 * i)).toByte() }
            ascii(0, "RIFF"); u32(4, 36L + dataBytes); ascii(8, "WAVE")
            ascii(12, "fmt "); u32(16, 16); u16(20, 1); u16(22, channels)
            u32(24, rate.toLong()); u32(28, rate.toLong() * align); u16(32, align); u16(34, 16)
            ascii(36, "data"); u32(40, dataBytes)
        }
    }
}
