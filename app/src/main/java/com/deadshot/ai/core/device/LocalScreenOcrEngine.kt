package com.deadshot.ai.core.device

import android.content.Context
import android.graphics.BitmapFactory
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class LocalScreenOcrResult(
    val text: String,
    val meanConfidencePercent: Int,
    val language: String
)

/**
 * Explicit, local-only OCR for the one-shot owner-approved MediaProjection frame.
 * The screenshot bytes are never written to disk; only the pinned OCR models are
 * copied into app-private storage. Tesseract is constructed and recycled per
 * request to release its native memory after one capture.
 */
class LocalScreenOcrEngine(context: Context) {
    private val appContext = context.applicationContext
    private val operationMutex = Mutex()
    private val dataRoot = File(appContext.filesDir, "screen-ocr")
    private val tessData = File(dataRoot, "tessdata")

    suspend fun recognize(jpegBytes: ByteArray): LocalScreenOcrResult = withContext(Dispatchers.IO) {
        require(jpegBytes.isNotEmpty() && jpegBytes.size <= MAX_JPEG_BYTES) {
            "The one-shot screen image is empty or exceeds the 2 MiB safety limit."
        }
        operationMutex.withLock {
            installVerifiedModels()
            val bitmap = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
                ?: throw IllegalArgumentException("Android could not decode the owner-approved screen frame.")
            try {
                require(bitmap.width in 1..MAX_IMAGE_SIDE && bitmap.height in 1..MAX_IMAGE_SIDE) {
                    "Screen image dimensions exceed the local OCR safety limit."
                }
                val api = TessBaseAPI()
                try {
                    val initialized = api.init(
                        dataRoot.absolutePath + File.separator,
                        LANGUAGES,
                        TessBaseAPI.OEM_LSTM_ONLY
                    )
                    check(initialized) {
                        "Bengali/English OCR model initialization failed. Reopen Screen Understanding to retry."
                    }
                    api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
                    api.setImage(bitmap)
                    val recognized = api.getUTF8Text().orEmpty()
                        .replace('\u0000', ' ')
                        .lines()
                        .map(String::trim)
                        .filter(String::isNotBlank)
                        .joinToString("\n")
                        .take(MAX_TEXT_CHARS)
                    LocalScreenOcrResult(
                        text = recognized,
                        meanConfidencePercent = api.meanConfidence().coerceIn(0, 100),
                        language = LANGUAGES
                    )
                } finally {
                    api.recycle()
                }
            } finally {
                bitmap.recycle()
            }
        }
    }

    private fun installVerifiedModels() {
        if (!tessData.isDirectory && !tessData.mkdirs()) {
            throw IllegalStateException("Could not prepare private screen OCR model storage.")
        }
        MODELS.forEach { model ->
            val target = File(tessData, model.fileName)
            if (target.isFile && target.length() in 1..model.maxBytes &&
                sha256(target).equals(model.sha256, ignoreCase = true)
            ) return@forEach

            val temporary = File(tessData, "${model.fileName}.part")
            temporary.delete()
            var copied = 0L
            val digest = MessageDigest.getInstance("SHA-256")
            try {
                appContext.assets.open("screen-ocr/tessdata/${model.fileName}").use { input ->
                    FileOutputStream(temporary).use { output ->
                        val buffer = ByteArray(COPY_BUFFER_BYTES)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            copied += count
                            require(copied <= model.maxBytes) {
                                "Bundled ${model.language} OCR model exceeds its size limit."
                            }
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                        }
                        output.flush()
                        output.fd.sync()
                    }
                }
                require(copied > 0L && digest.digest().joinToString("") { "%02x".format(it) }
                    .equals(model.sha256, ignoreCase = true)
                ) { "Bundled ${model.language} OCR model failed SHA-256 verification." }
                if (!temporary.renameTo(target)) {
                    throw IllegalStateException("Could not atomically install the ${model.language} OCR model.")
                }
            } catch (error: Exception) {
                temporary.delete()
                throw error
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private data class Model(
        val language: String,
        val fileName: String,
        val sha256: String,
        val maxBytes: Long
    )

    private companion object {
        const val LANGUAGES = "ben+eng"
        const val MAX_JPEG_BYTES = 2 * 1024 * 1024
        const val MAX_IMAGE_SIDE = 1_280
        const val MAX_TEXT_CHARS = 12_000
        const val COPY_BUFFER_BYTES = 64 * 1024
        val MODELS = listOf(
            Model(
                "ben",
                "ben.traineddata",
                "31163084c279aaebd376216f0c3d5c17ad4b5fee8db49dae79c20000b5de5964",
                1_500_000L
            ),
            Model(
                "eng",
                "eng.traineddata",
                "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2",
                6_000_000L
            )
        )
    }
}
