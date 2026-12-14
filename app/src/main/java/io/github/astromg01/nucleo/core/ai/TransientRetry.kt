package io.github.astromg01.nucleo.core.ai

import java.io.IOException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Retries a quick, transient provider failure once before the router fails over or sets a cooldown.
 * Quota (429), authentication and configuration errors are never retried here: they belong to the
 * router's cooldown/failover logic. Slow failures (read timeouts) are not retried either, so the
 * user never waits for two full timeouts in a row.
 */
internal object TransientRetry {
    const val MAX_RETRIES = 1
    const val BASE_BACKOFF_MILLIS = 700L
    const val MAX_ELAPSED_FOR_RETRY_MILLIS = 30_000L
    private val RETRYABLE_HTTP_CODES = setOf(408, 500, 502, 503, 504)

    fun isTransient(error: Throwable): Boolean = when (error) {
        is ProviderCapabilityException -> false
        is ProviderHttpException -> error.statusCode in RETRYABLE_HTTP_CODES
        is UnknownHostException -> false
        is IOException -> error.message?.contains("limite permitido") != true
        else -> false
    }

    suspend fun <T> run(
        maxRetries: Int = MAX_RETRIES,
        clock: () -> Long = { System.currentTimeMillis() },
        pause: suspend (Long) -> Unit = { delay(it) },
        jitter: () -> Long = { (0L..300L).random() },
        block: suspend () -> T,
    ): T {
        var attempt = 0
        while (true) {
            val startedAt = clock()
            try {
                return block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val quick = clock() - startedAt <= MAX_ELAPSED_FOR_RETRY_MILLIS
                if (attempt >= maxRetries || !quick || !isTransient(error)) throw error
                attempt++
                pause(BASE_BACKOFF_MILLIS * attempt + jitter())
            }
        }
    }
}
