package com.deadshot.ai.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale

data class CreatorTesseractOcrResult(val text: String, val meanConfidence: Int, val language: String, val imageSha256: String)

/** App-private Tesseract 5 data manager. Language packs are imported only from an owner-selected stream. */
class CreatorTesseractDataStore(context: Context) {
    private val app = context.applicationContext
    val root: File = File(app.filesDir, "tesseract")
    val tessdata: File = File(root, "tessdata")

    fun isLanguageInstalled(language: String): Boolean {
        validateLanguage(language)
        return language.split('+').all { code ->
            File(tessdata, "$" + "{code}.traineddata").let { it.isFile && it.length() in MIN_PACK_BYTES..MAX_PACK_BYTES }
        }
    }

    fun importLanguage(source: java.io.InputStream, language: String): File {
        validateLanguage(language)
        require(!language.contains('+')) { "Import one language pack at a time." }
        if (!tessdata.exists() && !tessdata.mkdirs()) throw IOException("Could not create private Tesseract data directory.")
        val destination = File(tessdata, "$" + "{language}.traineddata")
        val temporary = File.createTempFile(".$" + "{language}.", ".part", tessdata)
        try {
            var total = 0L
            source.use { input ->
                FileOutputStream(temporary).buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_PACK_BYTES) { "Tesseract language pack exceeds the 80 MiB safety limit." }
                        output.write(buffer, 0, count)
                    }
                    output.flush()
                }
            }
            require(total in MIN_PACK_BYTES..MAX_PACK_BYTES) { "Tesseract language pack is empty or has an implausible size." }
            java.io.RandomAccessFile(temporary, "rw").use { it.fd.sync() }
            if (!temporary.renameTo(destination)) throw IOException("Could not atomically install the Tesseract language pack.")
            return destination
        } finally { temporary.delete() }
    }

    companion object {
        private const val MIN_PACK_BYTES = 100_000L
        private const val MAX_PACK_BYTES = 80L * 1024L * 1024L
        internal fun validateLanguage(language: String) {
            require(language.matches(Regex("[a-z]{3}(\\+[a-z]{3})*"))) { "Use three-letter Tesseract language codes, e.g. eng or ben." }
        }
    }
}

/** Single-threaded Tesseract 5 OCR with bounded bitmap decoding and deterministic cleanup. */
class CreatorTesseractOcrEngine(private val dataStore: CreatorTesseractDataStore) {
    fun recognize(imageFile: File, language: String, checkActive: () -> Unit = {}): CreatorTesseractOcrResult {
        CreatorTesseractDataStore.validateLanguage(language)
        require(dataStore.isLanguageInstalled(language)) { "Required Tesseract language data is missing. Import traineddata for: " + language }
        val image = imageFile.canonicalFile
        require(image.isFile && image.length() in 1L..MAX_IMAGE_BYTES) { "OCR image is missing or exceeds the 48 MiB input limit." }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(image.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "OCR input is not a supported bitmap image." }
        val bitmap = BitmapFactory.decodeFile(image.absolutePath, BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }) ?: throw IOException("Could not decode the OCR image.")
        val api = TessBaseAPI()
        try {
            checkActive()
            if (!api.init(dataStore.root.absolutePath, language)) throw IOException("Tesseract could not initialize. Check imported traineddata files.")
            api.setImage(bitmap)
            checkActive()
            val text = api.getUTF8Text().orEmpty().take(MAX_OUTPUT_CHARS)
            CreatorTesseractOcrResult(text, api.meanConfidence().coerceIn(0, 100), language, sha256(image))
        } finally {
            runCatching { api.clear() }
            runCatching { api.recycle() }
            bitmap.recycle()
        }
    }

    private fun sampleSize(width: Int, height: Int): Int {
        var sample = 1
        while ((width.toLong() / sample) * (height.toLong() / sample) > MAX_DECODED_PIXELS) sample *= 2
        return sample
    }
    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
    }
    private companion object {
        const val MAX_IMAGE_BYTES = 48L * 1024L * 1024L
        const val MAX_DECODED_PIXELS = 12L * 1024L * 1024L
        const val MAX_OUTPUT_CHARS = 200_000
    }
}
