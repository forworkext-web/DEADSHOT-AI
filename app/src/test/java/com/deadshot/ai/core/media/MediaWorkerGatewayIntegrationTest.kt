package com.deadshot.ai.core.media

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.sun.net.httpserver.HttpsServer
import com.sun.net.httpserver.HttpsConfigurator
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.json.JSONObject
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.io.FileInputStream
import java.nio.file.Files
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class MediaWorkerGatewayIntegrationTest {
    @Test
    fun pinnedSelfSignedTlsWorkerConnectsWithoutPublicCertificateAuthority() = runBlocking {
        val directory = Files.createTempDirectory("deadshot-worker-tls-test").toFile()
        val storeFile = File(directory, "worker.p12")
        val password = "changeit"
        val keytool = File(System.getProperty("java.home"), "bin/keytool").absolutePath
        val keytoolProcess = ProcessBuilder(
            keytool, "-genkeypair", "-alias", "worker", "-keyalg", "RSA", "-keysize", "2048",
            "-validity", "3650", "-storetype", "PKCS12", "-keystore", storeFile.absolutePath,
            "-storepass", password, "-keypass", password, "-dname", "CN=localhost",
            "-ext", "SAN=dns:localhost"
        ).redirectErrorStream(true).start()
        val keytoolOutput = keytoolProcess.inputStream.bufferedReader().use { it.readText() }
        assertEquals("Could not generate test certificate: $keytoolOutput", 0, keytoolProcess.waitFor())

        val keyStore = KeyStore.getInstance("PKCS12").apply {
            FileInputStream(storeFile).use { load(it, password.toCharArray()) }
        }
        val certificate = keyStore.getCertificate("worker") as X509Certificate
        val pin = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore, password.toCharArray())
        }
        val ssl = SSLContext.getInstance("TLS").apply { init(keyManagers.keyManagers, null, SecureRandom()) }
        val server = HttpsServer.create(InetSocketAddress("localhost", 0), 0)
        server.httpsConfigurator = HttpsConfigurator(ssl)
        server.createContext("/v1/tools") { exchange ->
            exchange.responseHeaders.add("Connection", "close")
            val body = """{"available":["transcode"],"binaries":{"ffmpeg":true}}""".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val secret = ByteArray(32) { (it + 3).toByte() }
            val gateway = MediaWorkerGateway(
                "https://localhost:${server.address.port}",
                HmacMediaWorkerRequestSigner(MediaWorkerSecretProvider { secret }),
                tlsPinSha256 = pin
            )
            val response = gateway.tools().getOrThrow()
            assertTrue(response.contains("transcode"))

            val wrongPinGateway = MediaWorkerGateway(
                "https://localhost:${server.address.port}",
                HmacMediaWorkerRequestSigner(MediaWorkerSecretProvider { secret }),
                tlsPinSha256 = "0".repeat(64)
            )
            assertTrue("A mismatched TLS fingerprint must be rejected.", wrongPinGateway.tools().isFailure)
        } finally {
            server.stop(0)
            directory.deleteRecursively()
        }
    }

    @Test
    fun signedUploadStatusAndArtifactDownloadCompleteEndToEnd() = runBlocking {
        val secret = ByteArray(32) { (it + 11).toByte() }
        val requests = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        fun respond(exchange: HttpExchange, code: Int, body: ByteArray) {
            exchange.sendResponseHeaders(code, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        fun verify(exchange: HttpExchange) {
            val timestamp = exchange.requestHeaders.getFirst("X-Deadshot-Timestamp").orEmpty()
            val signature = exchange.requestHeaders.getFirst("X-Deadshot-Signature").orEmpty()
            val length = exchange.requestHeaders.getFirst("Content-length")?.toLongOrNull() ?: 0L
            val message = "$timestamp.${exchange.requestMethod}.${exchange.requestURI.path}.$length"
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(secret, "HmacSHA256"))
            val expected = mac.doFinal(message.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 0xff) }
            assertEquals("request signature must match worker canonical HMAC", expected, signature)
        }
        server.createContext("/v1/tools") { exchange ->
            verify(exchange)
            requests += "tools"
            respond(exchange, 200, """{"available":["transcode"],"binaries":{"ffmpeg":true}}""".toByteArray())
        }
        server.createContext("/v1/jobs/task-1/artifacts/final.mp4") { exchange ->
            verify(exchange)
            requests += "download"
            respond(exchange, 200, byteArrayOf(0, 1, 2, 3, 4, 5))
        }
        server.createContext("/v1/jobs/task-1") { exchange ->
            verify(exchange)
            requests += "status"
            respond(exchange, 200, """{"task_id":"task-1","state":"SUCCESS","result":{"artifacts":["final.mp4"]}}""".toByteArray())
        }
        server.createContext("/v1/jobs") { exchange ->
            verify(exchange)
            requests += "submit"
            val multipart = exchange.requestBody.use { it.readBytes().toString(Charsets.UTF_8) }
            assertTrue(multipart.contains("transcode"))
            assertTrue(multipart.contains("deadshot-upload-test"))
            respond(exchange, 200, """{"job_id":"job-1","task_id":"task-1","status":"queued"}""".toByteArray())
        }
        server.start()
        val source = File.createTempFile("deadshot-upload-test", ".bin")
        val destination = File.createTempFile("deadshot-download-test", ".mp4")
        try {
            source.writeBytes("deadshot-upload-test".toByteArray())
            val baseUrl = "http://localhost:${server.address.port}"
            val gateway = MediaWorkerGateway(
                baseUrl,
                HmacMediaWorkerRequestSigner(MediaWorkerSecretProvider { secret })
            )
            val capabilities = gateway.tools().getOrThrow()
            assertTrue(capabilities.contains("transcode"))
            val job = gateway.submit("transcode", source).getOrThrow()
            assertEquals("task-1", job.taskId)
            val status = gateway.status(job.taskId).getOrThrow()
            assertEquals("SUCCESS", status.state)
            val downloaded = gateway.downloadArtifact(job.taskId, "final.mp4", destination).getOrThrow()
            assertEquals(6L, downloaded.length())
            assertEquals(listOf("tools", "submit", "status", "download"), requests)
        } finally {
            server.stop(0)
            source.delete()
            destination.delete()
        }
    }

    /**
     * Real Android gateway -> Docker Compose API -> Redis/Celery worker -> artifact
     * test. The dedicated CI job supplies the endpoint and ephemeral HMAC secret;
     * ordinary local unit-test runs skip this network-dependent acceptance case.
     */
    @Test
    fun androidGatewayCompletesRealDockerWorkerSubtitleJobWhenConfigured() = runBlocking {
        val endpoint = System.getenv("DEADSHOT_WORKER_E2E_URL").orEmpty()
        val secret = System.getenv("DEADSHOT_WORKER_SECRET").orEmpty().toByteArray(Charsets.UTF_8)
        assumeTrue("Real worker E2E is enabled only by its dedicated CI job.", endpoint.isNotBlank())
        assumeTrue("The CI worker secret must contain at least 32 bytes.", secret.size >= 32)

        val source = File.createTempFile("deadshot-real-worker-", ".srt")
        val destination = File.createTempFile("deadshot-real-worker-report-", ".json")
        try {
            source.writeText(
                "1\n00:00:00,000 --> 00:00:01,000\nDEADSHOT worker integration\n",
                Charsets.UTF_8
            )
            val gateway = MediaWorkerGateway(
                endpoint,
                HmacMediaWorkerRequestSigner(MediaWorkerSecretProvider { secret })
            )
            val capabilities = gateway.tools().getOrThrow()
            assertTrue("Real worker must advertise subtitle validation.", capabilities.contains("validate_subtitles"))

            val job = gateway.submit(
                operation = "validate_subtitles",
                file = source,
                optionsJson = """{"media_duration_ms":2000}"""
            ).getOrThrow()
            var status: MediaWorkerTaskStatus? = null
            for (attempt in 0 until 120) {
                status = gateway.status(job.taskId).getOrThrow()
                if (status?.state == "SUCCESS" || status?.state == "FAILURE" || status?.state == "REVOKED") break
                delay(1_000)
            }
            val completed = requireNotNull(status) { "Real worker returned no task status." }
            assertEquals("SUCCESS", completed.state)
            val artifacts = JSONObject(completed.resultJson).getJSONArray("artifacts")
            assertTrue("Worker must return a QA report artifact.", artifacts.length() > 0)
            val artifactName = artifacts.getString(0).substringAfterLast('/')
            val downloaded = gateway.downloadArtifact(job.taskId, artifactName, destination).getOrThrow()
            val report = JSONObject(downloaded.readText(Charsets.UTF_8))
            assertTrue("Real worker subtitle QA should accept the valid fixture.", report.optBoolean("valid"))
            assertEquals(1, report.optInt("cue_count"))
        } finally {
            source.delete()
            destination.delete()
        }
    }
}
