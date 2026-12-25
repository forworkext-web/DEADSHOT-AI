package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MithiTinyAssetPolicyTest {
    @Test fun safetensorsAreNativeWeights() {
        assertEquals(
            MithiTinyAssetKind.NATIVE_SAFETENSORS_WEIGHT,
            MithiTinyAssetPolicy.classify("mithi-tiny/decoder.safetensors")
        )
    }

    @Test fun runPyIsNativeReferencePipeline() {
        assertEquals(
            MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE,
            MithiTinyAssetPolicy.classify("mithi-tiny/run.py")
        )
    }

    @Test fun tokenizerAndConfigAreNativeInputs() {
        assertEquals(
            MithiTinyAssetKind.NATIVE_TOKENIZER_OR_CONFIG,
            MithiTinyAssetPolicy.classify("mithi-tiny/chars.json")
        )
    }

    @Test fun browserDemoOnnxCannotBeUsedAsNativeWeight() {
        assertEquals(
            MithiTinyAssetKind.BROWSER_DEMO_GRAPH,
            MithiTinyAssetPolicy.classify("mithi-tiny/onnx/decoder.onnx.gzasset")
        )
        assertThrows(IllegalArgumentException::class.java) {
            MithiTinyAssetPolicy.requireNativeWeight("mithi-tiny/onnx/decoder.onnx.gzasset")
        }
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
