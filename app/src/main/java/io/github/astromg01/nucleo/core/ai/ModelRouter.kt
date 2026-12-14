package io.github.astromg01.nucleo.core.ai

import io.github.astromg01.nucleo.core.security.SecretStore
import io.github.astromg01.nucleo.data.settings.ProviderConfiguration
import io.github.astromg01.nucleo.data.settings.ProviderPreferences
import io.github.astromg01.nucleo.data.settings.RouteHealthRecorder
import kotlinx.coroutines.CancellationException

/**
 * Routes a request through explicitly configured OpenAI-compatible profiles.
 *
 * This is quota-aware failover, not a promise of unlimited free inference. Only configured
 * routes/keys are used; keys are read from Android Keystore-backed SecretStore. Context is
 * fitted to each route before sending. Quick transient failures are retried once on the same
 * route; other failures cause a persisted cooldown and failover. If every route is cooling
 * down, the one whose wait ends first is probed so the user is never stuck behind a stale timer.
 */
class ModelRouter(
    private val localRuntime: LocalModelRuntime,
    private val providerPreferences: ProviderPreferences,
    private val secretStore: SecretStore,
    private val contextManager: AiContextManager = AiContextManager(),
    private val healthRecorder: RouteHealthRecorder? = null,
) {
    private data class Candidate(val route: ProviderConfiguration, val key: String, val cooldownUntil: Long)
    private data class Degraded(val request: AiRequest, val notice: String?)

    suspend fun generate(request: AiRequest): AiResponse {
        if (localRuntime.isReady()) {
            try {
                return localRuntime.generate(request)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A local-runtime failure falls through to the configured remote routes.
            }
        }

        val primary = providerPreferences.load()
        val fallbacks = providerPreferences.loadFallbackProfiles()
        val orderedRoutes = ModelRoutePlanner.order(primary, fallbacks, request.taskType)
        if (orderedRoutes.isEmpty()) {
            throw ProviderConfigurationException(
                "Nenhum provedor habilitado. Ative ou configure pelo menos uma rota nas Configurações."
            )
        }

        val failures = mutableListOf<ProviderRouteFailure>()
        val ready = mutableListOf<Candidate>()
        val coolingDown = mutableListOf<Candidate>()
        val now = System.currentTimeMillis()

        for (route in orderedRoutes) {
            val validation = providerPreferences.validate(route)
            if (validation != null) {
                failures += ProviderRouteFailure(route.providerName, validation)
                continue
            }
            val key = secretStore.readApiKey(route.id)
            if (key.isNullOrBlank()) {
                failures += ProviderRouteFailure(route.providerName, "nenhuma chave de API salva")
                continue
            }
            val cooldownUntil = providerPreferences.cooldownUntilMillis(route.id)
            val candidate = Candidate(route, key, cooldownUntil)
            if (cooldownUntil > now) coolingDown += candidate else ready += candidate
        }

        if (ready.isEmpty()) {
            if (coolingDown.isEmpty()) {
                throw ModelRoutingException(
                    failures,
                    "Nenhuma rota de IA está pronta. Confira as configurações e adicione pelo menos uma chave de API válida.",
                )
            }
            // Probe instead of failing: a provider that is still limited answers fast and is re-marked.
            ready += coolingDown.minBy { it.cooldownUntil }
        }

        var lastFailure: Exception? = null
        for (candidate in ready) {
            val route = candidate.route
            val key = candidate.key
            val routeRequest = try {
                contextManager.fit(request, route.contextWindowChars)
            } catch (error: AiContextManager.ContextBudgetExceededException) {
                failures += ProviderRouteFailure(route.providerName, "o pedido excede o orçamento de contexto")
                lastFailure = error
                continue
            }

            try {
                return call(route, key, routeRequest)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: ProviderCapabilityException) {
                lastFailure = error
                failures += ProviderRouteFailure(route.providerName, error.message ?: "recurso de entrada não suportado")
            } catch (error: ProviderHttpException) {
                lastFailure = error
                val degraded = if (error.statusCode in PARAMETER_REJECTION_CODES) degrade(routeRequest) else null
                if (degraded == null) {
                    recordFailure(route, error, failures)
                } else {
                    // The route may only dislike an optional parameter: retry once without it, keeping
                    // images and the task intact, and tell the caller what was downgraded.
                    try {
                        return call(route, key, degraded.request).copy(notice = degraded.notice)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (second: Exception) {
                        lastFailure = second
                        recordFailure(route, second, failures)
                    }
                }
            } catch (error: Exception) {
                // Keep the reason generic: provider bodies may contain private prompts or credentials.
                lastFailure = error
                recordFailure(route, error, failures)
            }
        }

        val details = failures.take(MAX_FAILURE_DETAILS)
            .joinToString("; ") { "${it.providerName}: ${it.reason}" }
        val extra = if (failures.size > MAX_FAILURE_DETAILS) "; e mais ${failures.size - MAX_FAILURE_DETAILS} rota(s)" else ""
        val visionUnsupported = failures.any { it.reason.contains(ModelRoutingException.VISION_MARKER) }
        val message = if (visionUnsupported) {
            "Nenhum modelo configurado aceitou os anexos visuais. Escolha um modelo com visão ou reduza os anexos. $details$extra"
        } else {
            "Nenhum modelo configurado conseguiu atender esta solicitação. $details$extra"
        }
        val routingFailure = ModelRoutingException(failures, message)
        lastFailure?.let(routingFailure::addSuppressed)
        throw routingFailure
    }

    private suspend fun call(route: ProviderConfiguration, key: String, request: AiRequest): AiResponse {
        val startedAt = System.currentTimeMillis()
        val response = TransientRetry.run { OpenAiCompatibleProvider(route, key).generate(request) }
        providerPreferences.clearCooldown(route.id)
        healthRecorder?.onSuccess(route.id, System.currentTimeMillis() - startedAt)
        return response
    }

    private fun recordFailure(
        route: ProviderConfiguration,
        error: Exception,
        failures: MutableList<ProviderRouteFailure>,
    ) {
        val disposition = ProviderFailurePolicy.classify(error)
        failures += ProviderRouteFailure(route.providerName, disposition.reason, disposition.retryable)
        providerPreferences.markCooldown(route.id, System.currentTimeMillis() + disposition.cooldownMillis)
        healthRecorder?.onFailure(route.id, disposition.reason)
    }

    /** Drops optional request parameters a route rejected. Images and the task are never removed. */
    private fun degrade(request: AiRequest): Degraded? {
        if (request.reasoningEffort == null && !request.jsonObjectMode) return null
        val notice = if (request.reasoningEffort != null) REASONING_FALLBACK_NOTICE else null
        return Degraded(request.copy(reasoningEffort = null, jsonObjectMode = false), notice)
    }

    private companion object {
        const val MAX_FAILURE_DETAILS = 4
        val PARAMETER_REJECTION_CODES = setOf(400, 422)
        const val REASONING_FALLBACK_NOTICE =
            "Este modelo não aceitou o parâmetro nativo de raciocínio; usei instruções de análise mais profunda no próprio pedido."
    }
}
