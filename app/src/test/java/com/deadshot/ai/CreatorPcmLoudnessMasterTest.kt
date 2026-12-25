package com.deadshot.ai

import com.deadshot.ai.core.media.CreatorPcmLoudnessMaster
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.sin

class CreatorPcmLoudnessMasterTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun measuresIntegratedLufsAndStagesGainWithoutExceedingInterSampleCeiling() {
        val source = temporary.newFile("tone.wav")
        val output = temporary.root.resolve("master.wav")
        writeStereoTone(source, seconds = 2, amplitude = 0.10f)
        val master = CreatorPcmLoudnessMaster()
        val before = master.analyze(source)
        assertTrue(before.integratedLufs.isFinite())
        assertTrue(before.truePeakDbtpEstimate.isFinite())

        val result = master.masterToWav(
            source = source,
            destination = output,
            targetIntegratedLufs = -14.0f,
            targetTruePeakDbtp = -1.0f
        )

        assertTrue(output.isFile)
        assertEquals(-14.0f, result.after.integratedLufs, 0.5f)
        assertTrue(result.after.truePeakDbtpEstimate <= -0.85f)
        assertTrue(result.after.samplePeakDbfs < 0.0f)
        assertTrue(result.appliedGainDb > 0.0f)
    }

    @Test
    fun rejectsNonStereoOrNon48KhzInput() {
        val source = temporary.newFile("unsupported.wav")
        writeMonoTone(source, seconds = 1)
        try {
            CreatorPcmLoudnessMaster().analyze(source)
            throw AssertionError("Mono input must not be labelled as the stereo production loudness profile.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("48 kHz stereo"))
        }
    }

    private fun writeStereoTone(file: java.io.File, seconds: Int, amplitude: Float) {
        val frames = 48_000 * seconds
        RandomAccessFile(file, "rw").use { out ->
            writeHeader(out, 48_000, 2, frames)
            for (frame in 0 until frames) {
                val value = (sin(2.0 * PI * 1_000.0 * frame / 48_000.0) * amplitude * 32767.0).toInt()
                out.writeShortLE(value)
                out.writeShortLE(value)
            }
        }
    }

    private fun writeMonoTone(file: java.io.File, seconds: Int) {
        val frames = 44_100 * seconds
        RandomAccessFile(file, "rw").use { out ->
            writeHeader(out, 44_100, 1, frames)
            repeat(frames) { out.writeShortLE(1_000) }
        }
    }

    private fun writeHeader(out: RandomAccessFile, rate: Int, channels: Int, frames: Int) {
        val bytes = frames * channels * 2
        out.writeBytes("RIFF"); out.writeIntLE(36 + bytes); out.writeBytes("WAVEfmt ")
        out.writeIntLE(16); out.writeShortLE(1); out.writeShortLE(channels)
        out.writeIntLE(rate); out.writeIntLE(rate * channels * 2)
        out.writeShortLE(channels * 2); out.writeShortLE(16)
        out.writeBytes("data"); out.writeIntLE(bytes)
    }

    private fun RandomAccessFile.writeIntLE(value: Int) {
        write(value and 0xff); write((value ushr 8) and 0xff)
        write((value ushr 16) and 0xff); write((value ushr 24) and 0xff)
    }
    private fun RandomAccessFile.writeShortLE(value: Int) {
        write(value and 0xff); write((value ushr 8) and 0xff)
    }
}
