package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.media.CreatorTesseractDataStore
import com.deadshot.ai.core.media.CreatorTesseractOcrEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Real local OCR skill. Invocation must contain an app-private IMAGE_PATH and optional LANG. */
class CreatorTesseractOcrSkill(private val dataStore: CreatorTesseractDataStore) : DeadshotSkill {
    override val id = "tesseract_ocr"
    override val displayName = "Tesseract 5 Local OCR"

    override suspend fun execute(task: BrainTask): Result<String> = withContext(Dispatchers.IO) {
        try {
            require(task.skillId == id) { "Task skill ID does not match Tesseract OCR." }
            val path = IMAGE_PATH.find(task.instruction)?.groupValues?.get(1)
                ?: throw IllegalArgumentException("OCR task requires IMAGE_PATH: followed by an app-private image path.")
            val language = LANGUAGE.find(task.instruction)?.groupValues?.get(1) ?: "eng"
            val image = File(path).canonicalFile
            val allowedRoots = listOf(dataStore.appFilesDirectory, dataStore.appCacheDirectory).map { it.canonicalFile }
            require(allowedRoots.any { image.path.startsWith(it.path + File.separator) }) {
                "OCR skill accepts only app-private files/cache entries."
            }
            dataStore.ensureLanguagesAvailable(language)
            val result = CreatorTesseractOcrEngine(dataStore).recognize(image, language)
            Result.success("[TESSERACT 5 OCR COMPLETE]\nLanguage: " + result.language +
                "\nMean confidence: " + result.meanConfidence + "%\nImage SHA-256: " + result.imageSha256 +
                "\nRecognized text:\n" + result.text)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { Result.failure(error) }
    }

    private companion object {
        val IMAGE_PATH = Regex("(?m)^IMAGE_PATH:[ \\t]*(.+?)[ \\t]*$")
        val LANGUAGE = Regex("(?m)^LANG:[ \\t]*([a-z]{3}(?:\\+[a-z]{3})*)[ \\t]*$")
    }
}
