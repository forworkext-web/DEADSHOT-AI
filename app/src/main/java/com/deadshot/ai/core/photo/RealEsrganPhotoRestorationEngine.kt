package com.deadshot.ai.core.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorType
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
 * On-demand CPU-only Real-ESRGAN x4 super-resolution.
 * The signed APK carries an immutable, hash-pinned model. LiteRT compilation
 * and inference run on one background thread; buffers are reused for all tiles.
 */
class RealEsrganPhotoRestorationEngine(context: Context) {
    private val appContext = context.applicationContext
    private val outputRoot = File(appContext.filesDir, "photo-edits")
    private val inferenceDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "DEADSHOT-Photo-LiteRT").apply { priority = Thread.NORM_PRIORITY }
    }.asCoroutineDispatcher()

    suspend fun restoreX4(source: Uri, maxInputLongEdge: Int = MAX_INPUT_LONG_EDGE): PhotoEditReceipt =
        withContext(inferenceDispatcher) {
            require(source.scheme == "content" || source.scheme == "file") {
                "Source must be a content or file URI."
            }
            require(maxInputLongEdge in 128..MAX_INPUT_LONG_EDGE) {
                "Neural restoration input is limited to a 512-pixel long edge on this device profile."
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
                inSampleSize = calculateSampleSize(bounds.outWidth, bounds.outHeight, maxInputLongEdge)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val inputBitmap = appContext.contentResolver.openInputStream(source)?.use {
                BitmapFactory.decodeStream(it, null, decode)
            } ?: throw IllegalStateException("Image decoding failed.")
            try {
                currentCoroutineContext().ensureActive()
                val inputWidth = inputBitmap.width
                val inputHeight = inputBitmap.height
                require(maxOf(inputWidth, inputHeight) <= MAX_INPUT_LONG_EDGE &&
                    inputWidth.toLong() * inputHeight.toLong() <= MAX_INPUT_PIXELS) {
                    "Decoded image exceeds the safe neural restoration dimensions."
                }
                val outputWidth = Math.multiplyExact(inputWidth, RealEsrganTilePlanner.SCALE)
                val outputHeight = Math.multiplyExact(inputHeight, RealEsrganTilePlanner.SCALE)
                require(outputWidth.toLong() * outputHeight.toLong() <= MAX_OUTPUT_PIXELS) {
                    "The 4x result would exceed the safe output pixel budget."
                }

                val modelFile = verifiedModelFile()
                val environment = LiteRtPhotoRuntime.get(appContext)
                val options = CompiledModel.Options(Accelerator.CPU).apply {
                    cpuOptions = CompiledModel.CpuOptions(numThreads = CPU_THREADS)
                }
                val model = CompiledModel.create(modelFile.absolutePath, options, environment)
                try {
                    val inputType = model.getInputTensorType(INPUT_TENSOR_NAME)
                    val outputType = model.getOutputTensorType(OUTPUT_TENSOR_NAME)
                    require(inputType.elementType == TensorType.ElementType.FLOAT &&
                        outputType.elementType == TensorType.ElementType.FLOAT) {
                        "Pinned Real-ESRGAN TFLite model must use float32 input and output tensors."
                    }
                    val inputDimensions = inputType.layout?.dimensions
                        ?: throw IllegalStateException("Real-ESRGAN input tensor dimensions are unavailable.")
                    val outputDimensions = outputType.layout?.dimensions
                        ?: throw IllegalStateException("Real-ESRGAN output tensor dimensions are unavailable.")
                    val inputNchw = inputDimensions == listOf(1, 3, MODEL_INPUT_SIZE, MODEL_INPUT_SIZE)
                    val inputNhwc = inputDimensions == listOf(1, MODEL_INPUT_SIZE, MODEL_INPUT_SIZE, 3)
                    val outputNchw = outputDimensions == listOf(1, 3, MODEL_OUTPUT_SIZE, MODEL_OUTPUT_SIZE)
                    val outputNhwc = outputDimensions == listOf(1, MODEL_OUTPUT_SIZE, MODEL_OUTPUT_SIZE, 3)
                    require(inputNchw || inputNhwc) {
                        "Unexpected Real-ESRGAN input tensor layout: $inputDimensions"
                    }
                    require(outputNchw || outputNhwc) {
                        "Unexpected Real-ESRGAN output tensor layout: $outputDimensions"
                    }

                    val inputs = model.createInputBuffers()
                    val outputs = model.createOutputBuffers()
                    require(inputs.size == 1 && outputs.size == 1) {
                        "Pinned Real-ESRGAN model must expose one input and one output."
                    }
                    try {
                        val inputTile = FloatArray(MODEL_INPUT_SIZE * MODEL_INPUT_SIZE * 3)
                        val outputPixels = IntArray(MODEL_OUTPUT_SIZE * MODEL_OUTPUT_SIZE)
                        val inputPlane = MODEL_INPUT_SIZE * MODEL_INPUT_SIZE
                        val outputPlane = MODEL_OUTPUT_SIZE * MODEL_OUTPUT_SIZE
                        inputs[0].writeFloat(inputTile)
                        model.run(inputs, outputs)
                        require(outputs[0].readFloat().size == outputPlane * 3) {
                            "Real-ESRGAN warm-up returned an unexpected tensor size."
                        }

                        val sourcePixels = IntArray(inputWidth * inputHeight)
                        inputBitmap.getPixels(sourcePixels, 0, inputWidth, 0, 0, inputWidth, inputHeight)
                        val resultBitmap = Bitmap.createBitmap(
                            outputWidth, outputHeight, Bitmap.Config.ARGB_8888
                        )
                        try {
                            for (tile in RealEsrganTilePlanner.plan(inputWidth, inputHeight)) {
                                currentCoroutineContext().ensureActive()
                                fillInput(inputTile, sourcePixels, inputWidth, inputHeight, tile, inputNchw)
                                inputs[0].writeFloat(inputTile)
                                model.run(inputs, outputs)
                                val prediction = outputs[0].readFloat()
                                require(prediction.size == outputPlane * 3) {
                                    "Real-ESRGAN returned an unexpected output tensor size."
                                }
                                for (pixel in 0 until outputPlane) {
                                    val redIndex = if (outputNchw) pixel else pixel * 3
                                    val greenIndex = if (outputNchw) outputPlane + pixel else pixel * 3 + 1
                                    val blueIndex = if (outputNchw) outputPlane * 2 + pixel else pixel * 3 + 2
                                    val red = toByte(prediction[redIndex])
                                    val green = toByte(prediction[greenIndex])
                                    val blue = toByte(prediction[blueIndex])
                                    outputPixels[pixel] = (0xFF shl 24) or
                                        (red shl 16) or (green shl 8) or blue
                                }

                                val sourceX = tile.left + tile.cropLeft
                                val sourceY = tile.top + tile.cropTop
                                val copyWidth = minOf(
                                    MODEL_INPUT_SIZE - tile.cropLeft - tile.cropRight,
                                    inputWidth - sourceX
                                ).coerceAtLeast(0)
                                val copyHeight = minOf(
                                    MODEL_INPUT_SIZE - tile.cropTop - tile.cropBottom,
                                    inputHeight - sourceY
                                ).coerceAtLeast(0)
                                if (copyWidth > 0 && copyHeight > 0) {
                                    val sourceOffset =
                                        tile.cropTop * RealEsrganTilePlanner.SCALE * MODEL_OUTPUT_SIZE +
                                            tile.cropLeft * RealEsrganTilePlanner.SCALE
                                    resultBitmap.setPixels(
                                        outputPixels,
                                        sourceOffset,
                                        MODEL_OUTPUT_SIZE,
                                        sourceX * RealEsrganTilePlanner.SCALE,
                                        sourceY * RealEsrganTilePlanner.SCALE,
                                        copyWidth * RealEsrganTilePlanner.SCALE,
                                        copyHeight * RealEsrganTilePlanner.SCALE
                                    )
                                }
                            }
                            currentCoroutineContext().ensureActive()
                            writeVerifiedJpeg(resultBitmap)
                        } finally {
                            resultBitmap.recycle()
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
        sourceWidth: Int,
        sourceHeight: Int,
        tile: RealEsrganTile,
        nchw: Boolean
    ) {
        val plane = MODEL_INPUT_SIZE * MODEL_INPUT_SIZE
        for (y in 0 until MODEL_INPUT_SIZE) {
            val sourceY = (tile.top + y).coerceAtMost(sourceHeight - 1)
            for (x in 0 until MODEL_INPUT_SIZE) {
                val sourceX = (tile.left + x).coerceAtMost(sourceWidth - 1)
                val color = source[sourceY * sourceWidth + sourceX]
                val red = ((color shr 16) and 0xFF) / 255f
                val green = ((color shr 8) and 0xFF) / 255f
                val blue = (color and 0xFF) / 255f
                val pixel = y * MODEL_INPUT_SIZE + x
                if (nchw) {
                    target[pixel] = red
                    target[plane + pixel] = green
                    target[plane * 2 + pixel] = blue
                } else {
                    val offset = pixel * 3
                    target[offset] = red
                    target[offset + 1] = green
                    target[offset + 2] = blue
                }
            }
        }
    }

    private fun toByte(value: Float): Int =
        ((if (value.isFinite()) value else 0f).coerceIn(0f, 1f) * 255f + 0.5f).toInt()

    private suspend fun verifiedModelFile(): File {
        val directory = File(appContext.noBackupFilesDir, "photo-restoration")
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Could not create private neural model storage.")
        }
        val destination = File(directory, MODEL_FILE_NAME)
        if (destination.isFile && destination.length() in 1..MAX_MODEL_BYTES &&
            sha256(destination).equals(MODEL_SHA256, ignoreCase = true)
        ) return destination
        if (destination.exists() && !destination.delete()) {
            throw IllegalStateException("Could not replace an invalid cached neural model.")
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
                        require(copied <= MAX_MODEL_BYTES) { "Neural model exceeded its pinned size limit." }
                        output.write(buffer, 0, count)
                    }
                }
            }
            require(temporary.length() in 1..MAX_MODEL_BYTES &&
                sha256(temporary).equals(MODEL_SHA256, ignoreCase = true)) {
                "Neural model size or SHA-256 does not match its pinned release."
            }
            if (!temporary.renameTo(destination)) {
                throw IllegalStateException("Could not finalize the verified neural model.")
            }
            return destination
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun writeVerifiedJpeg(bitmap: Bitmap): PhotoEditReceipt {
        val destination = File(outputRoot, "neural-x4-${UUID.randomUUID()}.jpg")
        val temporary = File.createTempFile(".neural-x4-", ".part", outputRoot)
        try {
            FileOutputStream(temporary).use { stream ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)) {
                    throw IllegalStateException("Neural restoration JPEG encoding failed.")
                }
                stream.flush()
                stream.fd.sync()
            }
            if (!temporary.renameTo(destination)) {
                throw IllegalStateException("Could not finalize the neural restoration output.")
            }
            return PhotoEditReceipt(
                outputFile = destination,
                width = bitmap.width,
                height = bitmap.height,
                format = PhotoOutputFormat.JPEG,
                sizeBytes = destination.length(),
                sha256 = sha256(destination)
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
        const val MODEL_FILE_NAME = "Real-ESRGAN-General-x4v3.tflite"
        const val MODEL_ASSET_PATH = "photo-restoration/$MODEL_FILE_NAME"
        const val MODEL_SHA256 = "8a284b295049651c67ffdf35d4f365c1d702c13286836de2a33de76d5324146d"
        const val MAX_MODEL_BYTES = 8L * 1024L * 1024L
        const val MAX_INPUT_LONG_EDGE = 512
        const val MAX_INPUT_PIXELS = 262_144L
        const val MAX_OUTPUT_PIXELS = 4_194_304L
        const val MODEL_INPUT_SIZE = 128
        const val MODEL_OUTPUT_SIZE = 512
        const val INPUT_TENSOR_NAME = "image"
        const val OUTPUT_TENSOR_NAME = "upscaled_image"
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
