package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MithiTinySafetensorsHeaderReaderTest {
    @Test fun readsTensorNamesShapesDtypesAndMetadataWithoutLoadingPayload() {
        val file = safetensorsFile(
            """{"__metadata__":{"format":"pt"},"embedding":{"dtype":"F16","shape":[2,2],"data_offsets":[0,8]},"bias":{"dtype":"I8","shape":[2],"data_offsets":[8,10]}}""",
            ByteArray(10)
        )
        try {
            val header = MithiTinySafetensorsHeaderReader.read(file)
            assertEquals("pt", header.metadata["format"])
            assertEquals(10L, header.payloadBytes)
            assertEquals("F16", header.tensors["embedding"]?.dtype)
            assertEquals(listOf(2L, 2L), header.tensors["embedding"]?.shape)
            assertEquals(8L, header.tensors["embedding"]?.byteLength)
            assertEquals("I8", header.tensors["bias"]?.dtype)
        } finally {
            file.delete()
        }
    }

    @Test fun rejectsTruncatedHeader() {
        val file = safetensorsFile("""{"weight":{"dtype":"F16","shape":[1],"data_offsets":[0,2]}}""", ByteArray(1))
        try {
            assertThrows(IllegalArgumentException::class.java) {
                MithiTinySafetensorsHeaderReader.read(file)
            }
        } finally {
            file.delete()
        }
    }

    @Test fun rejectsOverlappingTensorPayloadRanges() {
        val file = safetensorsFile(
            """{"a":{"dtype":"F32","shape":[2],"data_offsets":[0,8]},"b":{"dtype":"F32","shape":[2],"data_offsets":[4,12]}}""",
            ByteArray(12)
        )
        try {
            assertThrows(IllegalArgumentException::class.java) {
                MithiTinySafetensorsHeaderReader.read(file)
            }
        } finally {
            file.delete()
        }
    }

    @Test fun rejectsPayloadOffsetsOutsideFile() {
        val file = safetensorsFile(
            """{"weight":{"dtype":"F32","shape":[2],"data_offsets":[0,16]}}""",
            ByteArray(8)
        )
        try {
            assertThrows(IllegalArgumentException::class.java) {
                MithiTinySafetensorsHeaderReader.read(file)
            }
        } finally {
            file.delete()
        }
    }

    @Test fun rejectsTensorShapeAndDtypeByteLengthMismatch() {
        val file = safetensorsFile(
            """{"weight":{"dtype":"F32","shape":[2],"data_offsets":[0,4]}}""",
            ByteArray(4)
        )
        try {
            assertThrows(IllegalArgumentException::class.java) {
                MithiTinySafetensorsHeaderReader.read(file)
            }
        } finally {
            file.delete()
        }
    }

    @Test fun rejectsUnindexedPayloadGapsAndTrailingBytes() {
        val gap = safetensorsFile(
            """{"a":{"dtype":"I8","shape":[1],"data_offsets":[1,2]}}""",
            ByteArray(2)
        )
        val trailing = safetensorsFile(
            """{"a":{"dtype":"I8","shape":[1],"data_offsets":[0,1]}}""",
            ByteArray(2)
        )
        try {
            assertThrows(IllegalArgumentException::class.java) { MithiTinySafetensorsHeaderReader.read(gap) }
            assertThrows(IllegalArgumentException::class.java) { MithiTinySafetensorsHeaderReader.read(trailing) }
        } finally {
            gap.delete()
            trailing.delete()
        }
    }

    @Test fun rejectsUnsupportedDtype() {
        val file = safetensorsFile(
            """{"weight":{"dtype":"INT4","shape":[2],"data_offsets":[0,1]}}""",
            ByteArray(1)
        )
        try {
            assertThrows(IllegalArgumentException::class.java) {
                MithiTinySafetensorsHeaderReader.read(file)
            }
        } finally {
            file.delete()
        }
    }

    @Test fun rejectsNegativeDimensionsAndExcessiveRank() {
        val negative = safetensorsFile(
            """{"weight":{"dtype":"F32","shape":[-1],"data_offsets":[0,0]}}""",
            ByteArray(0)
        )
        val rank = safetensorsFile(
            """{"weight":{"dtype":"F32","shape":[1,1,1,1,1,1,1,1,1],"data_offsets":[0,0]}}""",
            ByteArray(0)
        )
        try {
            assertThrows(IllegalArgumentException::class.java) { MithiTinySafetensorsHeaderReader.read(negative) }
            assertThrows(IllegalArgumentException::class.java) { MithiTinySafetensorsHeaderReader.read(rank) }
        } finally {
            negative.delete()
            rank.delete()
        }
    }

    private fun safetensorsFile(header: String, payload: ByteArray): File {
        val headerBytes = header.toByteArray(Charsets.UTF_8)
        val length = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(headerBytes.size.toLong()).array()
        return File.createTempFile("mithi-header-", ".safetensors").apply {
            writeBytes(length + headerBytes + payload)
        }
    }
}
