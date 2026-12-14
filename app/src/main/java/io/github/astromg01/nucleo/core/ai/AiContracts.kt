package io.github.astromg01.nucleo.core.ai

/** Neutral chat message contract; intentionally independent of any provider SDK. */
data class AiMessage(
    val role: String,
    val content: String,
    /** Base64 data URLs for images/PDF pages. Text-only turns keep this list empty. */
    val imageDataUrls: List<String> = emptyList(),
)

enum class AiTaskType {
    CHAT,
    PLANNING,
    CODE_GENERATION,
    CODE_REVIEW,
    CODE_REPAIR,
}

/** Optional provider-side reasoning effort. It is a request hint, not a guarantee. */
enum class AiReasoningEffort(val apiValue: String) {
    LOW("low"),
    MEDIUM("medium"),
    HIGH("high"),
}

data class AiRequest(
    val messages: List<AiMessage>,
    val temperature: Double = 0.2,
    val maxOutputTokens: Int? = null,
    /** Ask compatible providers for a syntactically valid JSON object when supported. */
    val jsonObjectMode: Boolean = false,
    /** Used to pick an appropriate route and preserve task context during failover. */
    val taskType: AiTaskType = AiTaskType.CHAT,
    /** Set only when the user explicitly requests deeper reasoning for this turn. */
    val reasoningEffort: AiReasoningEffort? = null,
)

data class AiResponse(
    val text: String,
    val providerName: String,
    val modelName: String,
    /** Optional user-visible note, for example when an optional capability had to be downgraded. */
    val notice: String? = null,
)

interface AiProvider {
    val id: String
    suspend fun generate(request: AiRequest): AiResponse
}

/** A future native runtime can implement this without changing the app's UI or task engine. */
interface LocalModelRuntime {
    fun isReady(): Boolean
    suspend fun generate(request: AiRequest): AiResponse
}

class LocalModelUnavailableException : IllegalStateException(
    "Nenhum runtime de modelo local foi instalado nesta versão.",
)

class ProviderConfigurationException(message: String) : IllegalStateException(message)

/** A sanitized indication that a configured model does not accept an optional input feature. */
class ProviderCapabilityException(message: String) : IllegalStateException(message)

/** A provider status error with a deliberately sanitized user-facing message. */
class ProviderHttpException(
    val statusCode: Int,
    /** Optional HTTP Retry-After value, capped by the adapter before reaching the router. */
    val retryAfterSeconds: Long? = null,
) : IllegalStateException(
    "O provedor respondeu HTTP $statusCode. Confira endpoint, modelo, chave e cota do serviço.",
) {
    val isRetryable: Boolean = statusCode == 408 || statusCode == 429 || statusCode in 500..599
}

data class ProviderRouteFailure(
    val providerName: String,
    val reason: String,
    val retryable: Boolean = false,
)

class ModelRoutingException(
    val failures: List<ProviderRouteFailure>,
    message: String,
) : IllegalStateException(message) {
    val isRetryable: Boolean = failures.any { it.retryable }

    /** True when every failure was a model that refused image/PDF input, so a text-only retry makes sense. */
    val visionUnsupported: Boolean = failures.isNotEmpty() && failures.any { it.reason.contains(VISION_MARKER) }

    companion object {
        const val VISION_MARKER = "entrada visual"
    }
}
