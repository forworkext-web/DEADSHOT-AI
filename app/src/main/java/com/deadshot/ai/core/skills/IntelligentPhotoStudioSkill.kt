package com.deadshot.ai.core.skills

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.SkillExecutionStatusException
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.photo.LocalPhotoProcessingEngine
import com.deadshot.ai.core.photo.NormalizedPhotoCrop
import com.deadshot.ai.core.photo.PhotoEditPlan
import com.deadshot.ai.core.photo.PhotoEditReceipt
import com.deadshot.ai.core.photo.PhotoOutputFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

interface PhotoStudioOperations {
    suspend fun edit(source: String, plan: PhotoEditPlan): PhotoEditReceipt
    suspend fun extractSubject(source: String, maxLongEdge: Int): PhotoEditReceipt
    suspend fun removeForegroundObject(source: String, maxLongEdge: Int, threshold: Float): PhotoEditReceipt
    suspend fun restoreX4(source: String): PhotoEditReceipt
    suspend fun exportToGallery(receiptId: String, expectedSha256: String): String
}

/** Qwen-callable backend adapter over the existing local photo and EDSR engines. */
class IntelligentPhotoStudioSkill(
    private val operations: PhotoStudioOperations
) : DescribedDeadshotSkill, ApprovalAwareDeadshotSkill, ReadinessAwareDeadshotSkill {
    override val id: String = SKILL_ID
    override val displayName: String = "Intelligent Photo Studio"
    override val description: String =
        "Use the local photo engine with ACTION: EDIT, EXTRACT_SUBJECT, REMOVE_FOREGROUND_OBJECT, RESTORE_X4 or EXPORT_TO_GALLERY. Supply SOURCE_URI as an owner-selected content:// URI. EDIT accepts optional CROP_LEFT/TOP/RIGHT/BOTTOM (all four), ROTATION_DEGREES, BRIGHTNESS, CONTRAST, SATURATION, MAX_LONG_EDGE, FORMAT (JPEG/PNG) and JPEG_QUALITY. Subject extraction uses on-device segmentation; object removal is bounded colour-propagation inpainting, not generative fill. RESTORE_X4 uses the pinned local EDSR model. Results remain app-private and include a RECEIPT_ID and SHA-256. EXPORT_TO_GALLERY requires RECEIPT_ID plus EXPECTED_SHA256 copied exactly from the receipt and fresh owner approval bound to that task."
    override val actionKind: ActionKind = ActionKind.EDIT_LOCAL_DRAFT
    override val executionReadiness: String =
        "AVAILABLE · LOCAL PHOTO PROCESSING · ON-DEMAND SUBJECT SEGMENTATION · EDSR X4"

    override fun requiresOwnerApproval(task: BrainTask): Boolean =
        field(task.instruction, "ACTION")?.uppercase(Locale.ROOT) == ACTION_EXPORT

    override suspend fun execute(task: BrainTask): Result<String> =
        executeWithOwnerApproval(task, ownerApproved = false)

    override suspend fun executeWithOwnerApproval(
        task: BrainTask,
        ownerApproved: Boolean
    ): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match Intelligent Photo Studio." }
        require(task.instruction.length <= MAX_INSTRUCTION_CHARS) { "Photo request exceeds the supported size limit." }
        val action = requiredField(task.instruction, "ACTION").uppercase(Locale.ROOT)
        if (action == ACTION_EXPORT && !ownerApproved) {
            return Result.failure(
                SkillExecutionStatusException(
                    TaskStatus.NEEDS_APPROVAL,
                    "Gallery export requires fresh owner approval."
                )
            )
        }
        val result = when (action) {
            ACTION_EDIT -> {
                val source = sourceUri(task.instruction)
                val plan = editPlan(task.instruction)
                receiptSummary(operations.edit(source, plan), "LOCAL_EDIT")
            }
            ACTION_EXTRACT -> {
                val source = sourceUri(task.instruction)
                val maxLongEdge = integerField(task.instruction, "MAX_LONG_EDGE", 256..4096, 2560)
                receiptSummary(operations.extractSubject(source, maxLongEdge), "SUBJECT_CUTOUT")
            }
            ACTION_REMOVE -> {
                val source = sourceUri(task.instruction)
                val maxLongEdge = integerField(task.instruction, "MAX_LONG_EDGE", 256..1920, 1600)
                val threshold = floatField(task.instruction, "FOREGROUND_THRESHOLD", 0.55f..0.9f, 0.68f)
                receiptSummary(operations.removeForegroundObject(source, maxLongEdge, threshold), "BOUNDED_INPAINT")
            }
            ACTION_RESTORE -> {
                val source = sourceUri(task.instruction)
                receiptSummary(operations.restoreX4(source), "EDSR_X4_RESTORATION")
            }
            ACTION_EXPORT -> {
                val receiptId = requiredField(task.instruction, "RECEIPT_ID")
                require(RECEIPT_ID.matches(receiptId)) { "RECEIPT_ID is invalid." }
                val expectedSha256 = requiredField(task.instruction, "EXPECTED_SHA256").lowercase(Locale.ROOT)
                require(SHA256.matches(expectedSha256)) { "EXPECTED_SHA256 must be a 64-character SHA-256 hex digest." }
                "GALLERY_EXPORT_COMPLETE\nURI: ${operations.exportToGallery(receiptId, expectedSha256)}"
            }
            else -> throw IllegalArgumentException("Unsupported Intelligent Photo Studio action: $action.")
        }
        Result.success(result)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun sourceUri(instruction: String): String {
        val raw = requiredField(instruction, "SOURCE_URI")
        val uri = URI(raw)
        require(uri.scheme == "content" && !uri.rawAuthority.isNullOrBlank()) {
            "SOURCE_URI must be an owner-selected content:// URI; arbitrary file paths are not accepted."
        }
        return raw
    }

    private fun editPlan(instruction: String): PhotoEditPlan {
        val cropKeys = listOf("CROP_LEFT", "CROP_TOP", "CROP_RIGHT", "CROP_BOTTOM")
        val present = cropKeys.map { field(instruction, it) != null }
        require(present.all { it } || present.none { it }) {
            "A crop must provide all four normalized edges or none."
        }
        val crop = if (present.all { it }) {
            NormalizedPhotoCrop(
                floatField(instruction, "CROP_LEFT", 0f..1f, 0f),
                floatField(instruction, "CROP_TOP", 0f..1f, 0f),
                floatField(instruction, "CROP_RIGHT", 0f..1f, 1f),
                floatField(instruction, "CROP_BOTTOM", 0f..1f, 1f)
            )
        } else NormalizedPhotoCrop.FULL
        val format = when (field(instruction, "FORMAT")?.uppercase(Locale.ROOT) ?: "JPEG") {
            "JPEG" -> PhotoOutputFormat.JPEG
            "PNG" -> PhotoOutputFormat.PNG
            else -> throw IllegalArgumentException("FORMAT must be JPEG or PNG.")
        }
        return PhotoEditPlan(
            crop = crop,
            rotationDegrees = integerField(instruction, "ROTATION_DEGREES", -360..360, 0),
            brightness = floatField(instruction, "BRIGHTNESS", -1f..1f, 0f),
            contrast = floatField(instruction, "CONTRAST", 0f..2f, 1f),
            saturation = floatField(instruction, "SATURATION", 0f..2f, 1f),
            maxLongEdge = integerField(instruction, "MAX_LONG_EDGE", 256..8192, 4096),
            outputFormat = format,
            jpegQuality = integerField(instruction, "JPEG_QUALITY", 50..100, 92)
        )
    }

    private fun receiptSummary(receipt: PhotoEditReceipt, operation: String): String =
        buildString {
            appendLine("PHOTO_OPERATION_COMPLETE: $operation")
            appendLine("RECEIPT_ID: ${receipt.outputFile.name}")
            appendLine("WIDTH: ${receipt.width}")
            appendLine("HEIGHT: ${receipt.height}")
            appendLine("FORMAT: ${receipt.format.name}")
            appendLine("SIZE_BYTES: ${receipt.sizeBytes}")
            appendLine("SHA256: ${receipt.sha256}")
            append("OUTPUT: app-private; use EXPORT_TO_GALLERY with this RECEIPT_ID after owner approval.")
        }

    private fun requiredField(instruction: String, key: String): String =
        field(instruction, key)?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("$key is required.")

    private fun field(instruction: String, key: String): String? =
        Regex("(?im)^\\s*" + Regex.escape(key) + "\\s*:\\s*(.*?)\\s*$")
            .find(instruction)?.groupValues?.getOrNull(1)?.trim()

    private fun integerField(instruction: String, key: String, range: IntRange, default: Int): Int {
        val raw = field(instruction, key) ?: return default
        val value = raw.toIntOrNull() ?: throw IllegalArgumentException("$key must be an integer.")
        require(value in range) { "$key must be within ${range.first}..${range.last}." }
        return value
    }

    private fun floatField(instruction: String, key: String, range: ClosedFloatingPointRange<Float>, default: Float): Float {
        val raw = field(instruction, key) ?: return default
        val value = raw.toFloatOrNull() ?: throw IllegalArgumentException("$key must be a number.")
        require(value.isFinite() && value in range) { "$key is outside its supported range." }
        return value
    }

    private companion object {
        const val SKILL_ID = "intelligent_photo_studio"
        const val ACTION_EXPORT = "EXPORT_TO_GALLERY"
        const val ACTION_EDIT = "EDIT"
        const val ACTION_EXTRACT = "EXTRACT_SUBJECT"
        const val ACTION_REMOVE = "REMOVE_FOREGROUND_OBJECT"
        const val ACTION_RESTORE = "RESTORE_X4"
        const val MAX_INSTRUCTION_CHARS = 8_000
        val RECEIPT_ID = Regex("[A-Za-z0-9._-]{8,120}\\.(?:jpg|jpeg|png)", RegexOption.IGNORE_CASE)
        val SHA256 = Regex("[a-f0-9]{64}")
    }
}

/** Local adapter; receipt export is reconstructed from a filename and re-hashed after process death. */
class AndroidPhotoStudioOperations(context: Context) : PhotoStudioOperations {
    private val appContext = context.applicationContext
    private val engine = LocalPhotoProcessingEngine(appContext)
    private val outputRoot = File(appContext.filesDir, "photo-edits").canonicalFile

    override suspend fun edit(source: String, plan: PhotoEditPlan): PhotoEditReceipt {
        return engine.edit(requireOwnerSelected(source), plan)
    }
    override suspend fun extractSubject(source: String, maxLongEdge: Int): PhotoEditReceipt {
        return engine.extractSubject(requireOwnerSelected(source), maxLongEdge)
    }
    override suspend fun removeForegroundObject(source: String, maxLongEdge: Int, threshold: Float): PhotoEditReceipt {
        return engine.removeForegroundObject(requireOwnerSelected(source), maxLongEdge, threshold)
    }
    override suspend fun restoreX4(source: String): PhotoEditReceipt {
        return engine.restoreNeuralX4(requireOwnerSelected(source))
    }

    private fun requireOwnerSelected(rawSource: String): Uri {
        val source = Uri.parse(rawSource)
        require(source.scheme == "content" && !source.authority.isNullOrBlank()) {
            "The source must be a content URI."
        }
        require(appContext.contentResolver.persistedUriPermissions.any {
            it.uri == source && it.isReadPermission
        }) {
            "The source image must be selected by the owner and have a persisted read grant."
        }
        return source
    }

    override suspend fun exportToGallery(receiptId: String, expectedSha256: String): String =
        withContext(Dispatchers.IO) {
            require(receiptId.matches(Regex("[A-Za-z0-9._-]{8,120}\\.(?:jpg|jpeg|png)", RegexOption.IGNORE_CASE))) {
                "Photo receipt ID is invalid."
            }
            val file = File(outputRoot, receiptId).canonicalFile
            require(file.parentFile == outputRoot && file.isFile) { "Photo receipt is missing or outside private photo storage." }
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            require(options.outWidth > 0 && options.outHeight > 0) { "Photo receipt is not a supported image." }
            val format = when (file.extension.lowercase(Locale.ROOT)) {
                "png" -> PhotoOutputFormat.PNG
                "jpg", "jpeg" -> PhotoOutputFormat.JPEG
                else -> throw IllegalArgumentException("Photo receipt format is not supported.")
            }
            val actualSha256 = sha256(file)
            require(actualSha256 == expectedSha256.lowercase(Locale.ROOT)) {
                "Photo receipt SHA-256 changed; refusing Gallery export."
            }
            val receipt = PhotoEditReceipt(
                outputFile = file,
                width = options.outWidth,
                height = options.outHeight,
                format = format,
                sizeBytes = file.length(),
                sha256 = actualSha256
            )
            engine.exportToGallery(receipt).toString()
        }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}


/** Separate approved Superpower 34 entry for the pinned, on-demand EDSR x4 restoration path. */
class ImageRestorationGuardianSkill(
    private val operations: PhotoStudioOperations
) : DescribedDeadshotSkill, ReadinessAwareDeadshotSkill {
    override val id: String = "image_restoration_guardian"
    override val displayName: String = "Image Restoration Guardian"
    override val description: String =
        "Run the pinned local EDSR x4 super-resolution model on an owner-selected SOURCE_URI content:// image. The restored image is saved privately with a SHA-256 receipt; this is super-resolution, not generative fill, denoising or deblurring. Use Intelligent Photo Studio EXPORT_TO_GALLERY with the returned RECEIPT_ID and EXPECTED_SHA256 after owner approval to export."
    override val actionKind: ActionKind = ActionKind.EDIT_LOCAL_DRAFT
    override val executionReadiness: String = "AVAILABLE · PINNED EDSR X4 · ON-DEMAND LOCAL INFERENCE"

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match Image Restoration Guardian." }
        require(task.instruction.length <= 2_000) { "Restoration request exceeds the supported size limit." }
        val raw = Regex("(?im)^\\s*SOURCE_URI\\s*:\\s*(.*?)\\s*$")
            .find(task.instruction)?.groupValues?.getOrNull(1)?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("SOURCE_URI is required.")
        val source = URI(raw)
        require(source.scheme == "content" && !source.rawAuthority.isNullOrBlank()) {
            "SOURCE_URI must be an owner-selected content:// URI."
        }
        val receipt = operations.restoreX4(raw)
        Result.success(
            "IMAGE RESTORATION COMPLETE · EDSR_X4\n" +
                "RECEIPT_ID: ${receipt.outputFile.name}\n" +
                "WIDTH: ${receipt.width}\nHEIGHT: ${receipt.height}\n" +
                "SIZE_BYTES: ${receipt.sizeBytes}\nSHA256: ${receipt.sha256}\n" +
                "Output remains app-private; Gallery export requires owner approval."
        )
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}
