package com.deadshot.ai.core.audio

/**
 * Asset roles for the pinned Mithi Tiny modular ONNX pipeline.
 *
 * The published ONNX graphs are executed on Android by ONNX Runtime through
 * the dynamic reader -> writer memory/KV -> decoder pipeline. Safetensors are
 * retained and validated as upstream reference weights, not passed to ORT.
 */
enum class MithiTinyAssetKind {
    NATIVE_SAFETENSORS_REFERENCE_WEIGHT,
    NATIVE_ONNX_GRAPH,
    NATIVE_REFERENCE_PIPELINE,
    NATIVE_TOKENIZER_OR_CONFIG,
    DOCUMENTATION_OR_LICENSE,
    UNKNOWN
}

object MithiTinyAssetPolicy {
    fun classify(relativePath: String): MithiTinyAssetKind {
        val input = relativePath.trim()
        if (input.isBlank() ||
            input.contains('\\') ||
            input.contains('\u0000') ||
            input.startsWith('/') ||
            Regex("^[A-Za-z]:").containsMatchIn(input)
        ) return MithiTinyAssetKind.UNKNOWN

        val path = input.removePrefix("mithi-tiny/")
        if (path.isBlank() || path.split('/').any { it.isBlank() || it == "." || it == ".." }) {
            return MithiTinyAssetKind.UNKNOWN
        }
        return when {
            path.startsWith("onnx/") &&
                (path.endsWith(".onnx") || path.endsWith(".onnx.gzasset")) ->
                MithiTinyAssetKind.NATIVE_ONNX_GRAPH
            path.endsWith(".safetensors") ->
                MithiTinyAssetKind.NATIVE_SAFETENSORS_REFERENCE_WEIGHT
            path.startsWith("english-g2p/") && path.endsWith(".json.gzasset") ->
                MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE
            path == "run.py" ->
                MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE
            path == "onnx/depth.bin.gzasset" ||
                path == "onnx/depth.json" ||
                path == "onnx/mithi.json" ||
                path == "onnx/voices.json" ->
                MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE
            path == "chars.json" || path == "config.json" ->
                MithiTinyAssetKind.NATIVE_TOKENIZER_OR_CONFIG
            path == "README.md" || path == "LICENSE" ->
                MithiTinyAssetKind.DOCUMENTATION_OR_LICENSE
            else -> MithiTinyAssetKind.UNKNOWN
        }
    }

    fun requireNativeGraph(relativePath: String) {
        require(classify(relativePath) == MithiTinyAssetKind.NATIVE_ONNX_GRAPH) {
            "Mithi Tiny runtime accepts only the pinned modular ONNX graph assets."
        }
    }

    fun requireNativeReference(relativePath: String) {
        require(classify(relativePath) in setOf(
            MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE,
            MithiTinyAssetKind.NATIVE_TOKENIZER_OR_CONFIG
        )) {
            "Mithi Tiny preprocessing requires its pinned config, depth and metadata assets."
        }
    }

    fun requireReferenceWeight(relativePath: String) {
        require(classify(relativePath) == MithiTinyAssetKind.NATIVE_SAFETENSORS_REFERENCE_WEIGHT) {
            "Only pinned Safetensors files may be used as upstream reference weights."
        }
    }
}
