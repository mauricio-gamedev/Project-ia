package io.github.astromg01.nucleo.core.ai

import java.io.IOException
import java.net.UnknownHostException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TransientRetryTest {
    @Test
    fun serverErrorsAndQuickIoFailuresAreTransient() {
        assertTrue(TransientRetry.isTransient(ProviderHttpException(503)))
        assertTrue(TransientRetry.isTransient(ProviderHttpException(502)))
        assertTrue(TransientRetry.isTransient(ProviderHttpException(408)))
        assertTrue(TransientRetry.isTransient(IOException("unexpected end of stream")))
    }

    @Test
    fun quotaAuthConfigurationAndCapabilityErrorsAreNotRetried() {
        assertFalse(TransientRetry.isTransient(ProviderHttpException(429)))
        assertFalse(TransientRetry.isTransient(ProviderHttpException(401)))
        assertFalse(TransientRetry.isTransient(ProviderHttpException(400)))
        assertFalse(TransientRetry.isTransient(ProviderCapabilityException("sem visão")))
        assertFalse(TransientRetry.isTransient(UnknownHostException("offline")))
        assertFalse(TransientRetry.isTransient(IOException("resposta maior que o limite permitido")))
        assertFalse(TransientRetry.isTransient(IllegalStateException("resposta sem conteúdo")))
    }

    @Test
    fun retriesOnceAndReturnsTheSecondResult() = runBlocking {
        var calls = 0
        val pauses = mutableListOf<Long>()
        val result = TransientRetry.run(pause = { pauses += it }, jitter = { 0L }) {
            calls++
            if (calls == 1) throw ProviderHttpException(503)
            "ok"
        }

        assertEquals("ok", result)
        assertEquals(2, calls)
        assertEquals(listOf(TransientRetry.BASE_BACKOFF_MILLIS), pauses)
    }

    @Test
    fun givesUpAfterTheConfiguredRetries() = runBlocking {
        var calls = 0
        try {
            TransientRetry.run(pause = {}, jitter = { 0L }) {
                calls++
                throw ProviderHttpException(500)
            }
            fail("expected the last failure to be rethrown")
        } catch (error: ProviderHttpException) {
            assertEquals(500, error.statusCode)
        }
        assertEquals(1 + TransientRetry.MAX_RETRIES, calls)
    }

    @Test
    fun doesNotRetryNonTransientFailures() = runBlocking {
        var calls = 0
        try {
            TransientRetry.run(pause = {}, jitter = { 0L }) {
                calls++
                throw ProviderHttpException(429)
            }
            fail("expected quota failure to surface immediately")
        } catch (error: ProviderHttpException) {
            assertEquals(429, error.statusCode)
        }
        assertEquals(1, calls)
    }

    @Test
    fun doesNotRetryWhenTheFailedAttemptWasSlow() = runBlocking {
        var now = 0L
        var calls = 0
        try {
            TransientRetry.run(clock = { now }, pause = {}, jitter = { 0L }) {
                calls++
                now += TransientRetry.MAX_ELAPSED_FOR_RETRY_MILLIS + 1
                throw IOException("timeout")
            }
            fail("expected the slow timeout to surface")
        } catch (_: IOException) {
            // expected
        }
        assertEquals(1, calls)
    }
}
