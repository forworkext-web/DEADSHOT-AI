package com.deadshot.ai.core.media

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

data class CreatorLoudnessMeasurement(
    val integratedLufs: Float,
    val truePeakDbtpEstimate: Float,
    val samplePeakDbfs: Float,
    val frameCount: Long,
    val durationMillis: Long
)

data class CreatorLoudnessMasterResult(
    val output: File,
    val before: CreatorLoudnessMeasurement,
    val after: CreatorLoudnessMeasurement,
    val appliedGainDb: Float,
    val targetIntegratedLufs: Float,
    val targetTruePeakDbtp: Float,
    val peakLimited: Boolean
)

/**
 * Bounded-memory EBU-R128-style stereo loudness analysis and gain staging for
 * the app's 48 kHz PCM production path. K-weighted 400 ms blocks use 100 ms hops,
 * absolute -70 LUFS and relative -10 LU gating. Inter-sample peak is estimated
 * with 4x cubic interpolation; it is deliberately labelled an estimate rather
 * than a standards-certified oversampled true-peak measurement.
 */
class CreatorPcmLoudnessMaster {
    fun analyze(file: File, checkActive: () -> Unit = {}): CreatorLoudnessMeasurement {
        val reader = CreatorPcmWavReader(file)
        try {
            val format = reader.format
            require(format.sampleRate == SAMPLE_RATE && format.channels == CHANNELS) {
                "LUFS mastering requires 48 kHz stereo PCM WAV."
            }
            val filters = Array(CHANNELS) { KWeighting48k() }
            val windowFrames = SAMPLE_RATE * WINDOW_MILLIS / 1_000
            val hopFrames = SAMPLE_RATE * HOP_MILLIS / 1_000
            val energyRing = Array(CHANNELS) { DoubleArray(windowFrames) }
            val runningEnergy = DoubleArray(CHANNELS)
            val blockEnergies = ArrayList<Double>()
            var ringIndex = 0
            var samplePeak = 0.0
            var truePeak = 0.0

            for (frame in 0 until format.frameCount) {
                if (frame % CHECK_INTERVAL_FRAMES == 0L) checkActive()
                for (channel in 0 until CHANNELS) {
                    val current = reader.sampleAt(frame, channel).toDouble()
                    samplePeak = maxOf(samplePeak, abs(current))
                    val previous = reader.sampleAt(frame - 1L, channel).toDouble()
                    val next = reader.sampleAt(frame + 1L, channel).toDouble()
                    val next2 = reader.sampleAt(frame + 2L, channel).toDouble()
                    for (phase in 0..3) {
                        val t = phase * 0.25
                        val peak = cubic(previous, current, next, next2, t)
                        truePeak = maxOf(truePeak, abs(peak))
                    }
                    val weighted = filters[channel].process(current)
                    val square = weighted * weighted
                    runningEnergy[channel] += square - energyRing[channel][ringIndex]
                    energyRing[channel][ringIndex] = square
                }
                ringIndex = (ringIndex + 1) % windowFrames
                if (frame + 1L >= windowFrames && (frame + 1L - windowFrames) % hopFrames == 0L) {
                    val energy = (runningEnergy[0] + runningEnergy[1]) / windowFrames
                    if (energy > 0.0) blockEnergies += energy
                }
            }
            val absoluteGate = lufsToEnergy(ABSOLUTE_GATE_LUFS)
            val absoluteBlocks = blockEnergies.filter { it >= absoluteGate }
            require(absoluteBlocks.isNotEmpty()) { "Audio is silent or below the integrated loudness measurement gate." }
            val preliminary = absoluteBlocks.average()
            val relativeGate = preliminary * RELATIVE_GATE_RATIO
            val gated = absoluteBlocks.filter { it >= relativeGate }
            require(gated.isNotEmpty()) { "No audio blocks remain after relative loudness gating." }
            val integrated = energyToLufs(gated.average())
            return CreatorLoudnessMeasurement(
                integratedLufs = integrated.toFloat(),
                truePeakDbtpEstimate = amplitudeToDb(truePeak).toFloat(),
                samplePeakDbfs = amplitudeToDb(samplePeak).toFloat(),
                frameCount = format.frameCount,
                durationMillis = format.frameCount * 1_000L / format.sampleRate
            )
        } finally {
            reader.close()
        }
    }

    fun masterToWav(
        source: File,
        destination: File,
        targetIntegratedLufs: Float = -14.0f,
        targetTruePeakDbtp: Float = -1.0f,
        maxGainDb: Float = 12.0f,
        checkActive: () -> Unit = {}
    ): CreatorLoudnessMasterResult {
        require(targetIntegratedLufs in -24.0f..-8.0f) { "Target integrated loudness must be between -24 and -8 LUFS." }
        require(targetTruePeakDbtp in -6.0f..-0.1f) { "True-peak ceiling must be between -6 and -0.1 dBTP." }
        require(maxGainDb in 0.0f..18.0f) { "Maximum gain must be between 0 and 18 dB." }
        val before = analyze(source, checkActive)
        val requestedGain = (targetIntegratedLufs - before.integratedLufs).coerceAtMost(maxGainDb)
        val peakLimitedGain = targetTruePeakDbtp - before.truePeakDbtpEstimate
        val appliedGain = minOf(requestedGain, peakLimitedGain)
        val peakLimited = appliedGain + 0.01f < requestedGain
        val linearGain = 10.0.pow(appliedGain.toDouble() / 20.0).toFloat()
        val input = CreatorPcmWavReader(source)
        try {
            val format = input.format
            val output = destination.canonicalFile
            require(input.file != output) { "Loudness master cannot overwrite its source." }
            val parent = output.parentFile ?: error("Invalid loudness-master destination.")
            require(parent.exists() || parent.mkdirs()) { "Could not create loudness-master directory." }
            require(parent.usableSpace >= format.dataBytes + 8L * 1024L * 1024L) {
                "Not enough free space for a safe loudness master."
            }
            val temp = File.createTempFile(".${output.name}.", ".part", parent)
            try {
                FileOutputStream(temp).use { stream ->
                    stream.write(wavHeader(format.sampleRate, format.channels, format.dataBytes))
                    RandomAccessFile(input.file, "r").use { raw ->
                        raw.seek(format.dataOffset)
                        val buffer = ByteArray(BLOCK_BYTES)
                        var processed = 0L
                        while (processed < format.dataBytes) {
                            checkActive()
                            val count = minOf(buffer.size.toLong(), format.dataBytes - processed).toInt()
                            raw.readFully(buffer, 0, count)
                            var offset = 0
                            while (offset + 1 < count) {
                                val sample = ((buffer[offset + 1].toInt() shl 8) or (buffer[offset].toInt() and 0xff)).toShort().toInt()
                                val scaled = sample * linearGain
                                require(scaled in -32768.0f..32767.0f) {
                                    "Loudness gain would clip PCM; reduce the requested target or true-peak ceiling."
                                }
                                val value = scaled.roundToInt()
                                buffer[offset] = value.toByte()
                                buffer[offset + 1] = (value shr 8).toByte()
                                offset += 2
                            }
                            stream.write(buffer, 0, count)
                            processed += count
                        }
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
                val after = analyze(output, checkActive)
                require(after.truePeakDbtpEstimate <= targetTruePeakDbtp + 0.15f) {
                    "Post-master inter-sample peak estimate exceeds the configured ceiling."
                }
                return CreatorLoudnessMasterResult(
                    output, before, after, appliedGain, targetIntegratedLufs,
                    targetTruePeakDbtp, peakLimited
                )
            } catch (error: Exception) {
                temp.delete()
                throw error
            }
        } finally {
            input.close()
        }
    }

    private class KWeighting48k {
        private val shelf = Biquad(
            1.53512485958697, -2.69169618940638, 1.19839281085285,
            -1.69065929318241, 0.73248077421585
        )
        private val highPass = Biquad(
            1.0, -2.0, 1.0, -1.99004745483398, 0.99007225036621
        )
        fun process(sample: Double): Double = highPass.process(shelf.process(sample))
    }

    private class Biquad(
        private val b0: Double, private val b1: Double, private val b2: Double,
        private val a1: Double, private val a2: Double
    ) {
        private var x1 = 0.0
        private var x2 = 0.0
        private var y1 = 0.0
        private var y2 = 0.0
        fun process(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }
    }

    private fun cubic(p0: Double, p1: Double, p2: Double, p3: Double, t: Double): Double {
        val t2 = t * t
        val t3 = t2 * t
        return 0.5 * ((2.0 * p1) + (-p0 + p2) * t +
            (2.0 * p0 - 5.0 * p1 + 4.0 * p2 - p3) * t2 +
            (-p0 + 3.0 * p1 - 3.0 * p2 + p3) * t3)
    }

    private fun lufsToEnergy(lufs: Double): Double = 10.0.pow((lufs + 0.691) / 10.0)
    private fun energyToLufs(energy: Double): Double = -0.691 + 10.0 * log10(energy)
    private fun amplitudeToDb(amplitude: Double): Double =
        if (amplitude <= 0.0) Double.NEGATIVE_INFINITY else 20.0 * log10(amplitude)

    private fun wavHeader(rate: Int, channels: Int, dataBytes: Long): ByteArray {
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

    private companion object {
        const val SAMPLE_RATE = 48_000
        const val CHANNELS = 2
        const val WINDOW_MILLIS = 400
        const val HOP_MILLIS = 100
        const val ABSOLUTE_GATE_LUFS = -70.0
        const val RELATIVE_GATE_RATIO = 0.1
        const val CHECK_INTERVAL_FRAMES = 4_096L
        const val BLOCK_BYTES = 32 * 1024
    }
}
