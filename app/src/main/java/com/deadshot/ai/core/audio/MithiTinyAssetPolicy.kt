package com.deadshot.ai.core.audio

/**
 * Mithi's ONNX directory is published for its browser demo, not as a complete
 * Android TTS graph. Keep these assets out of native inference selection.
 */
enum class MithiTinyAssetKind {
    NATIVE_SAFETENSORS_WEIGHT,
    NATIVE_REFERENCE_PIPELINE,
    NATIVE_TOKENIZER_OR_CONFIG,
    BROWSER_DEMO_GRAPH,
    DOCUMENTATION_OR_LICENSE,
    UNKNOWN
}

object MithiTinyAssetPolicy {
    fun classify(relativePath: String): MithiTinyAssetKind {
        val path = relativePath.trim().removePrefix("mithi-tiny/")
        if (path.isBlank() || path.startsWith("/") || path.split('/').any { it == ".." }) {
            return MithiTinyAssetKind.UNKNOWN
        }
        return when {
            path.startsWith("onnx/") && (path.endsWith(".onnx") || path.endsWith(".onnx.gzasset")) ->
                MithiTinyAssetKind.BROWSER_DEMO_GRAPH
            path.endsWith(".safetensors") ->
                MithiTinyAssetKind.NATIVE_SAFETENSORS_WEIGHT
            path == "run.py" ->
                MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE
            path == "chars.json" || path == "config.json" ->
                MithiTinyAssetKind.NATIVE_TOKENIZER_OR_CONFIG
            path == "README.md" || path == "LICENSE" ->
                MithiTinyAssetKind.DOCUMENTATION_OR_LICENSE
            else -> MithiTinyAssetKind.UNKNOWN
        }
    }

    fun requireNativeWeight(relativePath: String) {
        require(classify(relativePath) == MithiTinyAssetKind.NATIVE_SAFETENSORS_WEIGHT) {
            "Mithi Tiny Android native inference accepts the published Safetensors weights only; browser-demo ONNX graphs are not valid native model inputs."
        }
    }

    fun requireNativeReference(relativePath: String) {
        require(classify(relativePath) in setOf(
            MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE,
            MithiTinyAssetKind.NATIVE_TOKENIZER_OR_CONFIG
        )) {
            "Mithi Tiny preprocessing must follow the published run.py, tokenizer and config assets. Browser-demo ONNX graphs cannot replace that pipeline."
        }
    }
}
