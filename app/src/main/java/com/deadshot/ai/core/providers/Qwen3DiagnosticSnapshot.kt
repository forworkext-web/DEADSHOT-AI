package com.deadshot.ai.core.providers

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Process
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Owner-triggered, local-only Qwen diagnostics. The report deliberately excludes
 * prompts, chat history, API keys, absolute paths and account identifiers.
 * It gathers evidence; it does not guess a native failure's root cause.
 */
object Qwen3DiagnosticSnapshot {
    suspend fun create(
        context: Context,
        runtime: Qwen3Runtime,
        lastOperation: String = ""
    ): String = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val manager = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        val processPssKb = runCatching {
            manager.getProcessMemoryInfo(intArrayOf(Process.myPid())).firstOrNull()?.totalPss ?: -1
        }.getOrDefault(-1)
        val storage = StatFs(app.filesDir.absolutePath)
        val model = runtime.selectedModel
        val modelHash = model?.takeIf { it.isFile && it.canRead() }?.let(::sha256)
        val appPrivatePath = app.filesDir.absolutePath
        val nativeError = runtime.failureMessage.orEmpty()
            .replace(appPrivatePath, "<app-private>")
            .take(2000)
        val operationFailure = lastOperation.takeIf { message ->
            message.contains("failed", ignoreCase = true) ||
                message.contains("error", ignoreCase = true) ||
                message.contains("could not", ignoreCase = true) ||
                message.contains("not enough", ignoreCase = true)
        }.orEmpty().replace(appPrivatePath, "<app-private>").take(2000)
        val hashState = when {
            model == null -> "NOT_PRESENT"
            modelHash == null -> "UNREADABLE"
            modelHash.equals(Qwen3ModelSpec.SHA256, ignoreCase = true) -> "MATCH"
            else -> "MISMATCH"
        }

        JSONObject()
            .put("report", "DEADSHOT_QWEN3_DIAGNOSTIC")
            .put("schema_version", 1)
            .put("android_release", Build.VERSION.RELEASE.orEmpty())
            .put("android_sdk", Build.VERSION.SDK_INT)
            .put("manufacturer", Build.MANUFACTURER.orEmpty())
            .put("device_model", Build.MODEL.orEmpty())
            .put("device", Build.DEVICE.orEmpty())
            .put("supported_abis", Build.SUPPORTED_ABIS.joinToString())
            .put("app_version", runCatching {
                app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
            }.getOrDefault("unknown"))
            .put("ram_total_bytes", memory.totalMem)
            .put("ram_available_bytes", memory.availMem)
            .put("ram_low_memory", memory.lowMemory)
            .put("ram_low_threshold_bytes", memory.threshold)
            .put("process_pss_kb", processPssKb)
            .put("app_storage_available_bytes", storage.availableBytes)
            .put("model_id", runtime.selectedModelId.orEmpty())
            .put("model_filename", model?.name.orEmpty())
            .put("model_size_bytes", model?.length() ?: 0L)
            .put("model_expected_size_bytes", Qwen3ModelSpec.SIZE_BYTES)
            .put("model_sha256_status", hashState)
            .put("model_installed", runtime.isQwen3Installed)
            .put("model_loaded", runtime.isQwen3Loaded)
            .put("native_engine_state", runtime.nativeEngineStateName)
            .put("native_engine_error", nativeError)
            .put("last_ui_operation", operationFailure)
            .put("captured_at_epoch_ms", System.currentTimeMillis())
            .toString(2)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).buffered().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
