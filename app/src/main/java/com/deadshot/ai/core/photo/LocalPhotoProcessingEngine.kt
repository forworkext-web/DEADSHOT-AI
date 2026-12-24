package com.deadshot.ai.core.photo

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

data class NormalizedPhotoCrop(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    init {
        require(left >= 0f && top >= 0f && right <= 1f && bottom <= 1f && right > left && bottom > top) {
            "Crop must be an ordered rectangle between 0 and 1."
        }
    }
    companion object { val FULL = NormalizedPhotoCrop(0f, 0f, 1f, 1f) }
}

enum class PhotoOutputFormat { JPEG, PNG }

data class PhotoEditPlan(
    val crop: NormalizedPhotoCrop = NormalizedPhotoCrop.FULL,
    val rotationDegrees: Int = 0,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val maxLongEdge: Int = 4096,
    val outputFormat: PhotoOutputFormat = PhotoOutputFormat.JPEG,
    val jpegQuality: Int = 92
) {
    init {
        require(rotationDegrees % 90 == 0) { "Rotation must be a multiple of 90 degrees." }
        require(brightness in -1f..1f && contrast in 0f..2f && saturation in 0f..2f) {
            "Color adjustments exceed the supported range."
        }
        require(maxLongEdge in 256..8192) { "Output long edge must be between 256 and 8192 pixels." }
        require(jpegQuality in 50..100) { "JPEG quality must be between 50 and 100." }
    }
}

data class PhotoEditReceipt(
    val outputFile: File, val width: Int, val height: Int, val format: PhotoOutputFormat,
    val sizeBytes: Long, val sha256: String
)

/**
 * Conventional local crop/rotate/color/resize processing with bounded decode.
 * Semantic removal, neural restoration, portrait segmentation and generative
 * fill are separate capabilities and are not claimed by this engine.
 */
class LocalPhotoProcessingEngine(context: Context) {
    private val appContext = context.applicationContext
    private val outputRoot = File(appContext.filesDir, "photo-edits")

    suspend fun edit(source: Uri, plan: PhotoEditPlan): PhotoEditReceipt = withContext(Dispatchers.IO) {
        require(source.scheme == "content" || source.scheme == "file") {
            "Source must be a content or file URI."
        }
        if (!outputRoot.exists() && !outputRoot.mkdirs()) throw IOException("Could not create photo output storage.")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = appContext.contentResolver.openInputStream(source)
            ?: throw IOException("Could not open the selected photo.")
        boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
        // decodeStream intentionally returns null when inJustDecodeBounds is true.
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Selected file is not a supported image." }

        val sampleSize = calculateSampleSize(bounds.outWidth, bounds.outHeight, plan.maxLongEdge)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap = appContext.contentResolver.openInputStream(source)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: throw IOException("Image decoding failed.")
        try {
            currentCoroutineContext().ensureActive()
            if (plan.rotationDegrees != 0) {
                val rotated = Bitmap.createBitmap(
                    bitmap, 0, 0, bitmap.width, bitmap.height,
                    Matrix().apply { postRotate(plan.rotationDegrees.toFloat()) }, true
                )
                if (rotated !== bitmap) bitmap.recycle()
                bitmap = rotated
            }

            val crop = plan.crop
            val left = (bitmap.width * crop.left).roundToInt().coerceIn(0, bitmap.width - 1)
            val top = (bitmap.height * crop.top).roundToInt().coerceIn(0, bitmap.height - 1)
            val right = (bitmap.width * crop.right).roundToInt().coerceIn(left + 1, bitmap.width)
            val bottom = (bitmap.height * crop.bottom).roundToInt().coerceIn(top + 1, bitmap.height)
            if (left != 0 || top != 0 || right != bitmap.width || bottom != bitmap.height) {
                val cropped = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
                if (cropped !== bitmap) bitmap.recycle()
                bitmap = cropped
            }

            currentCoroutineContext().ensureActive()
            if (plan.brightness != 0f || plan.contrast != 1f || plan.saturation != 1f) {
                val adjusted = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
                val colors = ColorMatrix().apply { setSaturation(plan.saturation) }
                val offset = plan.brightness * 255f + 128f * (1f - plan.contrast)
                colors.postConcat(ColorMatrix(floatArrayOf(
                    plan.contrast, 0f, 0f, 0f, offset,
                    0f, plan.contrast, 0f, 0f, offset,
                    0f, 0f, plan.contrast, 0f, offset,
                    0f, 0f, 0f, 1f, 0f
                )))
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    colorFilter = ColorMatrixColorFilter(colors)
                }
                Canvas(adjusted).drawBitmap(bitmap, 0f, 0f, paint)
                bitmap.recycle()
                bitmap = adjusted
            }

            currentCoroutineContext().ensureActive()
            val longEdge = max(bitmap.width, bitmap.height)
            if (longEdge > plan.maxLongEdge) {
                val scale = plan.maxLongEdge.toFloat() / longEdge.toFloat()
                val resized = Bitmap.createScaledBitmap(
                    bitmap, max(1, (bitmap.width * scale).roundToInt()),
                    max(1, (bitmap.height * scale).roundToInt()), true
                )
                if (resized !== bitmap) bitmap.recycle()
                bitmap = resized
            }

            val extension = if (plan.outputFormat == PhotoOutputFormat.PNG) "png" else "jpg"
            val output = File(outputRoot, "photo-${UUID.randomUUID()}.$extension")
            val temporary = File.createTempFile(".photo-", ".part", outputRoot)
            try {
                val format = if (plan.outputFormat == PhotoOutputFormat.PNG) Bitmap.CompressFormat.PNG
                    else Bitmap.CompressFormat.JPEG
                temporary.outputStream().buffered().use { stream ->
                    if (!bitmap.compress(format, plan.jpegQuality, stream)) throw IOException("Android image encoder failed.")
                    stream.flush()
                }
                currentCoroutineContext().ensureActive()
                if (!temporary.renameTo(output)) throw IOException("Could not finalize edited photo.")
                PhotoEditReceipt(output, bitmap.width, bitmap.height, plan.outputFormat, output.length(), sha256(output))
            } catch (error: Exception) {
                temporary.delete()
                output.delete()
                throw error
            }
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }


    /** Export a verified app-private edit into the user's Gallery using scoped MediaStore. */
    suspend fun exportToGallery(receipt: PhotoEditReceipt): Uri = withContext(Dispatchers.IO) {
        val source = receipt.outputFile.canonicalFile
        require(source.parentFile == outputRoot.canonicalFile) {
            "Gallery export accepts only files created by this photo engine."
        }
        require(source.isFile && source.length() == receipt.sizeBytes && source.length() > 0L) {
            "Edited image is missing or its size changed."
        }
        require(sha256(source).equals(receipt.sha256, ignoreCase = true)) {
            "Edited image SHA-256 changed; refusing Gallery export."
        }
        val png = receipt.format == PhotoOutputFormat.PNG
        val extension = if (png) "png" else "jpg"
        val mimeType = if (png) "image/png" else "image/jpeg"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "DEADSHOT-${System.currentTimeMillis()}.$extension")
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/DEADSHOT AI")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = appContext.contentResolver
        val galleryUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Android could not create the Gallery item.")
        try {
            resolver.openOutputStream(galleryUri, "w")?.use { output ->
                source.inputStream().buffered().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                    output.flush()
                }
            } ?: throw IOException("Android could not open the Gallery output stream.")
            val published = resolver.update(
                galleryUri,
                ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                null,
                null
            )
            if (published != 1) throw IOException("Android could not publish the completed Gallery item.")
            galleryUri
        } catch (error: Exception) {
            runCatching { resolver.delete(galleryUri, null, null) }
            throw error
        }
    }

    private fun calculateSampleSize(width: Int, height: Int, maxLongEdge: Int): Int {
        var sample = 1
        val pixels = width.toLong() * height.toLong()
        while (width / sample > maxLongEdge * 2 || height / sample > maxLongEdge * 2 ||
            pixels / (sample.toLong() * sample.toLong()) > MAX_DECODE_PIXELS
        ) sample *= 2
        return sample
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object { const val MAX_DECODE_PIXELS = 6_000_000L }
}
