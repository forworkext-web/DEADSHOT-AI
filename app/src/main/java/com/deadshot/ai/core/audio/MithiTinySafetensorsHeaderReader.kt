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
                // Force overflow detection even though this reader does not allocate tensors.
                shape.fold(1L) { total, dimension -> Math.multiplyExact(total, dimension) }

                val offsets = tensor.optJSONArray("data_offsets")
                    ?: throw IllegalArgumentException("Safetensors tensor data offsets are missing.")
                require(offsets.length() == 2) { "Safetensors tensor data offsets must contain [start, end]." }
                val start = offsets.getLong(0)
                val end = offsets.getLong(1)
                require(start >= 0L && end >= start && end <= payloadBytes) {
                    "Safetensors tensor data offsets exceed the payload."
                }
                tensors[name] = SafetensorsTensorDescriptor(name, dtype, shape, start, end)
                if (end > start) ranges += start to end
            }

            require(tensors.isNotEmpty()) { "Safetensors file contains no tensor descriptors." }
            val orderedRanges = ranges.sortedBy { it.first }
            for (index in 1 until orderedRanges.size) {
                require(orderedRanges[index - 1].second <= orderedRanges[index].first) {
                    "Safetensors tensor payload ranges overlap."
                }
            }
            return SafetensorsHeader(tensors.toMap(), metadata.toMap(), payloadBytes)
        }
    }
}
