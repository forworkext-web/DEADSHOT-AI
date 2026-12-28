package com.deadshot.ai

import com.deadshot.ai.core.brain.ModelImage
import com.deadshot.ai.core.providers.DeepSeekChatCompletionsProvider
import com.deadshot.ai.core.providers.buildDeepSeekChatPayload
import com.deadshot.ai.core.providers.extractDeepSeekChatText
import com.deadshot.ai.core.providers.extractDeepSeekStreamDelta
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
        assertTrue(DeepSeekChatCompletionsProvider(apiKey = { "test-api-key" }).isReady)
    }

    @Test fun payloadRejectsBlankPromptAndInvalidTokenLimit() {
        assertThrows(IllegalArgumentException::class.java) { buildDeepSeekChatPayload("deepseek-flash", " ") }
        assertThrows(IllegalArgumentException::class.java) { buildDeepSeekChatPayload("deepseek-flash", "Hello", maxTokens = 0) }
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
