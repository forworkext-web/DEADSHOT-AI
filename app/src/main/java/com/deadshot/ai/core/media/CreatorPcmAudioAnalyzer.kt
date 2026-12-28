package com.deadshot.ai.core.media

import java.io.RandomAccessFile
import kotlin.math.sqrt

data class CreatorPcmAudioAnalysis(
    val sampleRate: Int,
    val channels: Int,
    val frameCount: Long,
    val durationMillis: Long,
    val samplePeak: Float,
    val rms: Float,
    val clippedSampleCount: Long,
    val silentFrameCount: Long,
    /** EBU R128 / ITU-R BS.1770 integrated loudness; null for short, silent or unsupported-rate input. */
    val integratedLufs: Float? = null
) {
    val peakDbfs: Float get() = if (samplePeak <= 0f) Float.NEGATIVE_INFINITY else (20.0 * kotlin.math.log10(samplePeak.toDouble())).toFloat()
    val rmsDbfs: Float get() = if (rms <= 0f) Float.NEGATIVE_INFINITY else (20.0 * kotlin.math.log10(rms.toDouble())).toFloat()
}

/** Streaming PCM analyser for sample peak/RMS, clipping, silence and gated EBU R128 integrated loudness. */
class CreatorPcmAudioAnalyzer {
    fun analyze(file: java.io.File, checkActive: () -> Unit = {}): CreatorPcmAudioAnalysis {
        val reader = CreatorPcmWavReader(file)
        try {
            val format = reader.format
            val buffer = ByteArray(32 * 1024)
            var bytesRead = 0L
            var sumSquares = 0.0
            var samples = 0L
            var peak = 0f
            var clipped = 0L
            var silentFrames = 0L
            val loudness = if (format.sampleRate == EBU_SAMPLE_RATE) EbuR128Accumulator(format.channels) else null
            RandomAccessFile(reader.file, "r").use { input ->
                input.seek(format.dataOffset)
                while (bytesRead < format.dataBytes) {
                    checkActive()
                    val count = minOf(buffer.size.toLong(), format.dataBytes - bytesRead).toInt()
                    input.readFully(buffer, 0, count)
                    var frame = 0
                    while (frame < count) {
                        var framePeak = 0f
                        repeat(format.channels) { channel ->
                            val offset = frame + channel * 2
                            val sample = ((buffer[offset + 1].toInt() shl 8) or (buffer[offset].toInt() and 0xff)).toShort().toInt()
                            val normalized = sample / 32768f
                            val magnitude = kotlin.math.abs(normalized)
                            peak = maxOf(peak, magnitude)
                            framePeak = maxOf(framePeak, magnitude)
                            if (sample == Short.MIN_VALUE.toInt() || sample == Short.MAX_VALUE.toInt()) clipped += 1L
                            sumSquares += normalized.toDouble() * normalized.toDouble()
                            samples += 1L
                        }
                        if (framePeak <= SILENCE_THRESHOLD) silentFrames += 1L
                        loudness?.accept(buffer, frame, format.channels)
                        frame += format.bytesPerFrame
                    }
                    bytesRead += count
                }
            }
            return CreatorPcmAudioAnalysis(
                format.sampleRate, format.channels, format.frameCount,
                format.frameCount * 1_000L / format.sampleRate, peak,
                if (samples == 0L) 0f else sqrt(sumSquares / samples).toFloat(),
                clipped, silentFrames, loudness?.integratedLufs()
            )
        } finally { reader.close() }
    }

    private companion object {
        const val SILENCE_THRESHOLD = 0.0005f
        const val EBU_SAMPLE_RATE = 48_000
    }
}

/**
 * Streaming BS.1770 K-weighted block-energy meter for 48 kHz mono/stereo PCM.
 * Uses 400 ms blocks with 75% overlap, the -70 LUFS absolute gate and -10 LU
 * relative gate. It intentionally does not claim true-peak oversampling.
 */
private class EbuR128Accumulator(private val channels: Int) {
    private val blockFrames = 19_200
    private val hopFrames = 4_800
    private val ring = DoubleArray(blockFrames)
    private val blockEnergies = ArrayList<Double>()
    private val filters = Array(channels) { Array(2) { BiquadState() } }
    private var frameCount = 0L
    private var ringSum = 0.0

    fun accept(bytes: ByteArray, offset: Int, channelCount: Int) {
        var frameEnergy = 0.0
        repeat(channelCount) { channel ->
            val index = offset + channel * 2
            val sample = ((bytes[index + 1].toInt() shl 8) or (bytes[index].toInt() and 0xff)).toShort()
            val normalized = sample.toDouble() / 32768.0
            val highPassed = filters[channel][0].process(normalized, HIGH_PASS_B, HIGH_PASS_A)
            val weighted = filters[channel][1].process(highPassed, HIGH_SHELF_B, HIGH_SHELF_A)
            frameEnergy += weighted * weighted
        }
        val slot = (frameCount % blockFrames).toInt()
        if (frameCount >= blockFrames) ringSum -= ring[slot]
        ring[slot] = frameEnergy
        ringSum += frameEnergy
        frameCount++
        if (frameCount >= blockFrames && (frameCount - blockFrames) % hopFrames == 0L) {
            blockEnergies += ringSum / blockFrames
        }
    }

    fun integratedLufs(): Float? {
        val absoluteGate = blockEnergies.filter { loudness(it) >= ABSOLUTE_GATE_LUFS }
        if (absoluteGate.isEmpty()) return null
        val preliminaryMean = absoluteGate.average()
        val relativeThreshold = preliminaryMean * Math.pow(10.0, RELATIVE_GATE_LU / 10.0)
        val gated = absoluteGate.filter { it >= relativeThreshold }
        if (gated.isEmpty()) return null
        return loudness(gated.average()).toFloat()
    }

    private fun loudness(meanSquare: Double): Double =
        if (meanSquare <= 0.0) Double.NEGATIVE_INFINITY
        else -0.691 + 10.0 * kotlin.math.log10(meanSquare)

    private class BiquadState {
        private var x1 = 0.0
        private var x2 = 0.0
        private var y1 = 0.0
        private var y2 = 0.0

        fun process(input: Double, b: DoubleArray, a: DoubleArray): Double {
            val output = b[0] * input + b[1] * x1 + b[2] * x2 - a[1] * y1 - a[2] * y2
            x2 = x1
            x1 = input
            y2 = y1
            y1 = output
            return output
        }
    }

    private companion object {
        const val ABSOLUTE_GATE_LUFS = -70.0
        const val RELATIVE_GATE_LU = -10.0
        val HIGH_PASS_B = doubleArrayOf(1.0, -2.0, 1.0)
        val HIGH_PASS_A = doubleArrayOf(1.0, -1.99004745483398, 0.99007225036621)
        val HIGH_SHELF_B = doubleArrayOf(1.53512485958697, -2.69169618940638, 1.19839281085285)
        val HIGH_SHELF_A = doubleArrayOf(1.0, -1.69065929318241, 0.73248077421585)
    }
}
