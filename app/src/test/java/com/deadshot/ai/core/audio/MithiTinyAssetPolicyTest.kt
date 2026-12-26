package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MithiTinyAssetPolicyTest {
    @Test fun safetensorsRemainPinnedReferenceWeights() {
        assertEquals(
            MithiTinyAssetKind.NATIVE_SAFETENSORS_REFERENCE_WEIGHT,
            MithiTinyAssetPolicy.classify("mithi-tiny/decoder.safetensors")
        )
        MithiTinyAssetPolicy.requireReferenceWeight("mithi-tiny/decoder.safetensors")
    }

    @Test fun referencePipelineAndTokenizerMetadataAreClassified() {
        assertEquals(
            MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE,
            MithiTinyAssetPolicy.classify("mithi-tiny/run.py")
        )
        assertEquals(
            MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE,
            MithiTinyAssetPolicy.classify("mithi-tiny/onnx/mithi.json")
        )
        assertEquals(
            MithiTinyAssetKind.NATIVE_TOKENIZER_OR_CONFIG,
            MithiTinyAssetPolicy.classify("mithi-tiny/config.json")
        )
    }

    @Test fun modularOnnxGraphsAreNativeRuntimeInputs() {
        val path = "mithi-tiny/onnx/decoder.onnx.gzasset"
        assertEquals(MithiTinyAssetKind.NATIVE_ONNX_GRAPH, MithiTinyAssetPolicy.classify(path))
        MithiTinyAssetPolicy.requireNativeGraph(path)
        assertThrows(IllegalArgumentException::class.java) {
            MithiTinyAssetPolicy.requireReferenceWeight(path)
        }
    }

    @Test fun pinnedEnglishG2pLexiconsAreNativePreprocessingInputs() {
        assertEquals(
            MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE,
            MithiTinyAssetPolicy.classify("mithi-tiny/english-g2p/us_gold.json.gzasset")
        )
        MithiTinyAssetPolicy.requireNativeReference("mithi-tiny/english-g2p/us_silver.json.gzasset")
        MithiTinyAssetPolicy.requireNativeReference("mithi-tiny/english-g2p/pos/en_pos_tagger.bin.gzasset")
    }

    @Test fun pathTraversalIsRejected() {
        assertEquals(MithiTinyAssetKind.UNKNOWN, MithiTinyAssetPolicy.classify("../decoder.safetensors"))
    }

    @Test fun windowsTraversalAndDrivePathsAreRejected() {
        assertEquals(
            MithiTinyAssetKind.UNKNOWN,
            MithiTinyAssetPolicy.classify("mithi-tiny\\..\\decoder.safetensors")
        )
        assertEquals(
            MithiTinyAssetKind.UNKNOWN,
            MithiTinyAssetPolicy.classify("C:/models/decoder.safetensors")
        )
    }

    @Test fun dotSegmentsAndEmptySegmentsAreRejected() {
        assertEquals(
            MithiTinyAssetKind.UNKNOWN,
            MithiTinyAssetPolicy.classify("mithi-tiny/./decoder.safetensors")
        )
        assertEquals(
            MithiTinyAssetKind.UNKNOWN,
            MithiTinyAssetPolicy.classify("mithi-tiny//decoder.safetensors")
        )
    }
}
