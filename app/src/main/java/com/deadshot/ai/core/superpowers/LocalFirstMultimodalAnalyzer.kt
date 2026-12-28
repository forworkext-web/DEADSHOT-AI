package com.deadshot.ai.core.superpowers

import kotlinx.coroutines.CancellationException

/**
 * Local-first multimodal execution with a bounded remote fallback.
 *
 * The local adapter always runs first. A verified remote provider is used only
 * when local analysis fails or the owner's question requires non-text visual
 * reasoning that OCR cannot provide. The remote adapter independently checks
 * that the owner-started Android screen-share session is active and the owner
 * has enabled Gemini visual access for that session.
 */
class LocalFirstMultimodalAnalyzer(
    private val local: MultimodalAnalyzer,
    private val remote: MultimodalAnalyzer?,
    private val remoteAvailable: () -> Boolean
) : MultimodalAnalyzer {
    override val remoteOnly: Boolean = false

    override suspend fun analyze(references: List<String>, prompt: String): MultimodalAnalysis {
        val localOutcome = analyzeSafely(local, references, prompt)
        val localResult = localOutcome.getOrNull()
        val shouldUseRemote = localResult == null || needsNonTextVisualReasoning(prompt, localResult)

        if (!shouldUseRemote || remote == null || !runCatching { remoteAvailable() }.getOrDefault(false)) {
            return localResult ?: throw requireNotNull(localOutcome.exceptionOrNull()) {
                "Local multimodal analysis did not return a result."
            }
        }

        val remoteOutcome = analyzeSafely(remote, references, prompt)
        val remoteResult = remoteOutcome.getOrNull()
        if (remoteResult == null) {
            if (localResult != null) {
                return localResult.copy(
                    modalityNotes = localResult.modalityNotes + (
                        "remote_fallback" to "Remote visual analysis was unavailable or not authorized; the local result was retained."
                    )
                )
            }
            val failure = remoteOutcome.exceptionOrNull()
                ?: localOutcome.exceptionOrNull()
                ?: IllegalStateException("Both local and online multimodal analysis failed.")
            localOutcome.exceptionOrNull()?.takeIf { it !== failure }?.let(failure::addSuppressed)
            throw failure
        }

        if (localResult == null) {
            return remoteResult.copy(
                modalityNotes = remoteResult.modalityNotes + (
                    "routing" to "Local-first execution failed; a verified online provider completed the fallback."
                )
            )
        }

        val combinedNotes = buildMap {
            localResult.modalityNotes.forEach { (key, value) -> put("local_$key", value) }
            remoteResult.modalityNotes.forEach { (key, value) -> put("remote_$key", value) }
            put("routing", "Local analysis ran first; online visual reasoning was added for non-text details.")
        }
        return MultimodalAnalysis(
            summary = "LOCAL OCR AND REASONING:\n${localResult.summary}\n\nONLINE VISUAL ANALYSIS:\n${remoteResult.summary}",
            modalityNotes = combinedNotes
        )
    }

    private suspend fun analyzeSafely(
        analyzer: MultimodalAnalyzer,
        references: List<String>,
        prompt: String
    ): Result<MultimodalAnalysis> = try {
        Result.success(analyzer.analyze(references, prompt))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun needsNonTextVisualReasoning(prompt: String, local: MultimodalAnalysis): Boolean {
        if (OCR_LIMITATION.containsMatchIn(local.summary)) return true
        return VISUAL_INTENT.containsMatchIn(prompt)
    }

    private companion object {
        val OCR_LIMITATION = Regex("(?i)(no readable.{0,40}text|does not infer non-text|no text was detected)")
        val VISUAL_INTENT = Regex(
            """(?i)(\b(color|colour|layout|icon|button|control|position|tap|click|appearance|shape|visual|object|where.*tap|what.*shown|describe.*screen)\b|রং|আইকন|বাটন|কন্ট্রোল|কোথায়|কোথায়|ট্যাপ|ক্লিক|দেখতে কেমন|কী দেখা যাচ্ছে|কি দেখা যাচ্ছে)"""
        )
    }
}
