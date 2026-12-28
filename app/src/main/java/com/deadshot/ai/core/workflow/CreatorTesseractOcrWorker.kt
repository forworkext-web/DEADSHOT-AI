package com.deadshot.ai.core.workflow

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.deadshot.ai.core.media.CreatorTesseractDataStore
import com.deadshot.ai.core.media.CreatorTesseractOcrEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/** Executes local OCR only; WorkManager receives app-private paths, never image bytes or cloud credentials. */
class CreatorTesseractOcrWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val sourcePath = inputData.getString(KEY_IMAGE_PATH)
            ?: return@withContext Result.failure(workDataOf(KEY_ERROR to "OCR image path is missing."))
        val language = inputData.getString(KEY_LANGUAGE) ?: "eng"
        val deleteInput = inputData.getBoolean(KEY_DELETE_INPUT, false)
        try {
            val source = File(sourcePath).canonicalFile
            val files = applicationContext.filesDir.canonicalFile
            val cache = applicationContext.cacheDir.canonicalFile
            require(source.path.startsWith(files.path + File.separator) || source.path.startsWith(cache.path + File.separator)) {
                "OCR accepts only files inside DEADSHOT's private files/cache directories."
            }
            val dataStore = CreatorTesseractDataStore(applicationContext)
            dataStore.ensureLanguagesAvailable(language)
            val result = CreatorTesseractOcrEngine(dataStore)
                .recognize(source, language) { if (isStopped) throw CancellationException("OCR was stopped.") }
            val directory = File(applicationContext.filesDir, "tesseract/results")
            if (!directory.exists() && !directory.mkdirs()) throw IOException("Could not create private OCR result directory.")
            val output = File(directory, UUID.randomUUID().toString() + ".txt")
            val temporary = File(directory, output.name + ".part")
            try {
                temporary.writeText(result.text, Charsets.UTF_8)
                if (!temporary.renameTo(output)) throw IOException("Could not atomically save OCR result.")
            } finally { temporary.delete() }
            if (deleteInput) source.delete()
            Result.success(workDataOf(
                KEY_RESULT_PATH to output.absolutePath, KEY_LANGUAGE to result.language,
                KEY_CONFIDENCE to result.meanConfidence, KEY_CHARACTERS to result.text.length,
                KEY_IMAGE_SHA256 to result.imageSha256
            ))
        } catch (cancelled: CancellationException) {
            // Preserve staged input: WorkManager may reschedule after a system stop.
            // Cache eviction handles orphaned files after an explicit cancellation.
            throw cancelled
        } catch (error: Exception) {
            val retryableIo = generateSequence(error) { it.cause }.take(16).any { it is IOException }
            if (retryableIo && runAttemptCount < MAX_IO_RETRIES) {
                Result.retry()
            } else {
                if (deleteInput) runCatching { File(sourcePath).delete() }
                Result.failure(workDataOf(KEY_ERROR to (error.message ?: error.javaClass.simpleName).take(1_500)))
            }
        }
    }

    companion object {
        private const val MAX_IO_RETRIES = 2
        const val KEY_DELETE_INPUT = "tesseract_delete_input"
        const val KEY_IMAGE_PATH = "tesseract_image_path"
        const val KEY_LANGUAGE = "tesseract_language"
        const val KEY_RESULT_PATH = "tesseract_result_path"
        const val KEY_CONFIDENCE = "tesseract_mean_confidence"
        const val KEY_CHARACTERS = "tesseract_character_count"
        const val KEY_IMAGE_SHA256 = "tesseract_image_sha256"
        const val KEY_ERROR = "tesseract_error"

        fun enqueue(context: Context, imagePath: String, language: String = "eng", deleteInputAfterRun: Boolean = false): UUID {
            require(imagePath.isNotBlank() && imagePath.length <= 2_048)
            CreatorTesseractDataStore.validateLanguage(language)
            val request = androidx.work.OneTimeWorkRequestBuilder<CreatorTesseractOcrWorker>()
                .setInputData(workDataOf(KEY_IMAGE_PATH to imagePath, KEY_LANGUAGE to language, KEY_DELETE_INPUT to deleteInputAfterRun))
                .addTag("deadshot-tesseract-ocr").build()
            androidx.work.WorkManager.getInstance(context.applicationContext).enqueue(request)
            return request.id
        }
    }
}
