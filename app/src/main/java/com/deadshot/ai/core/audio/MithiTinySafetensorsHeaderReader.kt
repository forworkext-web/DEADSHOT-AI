package com.deadshot.ai.core.audio

import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

data class SafetensorsTensorDescriptor(
    val name: String,
    val dtype: String,
    val shape: List<Long>,
    val dataStart: Long,
    val dataEndExclusive: Long
) {
    val byteLength: Long get() = dataEndExclusive - dataStart
}

data class SafetensorsHeader(
    val tensors: Map<String, SafetensorsTensorDescriptor>,
    val metadata: Map<String, String>,
    val payloadBytes: Long
)

/**
 * Reads and validates Safetensors metadata without loading tensor payloads.
 *
 * This is a bounded schema-inspection primitive for the Mithi Tiny native
 * adapter. It does not dequantize weights or execute the model.
 */
object MithiTinySafetensorsHeaderReader {
    const val MAX_HEADER_BYTES = 16L * 1024L * 1024L
    const val MAX_TENSOR_COUNT = 50_000
    const val MAX_RANK = 8

    private val DTYPE_BYTES = mapOf(
        "BOOL" to 1L, "U8" to 1L, "I8" to 1L,
        "F8_E4M3" to 1L, "F8_E5M2" to 1L, "F8_E4M3FN" to 1L,
        "F8_E4M3FNUZ" to 1L, "F8_E5M2FNUZ" to 1L, "F8_E8M0" to 1L,
        "U16" to 2L, "I16" to 2L, "F16" to 2L, "BF16" to 2L,
        "U32" to 4L, "I32" to 4L, "F32" to 4L,
        "U64" to 8L, "I64" to 8L, "F64" to 8L
    )

    fun read(file: File): SafetensorsHeader {
        require(file.isFile) { "Safetensors file is missing." }
        RandomAccessFile(file, "r").use { input ->
            val fileLength = input.length()
            require(fileLength >= 8L) { "Safetensors file is truncated before its header length." }

            val lengthBytes = ByteArray(8)
            input.readFully(lengthBytes)
            val headerLength = ByteBuffer.wrap(lengthBytes).order(ByteOrder.LITTLE_ENDIAN).long
            require(headerLength in 2L..MAX_HEADER_BYTES) { "Safetensors header length is outside the supported bound." }
            require(headerLength <= fileLength - 8L) { "Safetensors header extends beyond the file." }

            val headerBytes = ByteArray(headerLength.toInt())
            input.readFully(headerBytes)
            val headerText = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(headerBytes))
                .toString()
            val root = JSONObject(headerText)
            val payloadBytes = fileLength - 8L - headerLength
            val metadataObject = root.optJSONObject("__metadata__")
            val metadata = linkedMapOf<String, String>()
            if (metadataObject != null) {
                val keys = metadataObject.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = metadataObject.opt(key)
                    require(value is String) { "Safetensors metadata values must be strings." }
                    metadata[key] = value
                }
            }

            val tensors = linkedMapOf<String, SafetensorsTensorDescriptor>()
            val ranges = mutableListOf<Pair<Long, Long>>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val name = keys.next()
                if (name == "__metadata__") continue
                require(name.isNotBlank()) { "Safetensors tensor name is blank." }
                require(tensors.size < MAX_TENSOR_COUNT) { "Safetensors tensor count exceeds the supported bound." }
                val tensor = root.optJSONObject(name)
                    ?: throw IllegalArgumentException("Safetensors tensor entry is not an object.")
                val dtype = tensor.optString("dtype")
                require(dtype.isNotBlank() && dtype != "null") { "Safetensors tensor dtype is missing." }

                val shapeJson = tensor.optJSONArray("shape")
                    ?: throw IllegalArgumentException("Safetensors tensor shape is missing.")
                require(shapeJson.length() <= MAX_RANK) { "Safetensors tensor rank exceeds the supported bound." }
                val shape = buildList {
                    for (index in 0 until shapeJson.length()) {
                        val dimension = shapeJson.getLong(index)
                        require(dimension >= 0L) { "Safetensors tensor dimensions cannot be negative." }
                        add(dimension)
                    }
                }
                // Safetensors offsets are byte ranges. Validate shape × dtype width
                // before any native backend is allowed to map or allocate the tensor.
                val elements = shape.fold(1L) { total, dimension ->
                    Math.multiplyExact(total, dimension)
                }
                val bytesPerElement = DTYPE_BYTES[dtype]
                    ?: throw IllegalArgumentException("Unsupported Safetensors dtype: $dtype")
                val expectedBytes = Math.multiplyExact(elements, bytesPerElement)

                val offsets = tensor.optJSONArray("data_offsets")
                    ?: throw IllegalArgumentException("Safetensors tensor data offsets are missing.")
                require(offsets.length() == 2) { "Safetensors tensor data offsets must contain [start, end]." }
                val start = offsets.getLong(0)
                val end = offsets.getLong(1)
                require(start >= 0L && end >= start && end <= payloadBytes) {
                    "Safetensors tensor data offsets exceed the payload."
                }
                require(end - start == expectedBytes) {
                    "Safetensors tensor byte range does not match its shape and dtype."
                }
                tensors[name] = SafetensorsTensorDescriptor(name, dtype, shape, start, end)
                if (end > start) ranges += start to end
            }

            require(tensors.isNotEmpty()) { "Safetensors file contains no tensor descriptors." }
            val orderedRanges = ranges.sortedBy { it.first }
            var nextExpectedOffset = 0L
            for ((start, end) in orderedRanges) {
                require(start == nextExpectedOffset) {
                    "Safetensors tensor payload contains an overlap or an unindexed gap."
                }
                nextExpectedOffset = end
            }
            require(nextExpectedOffset == payloadBytes) {
                "Safetensors payload contains trailing bytes not covered by a tensor."
            }
            return SafetensorsHeader(tensors.toMap(), metadata.toMap(), payloadBytes)
        }
    }
}
