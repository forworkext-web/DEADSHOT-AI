package com.deadshot.ai.core.media

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class MediaWorkerGatewayIntegrationTest {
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
            assertTrue(multipart.contains("source.bin"))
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
}
