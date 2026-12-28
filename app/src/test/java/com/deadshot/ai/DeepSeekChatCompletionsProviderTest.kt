package com.deadshot.ai

import com.deadshot.ai.core.brain.ModelImage
import com.deadshot.ai.core.brain.ModelFileAttachment
import com.deadshot.ai.core.providers.DeepSeekChatCompletionsProvider
import com.deadshot.ai.core.providers.buildDeepSeekChatPayload
import com.deadshot.ai.core.providers.extractDeepSeekChatText
import com.deadshot.ai.core.providers.extractDeepSeekStreamDelta
import com.deadshot.ai.core.providers.extractDeepSeekStreamCitations
import org.json.JSONObject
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
        assertEquals("text", content.getJSONObject(0).getString("type"))
        assertEquals("file", content.getJSONObject(1).getString("type"))
        assertEquals("file-api-0123456789abcdef", content.getJSONObject(1).getString("file_id"))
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
