package com.deadshot.ai

import com.deadshot.ai.core.brain.ModelImage
import com.deadshot.ai.core.brain.ModelFileAttachment
import com.deadshot.ai.core.providers.DeepSeekChatCompletionsProvider
import com.deadshot.ai.core.providers.buildDeepSeekChatPayload
import com.deadshot.ai.core.providers.extractDeepSeekChatText
import com.deadshot.ai.core.providers.extractDeepSeekStreamDelta
import com.deadshot.ai.core.providers.extractDeepSeekStreamCitations
import com.deadshot.ai.core.providers.mergeDeepSeekServerToolCalls
import com.deadshot.ai.core.providers.mergeDeepSeekAnnotations
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepSeekChatCompletionsProviderTest {
    @Test fun payloadUsesCurrentV4ModelAndSafetyControls() {
        val payload = buildDeepSeekChatPayload("deepseek-flash", "Hello", stream = true)
        assertEquals("deepseek-flash", payload.getString("model"))
        assertTrue(payload.getBoolean("stream"))
        assertEquals("enabled", payload.getJSONObject("thinking").getString("type"))
        assertEquals("high", payload.getJSONObject("safety_check").getString("level"))
        assertEquals("deepseek_web_search", payload.getJSONArray("tools").getJSONObject(0).getString("type"))
        assertEquals("deepseek_read_url", payload.getJSONArray("tools").getJSONObject(1).getString("type"))
        assertEquals("user", payload.getJSONArray("messages").getJSONObject(0).getString("role"))
    }

    @Test fun payloadEncodesOwnerSuppliedJpegAsVisionContent() {
        val image = ModelImage("image/jpeg", byteArrayOf(1, 2, 3))
        val payload = buildDeepSeekChatPayload("deepseek-flash", "Describe this", image)
        val content = payload.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertEquals("text", content.getJSONObject(0).getString("type"))
        assertEquals("image_url", content.getJSONObject(1).getString("type"))
        assertTrue(content.getJSONObject(1).getJSONObject("image_url").getString("url").startsWith("data:image/jpeg;base64,"))
    }

    @Test fun providerAdvertisesVisionSupport() {
        assertTrue(DeepSeekChatCompletionsProvider(apiKey = { "test-api-key" }).supportsImages)
        assertTrue(DeepSeekChatCompletionsProvider(apiKey = { "test-api-key" }).supportsFiles)
        assertTrue(DeepSeekChatCompletionsProvider(apiKey = { "test-api-key" }).isReady)
    }

    @Test fun payloadRejectsBlankPromptAndInvalidTokenLimit() {
        assertThrows(IllegalArgumentException::class.java) { buildDeepSeekChatPayload("deepseek-flash", " ") }
        assertThrows(IllegalArgumentException::class.java) { buildDeepSeekChatPayload("deepseek-flash", "Hello", maxTokens = 0) }
    }

    @Test fun payloadReferencesUploadedDeepSeekDocumentFiles() {
        val payload = buildDeepSeekChatPayload(
            model = "deepseek-flash",
            prompt = "Summarize this document",
            fileIds = listOf("file-api-0123456789abcdef")
        )
        val content = payload.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertEquals("file", content.getJSONObject(0).getString("type"))
        assertEquals("file-api-0123456789abcdef", content.getJSONObject(0).getString("file_id"))
        assertEquals("text", content.getJSONObject(1).getString("type"))
    }

    @Test fun streamingCitationAnnotationsMergeAcrossChunks() {
        val accumulated = JSONArray().put(
            JSONObject().put("url_citation", JSONObject().put("url", "https://example.com/one").put("title", "One"))
        )
        val nextChunk = JSONArray()
            .put(JSONObject().put("url_citation", JSONObject().put("url", "https://example.com/one").put("title", "One")))
            .put(JSONObject().put("url_citation", JSONObject().put("url", "https://example.com/two").put("title", "Two")))

        mergeDeepSeekAnnotations(accumulated, nextChunk)

        assertEquals(2, accumulated.length())
        assertEquals("https://example.com/two", accumulated.getJSONObject(1)
            .getJSONObject("url_citation").getString("url"))
    }

    @Test fun streamingServerToolCallChunksMergeWithoutDroppingOpaqueSignatures() {
        val accumulated = JSONArray().put(
            JSONObject().put("index", 0).put(
                "calls", JSONArray().put(JSONObject().put("index", 0).put("id", "srvtoolu_read_01"))
            )
        )
        val nextChunk = JSONArray().put(
            JSONObject().put("index", 0).put(
                "calls", JSONArray().put(JSONObject().put("index", 0).put("signature", "opaque-signature"))
            )
        )

        mergeDeepSeekServerToolCalls(accumulated, nextChunk)

        val call = accumulated.getJSONObject(0).getJSONArray("calls").getJSONObject(0)
        assertEquals("srvtoolu_read_01", call.getString("id"))
        assertEquals("opaque-signature", call.getString("signature"))
    }

    @Test fun payloadRestoresDeepSeekServerToolCallSignaturesUnchanged() {
        val serverToolCalls = JSONArray().put(
            JSONObject().put("index", 0).put(
                "calls",
                JSONArray().put(
                    JSONObject()
                        .put("index", 0)
                        .put("id", "srvtoolu_read_01")
                        .put("type", "deepseek_read_url")
                        .put("signature", "opaque-signature-preserved")
                        .put("action", JSONObject().put("url", "https://example.com"))
                )
            )
        )
        val history = listOf(
            JSONObject().put("role", "user").put("content", "Read https://example.com").toString(),
            JSONObject().put("role", "assistant").put("content", "The page says ...").put("server_tool_calls", serverToolCalls).toString()
        )
        val payload = buildDeepSeekChatPayload(
            model = "deepseek-flash",
            prompt = "What did the page say?",
            conversationHistory = history
        )
        val messages = payload.getJSONArray("messages")
        val assistant = messages.getJSONObject(1)
        assertEquals("assistant", assistant.getString("role"))
        assertEquals("opaque-signature-preserved", assistant.getJSONArray("server_tool_calls")
            .getJSONObject(0).getJSONArray("calls").getJSONObject(0).getString("signature"))
        assertEquals("user", messages.getJSONObject(2).getString("role"))
    }

    @Test fun conversationHistoryAllowsNullOptionalServerToolCalls() {
        val history = listOf(
            JSONObject().put("role", "user").put("content", "Hello").toString(),
            JSONObject().put("role", "assistant").put("content", "Hi").put("server_tool_calls", JSONObject.NULL).toString()
        )
        val payload = buildDeepSeekChatPayload("deepseek-flash", "Continue", conversationHistory = history)
        assertEquals(3, payload.getJSONArray("messages").length())
    }

    @Test fun conversationHistoryRejectsSystemRoleAndIncompletePairs() {
        assertThrows(IllegalArgumentException::class.java) {
            buildDeepSeekChatPayload(
                "deepseek-flash",
                "Continue",
                conversationHistory = listOf(
                    JSONObject().put("role", "system").put("content", "unsafe").toString(),
                    JSONObject().put("role", "assistant").put("content", "response").toString()
                )
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            buildDeepSeekChatPayload(
                "deepseek-flash",
                "Continue",
                conversationHistory = listOf(JSONObject().put("role", "user").put("content", "orphaned").toString())
            )
        }
    }

    @Test fun filePayloadRejectsMalformedFileIds() {
        assertThrows(IllegalArgumentException::class.java) {
            buildDeepSeekChatPayload("deepseek-flash", "Summarize", fileIds = listOf("../private"))
        }
    }

    @Test fun fileAttachmentValidatesPurposeAndMimeType() {
        assertThrows(IllegalArgumentException::class.java) {
            ModelFileAttachment("report.pdf", "application/pdf", "unknown", byteArrayOf(1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ModelFileAttachment("report.pdf", "application/pdf\r\nX: injected", "rich_layout_recognition", byteArrayOf(1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ModelFileAttachment("report.pdf", "application/pdf", "user_data", byteArrayOf(1))
        }
    }

    @Test fun nonStreamingCompletionPreservesWebCitationsAndServerToolSources() {
        val response = JSONObject("""{
            "choices":[{"message":{
                "role":"assistant",
                "content":"Answer from the official page.",
                "annotations":[{"type":"url_citation","url_citation":{"url":"https://example.com/source","title":"Official source"}}],
                "server_tool_calls":[{"index":0,"calls":[{"index":0,"type":"deepseek_read_url","kind":"read_link","page":{"url":"https://example.org/page","title":"Read page"}}]}]
            }}]
        }""")
        val text = extractDeepSeekChatText(response)
        assertTrue(text.startsWith("Answer from the official page."))
        assertTrue(text.contains("Sources:"))
        assertTrue(text.contains("Official source"))
        assertTrue(text.contains("https://example.com/source"))
        assertTrue(text.contains("Read page"))
        assertTrue(text.contains("https://example.org/page"))
    }

    @Test fun citationParserRejectsNonHttpAndCredentialBearingUrls() {
        val response = JSONObject("""{
            "choices":[{"message":{
                "content":"Answer.",
                "annotations":[
                    {"url_citation":{"url":"javascript:alert(1)","title":"Unsafe"}},
                    {"url_citation":{"url":"https://user:pass@example.com/private","title":"Credentials"}}
                ]
            }}]
        }""")
        val text = extractDeepSeekChatText(response)
        assertEquals("Answer.", text)
        assertTrue(!text.contains("javascript:"))
    }

    @Test fun streamingFinalChunkPreservesCitationAndServerToolMetadata() {
        val event = JSONObject("""{
            "choices":[{"delta":{
                "annotations":[{"type":"url_citation","url_citation":{"url":"https://example.com/stream","title":"Stream source"}}],
                "server_tool_calls":[{"index":0,"calls":[{"index":0,"page":{"url":"https://example.org/read","title":"Read source"}}]}]
            }}]
        }""")
        val citations = extractDeepSeekStreamCitations(event)
        assertEquals(2, citations.size)
        assertTrue(citations.any { it.title == "Stream source" })
        assertTrue(citations.any { it.url == "https://example.org/read" })
    }

    @Test fun parsesNonStreamingCompletionText() {
        val response = JSONObject("""{"choices":[{"message":{"role":"assistant","content":"DeepSeek ready"}}]}""")
        assertEquals("DeepSeek ready", extractDeepSeekChatText(response))
    }

    @Test fun parsesStreamingFinalTextAndIgnoresReasoningOnlyDeltas() {
        val event = JSONObject("""{"choices":[{"delta":{"role":"assistant","content":"hello"}}]}""")
        val reasoning = JSONObject("""{"choices":[{"delta":{"reasoning_content":"private reasoning"}}]}""")
        assertEquals("hello", extractDeepSeekStreamDelta(event))
        assertNull(extractDeepSeekStreamDelta(reasoning))
    }
}
