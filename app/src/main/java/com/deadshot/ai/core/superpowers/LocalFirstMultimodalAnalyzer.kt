package com.deadshot.ai.core.superpowers

/**
 * Android screen sharing uses one change-gated on-device analyzer. Gemini is
 * deliberately not a background frame fallback; screen pixels and OCR text
 * remain on-device through this pipeline.
 */
class LocalFirstMultimodalAnalyzer(
    private val local: MultimodalAnalyzer
) : MultimodalAnalyzer {
    override val remoteOnly: Boolean = false
    override suspend fun analyze(references: List<String>, prompt: String): MultimodalAnalysis =
        local.analyze(references, prompt)
}
