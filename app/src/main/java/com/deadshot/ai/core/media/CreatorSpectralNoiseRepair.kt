package com.deadshot.ai.core.media

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Offline STFT spectral-subtraction repair using an explicitly selected noise-only WAV.
 * It never guesses a noise profile. Input format and duration are preserved; processing
 * uses a bounded overlap-add ring rather than loading the full recording into memory.
 */
class CreatorSpectralNoiseRepair(
    private val fftSize: Int = 1024,
    private val hopSize: Int = 256
) {
    init {
        require(fftSize >= 256 && fftSize and (fftSize - 1) == 0)
        require(hopSize in 1 until fftSize)
    }

    fun repair(
        source: File,
        noiseOnlyProfile: File,
        destination: File,
        strength: Double = 0.85,
        checkActive: () -> Unit = {}
    ): File {
        require(strength in 0.1..1.0) { "Noise-repair strength must be between 0.1 and 1.0." }
        val input = CreatorPcmWavReader(source)
        val noise = CreatorPcmWavReader(noiseOnlyProfile)
        try {
            val format = input.format
            require(format.bitsPerSample == 16 && format.channels in 1..2 &&
                format.sampleRate in 8_000..96_000) {
                "Spectral repair supports only 16-bit mono/stereo PCM WAV at 8–96 kHz."
            }
            require(noise.format.sampleRate == format.sampleRate &&
                noise.format.channels == format.channels &&
                noise.format.bitsPerSample == format.bitsPerSample) {
                "Noise-only profile must match the narration sample rate, channel count and PCM format."
            }
            require(noise.format.frameCount >= format.sampleRate / 2L &&
                noise.format.frameCount <= format.sampleRate * MAX_PROFILE_SECONDS.toLong()) {
                "Noise-only profile must contain between 0.5 and $MAX_PROFILE_SECONDS seconds."
            }
            require(format.frameCount in 1..(format.sampleRate.toLong() * MAX_SOURCE_SECONDS)) {
                "Spectral repair is limited to $MAX_SOURCE_SECONDS seconds per source stem."
            }
            val target = destination.canonicalFile
            require(target != input.file && target != noise.file) { "Noise repair cannot overwrite an input file." }
            val parent = target.parentFile ?: error("Invalid noise-repair destination.")
            require(parent.exists() || parent.mkdirs()) { "Could not create noise-repair directory." }
            require(parent.usableSpace >= format.dataBytes + MIN_FREE_SPACE_BYTES) {
                "Not enough free storage for the repaired narration stem."
            }
            val noiseSpectrum = estimateNoise(noise, checkActive)
            val window = DoubleArray(fftSize) { index ->
                0.5 - 0.5 * cos(2.0 * PI * index / (fftSize - 1))
            }
            val sum = Array(format.channels) { DoubleArray(fftSize) }
            val weights = DoubleArray(fftSize)
            val real = DoubleArray(fftSize)
            val imag = DoubleArray(fftSize)
            val temp = File.createTempFile(".${target.name}.", ".part", parent)
            try {
                RandomAccessFile(temp, "rw").use { output ->
                    output.write(wavHeader(format.sampleRate, format.channels, format.dataBytes))
                    var start = 0L
                    var framesWritten = 0L
                    val encoded = ByteArray(hopSize * format.channels * 2)
                    while (start < format.frameCount) {
                        checkActive()
                        for (channel in 0 until format.channels) {
                            for (index in 0 until fftSize) {
                                val sample = input.sampleAt(start + index, channel).toDouble()
                                real[index] = sample * window[index]
                                imag[index] = 0.0
                            }
                            fft(real, imag, inverse = false)
                            for (bin in 0 until fftSize) {
                                val magnitude = sqrt(real[bin] * real[bin] + imag[bin] * imag[bin])
                                val noiseMagnitude = noiseSpectrum[channel][bin]
                                val gain = (1.0 - strength * noiseMagnitude / max(magnitude, EPSILON))
                                    .coerceIn(MIN_SPECTRAL_GAIN, 1.0)
                                real[bin] *= gain
                                imag[bin] *= gain
                            }
                            fft(real, imag, inverse = true)
                            for (index in 0 until fftSize) {
                                sum[channel][index] += real[index] * window[index]
                            }
                        }
                        for (index in 0 until fftSize) weights[index] += window[index] * window[index]

                        val count = min(hopSize.toLong(), format.frameCount - start).toInt()
                        var offset = 0
                        for (frame in 0 until count) {
                            for (channel in 0 until format.channels) {
                                val value = if (weights[frame] > EPSILON) {
                                    sum[channel][frame] / weights[frame]
                                } else {
                                    input.sampleAt(start + frame, channel).toDouble()
                                }.coerceIn(-1.0, 0.999969)
                                val pcm = (value * 32768.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                                encoded[offset++] = pcm.toByte()
                                encoded[offset++] = (pcm shr 8).toByte()
                            }
                        }
                        output.write(encoded, 0, offset)
                        framesWritten += count
                        for (channel in 0 until format.channels) {
                            System.arraycopy(sum[channel], hopSize, sum[channel], 0, fftSize - hopSize)
                            java.util.Arrays.fill(sum[channel], fftSize - hopSize, fftSize, 0.0)
                        }
                        System.arraycopy(weights, hopSize, weights, 0, fftSize - hopSize)
                        java.util.Arrays.fill(weights, fftSize - hopSize, fftSize, 0.0)
                        start += hopSize
                        if (framesWritten % (format.sampleRate * 2L) < hopSize) checkActive()
                    }
                    output.fd.sync()
                }
                require(temp.length() == 44L + format.dataBytes) { "Spectral repair produced an incomplete PCM WAV." }
                try {
                    java.nio.file.Files.move(temp.toPath(), target.toPath(),
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                } catch (_: Exception) {
                    java.nio.file.Files.move(temp.toPath(), target.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                }
                return target
            } catch (error: Exception) {
                temp.delete()
                throw error
            }
        } finally {
            noise.close()
            input.close()
        }
    }

    private fun estimateNoise(reader: CreatorPcmWavReader, checkActive: () -> Unit): Array<DoubleArray> {
        val channels = reader.format.channels
        val totals = Array(channels) { DoubleArray(fftSize) }
        val real = DoubleArray(fftSize)
        val imag = DoubleArray(fftSize)
        val window = DoubleArray(fftSize) { index ->
            0.5 - 0.5 * cos(2.0 * PI * index / (fftSize - 1))
        }
        var frames = 0
        var start = 0L
        while (start < reader.format.frameCount) {
            checkActive()
            for (channel in 0 until channels) {
                for (index in 0 until fftSize) {
                    real[index] = reader.sampleAt(start + index, channel).toDouble() * window[index]
                    imag[index] = 0.0
                }
                fft(real, imag, inverse = false)
                for (bin in 0 until fftSize) {
                    totals[channel][bin] += sqrt(real[bin] * real[bin] + imag[bin] * imag[bin])
                }
            }
            frames++
            start += hopSize
        }
        return Array(channels) { channel ->
            DoubleArray(fftSize) { bin -> totals[channel][bin] / frames.coerceAtLeast(1) }
        }
    }

    private fun fft(real: DoubleArray, imag: DoubleArray, inverse: Boolean) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val r = real[i]; real[i] = real[j]; real[j] = r
                val im = imag[i]; imag[i] = imag[j]; imag[j] = im
            }
        }
        var length = 2
        while (length <= n) {
            val angle = 2.0 * PI / length * if (inverse) 1.0 else -1.0
            val wLenR = cos(angle)
            val wLenI = kotlin.math.sin(angle)
            var start = 0
            while (start < n) {
                var wr = 1.0
                var wi = 0.0
                for (offset in 0 until length / 2) {
                    val even = start + offset
                    val odd = even + length / 2
                    val tr = real[odd] * wr - imag[odd] * wi
                    val ti = real[odd] * wi + imag[odd] * wr
                    real[odd] = real[even] - tr
                    imag[odd] = imag[even] - ti
                    real[even] += tr
                    imag[even] += ti
                    val nextWr = wr * wLenR - wi * wLenI
                    wi = wr * wLenI + wi * wLenR
                    wr = nextWr
                }
                start += length
            }
            length = length shl 1
        }
        if (inverse) for (i in 0 until n) {
            real[i] /= n
            imag[i] /= n
        }
    }

    private fun wavHeader(rate: Int, channels: Int, dataBytes: Long): ByteArray {
        val align = channels * 2
        return ByteArray(44).also { bytes ->
            fun ascii(at: Int, value: String) { value.toByteArray(Charsets.US_ASCII).copyInto(bytes, at) }
            fun u16(at: Int, value: Int) { bytes[at] = value.toByte(); bytes[at + 1] = (value shr 8).toByte() }
            fun u32(at: Int, value: Long) { for (index in 0..3) bytes[at + index] = (value shr (8 * index)).toByte() }
            ascii(0, "RIFF"); u32(4, 36L + dataBytes); ascii(8, "WAVE")
            ascii(12, "fmt "); u32(16, 16); u16(20, 1); u16(22, channels)
            u32(24, rate.toLong()); u32(28, rate.toLong() * align); u16(32, align); u16(34, 16)
            ascii(36, "data"); u32(40, dataBytes)
        }
    }

    private companion object {
        const val MAX_PROFILE_SECONDS = 30
        const val MAX_SOURCE_SECONDS = 120L
        const val MIN_FREE_SPACE_BYTES = 8L * 1024L * 1024L
        const val MIN_SPECTRAL_GAIN = 0.08
        const val EPSILON = 1.0e-9
    }
}
