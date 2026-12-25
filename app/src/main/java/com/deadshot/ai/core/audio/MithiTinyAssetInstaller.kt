package com.deadshot.ai.core.audio

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * Installs the pinned modular Mithi Tiny ONNX graphs and their dynamic decoder
 * metadata into app-private storage. Every compressed source is SHA-256 checked
 * by BundledTtsAssets before decompression; extracted files are atomically
 * replaced and cached against both source and output hashes.
 */
class MithiTinyAssetInstaller(context: Context) {
    private val appContext = context.applicationContext
    private val assets = BundledTtsAssets(appContext)
    private val runtimeDir = File(appContext.filesDir, "tts-models/mithi-tiny/runtime")

    suspend fun install(): File = withContext(Dispatchers.IO) {
        if (!runtimeDir.exists() && !runtimeDir.mkdirs()) {
            throw IllegalStateException("Could not create private Mithi Tiny runtime directory.")
        }
        FILES.forEach { item ->
            currentCoroutineContext().ensureActive()
            when (item.kind) {
                MithiTinyAssetKind.NATIVE_ONNX_GRAPH ->
                    MithiTinyAssetPolicy.requireNativeGraph(item.source)
                MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE,
                MithiTinyAssetKind.NATIVE_TOKENIZER_OR_CONFIG ->
                    MithiTinyAssetPolicy.requireNativeReference(item.source)
                else -> error("Mithi installer received an asset that is not runtime input: ${item.source}")
            }
            installOne(item)
        }
        val required = listOf(
            "config.json", "mithi.json", "voices.json", "depth.json", "depth.bin",
            "reader.onnx", "word_encoder.onnx", "writer_mem.onnx", "writer_kv.onnx", "decoder.onnx",
            "us_gold.json", "us_silver.json", "en_pos_tagger.bin", "en_pos_meta.json"
        )
        val missing = required.filterNot { File(runtimeDir, it).isFile && File(runtimeDir, it).length() > 0L }
        check(missing.isEmpty()) { "Mithi Tiny runtime is missing required files: ${missing.joinToString()}" }
        runtimeDir
    }

    private suspend fun installOne(item: Asset) {
        val source = assets.materializeVerified(item.source)
        val sourceHash = sha256(source)
        val destination = File(runtimeDir, item.destination)
        val marker = File(runtimeDir, "${item.destination}.verified")
        if (destination.isFile && marker.isFile) {
            val fields = marker.readText().trim().split(':')
            if (fields.size == 2 && fields[0] == sourceHash &&
                fields[1].matches(Regex("[0-9a-f]{64}")) &&
                sha256(destination) == fields[1]
            ) return
        }

        val temporary = File.createTempFile(".${destination.name}.", ".part", runtimeDir)
        val markerTemporary = File.createTempFile(".${destination.name}.", ".verified.part", runtimeDir)
        try {
            source.inputStream().buffered().use { raw ->
                val input = if (item.gzip) GZIPInputStream(raw) else raw
                input.use { stream ->
                    FileOutputStream(temporary).use { output ->
                        val buffer = ByteArray(COPY_BUFFER_BYTES)
                        var copied = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = stream.read(buffer)
                            if (count < 0) break
                            copied += count
                            require(copied <= MAX_EXPANDED_FILE_BYTES) {
                                "Mithi Tiny expanded asset exceeded its safety bound: ${item.destination}"
                            }
                            output.write(buffer, 0, count)
                        }
                        output.fd.sync()
                        require(copied > 0L) { "Mithi Tiny expanded asset is empty: ${item.destination}" }
                    }
                }
            }
            val outputHash = sha256(temporary)
            markerTemporary.writeText("$sourceHash:$outputHash\n")
            FileOutputStream(markerTemporary, true).use { it.fd.sync() }
            TtsAssetAtomicInstaller.replace(temporary, destination)
            TtsAssetAtomicInstaller.replace(markerTemporary, marker)
        } finally {
            if (temporary.exists()) temporary.delete()
            if (markerTemporary.exists()) markerTemporary.delete()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).buffered().use { input ->
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private data class Asset(
        val source: String,
        val destination: String,
        val gzip: Boolean,
        val kind: MithiTinyAssetKind
    )

    companion object {
        private const val COPY_BUFFER_BYTES = 128 * 1024
        private const val MAX_EXPANDED_FILE_BYTES = 96L * 1024L * 1024L
        private val FILES = listOf(
            Asset("mithi-tiny/config.json", "config.json", false, MithiTinyAssetKind.NATIVE_TOKENIZER_OR_CONFIG),
            Asset("mithi-tiny/onnx/mithi.json", "mithi.json", false, MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE),
            Asset("mithi-tiny/onnx/voices.json", "voices.json", false, MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE),
            Asset("mithi-tiny/onnx/depth.json", "depth.json", false, MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE),
            Asset("mithi-tiny/onnx/depth.bin.gzasset", "depth.bin", true, MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE),
            Asset("mithi-tiny/onnx/reader.onnx.gzasset", "reader.onnx", true, MithiTinyAssetKind.NATIVE_ONNX_GRAPH),
            Asset("mithi-tiny/onnx/word_encoder.onnx.gzasset", "word_encoder.onnx", true, MithiTinyAssetKind.NATIVE_ONNX_GRAPH),
            Asset("mithi-tiny/onnx/writer_mem.onnx.gzasset", "writer_mem.onnx", true, MithiTinyAssetKind.NATIVE_ONNX_GRAPH),
            Asset("mithi-tiny/onnx/writer_kv.onnx.gzasset", "writer_kv.onnx", true, MithiTinyAssetKind.NATIVE_ONNX_GRAPH),
            Asset("mithi-tiny/onnx/decoder.onnx.gzasset", "decoder.onnx", true, MithiTinyAssetKind.NATIVE_ONNX_GRAPH),
            Asset("mithi-tiny/english-g2p/us_gold.json.gzasset", "us_gold.json", true, MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE),
            Asset("mithi-tiny/english-g2p/us_silver.json.gzasset", "us_silver.json", true, MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE),
            Asset("mithi-tiny/english-g2p/pos/en_pos_tagger.bin.gzasset", "en_pos_tagger.bin", true, MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE),
            Asset("mithi-tiny/english-g2p/pos/en_pos_meta.json.gzasset", "en_pos_meta.json", true, MithiTinyAssetKind.NATIVE_REFERENCE_PIPELINE)
        )
    }
}
