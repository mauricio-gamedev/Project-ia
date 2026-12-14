package io.github.astromg01.nucleo.core.ai

import io.github.astromg01.nucleo.data.settings.ProviderConfiguration
import org.json.JSONArray
import org.json.JSONObject

/** Builds the OpenAI-compatible request body, including optional image and reasoning inputs. */
internal object OpenAiCompatibleRequestBuilder {
    fun build(configuration: ProviderConfiguration, request: AiRequest): JSONObject {
        val messages = JSONArray()
        request.messages.forEach { message ->
            val content: Any = if (message.imageDataUrls.isEmpty()) {
                message.content
            } else {
                JSONArray().apply {
                    put(JSONObject().put("type", "text").put("text", message.content))
                    message.imageDataUrls.forEach { dataUrl ->
                        put(
                            JSONObject()
                                .put("type", "image_url")
                                .put("image_url", JSONObject().put("url", dataUrl)),
                        )
                    }
                }
            }
            messages.put(
                JSONObject()
                    .put("role", normalizeRole(message.role))
                    .put("content", content),
            )
        }

        val payload = JSONObject()
            .put("model", configuration.modelName)
            .put("messages", messages)
            .put("temperature", request.temperature.coerceIn(0.0, 2.0))

        request.maxOutputTokens?.takeIf { it > 0 }?.let { payload.put("max_tokens", it) }
        if (request.jsonObjectMode) {
            payload.put("response_format", JSONObject().put("type", "json_object"))
        }
        request.reasoningEffort?.let { effort ->
            payload.put("reasoning_effort", effort.apiValue)
        }
        return payload
    }

    private fun normalizeRole(role: String): String = when (role.lowercase()) {
        "system", "assistant", "user", "tool" -> role.lowercase()
        else -> "user"
    }
}
