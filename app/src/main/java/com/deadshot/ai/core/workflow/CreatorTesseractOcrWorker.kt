package com.deadshot.ai.core.workflow

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.deadshot.ai.DeadshotRuntime
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.media.CreatorTesseractDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/** Durable OCR worker dispatching through the same shared SkillRegistry used by chat and the agents. */
class CreatorTesseractOcrWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val sourcePath = inputData.getString(KEY_IMAGE_PATH)
            ?: return@withContext Result.failure(workDataOf(KEY_ERROR to "OCR image path is missing."))
        val language = inputData.getString(KEY_LANGUAGE) ?: "eng"
        val deleteInput = inputData.getBoolean(KEY_DELETE_INPUT, false)
        var ownedInput: File? = null
        try {
            val source = File(sourcePath).canonicalFile
            val files = applicationContext.filesDir.canonicalFile
            val cache = applicationContext.cacheDir.canonicalFile
            require(source.path.startsWith(files.path + File.separator) ||
                source.path.startsWith(cache.path + File.separator)) {
                "OCR accepts only files inside DEADSHOT's private files/cache directories."
            }
            if (deleteInput) ownedInput = source

            val runtime = DeadshotRuntime(applicationContext)
            val task = BrainTask(
                id = "ocr-" + UUID.randomUUID().toString(),
                instruction = "IMAGE_PATH: " + source.absolutePath + "\nLANG: " + language,
                skillId = "tesseract_ocr",
                actionKind = ActionKind.READ_LOCAL_FILE,
                sensitivity = DataSensitivity.CONFIDENTIAL
            )
            val taskResult = runtime.taskOrchestrator.execute(task)
            if (taskResult.status.name == "FAILED" && taskResult.retryable && runAttemptCount < MAX_IO_RETRIES) {
                return@withContext Result.retry()
            }
            if (taskResult.status.name != "SUCCEEDED") {
                ownedInput?.delete()
                return@withContext Result.failure(workDataOf(
                    KEY_ERROR to taskResult.message.take(1_500),
                    KEY_TASK_STATUS to taskResult.status.name
                ))
            }

            val outputText = taskResult.message.substringAfter("Recognized text:\n", taskResult.message)
                .take(MAX_OUTPUT_CHARS)
            val confidence = Regex("Mean confidence: (\\d+)%").find(taskResult.message)
                ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -1
            val imageSha = Regex("Image SHA-256: ([a-fA-F0-9]{64})").find(taskResult.message)
                ?.groupValues?.getOrNull(1).orEmpty()
            val directory = File(applicationContext.filesDir, "tesseract/results")
            if (!directory.exists() && !directory.mkdirs()) throw IOException("Could not create private OCR result directory.")
            val output = File(directory, UUID.randomUUID().toString() + ".txt")
            val temporary = File(directory, output.name + ".part")
            try {
                temporary.writeText(outputText, Charsets.UTF_8)
                if (!temporary.renameTo(output)) throw IOException("Could not atomically save OCR result.")
            } finally { temporary.delete() }
            ownedInput?.delete()
            Result.success(workDataOf(
                KEY_RESULT_PATH to output.absolutePath,
                KEY_LANGUAGE to language,
                KEY_CONFIDENCE to confidence,
                KEY_CHARACTERS to outputText.length,
                KEY_IMAGE_SHA256 to imageSha
            ))
        } catch (cancelled: CancellationException) {
            // Preserve staged input: WorkManager may reschedule after a system stop.
            throw cancelled
        } catch (error: Exception) {
            val retryableIo = generateSequence(error) { it.cause }.take(16).any { it is IOException }
            if (retryableIo && runAttemptCount < MAX_IO_RETRIES) {
                Result.retry()
            } else {
                ownedInput?.delete()
                Result.failure(workDataOf(KEY_ERROR to (error.message ?: error.javaClass.simpleName).take(1_500)))
            }
        }
    }

    companion object {
        private const val MAX_IO_RETRIES = 2
        private const val MAX_OUTPUT_CHARS = 200_000
        private const val UNIQUE_WORK_NAME = "deadshot-tesseract-ocr-serial"
        const val KEY_DELETE_INPUT = "tesseract_delete_input"
        const val KEY_IMAGE_PATH = "tesseract_image_path"
        const val KEY_LANGUAGE = "tesseract_language"
        const val KEY_RESULT_PATH = "tesseract_result_path"
        const val KEY_CONFIDENCE = "tesseract_mean_confidence"
        const val KEY_CHARACTERS = "tesseract_character_count"
        const val KEY_IMAGE_SHA256 = "tesseract_image_sha256"
        const val KEY_TASK_STATUS = "tesseract_task_status"
        const val KEY_ERROR = "tesseract_error"

        fun enqueue(context: Context, imagePath: String, language: String = "eng", deleteInputAfterRun: Boolean = false): UUID {
            require(imagePath.isNotBlank() && imagePath.length <= 2_048)
            CreatorTesseractDataStore.validateLanguage(language)
            val request = androidx.work.OneTimeWorkRequestBuilder<CreatorTesseractOcrWorker>()
                .setInputData(workDataOf(
                    KEY_IMAGE_PATH to imagePath,
                    KEY_LANGUAGE to language,
                    KEY_DELETE_INPUT to deleteInputAfterRun
                ))
                .addTag("deadshot-tesseract-ocr")
                .build()
            androidx.work.WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
            return request.id
        }
    }
}
