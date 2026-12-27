package com.deadshot.ai.core.audio

import android.app.DownloadManager
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Environment
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * OS-managed persistent download queue for Libra model assets.
 *
 * Android's DownloadManager owns the transfer, so it continues when the
 * Activity is closed or the app process is reclaimed. The app can re-query
 * the persisted download IDs on the next launch and display byte-accurate
 * progress. Every asset must come from an HTTPS URL and carry a pinned SHA-256.
 */
data class LibraTtsAsset(
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String
) {
    init {
        require(fileName.matches(Regex("[A-Za-z0-9._-]{1,120}")))
        require(url.startsWith("https://", ignoreCase = true))
        require(sizeBytes > 0L)
        require(sha256.matches(Regex("[0-9a-fA-F]{64}")))
    }
}

enum class LibraDownloadStatus { PENDING, RUNNING, PAUSED, SUCCESSFUL, FAILED, MISSING }

data class LibraAssetDownloadProgress(
    val fileName: String,
    val status: LibraDownloadStatus,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val percent: Int?,
    val reason: Int? = null
)

data class LibraDownloadProgress(
    val assets: List<LibraAssetDownloadProgress>,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val percent: Int,
    val isFinished: Boolean
)

class LibraTtsDownloadManager(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private val preferences = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val downloadRoot = requireNotNull(
        appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
    ) { "Android external app storage is unavailable for model downloads." }
    private val destination = File(downloadRoot, "deadshot/libra").apply {
        require(exists() || mkdirs()) { "Could not create private Libra model download directory." }
    }

    /**
     * Enqueues all missing assets. Repeated calls reuse active OS download IDs,
     * making this safe to call again after app relaunch.
     */
    @Synchronized
    fun enqueueAll(assets: List<LibraTtsAsset>): List<Long> {
        require(assets.isNotEmpty())
        require(assets.map { it.fileName }.distinct().size == assets.size) {
            "Libra asset manifest contains duplicate file names."
        }
        return assets.map { asset ->
            val key = preferenceKey(asset.fileName)
            val previousId = preferences.getLong(key, -1L)
            if (previousId > 0L) {
                val existing = queryOne(previousId, asset)
                if (existing != null && existing.status in setOf(
                        LibraDownloadStatus.PENDING,
                        LibraDownloadStatus.RUNNING,
                        LibraDownloadStatus.PAUSED
                    )
                ) return@map previousId
                if (existing?.status == LibraDownloadStatus.SUCCESSFUL &&
                    verifyDownloadedAsset(asset)
                ) return@map previousId
                if (existing != null) manager.remove(previousId)
            }

            File(destination, asset.fileName).takeIf { it.exists() }?.delete()
            val request = DownloadManager.Request(Uri.parse(asset.url))
                .setTitle("DEADSHOT voice model")
                .setDescription("Downloading ${asset.fileName}")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalFilesDir(
                    appContext,
                    Environment.DIRECTORY_DOWNLOADS,
                    "deadshot/libra/${asset.fileName}"
                )
            val id = manager.enqueue(request)
            check(preferences.edit().putLong(key, id).commit()) {
                "Could not persist Libra download ID."
            }
            id
        }
    }

    /** Returns exact byte progress for all assets, including after process restart. */
    @Synchronized
    fun queryProgress(assets: List<LibraTtsAsset>): LibraDownloadProgress {
        val rows = assets.map { asset ->
            val id = preferences.getLong(preferenceKey(asset.fileName), -1L)
            if (id <= 0L) {
                LibraAssetDownloadProgress(
                    asset.fileName, LibraDownloadStatus.MISSING, 0L, asset.sizeBytes, 0
                )
            } else {
                queryOne(id, asset) ?: LibraAssetDownloadProgress(
                    asset.fileName, LibraDownloadStatus.MISSING, 0L, asset.sizeBytes, 0
                )
            }
        }
        val downloaded = rows.sumOf { it.downloadedBytes }
        val total = assets.sumOf { it.sizeBytes }
        val percent = if (total > 0L) ((downloaded.coerceAtMost(total) * 100L) / total).toInt() else 0
        return LibraDownloadProgress(
            assets = rows,
            downloadedBytes = downloaded,
            totalBytes = total,
            percent = percent,
            isFinished = rows.all { it.status == LibraDownloadStatus.SUCCESSFUL }
        )
    }

    /**
     * Verifies every completed file against the immutable manifest before the
     * inference adapter is allowed to open it.
     */
    @Synchronized
    fun verifyAll(assets: List<LibraTtsAsset>): List<File> {
        val progress = queryProgress(assets)
        check(progress.isFinished) { "Libra model download is not complete." }
        return assets.map { asset ->
            val file = File(destination, asset.fileName)
            require(file.isFile && file.length() == asset.sizeBytes) {
                "Libra asset size mismatch: ${asset.fileName}"
            }
            require(sha256(file).equals(asset.sha256, ignoreCase = true)) {
                file.delete()
                "Libra asset SHA-256 mismatch: ${asset.fileName}; corrupted file was removed."
            }
            file
        }
    }

    @Synchronized
    fun cancelAll(assets: List<LibraTtsAsset>) {
        assets.forEach { asset ->
            val id = preferences.getLong(preferenceKey(asset.fileName), -1L)
            if (id > 0L) manager.remove(id)
            preferences.edit().remove(preferenceKey(asset.fileName)).apply()
        }
    }

    private fun queryOne(id: Long, asset: LibraTtsAsset): LibraAssetDownloadProgress? {
        var cursor: Cursor? = null
        return try {
            cursor = manager.query(DownloadManager.Query().setFilterById(id))
            if (cursor == null || !cursor.moveToFirst()) return null
            val status = when (cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                DownloadManager.STATUS_PENDING -> LibraDownloadStatus.PENDING
                DownloadManager.STATUS_RUNNING -> LibraDownloadStatus.RUNNING
                DownloadManager.STATUS_PAUSED -> LibraDownloadStatus.PAUSED
                DownloadManager.STATUS_SUCCESSFUL -> LibraDownloadStatus.SUCCESSFUL
                else -> LibraDownloadStatus.FAILED
            }
            val downloaded = cursor.getLong(
                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            ).coerceAtLeast(0L)
            val reportedTotal = cursor.getLong(
                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            )
            val total = if (reportedTotal > 0L) reportedTotal else asset.sizeBytes
            val percent = ((downloaded.coerceAtMost(total) * 100L) / total).toInt()
            val reasonIndex = cursor.getColumnIndex(DownloadManager.COLUMN_REASON)
            val reason = if (reasonIndex >= 0) cursor.getInt(reasonIndex) else null
            LibraAssetDownloadProgress(asset.fileName, status, downloaded, total, percent, reason)
        } finally {
            cursor?.close()
        }
    }

    private fun verifyDownloadedAsset(asset: LibraTtsAsset): Boolean {
        val file = File(destination, asset.fileName)
        return file.isFile && file.length() == asset.sizeBytes &&
            runCatching { sha256(file).equals(asset.sha256, ignoreCase = true) }.getOrDefault(false)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).buffered().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun preferenceKey(fileName: String) = "download_id.$fileName"

    companion object {
        private const val PREFS = "libra_tts_downloads"
    }
}
