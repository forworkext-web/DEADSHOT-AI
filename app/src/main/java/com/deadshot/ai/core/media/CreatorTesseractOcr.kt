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
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock as withNativeLock

data class CreatorTesseractOcrResult(val text: String, val meanConfidence: Int, val language: String, val imageSha256: String)

/** App-private Tesseract 5 data manager. English/Bengali packs are pinned downloads; other language packs can be imported from an owner-selected stream. */
class CreatorTesseractDataStore(context: Context) {
    private val app = context.applicationContext
    val appFilesDirectory: File = app.filesDir
    val appCacheDirectory: File = app.cacheDir
    val root: File = File(app.filesDir, "tesseract")
    val tessdata: File = File(root, "tessdata")

    fun isLanguageInstalled(language: String): Boolean {
        validateLanguage(language)
        return language.split('+').all { code ->
            File(tessdata, "${code}.traineddata").let { it.isFile && it.length() in MIN_PACK_BYTES..MAX_PACK_BYTES }
        }
    }


    /** Ensure requested languages exist. English and Bengali use pinned official tessdata_fast files. */
    suspend fun ensureLanguagesAvailable(language: String) = packMutex.withLock {
        withContext(Dispatchers.IO) {
        validateLanguage(language)
        language.split('+').forEach { code ->
            val official = OFFICIAL_FAST_PACKS[code]
            val installed = File(tessdata, "${code}.traineddata")
            val trustedOfficial = official != null && installed.isFile &&
                installed.length() == official.sizeBytes &&
                gitBlobSha1(installed).equals(official.gitBlobSha1, ignoreCase = true)
            if (official != null && !trustedOfficial) {
                downloadOfficialLanguage(code)
            } else if (official == null && !isLanguageInstalled(code)) {
                throw IllegalArgumentException("No automatic pack is configured for '$code'. Import its v4 traineddata file first.")
            }
        }
        }
    }

    private suspend fun downloadOfficialLanguage(language: String) {
        val spec = OFFICIAL_FAST_PACKS[language]
            ?: throw IllegalArgumentException("No pinned automatic Tesseract pack exists for '$language'. Import its v4 traineddata file.")
        if (!tessdata.exists() && !tessdata.mkdirs()) throw IOException("Could not create private Tesseract data directory.")
        val destination = File(tessdata, "${language}.traineddata")
        if (destination.isFile && destination.length() == spec.sizeBytes &&
            gitBlobSha1(destination).equals(spec.gitBlobSha1, ignoreCase = true)
        ) return

        val temporary = File.createTempFile(".${language}.", ".download", tessdata)
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(OFFICIAL_FAST_BASE_URL + language + ".traineddata").openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 20_000
                readTimeout = 45_000
                requestMethod = "GET"
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("User-Agent", "DEADSHOT-AI-Android/1.0")
            }
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) throw IOException("Official Tesseract data server returned HTTP $status.")
            val declaredLength = connection.getHeaderFieldLong("Content-Length", -1L)
            if (declaredLength >= 0L && declaredLength != spec.sizeBytes) {
                throw IOException("Official Tesseract language pack size changed; refusing an unpinned file.")
            }
            var copied = 0L
            val context = currentCoroutineContext()
            connection.inputStream.buffered().use { input ->
                FileOutputStream(temporary).buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        context.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        copied += count
                        require(copied <= spec.sizeBytes) { "Tesseract language pack exceeded its pinned size." }
                        output.write(buffer, 0, count)
                    }
                    output.flush()
                }
            }
            if (copied != spec.sizeBytes || !gitBlobSha1(temporary).equals(spec.gitBlobSha1, ignoreCase = true)) {
                throw IOException("Official Tesseract language pack failed its pinned Git blob SHA-1 check.")
            }
            java.io.RandomAccessFile(temporary, "rw").use { it.fd.sync() }
            try {
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            connection?.disconnect()
            temporary.delete()
        }
    }

    private fun gitBlobSha1(file: File): String {
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update(("blob " + file.length() + "\u0000").toByteArray(Charsets.UTF_8))
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    fun importLanguage(source: java.io.InputStream, language: String): File {
        validateLanguage(language)
        require(!language.contains('+')) { "Import one language pack at a time." }
        if (!tessdata.exists() && !tessdata.mkdirs()) throw IOException("Could not create private Tesseract data directory.")
        val destination = File(tessdata, "${language}.traineddata")
        val temporary = File.createTempFile(".${language}.", ".part", tessdata)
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
            try {
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            return destination
        } finally { temporary.delete() }
    }

    companion object {
        private val packMutex = Mutex()
        private const val MIN_PACK_BYTES = 100_000L
        private const val MAX_PACK_BYTES = 80L * 1024L * 1024L
        private const val OFFICIAL_FAST_BASE_URL = "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/65727574dfcd264acbb0c3e07860e4e9e9b22185/"
        private data class LanguagePackSpec(val sizeBytes: Long, val gitBlobSha1: String)
        private val OFFICIAL_FAST_PACKS = mapOf(
            "eng" to LanguagePackSpec(4_113_088L, "bbef4675053b5b468cdb477053e28b1c698ba08e"),
            "ben" to LanguagePackSpec(855_841L, "7e9054d1de309714009a85555f5276168d41af9c")
        )
        internal fun validateLanguage(language: String) {
            require(language.matches(Regex("[a-z]{3}(\\+[a-z]{3})*"))) { "Use three-letter Tesseract language codes, e.g. eng or ben." }
        }
    }
}

/** Single-threaded Tesseract 5 OCR with bounded bitmap decoding and deterministic cleanup. */
class CreatorTesseractOcrEngine(private val dataStore: CreatorTesseractDataStore) {
    fun recognize(imageFile: File, language: String, checkActive: () -> Unit = {}): CreatorTesseractOcrResult =
        nativeLock.withNativeLock { recognizeLocked(imageFile, language, checkActive) }

    private fun recognizeLocked(imageFile: File, language: String, checkActive: () -> Unit): CreatorTesseractOcrResult {
        CreatorTesseractDataStore.validateLanguage(language)
        require(dataStore.isLanguageInstalled(language)) { "Required Tesseract language data is missing. Import traineddata for: " + language }
        val image = imageFile.canonicalFile
        require(image.isFile && image.length() in 1L..MAX_IMAGE_BYTES) { "OCR image is missing or exceeds the 48 MiB input limit." }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(image.absolutePath, bounds)
        require(bounds.outWidth in 1..MAX_SOURCE_DIMENSION && bounds.outHeight in 1..MAX_SOURCE_DIMENSION) {
            "OCR input is not a supported bitmap image or exceeds the 40,000-pixel dimension limit."
        }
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
        val nativeLock = ReentrantLock()
        const val MAX_IMAGE_BYTES = 48L * 1024L * 1024L
        const val MAX_DECODED_PIXELS = 12L * 1024L * 1024L
        const val MAX_SOURCE_DIMENSION = 40_000
        const val MAX_OUTPUT_CHARS = 200_000
    }
}
