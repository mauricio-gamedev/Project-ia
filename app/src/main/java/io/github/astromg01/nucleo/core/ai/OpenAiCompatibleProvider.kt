package io.github.astromg01.nucleo.core.ai

import io.github.astromg01.nucleo.data.settings.ProviderConfiguration
import io.github.astromg01.nucleo.data.settings.ProviderConfigurationValidator
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** Generic adapter for providers exposing an OpenAI-style chat-completions endpoint. */
class OpenAiCompatibleProvider(
    private val configuration: ProviderConfiguration,
    private val apiKey: String,
) : AiProvider {
    override val id: String = configuration.providerName.ifBlank { "OpenAI-compatible" }

    override suspend fun generate(request: AiRequest): AiResponse = withContext(Dispatchers.IO) {
        val validation = ProviderConfigurationValidator.validate(configuration)
        if (validation != null) throw ProviderConfigurationException(validation)
        if (apiKey.isBlank()) {
            throw ProviderConfigurationException("Cadastre a chave de API nas configurações do Núcleo.")
        }
        require(request.messages.isNotEmpty()) { "A solicitação precisa conter mensagens." }

        val endpoint = endpointFor(configuration.baseUrl)
        val payload = OpenAiCompatibleRequestBuilder.build(configuration, request)
        val body = payload.toString().toRequestBody(JSON_MEDIA_TYPE)
        val httpRequest = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json")
            .post(body)
            .build()

        SHARED_CLIENT.executeCancellable(httpRequest).use { response ->
            val responseBody = response.body
            val contentLength = responseBody?.contentLength() ?: -1L
            if (contentLength > MAX_RESPONSE_BYTES) {
                throw IOException("O provedor retornou uma resposta maior que o limite permitido.")
            }
            val responseText = okio.Buffer().also { buffer ->
                val bodySource = responseBody?.source()
                if (bodySource != null) {
                    while (true) {
                        val read = bodySource.read(buffer, 8_192L)
                        if (read < 0) break
                        if (buffer.size > MAX_RESPONSE_BYTES) {
                            throw IOException("O provedor retornou uma resposta maior que o limite permitido.")
                        }
                    }
                }
            }.readUtf8()
            if (!response.isSuccessful) {
                if ((response.code == 400 || response.code == 404) &&
                    request.messages.any { it.imageDataUrls.isNotEmpty() }
                ) {
                    throw ProviderCapabilityException(
                        "O modelo/provedor não aceitou a entrada visual. Confira se o modelo oferece visão e tente reduzir a quantidade ou o tamanho dos anexos.",
                    )
                }
                val retryAfterSeconds = response.header("Retry-After")
                    ?.trim()
                    ?.toLongOrNull()
                    ?.coerceIn(1L, 3_600L)
                throw ProviderHttpException(response.code, retryAfterSeconds)
            }

            val root = JSONObject(responseText)
            val choices = root.optJSONArray("choices")
                ?: throw IllegalStateException("Resposta incompatível: campo 'choices' ausente.")
            val first = choices.optJSONObject(0)
                ?: throw IllegalStateException("Resposta incompatível: nenhuma escolha retornada.")
            val message = first.optJSONObject("message")
                ?: throw IllegalStateException("Resposta incompatível: mensagem ausente.")
            val text = OpenAiCompatibleResponseParser.extractTextContent(message.opt("content"))
                .ifBlank { message.optString("refusal", "").trim() }
            if (text.isBlank()) {
                val finishReason = first.optString("finish_reason", "")
                val reason = if (finishReason == "length") {
                    "O modelo encerrou a resposta por limite de saída e não retornou texto utilizável."
                } else {
                    "O modelo retornou uma resposta sem conteúdo de texto utilizável."
                }
                throw IllegalStateException(reason)
            }
            AiResponse(text, id, configuration.modelName)
        }
    }

    private fun endpointFor(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        val uri = URI(trimmed)
        if (uri.path?.endsWith("/chat/completions") == true) return trimmed
        return "$trimmed/chat/completions"
    }

    private companion object {
        // One shared pool avoids rebuilding TLS connections and thread pools on model switches.
        val SHARED_DISPATCHER = Dispatcher().apply {
            maxRequests = 12
            maxRequestsPerHost = 4
        }
        val SHARED_CLIENT = OkHttpClient.Builder()
            .dispatcher(SHARED_DISPATCHER)
            .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .callTimeout(240, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val MAX_RESPONSE_BYTES = 16L * 1024L * 1024L
    }
}

/** Bridges OkHttp's async API to cancellable coroutines; cancellation aborts the network call. */
@OptIn(InternalCoroutinesApi::class)
private suspend fun OkHttpClient.executeCancellable(request: Request): Response =
    suspendCancellableCoroutine { continuation: CancellableContinuation<Response> ->
        val call = newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    val token = continuation.tryResumeWithException(error)
                    if (token != null) continuation.completeResume(token)
                }

                override fun onResponse(call: Call, response: Response) {
                    val token = continuation.tryResume(response)
                    if (token != null) {
                        continuation.completeResume(token)
                    } else {
                        response.close()
                    }
                }
            },
        )
    }
