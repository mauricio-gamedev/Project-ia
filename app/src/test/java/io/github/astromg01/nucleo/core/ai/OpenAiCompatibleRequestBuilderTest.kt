package io.github.astromg01.nucleo.core.ai

import io.github.astromg01.nucleo.data.settings.ProviderConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiCompatibleRequestBuilderTest {
    private val provider = ProviderConfiguration(
        providerName = "Test",
        baseUrl = "https://example.invalid/v1",
        modelName = "vision-model",
    )

    @Test
    fun keepsSimpleTextMessagesAsStringsForCompatibility() {
        val payload = OpenAiCompatibleRequestBuilder.build(
            provider,
            AiRequest(messages = listOf(AiMessage("user", "Olá"))),
        )

        assertEquals("Olá", payload.getJSONArray("messages").getJSONObject(0).getString("content"))
    }

    @Test
    fun sendsTextThenImageUrlContentParts() {
        val payload = OpenAiCompatibleRequestBuilder.build(
            provider,
            AiRequest(
                messages = listOf(
                    AiMessage("user", "O que aparece nesta foto?", listOf("data:image/jpeg;base64,AAAA")),
                ),
            ),
        )
        val parts = payload.getJSONArray("messages").getJSONObject(0).getJSONArray("content")

        assertEquals("text", parts.getJSONObject(0).getString("type"))
        assertEquals("O que aparece nesta foto?", parts.getJSONObject(0).getString("text"))
        assertEquals("image_url", parts.getJSONObject(1).getString("type"))
        assertEquals("data:image/jpeg;base64,AAAA", parts.getJSONObject(1).getJSONObject("image_url").getString("url"))
    }

    @Test
    fun addsReasoningEffortOnlyWhenRequested() {
        val standard = OpenAiCompatibleRequestBuilder.build(
            provider,
            AiRequest(messages = listOf(AiMessage("user", "Oi"))),
        )
        val thinking = OpenAiCompatibleRequestBuilder.build(
            provider,
            AiRequest(
                messages = listOf(AiMessage("user", "Analise isto")),
                reasoningEffort = AiReasoningEffort.HIGH,
            ),
        )

        assertTrue(!standard.has("reasoning_effort"))
        assertEquals("high", thinking.getString("reasoning_effort"))
    }
}
