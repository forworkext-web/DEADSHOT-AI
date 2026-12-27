package com.deadshot.ai.core.media

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** The host supplies a Keystore-backed secret; this class never persists credentials. */
fun interface MediaWorkerSecretProvider { fun secret(): ByteArray }

class HmacMediaWorkerRequestSigner(private val secretProvider: MediaWorkerSecretProvider) {
    fun sign(timestamp: String, method: String, path: String, contentLength: Long): String {
        val secret = secretProvider.secret()
        require(secret.size >= 32) { "Media worker secret must contain at least 32 bytes." }
        val message = "$timestamp.${method.uppercase()}.$path.$contentLength"
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        return mac.doFinal(message.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}

data class MediaWorkerJob(val jobId: String, val taskId: String, val status: String)
data class MediaWorkerTaskStatus(val taskId: String, val state: String, val resultJson: String, val error: String?)

class MediaWorkerGateway(
    private val baseUrl: String,
    private val signer: HmacMediaWorkerRequestSigner,
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 60_000,
    private val tlsPinSha256: String? = null
) {
    init {
        val parsed = URL(baseUrl)
        require(parsed.protocol == "https" || parsed.host == "10.0.2.2" || parsed.host == "localhost") {
            "Media worker must use HTTPS outside a local development host."
        }
    }

    private fun openConnection(url: URL): HttpURLConnection {
        val connection = url.openConnection() as HttpURLConnection
        val pin = tlsPinSha256?.replace(":", "")?.lowercase()
        if (pin != null) {
            require(connection is HttpsURLConnection) { "A TLS certificate pin can only be used with HTTPS." }
            require(pin.matches(Regex("[a-f0-9]{64}"))) { "Invalid TLS certificate SHA-256 pin." }
            val trustManager = object : X509TrustManager {
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
                    throw CertificateException("Worker gateway does not accept client certificates.")
                }
                override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
                    if (chain.isEmpty()) throw CertificateException("Worker supplied no TLS certificate.")
                    chain[0].checkValidity()
                    val actual = MessageDigest.getInstance("SHA-256").digest(chain[0].encoded)
                        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
                    if (!MessageDigest.isEqual(pin.toByteArray(StandardCharsets.US_ASCII), actual.toByteArray(StandardCharsets.US_ASCII))) {
                        throw CertificateException("Worker TLS certificate fingerprint does not match the saved pin.")
                    }
                }
            }
            val ssl = SSLContext.getInstance("TLS")
            ssl.init(null, arrayOf(trustManager), SecureRandom())
            (connection as HttpsURLConnection).sslSocketFactory = ssl.socketFactory
            // Keep the platform's default hostname verifier: the pinned certificate
            // must also contain a matching DNS/IP Subject Alternative Name.
        }
        return connection
    }

    suspend fun submit(operation: String, file: File, optionsJson: String = "{}"): Result<MediaWorkerJob> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(operation in ALLOWED_OPERATIONS) { "Unsupported media worker operation." }
                require(file.isFile && file.length() in 1..MAX_UPLOAD_BYTES) { "Media file is missing or exceeds the upload limit." }
                val safeFilename = file.name.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(120)
                require(safeFilename.isNotBlank() && safeFilename != "." && safeFilename != "..") { "Invalid media upload filename." }
                val boundary = "Deadshot-${System.nanoTime()}"
                val prefix = buildString {
                    append("--$boundary\r\nContent-Disposition: form-data; name=\"operation\"\r\n\r\n$operation\r\n")
                    append("--$boundary\r\nContent-Disposition: form-data; name=\"options_json\"\r\n\r\n$optionsJson\r\n")
                    append("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$safeFilename\"\r\n")
                    append("Content-Type: application/octet-stream\r\n\r\n")
                }.toByteArray(StandardCharsets.UTF_8)
                val suffix = "\r\n--$boundary--\r\n".toByteArray(StandardCharsets.UTF_8)
                val length = prefix.size.toLong() + file.length() + suffix.size
                val path = "/v1/jobs"
                val timestamp = (System.currentTimeMillis() / 1000L).toString()
                val connection = openConnection(URL(baseUrl.trimEnd('/') + path))
                try {
                    connection.requestMethod = "POST"
                    connection.connectTimeout = connectTimeoutMs
                    connection.readTimeout = readTimeoutMs
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                    connection.setRequestProperty("X-Deadshot-Timestamp", timestamp)
                    connection.setRequestProperty("X-Deadshot-Signature", signer.sign(timestamp, "POST", path, length))
                    connection.setFixedLengthStreamingMode(length)
                    connection.outputStream.use { out ->
                        out.write(prefix)
                        file.inputStream().use { input -> input.copyTo(out, 1024 * 1024) }
                        out.write(suffix)
                    }
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    check(code in 200..299) { "Media worker rejected upload (HTTP $code)." }
                    val json = JSONObject(response)
                    MediaWorkerJob(json.getString("job_id"), json.getString("task_id"), json.optString("status", "queued"))
                } finally {
                    connection.disconnect()
                }
            }
        }

    suspend fun status(taskId: String): Result<MediaWorkerTaskStatus> = withContext(Dispatchers.IO) {
        runCatching {
            require(taskId.matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "Invalid worker task ID." }
            val path = "/v1/jobs/$taskId"
            val timestamp = (System.currentTimeMillis() / 1000L).toString()
            val connection = openConnection(URL(baseUrl.trimEnd('/') + path))
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = connectTimeoutMs
                connection.readTimeout = readTimeoutMs
                connection.setRequestProperty("X-Deadshot-Timestamp", timestamp)
                connection.setRequestProperty("X-Deadshot-Signature", signer.sign(timestamp, "GET", path, 0L))
                val code = connection.responseCode
                val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                check(code in 200..299) { "Worker status request failed (HTTP $code)." }
                val json = JSONObject(body)
                MediaWorkerTaskStatus(taskId, json.optString("state", "UNKNOWN"), json.optJSONObject("result")?.toString().orEmpty(), json.optString("error").takeIf { it.isNotBlank() })
            } finally { connection.disconnect() }
        }
    }

    suspend fun downloadArtifact(taskId: String, artifactName: String, destination: File): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(taskId.matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "Invalid worker task ID." }
            require(artifactName.matches(Regex("[A-Za-z0-9_.-]{1,160}"))) { "Invalid artifact name." }
            val path = "/v1/jobs/$taskId/artifacts/$artifactName"
            val timestamp = (System.currentTimeMillis() / 1000L).toString()
            val connection = openConnection(URL(baseUrl.trimEnd('/') + path))
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = connectTimeoutMs
                connection.readTimeout = readTimeoutMs
                connection.setRequestProperty("X-Deadshot-Timestamp", timestamp)
                connection.setRequestProperty("X-Deadshot-Signature", signer.sign(timestamp, "GET", path, 0L))
                val code = connection.responseCode
                check(code in 200..299) { "Artifact download failed (HTTP $code)." }
                destination.parentFile?.mkdirs()
                connection.inputStream.use { input -> destination.outputStream().use { output -> input.copyTo(output, 1024 * 1024) } }
                check(destination.isFile && destination.length() > 0L) { "Worker returned an empty artifact." }
                destination
            } finally { connection.disconnect() }
        }
    }

    /** Authenticated capability probe used by Settings before marking the worker connected. */
    suspend fun tools(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val path = "/v1/tools"
            val timestamp = (System.currentTimeMillis() / 1000L).toString()
            val connection = openConnection(URL(baseUrl.trimEnd('/') + path))
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = connectTimeoutMs
                connection.readTimeout = readTimeoutMs
                connection.setRequestProperty("X-Deadshot-Timestamp", timestamp)
                connection.setRequestProperty("X-Deadshot-Signature", signer.sign(timestamp, "GET", path, 0L))
                val code = connection.responseCode
                val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                check(code in 200..299) { "Worker capability check failed (HTTP $code)." }
                val json = JSONObject(body)
                check(json.optJSONArray("available") != null && json.optJSONObject("binaries") != null) {
                    "Worker returned an invalid capability document."
                }
                body
            } finally { connection.disconnect() }
        }
    }

    companion object {
        private const val MAX_UPLOAD_BYTES = 2L * 1024L * 1024L * 1024L
        private val ALLOWED_OPERATIONS = setOf("inspect_media", "detect_scenes", "transcribe", "validate_timeline", "render_blender", "transcode", "render_timeline", "denoise_audio", "natron_render", "image_inspect", "image_convert", "vmaf_compare", "ocr_image", "validate_subtitles")
    }
}
