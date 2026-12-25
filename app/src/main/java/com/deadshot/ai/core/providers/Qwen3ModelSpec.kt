package com.deadshot.ai.core.providers

/** Integrity-pinned Qwen3-1.7B Q4_K_M model selected as DEADSHOT's sole local LLM. */
internal object Qwen3ModelSpec {
    const val MODEL_ID = "qwen3-1.7b-q4km"
    const val FILE_NAME = "Qwen3-1.7B-Q4_K_M.gguf"
    const val DOWNLOAD_URL = "https://huggingface.co/ggml-org/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q4_K_M.gguf"
    const val SHA256 = "d2387ca2dbfee2ffabce7120d3770dadca0b293052bc2f0e138fdc940d9bc7b5"
    const val SIZE_BYTES = 1_282_439_264L
    const val TRAINED_CONTEXT_TOKENS = 32_768
    const val MOBILE_CONTEXT_TOKENS = 4_096
    const val DEFAULT_OUTPUT_TOKENS = 512
}
