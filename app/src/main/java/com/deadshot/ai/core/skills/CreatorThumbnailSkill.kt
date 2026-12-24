package com.deadshot.ai.core.skills

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.max

enum class ThumbnailVisualStyle { ORBITAL, EDITORIAL, SIGNAL }

data class ThumbnailConcept(
    val headline: String,
    val subtitle: String,
    val style: ThumbnailVisualStyle
)

data class ThumbnailArtifact(
    val index: Int,
    val file: File,
    val byteSize: Long,
    val sha256: String,
    val headline: String,
    val style: ThumbnailVisualStyle
)

/** Deterministic fallback copy; never claims competitor research or measured CTR. */
object ThumbnailCopyFactory {
    fun fallback(topic: String): List<ThumbnailConcept> {
        val clean = topic.replace(Regex("\\s+"), " ").trim().take(180)
        require(clean.isNotBlank()) { "Thumbnail topic is empty." }
        val subject = clean.trimEnd('.', '!', '?', ':', ';')
        return listOf(
            ThumbnailConcept("THE QUESTION", subject, ThumbnailVisualStyle.ORBITAL),
            ThumbnailConcept("WHAT THEY MISSED", subject, ThumbnailVisualStyle.EDITORIAL),
            ThumbnailConcept("THE REAL STORY", subject, ThumbnailVisualStyle.SIGNAL)
        )
    }

    fun parseOrFallback(raw: String, topic: String): Pair<JSONObject, List<ThumbnailConcept>> {
        val fallback = fallback(topic)
        return runCatching {
            val json = JSONObject(raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
            val values = json.optJSONArray("concepts") ?: throw IllegalArgumentException("Missing concepts.")
            require(values.length() == 3) { "Exactly three thumbnail concepts are required." }
            val concepts = (0 until values.length()).mapIndexed { index, position ->
                val item = values.getJSONObject(position)
                val headline = item.optString("headline").replace(Regex("\\s+"), " ").trim().take(54)
                val subtitle = item.optString("subtitle").replace(Regex("\\s+"), " ").trim().take(84)
                require(headline.isNotBlank()) { "Thumbnail headline ${index + 1} is blank." }
                ThumbnailConcept(headline, subtitle, ThumbnailVisualStyle.values()[index])
            }
            require(concepts.map { it.headline.lowercase(Locale.ROOT) }.distinct().size == 3) {
                "Thumbnail headlines must be distinct."
            }
            json to concepts
        }.getOrElse { error ->
            JSONObject()
                .put("title", topic.take(100))
                .put("description", "A concise documentary about ${topic.take(180)}.")
                .put("hashtags", JSONArray())
                .put("copy_fallback_reason", error.message ?: "Invalid model copy.")
                .let { it to fallback }
        }
    }
}

/**
 * Local Android Canvas renderer for three actual 1280x720 PNG thumbnail files.
 * It produces typographic/diagrammatic covers, not photorealistic or generative
 * imagery. Each image is independently hashed and included in a project manifest.
 */
class LocalThumbnailDesignEngine(private val projectsRootDirectory: File) {
    suspend fun render(
        projectId: String,
        concepts: List<ThumbnailConcept>
    ): List<ThumbnailArtifact> = withContext(Dispatchers.IO) {
        require(projectId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "Invalid Creator project ID." }
        require(concepts.size == 3) { "Exactly three concepts are required." }
        val outputDirectory = File(projectsRootDirectory, "$projectId/generated/thumbnails")
        if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
            throw IllegalStateException("Could not create the private thumbnail output directory.")
        }

        val artifacts = mutableListOf<ThumbnailArtifact>()
        concepts.forEachIndexed { index, concept ->
            currentCoroutineContext().ensureActive()
            val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
            try {
                drawConcept(Canvas(bitmap), concept, index)
                val destination = File(outputDirectory, "thumbnail-${(index + 1).toString().padStart(2, '0')}.png")
                val temporary = File.createTempFile(".thumbnail-", ".part", outputDirectory)
                try {
                    FileOutputStream(temporary).use { output ->
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                            "Android could not encode thumbnail ${index + 1}."
                        }
                        output.flush()
                        output.fd.sync()
                    }
                    require(temporary.length() > 8L) { "Rendered thumbnail is empty." }
                    if (destination.exists() && !destination.delete()) {
                        throw IllegalStateException("Could not replace the previous thumbnail.")
                    }
                    if (!temporary.renameTo(destination)) {
                        throw IllegalStateException("Could not commit thumbnail ${index + 1}.")
                    }
                    artifacts += ThumbnailArtifact(
                        index = index + 1,
                        file = destination,
                        byteSize = destination.length(),
                        sha256 = sha256(destination),
                        headline = concept.headline,
                        style = concept.style
                    )
                } finally {
                    temporary.delete()
                }
            } finally {
                bitmap.recycle()
            }
        }

        val manifest = JSONObject()
            .put("schema_version", 1)
            .put("project_id", projectId)
            .put("generated_by", "deadshot-local-canvas-thumbnail-engine")
            .put("width", WIDTH)
            .put("height", HEIGHT)
            .put("style_scope", "typographic_and_procedural_graphics_not_generative_photo")
            .put("artifacts", JSONArray().apply {
                artifacts.forEach { artifact ->
                    put(
                        JSONObject()
                            .put("index", artifact.index)
                            .put("file", artifact.file.name)
                            .put("mime_type", "image/png")
                            .put("width", WIDTH)
                            .put("height", HEIGHT)
                            .put("byte_size", artifact.byteSize)
                            .put("sha256", artifact.sha256)
                            .put("headline", artifact.headline)
                            .put("style", artifact.style.name)
                    )
                }
            })
        writeAtomically(File(outputDirectory, "thumbnail-manifest.json"), manifest.toString(2) + "\n")
        artifacts
    }

    private fun drawConcept(canvas: Canvas, concept: ThumbnailConcept, index: Int) {
        val (start, end, accent) = when (concept.style) {
            ThumbnailVisualStyle.ORBITAL -> Triple(Color.rgb(8, 18, 42), Color.rgb(37, 31, 82), Color.rgb(81, 206, 255))
            ThumbnailVisualStyle.EDITORIAL -> Triple(Color.rgb(22, 20, 26), Color.rgb(71, 28, 45), Color.rgb(255, 184, 87))
            ThumbnailVisualStyle.SIGNAL -> Triple(Color.rgb(5, 29, 31), Color.rgb(12, 70, 72), Color.rgb(105, 255, 207))
        }
        val background = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), start, end, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), background)
        background.shader = null

        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; alpha = 28 }
        when (concept.style) {
            ThumbnailVisualStyle.ORBITAL -> {
                for (radius in listOf(150f, 220f, 300f)) {
                    val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = accent
                        alpha = 58
                        style = Paint.Style.STROKE
                        strokeWidth = 3f
                    }
                    canvas.drawCircle(1010f, 360f, radius, ring)
                }
                canvas.drawCircle(1010f, 360f, 86f, glow)
            }
            ThumbnailVisualStyle.EDITORIAL -> {
                val block = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; alpha = 42 }
                canvas.drawRoundRect(RectF(770f, 90f, 1190f, 630f), 34f, 34f, block)
                val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; strokeWidth = 12f }
                canvas.drawLine(820f, 170f, 1125f, 170f, line)
                canvas.drawLine(820f, 200f, 1050f, 200f, line)
            }
            ThumbnailVisualStyle.SIGNAL -> {
                val signal = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; alpha = 90; strokeWidth = 8f }
                for (n in 0..6) {
                    val y = 190f + n * 55f
                    canvas.drawLine(770f, y, 1180f - n * 22f, y, signal)
                }
                canvas.drawCircle(1050f, 360f, 74f, glow)
            }
        }

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 25f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        canvas.drawText("DEADSHOT DOCUMENTARY", 74f, 78f, labelPaint)

        val headlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 79f
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            setShadowLayer(8f, 0f, 5f, Color.BLACK)
        }
        val headlineBottom = drawWrappedText(
            canvas, concept.headline.uppercase(Locale.ROOT), headlinePaint,
            76f, 335f, 790f, 2, 94f
        )
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(226, 233, 245)
            textSize = 35f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        drawWrappedText(canvas, concept.subtitle, subtitlePaint, 80f, max(425f, headlineBottom + 32f), 720f, 2, 46f)

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            alpha = 180
            textSize = 19f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        canvas.drawText("CONCEPT ${index + 1} / 3", 78f, 675f, footerPaint)
    }

    private fun drawWrappedText(
        canvas: Canvas,
        text: String,
        paint: Paint,
        x: Float,
        baseline: Float,
        maxWidth: Float,
        maxLines: Int,
        lineHeight: Float
    ): Float {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        var line = ""
        var y = baseline
        var count = 0
        words.forEach { word ->
            val candidate = if (line.isBlank()) word else "$line $word"
            if (line.isNotBlank() && paint.measureText(candidate) > maxWidth) {
                if (count >= maxLines) return y
                canvas.drawText(line, x, y, paint)
                y += lineHeight
                count++
                line = word
            } else line = candidate
        }
        if (line.isNotBlank() && count < maxLines) {
            canvas.drawText(line, x, y, paint)
            y += lineHeight
        }
        return y
    }

    private fun writeAtomically(file: File, value: String) {
        val temp = File.createTempFile(".manifest-", ".part", file.parentFile)
        try {
            temp.writeText(value, Charsets.UTF_8)
            if (file.exists() && !file.delete()) throw IllegalStateException("Could not replace thumbnail manifest.")
            if (!temp.renameTo(file)) throw IllegalStateException("Could not commit thumbnail manifest.")
        } finally {
            temp.delete()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val WIDTH = 1280
        const val HEIGHT = 720
    }
}

/** Thumbnail rendering plus local Qwen copy/metadata drafting. */
class CreatorThumbnailSkill(
    private val profile: ProfessionalSkillProfile,
    private val projectsRootDirectory: File,
    private val engine: LocalThumbnailDesignEngine,
    private val generate: suspend (ModelRequest) -> Result<ModelResponse>
) : DeadshotSkill {
    override val id: String = profile.id
    override val displayName: String = profile.displayName

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match the thumbnail specialist." }
        val projectId = WORKFLOW_ID.find(task.instruction)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Creator workflow ID is missing from the thumbnail task.")
        val topic = OWNER_TOPIC.find(task.instruction)?.groupValues?.get(1)?.trim()?.take(180)
            ?: throw IllegalArgumentException("Owner-selected documentary topic is missing.")
        require(topic.isNotBlank()) { "Owner-selected documentary topic is blank." }

        val response = generate(
            ModelRequest(
                prompt = """
                    Produce accurate YouTube packaging copy for this owner-selected documentary topic.
                    Return one JSON object only:
                    {"title":"...", "description":"...", "hashtags":["#..."], "concepts":[{"headline":"...","subtitle":"..."},{"headline":"...","subtitle":"..."},{"headline":"...","subtitle":"..."}]}
                    All three headlines must be distinct, truthful and no more than 54 characters.
                    Subtitles must be no more than 84 characters. No fabricated trend, CTR, competitor, analytics, source, fact or licence claims.
                    Topic: $topic
                """.trimIndent(),
                sensitivity = task.sensitivity
            )
        ).getOrThrow()
        val (copy, concepts) = ThumbnailCopyFactory.parseOrFallback(response.text, topic)
        val artifacts = engine.render(projectId, concepts)

        val metadata = buildString {
            appendLine("TITLE")
            appendLine(copy.optString("title", topic).take(120))
            appendLine()
            appendLine("DESCRIPTION")
            appendLine(copy.optString("description", "A documentary about $topic.").take(4_000))
            appendLine()
            appendLine("HASHTAGS")
            val tags = copy.optJSONArray("hashtags") ?: JSONArray()
            appendLine((0 until tags.length()).mapNotNull { tags.optString(it).takeIf { value -> value.isNotBlank() } }
                .distinct().take(20).joinToString(" "))
            appendLine()
            appendLine("THUMBNAIL FILES")
            artifacts.forEach { appendLine("${it.file.name} · SHA-256 ${it.sha256}") }
            appendLine()
            appendLine("LIMITATION")
            appendLine("Thumbnails are local typographic/procedural graphics, not generative photographs. No CTR or competitor validation is claimed.")
        }
        val metadataFile = File(projectsRootDirectory, "$projectId/generated/delivery/Creator-Metadata.txt")
        val metadataParent = metadataFile.parentFile
        if (metadataParent == null) throw IllegalStateException("Metadata output directory is unavailable.")
        if (!metadataParent.exists() && !metadataParent.mkdirs()) {
            throw IllegalStateException("Could not create the Creator delivery metadata directory.")
        }
        val metadataTemp = File.createTempFile(".creator-metadata-", ".part", metadataParent)
        try {
            metadataTemp.writeText(metadata, Charsets.UTF_8)
            if (metadataFile.exists() && !metadataFile.delete()) {
                throw IllegalStateException("Could not replace the previous Creator metadata file.")
            }
            if (!metadataTemp.renameTo(metadataFile)) {
                throw IllegalStateException("Could not commit the Creator metadata file.")
            }
        } finally {
            metadataTemp.delete()
        }

        Result.success(buildString {
            appendLine("[REAL LOCAL THUMBNAIL PNGS GENERATED]")
            appendLine("Project: $projectId")
            appendLine("Output count: ${artifacts.size}")
            artifacts.forEach { artifact ->
                appendLine("THUMBNAIL ${artifact.index}: ${artifact.file.absolutePath} | ${artifact.byteSize} bytes | SHA-256 ${artifact.sha256} | ${artifact.headline}")
            }
            appendLine("Metadata TXT: ${metadataFile.absolutePath}")
            append("PNG files and a per-project SHA-256 manifest were saved under app-private storage.")
        })
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private companion object {
        val WORKFLOW_ID = Regex("(?m)^WORKFLOW: ([A-Za-z0-9._-]{4,64})$")
        val OWNER_TOPIC = Regex("(?mi)^OWNER-SELECTED TOPIC: (.+)$")
    }
}
