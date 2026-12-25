package com.deadshot.ai.core.files

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Xml
import com.deadshot.ai.core.device.LocalScreenOcrEngine
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser

data class FileIntelligenceRoot(val uri: Uri, val displayName: String, val accessible: Boolean)

data class FileIntelligenceHit(
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val modifiedAtEpochMillis: Long,
    val score: Int,
    val excerpt: String
)

data class FileIntelligenceReport(
    val rootsScanned: Int,
    val filesVisited: Int,
    val filesRead: Int,
    val filesSkipped: Int,
    val scanTruncated: Boolean,
    val hits: List<FileIntelligenceHit>
)

interface FileIntelligenceBackend {
    fun addRoot(treeUri: Uri)
    fun removeRoot(treeUri: Uri)
    fun listRoots(): List<FileIntelligenceRoot>
    suspend fun search(query: String, limit: Int = 8): FileIntelligenceReport
}

/**
 * Local-only, on-demand access to folders the owner explicitly grants through
 * Android's Storage Access Framework. No broad storage permission, cloud upload,
 * background crawler or persistent copy of document contents is used.
 */
class LocalFileIntelligenceEngine(
    context: Context,
    private val localOcr: LocalScreenOcrEngine
) : FileIntelligenceBackend {
    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver
    private val preferences = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun addRoot(treeUri: Uri) {
        require(treeUri.scheme == ContentResolver.SCHEME_CONTENT && DocumentsContract.isTreeUri(treeUri)) {
            "Select a folder through Android's folder picker."
        }
        val granted = resolver.persistedUriPermissions.any {
            it.uri == treeUri && it.isReadPermission
        }
        require(granted) { "The folder read permission was not persisted by Android." }
        val uriValue = treeUri.toString()
        val roots = preferences.getStringSet(ROOTS, emptySet()).orEmpty().toMutableSet()
        roots += uriValue
        val labels = preferences.getStringSet(ROOT_LABELS, emptySet()).orEmpty().toMutableSet()
        labels.removeAll { it.substringBefore('|') == uriValue }
        val label = runCatching { queryDisplayName(treeUri) }.getOrNull()?.take(120) ?: "Selected folder"
        labels += "$uriValue|$label"
        preferences.edit().putStringSet(ROOTS, roots).putStringSet(ROOT_LABELS, labels).apply()
    }

    override fun removeRoot(treeUri: Uri) {
        val uriValue = treeUri.toString()
        val roots = preferences.getStringSet(ROOTS, emptySet()).orEmpty().toMutableSet()
        roots.remove(uriValue)
        val labels = preferences.getStringSet(ROOT_LABELS, emptySet()).orEmpty().toMutableSet()
        labels.removeAll { it.substringBefore('|') == uriValue }
        preferences.edit().putStringSet(ROOTS, roots).putStringSet(ROOT_LABELS, labels).apply()
        runCatching {
            resolver.releasePersistableUriPermission(treeUri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    override fun listRoots(): List<FileIntelligenceRoot> {
        val labels = preferences.getStringSet(ROOT_LABELS, emptySet()).orEmpty().mapNotNull { entry ->
            val separator = entry.indexOf('|')
            if (separator <= 0) null else entry.substring(0, separator) to entry.substring(separator + 1)
        }.toMap()
        return preferences.getStringSet(ROOTS, emptySet()).orEmpty().mapNotNull { raw ->
            val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return@mapNotNull null
            val accessible = resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
            FileIntelligenceRoot(uri, labels[raw] ?: "Selected folder", accessible)
        }
    }

    override suspend fun search(query: String, limit: Int): FileIntelligenceReport = withContext(Dispatchers.IO) {
        val normalized = query.trim().take(MAX_QUERY_CHARS)
        require(normalized.isNotBlank()) { "Provide a search query." }
        val roots = listRoots()
        require(roots.isNotEmpty()) { "No folders are selected. Open Security and add a folder first." }
        val accessibleRoots = roots.filter { it.accessible }
        require(accessibleRoots.isNotEmpty()) { "All selected folders have lost read access. Re-add the folders in Security." }
        val budget = ScanBudget()
        val hits = mutableListOf<FileIntelligenceHit>()
        accessibleRoots.forEach rootLoop@ { root ->
            if (budget.visited >= MAX_FILES || budget.entriesVisited >= MAX_DIRECTORY_ENTRIES ||
                budget.bytesRead >= MAX_TOTAL_BYTES
            ) return@rootLoop
            try {
                val rootId = DocumentsContract.getTreeDocumentId(root.uri)
                collectFiles(root.uri, rootId, 0, budget).forEach fileLoop@ { document ->
                    if (budget.bytesRead >= MAX_TOTAL_BYTES) return@fileLoop
                    budget.visited += 1
                    if (document.sizeBytes !in 1..MAX_FILE_BYTES ||
                        budget.bytesRead + document.sizeBytes > MAX_TOTAL_BYTES
                    ) {
                        budget.skipped += 1
                        return@fileLoop
                    }
                    try {
                        val extracted = extract(document)
                        if (extracted.text.isNotBlank()) {
                            budget.read += 1
                            budget.bytesRead += extracted.sourceBytes
                            val score = FileIntelligenceTextExtractor.score(normalized, extracted.text)
                            if (score > 0) {
                                hits += FileIntelligenceHit(
                                    displayName = document.displayName,
                                    mimeType = document.mimeType,
                                    sizeBytes = document.sizeBytes,
                                    modifiedAtEpochMillis = document.modifiedAt,
                                    score = score,
                                    excerpt = FileIntelligenceTextExtractor.excerpt(normalized, extracted.text)
                                )
                            }
                        } else {
                            budget.skipped += 1
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        budget.skipped += 1
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                budget.skipped += 1
            }
        }
        FileIntelligenceReport(
            rootsScanned = accessibleRoots.size,
            filesVisited = budget.visited,
            filesRead = budget.read,
            filesSkipped = budget.skipped,
            scanTruncated = budget.scanTruncated,
            hits = hits.sortedWith(compareByDescending<FileIntelligenceHit> { it.score }.thenBy { it.displayName.lowercase(Locale.ROOT) })
                .take(limit.coerceIn(1, MAX_RESULTS))
        )
    }

    private fun queryDisplayName(treeUri: Uri): String? {
        val id = DocumentsContract.getTreeDocumentId(treeUri)
        val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
        resolver.query(documentUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) return cursor.getString(0)
            }
        return null
    }

    private fun collectFiles(
        treeUri: Uri,
        parentDocumentId: String,
        depth: Int,
        budget: ScanBudget
    ): List<DocumentRef> {
        if (depth > MAX_DEPTH || budget.discovered >= MAX_FILES) return emptyList()
        val output = mutableListOf<DocumentRef>()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocumentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modifiedColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            while (cursor.moveToNext()) {
                if (budget.discovered >= MAX_FILES || budget.entriesVisited >= MAX_DIRECTORY_ENTRIES) {
                    budget.scanTruncated = true
                    break
                }
                budget.entriesVisited += 1
                val id = cursor.getString(idColumn) ?: continue
                val name = cursor.getString(nameColumn).orEmpty().take(240)
                val mime = cursor.getString(mimeColumn).orEmpty().lowercase(Locale.ROOT)
                val size = if (sizeColumn < 0 || cursor.isNull(sizeColumn)) -1L else cursor.getLong(sizeColumn)
                val modified = if (modifiedColumn < 0 || cursor.isNull(modifiedColumn)) 0L else cursor.getLong(modifiedColumn)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    output += collectFiles(treeUri, id, depth + 1, budget)
                } else if (isSupported(name, mime)) {
                    budget.discovered += 1
                    output += DocumentRef(
                        uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id),
                        displayName = name,
                        mimeType = mime,
                        sizeBytes = size,
                        modifiedAt = modified
                    )
                }
            }
        }
        return output
    }

    private fun isSupported(name: String, mime: String): Boolean {
        val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return mime.startsWith("text/") ||
            mime in setOf("application/json", "application/xml", "application/pdf",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet") ||
            extension in setOf("txt", "md", "csv", "json", "xml", "html", "htm", "pdf",
                "docx", "pptx", "xlsx", "png", "jpg", "jpeg", "webp")
    }

    private suspend fun extract(document: DocumentRef): ExtractedDocument {
        val extension = document.displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when {
            document.mimeType == "application/pdf" || extension == "pdf" -> extractPdf(document)
            document.mimeType.startsWith("image/") || extension in setOf("png", "jpg", "jpeg", "webp") ->
                extractImage(document)
            extension in setOf("docx", "pptx", "xlsx") -> extractOffice(document)
            else -> {
                val bytes = resolver.openInputStream(document.uri)?.use { readBounded(it, MAX_FILE_BYTES.toInt()) }
                    ?: throw IllegalArgumentException("Android could not open this document.")
                val text = when {
                    document.mimeType == "text/html" || extension in setOf("html", "htm") ->
                        FileIntelligenceTextExtractor.cleanHtml(String(bytes, Charsets.UTF_8))
                    document.mimeType in setOf("application/xml", "text/xml") || extension == "xml" ->
                        FileIntelligenceTextExtractor.extractXmlText(bytes)
                    else -> FileIntelligenceTextExtractor.cleanText(String(bytes, Charsets.UTF_8))
                }
                ExtractedDocument(text = text, sourceBytes = bytes.size.toLong())
            }
        }
    }

    private fun extractOffice(document: DocumentRef): ExtractedDocument {
        val bytes = resolver.openInputStream(document.uri)?.use { readBounded(it, MAX_FILE_BYTES.toInt()) }
            ?: throw IllegalArgumentException("Android could not open this Office document.")
        val xmlParts = linkedMapOf<String, ByteArray>()
        var totalXmlBytes = 0
        var totalUncompressedBytes = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entries = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                entries += 1
                require(entries <= MAX_ZIP_ENTRIES) { "Office document contains too many archive entries." }
                val path = entry.name.replace('\\', '/')
                require(!path.startsWith("/") && path.split('/').none { it == ".." }) {
                    "Office document contains an unsafe archive path."
                }
                if (!entry.isDirectory) {
                    val relevant = path == "word/document.xml" || path.startsWith("word/header") ||
                        path.startsWith("word/footer") || path.startsWith("ppt/slides/slide") ||
                        path == "xl/sharedStrings.xml" || path.startsWith("xl/worksheets/sheet")
                    val remaining = (MAX_OFFICE_TOTAL_UNCOMPRESSED_BYTES - totalUncompressedBytes).coerceAtLeast(0)
                    require(remaining > 0) { "Office archive exceeds the total extraction limit." }
                    if (relevant) {
                        val part = readBounded(zip, minOf(MAX_OFFICE_XML_BYTES, remaining))
                        totalXmlBytes += part.size
                        totalUncompressedBytes += part.size
                        require(totalXmlBytes <= MAX_OFFICE_TOTAL_XML_BYTES) {
                            "Office document text exceeds the extraction limit."
                        }
                        xmlParts[path] = part
                    } else {
                        totalUncompressedBytes += drainBounded(zip, remaining)
                    }
                }
                zip.closeEntry()
            }
        }
        return ExtractedDocument(FileIntelligenceTextExtractor.extractOfficeXml(xmlParts), bytes.size.toLong())
    }

    private suspend fun extractImage(document: DocumentRef): ExtractedDocument {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = resolver.openInputStream(document.uri)
            ?: throw IllegalArgumentException("Image could not be inspected.")
        boundsStream.use { input -> BitmapFactory.decodeStream(input, null, bounds) }
        require(bounds.outWidth in 1..MAX_SOURCE_IMAGE_SIDE && bounds.outHeight in 1..MAX_SOURCE_IMAGE_SIDE) {
            "Image dimensions exceed the local document-processing limit."
        }
        var sampleSize = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > MAX_IMAGE_SIDE) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bitmap = resolver.openInputStream(document.uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, options)
        } ?: throw IllegalArgumentException("Image could not be decoded.")
        val extracted = bitmap.useBitmapOcr()
        return extracted.copy(sourceBytes = document.sizeBytes.coerceAtLeast(0))
    }

    private suspend fun extractPdf(document: DocumentRef): ExtractedDocument {
        val descriptor = resolver.openFileDescriptor(document.uri, "r")
            ?: throw IllegalArgumentException("PDF file descriptor is unavailable.")
        val text = StringBuilder()
        descriptor.use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val pageCount = minOf(renderer.pageCount, MAX_PDF_PAGES)
                for (index in 0 until pageCount) {
                    renderer.openPage(index).use { page ->
                        val scale = minOf(1.0f, MAX_IMAGE_SIDE.toFloat() / maxOf(page.width, page.height))
                        val width = (page.width * scale).toInt().coerceAtLeast(1)
                        val height = (page.height * scale).toInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        try {
                            page.render(bitmap, Rect(0, 0, width, height), null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            text.appendLine("[PDF page ${index + 1}]")
                            text.appendLine(bitmap.toJpegBytes().let { localOcr.recognize(it).text })
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
            }
        }
        return ExtractedDocument(text.toString().take(MAX_EXTRACTED_TEXT_CHARS), document.sizeBytes.coerceAtLeast(0))
    }

    private suspend fun Bitmap.useBitmapOcr(): ExtractedDocument {
        val scaled = scaleDown(MAX_IMAGE_SIDE)
        return try {
            ExtractedDocument(localOcr.recognize(scaled.toJpegBytes()).text, 0L)
        } finally {
            if (scaled !== this) scaled.recycle()
            recycle()
        }
    }

    private fun Bitmap.scaleDown(maxSide: Int): Bitmap {
        val largest = maxOf(width, height)
        if (largest <= maxSide) return this
        val ratio = maxSide.toFloat() / largest
        val matrix = Matrix().apply { postScale(ratio, ratio) }
        return Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
    }

    private fun Bitmap.toJpegBytes(): ByteArray {
        val output = ByteArrayOutputStream()
        check(compress(Bitmap.CompressFormat.JPEG, 82, output)) { "Could not encode local OCR image." }
        return output.toByteArray().also {
            require(it.size <= MAX_OCR_JPEG_BYTES) { "OCR image exceeds the local processing limit." }
        }
    }

    private fun drainBounded(input: InputStream, maximum: Int): Int {
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        var count = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            count += read
            require(count <= maximum) { "Office archive exceeds the total extraction limit." }
        }
        return count
    }

    private fun readBounded(input: InputStream, maximum: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        var count = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            count += read
            require(count <= maximum) { "Document exceeds the local extraction size limit." }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private data class DocumentRef(
        val uri: Uri,
        val displayName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val modifiedAt: Long
    )

    private data class ExtractedDocument(val text: String, val sourceBytes: Long)
    private class ScanBudget {
        var discovered = 0
        var visited = 0
        var read = 0
        var skipped = 0
        var entriesVisited = 0
        var scanTruncated = false
        var bytesRead = 0L
    }

    private companion object {
        const val PREFS = "deadshot_file_intelligence"
        const val ROOTS = "selected_tree_uris"
        const val ROOT_LABELS = "selected_tree_labels"
        const val MAX_QUERY_CHARS = 240
        const val MAX_RESULTS = 12
        const val MAX_FILES = 80
        const val MAX_DIRECTORY_ENTRIES = 1_000
        const val MAX_DEPTH = 5
        const val MAX_FILE_BYTES = 3L * 1024L * 1024L
        const val MAX_TOTAL_BYTES = 16L * 1024L * 1024L
        const val MAX_PDF_PAGES = 6
        const val MAX_IMAGE_SIDE = 1_280
        const val MAX_SOURCE_IMAGE_SIDE = 12_000
        const val MAX_OCR_JPEG_BYTES = 2 * 1024 * 1024
        const val MAX_EXTRACTED_TEXT_CHARS = 24_000
        const val MAX_ZIP_ENTRIES = 256
        const val MAX_OFFICE_XML_BYTES = 2 * 1024 * 1024
        const val MAX_OFFICE_TOTAL_XML_BYTES = 5 * 1024 * 1024
        const val MAX_OFFICE_TOTAL_UNCOMPRESSED_BYTES = 8 * 1024 * 1024
        const val COPY_BUFFER_BYTES = 64 * 1024
    }
}

/** Pure text operations are independently unit-testable without Android storage. */
object FileIntelligenceTextExtractor {
    fun cleanText(raw: String): String = raw
        .replace('\u0000', ' ')
        .replace("&nbsp;", " ", ignoreCase = true)
        .replace("&amp;", "&", ignoreCase = true)
        .replace("&lt;", "<", ignoreCase = true)
        .replace("&gt;", ">", ignoreCase = true)
        .replace(Regex("[\\t\\r ]+"), " ")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()
        .take(24_000)

    fun cleanHtml(raw: String): String = cleanText(
        raw.replace(Regex("(?is)<script[^>]*>.*?</script>|<style[^>]*>.*?</style>"), " ")
            .replace(Regex("(?s)<[^>]+>"), " ")
    )

    fun extractXmlText(bytes: ByteArray): String = extractXmlNodes(bytes)

    fun extractOfficeXml(parts: Map<String, ByteArray>): String =
        cleanText(parts.toSortedMap().values.joinToString(" ") { extractXmlNodes(it) })

    private fun extractXmlNodes(bytes: ByteArray): String {
        val output = StringBuilder()
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && output.length < 24_000) {
            if (event == XmlPullParser.TEXT) {
                val text = parser.text?.trim().orEmpty()
                if (text.isNotBlank()) output.append(text).append(' ')
            }
            event = parser.next()
        }
        return cleanText(output.toString())
    }

    fun score(query: String, documentText: String): Int {
        val terms = tokens(query).distinct()
        if (terms.isEmpty()) return 0
        val documentTokens = tokens(documentText)
        if (documentTokens.isEmpty()) return 0
        val counts = documentTokens.groupingBy { it }.eachCount()
        val matched = terms.count { it in counts }
        if (matched == 0) return 0
        val frequency = terms.sumOf { term -> minOf(counts[term] ?: 0, 5) }
        return matched * 100 + frequency
    }

    fun excerpt(query: String, documentText: String): String {
        val text = cleanText(documentText)
        val lower = text.lowercase(Locale.ROOT)
        val term = tokens(query).firstOrNull { it.length > 1 && lower.contains(it) }
        val position = term?.let { lower.indexOf(it) }?.coerceAtLeast(0) ?: 0
        val start = (position - 180).coerceAtLeast(0)
        val end = (position + 520).coerceAtMost(text.length)
        return (if (start > 0) "…" else "") + text.substring(start, end) + if (end < text.length) "…" else ""
    }

    private fun tokens(text: String): List<String> = text.lowercase(Locale.ROOT)
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.length > 1 }
}
