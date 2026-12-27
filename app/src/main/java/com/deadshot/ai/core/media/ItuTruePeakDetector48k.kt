package com.deadshot.ai.core.media

import kotlin.math.abs

/**
 * Four-phase, 48-tap polyphase FIR oversampler from ITU-R BS.1770-5 Annex 2.
 *
 * The input is 48 kHz linear PCM. Each call advances one channel by one sample
 * and returns the largest absolute value among the four 192 kHz phases. The
 * 12-sample state is retained across calls so peaks spanning I/O blocks are not
 * lost. Call [flush] once at end-of-stream to include the FIR tail.
 *
 * This implements the Annex 2 recommended coefficient set; conformance to the
 * EBU Tech 3341 test suite must still be demonstrated separately before this
 * component is described as a certified meter.
 */
internal class ItuTruePeakDetector48k(channelCount: Int) {
    private val history = Array(channelCount.also { require(it in 1..8) }) { FloatArray(TAPS) }
    private var flushed = false

    fun process(channel: Int, sample: Float): Float {
        check(!flushed) { "True-peak detector has already been flushed." }
        require(channel in history.indices)
        require(sample.isFinite()) { "PCM input contains a non-finite sample." }
        val state = history[channel]
        for (index in TAPS - 1 downTo 1) state[index] = state[index - 1]
        state[0] = sample

        var peak = 0.0
        for (phase in 0 until PHASES) {
            var value = 0.0
            for (tap in 0 until TAPS) {
                value += COEFFICIENTS[tap][phase] * state[tap]
            }
            peak = maxOf(peak, abs(value))
        }
        return peak.toFloat()
    }

    fun flush(): Float {
        if (flushed) return 0f
        var peak = 0f
        repeat(TAPS) {
            for (channel in history.indices) {
                peak = maxOf(peak, process(channel, 0f))
            }
        }
        flushed = true
        return peak
    }

    private companion object {
        const val PHASES = 4
        const val TAPS = 12

        // ITU-R BS.1770-5 (11/2023), Annex 2, order-48 4-phase FIR
        // interpolating filter. Rows are tap order; columns are oversample phases.
        val COEFFICIENTS = arrayOf(
            doubleArrayOf( 0.0017089843750, -0.0291748046875, -0.0189208984375, -0.0083007812500),
            doubleArrayOf( 0.0109863281250,  0.0292968750000,  0.0330810546875,  0.0148925781250),
            doubleArrayOf(-0.0196533203125, -0.0517578125000, -0.0582275390625, -0.0266113281250),
            doubleArrayOf( 0.0332031250000,  0.0891113281250,  0.1015625000000,  0.0476074218750),
            doubleArrayOf(-0.0594482421875, -0.1665039062500, -0.2003173828125, -0.1022949218750),
            doubleArrayOf( 0.1373291015625,  0.4650878906250,  0.7797851562500,  0.9721679687500),
            doubleArrayOf( 0.9721679687500,  0.7797851562500,  0.4650878906250,  0.1373291015625),
            doubleArrayOf(-0.1022949218750, -0.2003173828125, -0.1665039062500, -0.0594482421875),
            doubleArrayOf( 0.0476074218750,  0.1015625000000,  0.0891113281250,  0.0332031250000),
            doubleArrayOf(-0.0266113281250, -0.0582275390625, -0.0517578125000, -0.0196533203125),
            doubleArrayOf( 0.0148925781250,  0.0330810546875,  0.0292968750000,  0.0109863281250),
            doubleArrayOf(-0.0083007812500, -0.0189208984375, -0.0291748046875,  0.0017089843750)
        )
    }
}
