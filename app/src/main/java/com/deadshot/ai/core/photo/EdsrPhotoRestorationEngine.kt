package com.deadshot.ai.core.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.android.gms.litert.LiteRt
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * On-demand CPU EDSR x4 super-resolution. Model SHA and Apache-2.0 provenance
 * are pinned by CI. Input/output are fixed NCHW float32 RGB tensors:
 * [1,3,128,128] -> [1,3,512,512].
 *
 * This is image upscaling, not generative fill or recovery of information absent
 * from the source image. The conservative 192px long-edge limit is intended to
 * bound CPU work and output memory until target-phone benchmarking is accepted.
 */
class EdsrPhotoRestorationEngine(context: Context) {
    private val appContext = context.applicationContext
    private val outputRoot = File(appContext.filesDir, "photo-edits")
    private val inferenceDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "DEADSHOT-Photo-LiteRT").apply { priority = Thread.NORM_PRIORITY }
    }.asCoroutineDispatcher()

    suspend fun restoreX4(source: Uri): PhotoEditReceipt = withContext(inferenceDispatcher) {
        require(source.scheme == "content" || source.scheme == "file") {
            "Source must be a content or file URI."
        }
        if (!outputRoot.exists() && !outputRoot.mkdirs()) {
            throw IllegalStateException("Could not create private photo output storage.")
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        appContext.contentResolver.openInputStream(source)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: throw IllegalStateException("Could not open the selected photo.")
        require(bounds.outWidth > 0 && bounds.outHeight > 0) {
            "Selected file is not a supported image."
        }
        val decode = BitmapFactory.Options().apply {
            inSampleSize = calculateSampleSize(bounds.outWidth, bounds.outHeight, MAX_INPUT_LONG_EDGE)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val inputBitmap = appContext.contentResolver.openInputStream(source)?.use {
            BitmapFactory.decodeStream(it, null, decode)
        } ?: throw IllegalStateException("Image decoding failed.")
        try {
            currentCoroutineContext().ensureActive()
            val width = inputBitmap.width
            val height = inputBitmap.height
            require(maxOf(width, height) <= MAX_INPUT_LONG_EDGE &&
                width.toLong() * height.toLong() <= MAX_INPUT_PIXELS) {
                "EDSR input exceeds the conservative on-device image budget."
            }
            val outputWidth = Math.multiplyExact(width, SCALE)
            val outputHeight = Math.multiplyExact(height, SCALE)
            require(outputWidth.toLong() * outputHeight.toLong() <= MAX_OUTPUT_PIXELS) {
                "The 4x result exceeds the safe output pixel budget."
            }

            val modelFile = verifiedModelFile()
            val environment = LiteRtPhotoRuntime.get(appContext)
            val options = CompiledModel.Options(Accelerator.CPU).apply {
                cpuOptions = CompiledModel.CpuOptions(numThreads = CPU_THREADS)
            }
            val model = CompiledModel.create(modelFile.absolutePath, options, environment)
            try {
                val inputs = model.createInputBuffers()
                val outputs = model.createOutputBuffers()
                require(inputs.size == 1 && outputs.size == 1) {
                    "Pinned EDSR model must expose one input and one output."
                }
                try {
                    val tileInput = FloatArray(TILE_SIZE * TILE_SIZE * 3)
                    val outputPlane = OUTPUT_SIZE * OUTPUT_SIZE
                    val tileOutput = IntArray(outputPlane)
                    inputs[0].writeFloat(tileInput)
                    model.run(inputs, outputs)
                    require(outputs[0].readFloat().size == outputPlane * 3) {
                        "EDSR warm-up returned an unexpected tensor shape."
                    }

                    val sourcePixels = IntArray(width * height)
                    inputBitmap.getPixels(sourcePixels, 0, width, 0, 0, width, height)
                    val result = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
                    try {
                        for (tile in RealEsrganTilePlanner.plan(width, height)) {
                            currentCoroutineContext().ensureActive()
                            fillInput(tileInput, sourcePixels, width, height, tile)
                            inputs[0].writeFloat(tileInput)
                            model.run(inputs, outputs)
                            val prediction = outputs[0].readFloat()
                            require(prediction.size == outputPlane * 3) {
                                "EDSR returned an unexpected output tensor shape."
                            }
                            for (p in 0 until outputPlane) {
                                val red = toByte(prediction[p])
                                val green = toByte(prediction[outputPlane + p])
                                val blue = toByte(prediction[2 * outputPlane + p])
                                tileOutput[p] = (0xFF shl 24) or
                                    (red shl 16) or (green shl 8) or blue
                            }

                            val sourceX = tile.left + tile.cropLeft
                            val sourceY = tile.top + tile.cropTop
                            val copyWidth = minOf(TILE_SIZE - tile.cropLeft - tile.cropRight, width - sourceX).coerceAtLeast(0)
                            val copyHeight = minOf(TILE_SIZE - tile.cropTop - tile.cropBottom, height - sourceY).coerceAtLeast(0)
                            if (copyWidth > 0 && copyHeight > 0) {
                                val offset = tile.cropTop * SCALE * OUTPUT_SIZE + tile.cropLeft * SCALE
                                result.setPixels(
                                    tileOutput, offset, OUTPUT_SIZE,
                                    sourceX * SCALE, sourceY * SCALE,
                                    copyWidth * SCALE, copyHeight * SCALE
                                )
                            }
                        }
                        currentCoroutineContext().ensureActive()
                        saveVerifiedJpeg(result)
                    } finally {
                        result.recycle()
                    }
                } finally {
                    outputs.forEach { it.close() }
                    inputs.forEach { it.close() }
                }
            } finally {
                model.close()
            }
        } finally {
            if (!inputBitmap.isRecycled) inputBitmap.recycle()
        }
    }

    private fun fillInput(
        target: FloatArray,
        source: IntArray,
        width: Int,
        height: Int,
        tile: RealEsrganTile
    ) {
        val plane = TILE_SIZE * TILE_SIZE
        for (y in 0 until TILE_SIZE) {
            val sourceY = (tile.top + y).coerceAtMost(height - 1)
            for (x in 0 until TILE_SIZE) {
                val sourceX = (tile.left + x).coerceAtMost(width - 1)
                val argb = source[sourceY * width + sourceX]
                val p = y * TILE_SIZE + x
                target[p] = ((argb shr 16) and 0xFF) / 255f
                target[plane + p] = ((argb shr 8) and 0xFF) / 255f
                target[2 * plane + p] = (argb and 0xFF) / 255f
            }
        }
    }

    private fun toByte(value: Float): Int =
        ((if (value.isFinite()) value else 0f).coerceIn(0f, 1f) * 255f + 0.5f).toInt()

    private suspend fun verifiedModelFile(): File {
        val directory = File(appContext.noBackupFilesDir, "photo-restoration")
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Could not create private EDSR model storage.")
        }
        val destination = File(directory, MODEL_FILE_NAME)
        if (destination.isFile && destination.length() in 1..MAX_MODEL_BYTES &&
            sha256(destination).equals(MODEL_SHA256, ignoreCase = true)
        ) return destination
        if (destination.exists() && !destination.delete()) {
            throw IllegalStateException("Could not replace an invalid cached EDSR model.")
        }
        val temporary = File.createTempFile(".$MODEL_FILE_NAME.", ".part", directory)
        try {
            appContext.assets.open(MODEL_ASSET_PATH).buffered().use { input ->
                temporary.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var copied = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        copied += count
                        require(copied <= MAX_MODEL_BYTES) { "EDSR model exceeded its size limit." }
                        output.write(buffer, 0, count)
                    }
                }
            }
            require(temporary.length() in 1..MAX_MODEL_BYTES &&
                sha256(temporary).equals(MODEL_SHA256, ignoreCase = true)) {
                "EDSR model size or SHA-256 does not match the pinned Apache-2.0 model."
            }
            if (!temporary.renameTo(destination)) {
                throw IllegalStateException("Could not finalize the verified EDSR model.")
            }
            return destination
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun saveVerifiedJpeg(bitmap: Bitmap): PhotoEditReceipt {
        val destination = File(outputRoot, "neural-x4-${UUID.randomUUID()}.jpg")
        val temporary = File.createTempFile(".neural-x4-", ".part", outputRoot)
        try {
            FileOutputStream(temporary).use { stream ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)) {
                    throw IllegalStateException("EDSR JPEG encoding failed.")
                }
                stream.flush()
                stream.fd.sync()
            }
            if (!temporary.renameTo(destination)) {
                throw IllegalStateException("Could not finalize the neural restoration output.")
            }
            return PhotoEditReceipt(
                destination, bitmap.width, bitmap.height, PhotoOutputFormat.JPEG,
                destination.length(), sha256(destination)
            )
        } catch (error: Exception) {
            temporary.delete()
            destination.delete()
            throw error
        }
    }

    private fun calculateSampleSize(width: Int, height: Int, maxLongEdge: Int): Int {
        var sample = 1
        while (maxOf(width / sample, height / sample) > maxLongEdge ||
            (width.toLong() / sample) * (height.toLong() / sample) > MAX_INPUT_PIXELS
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

    private companion object {
        const val MODEL_FILE_NAME = "edsr-x4.tflite"
        const val MODEL_ASSET_PATH = "photo-restoration/$MODEL_FILE_NAME"
        const val MODEL_SHA256 = "77fdb8655436844e94187ce6675f5c8c73ed5bf3080327d8ebe96e15da829bde"
        const val MAX_MODEL_BYTES = 9L * 1024L * 1024L
        const val MAX_INPUT_LONG_EDGE = 192
        const val MAX_INPUT_PIXELS = 36_864L
        const val MAX_OUTPUT_PIXELS = 589_824L
        const val TILE_SIZE = 128
        const val OUTPUT_SIZE = 512
        const val SCALE = 4
        const val CPU_THREADS = 2
    }
}

private object LiteRtPhotoRuntime {
    private val mutex = Mutex()
    @Volatile private var cached: Environment? = null
    suspend fun get(context: Context): Environment {
        cached?.let { return it }
        return mutex.withLock {
            cached ?: LiteRt.initialize(context.applicationContext).await().also { cached = it }
        }
    }
}
