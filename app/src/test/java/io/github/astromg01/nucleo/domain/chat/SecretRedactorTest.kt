package io.github.astromg01.nucleo.domain.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretRedactorTest {
    @Test
    fun masksProviderStyleKeysAndTokens() {
        val text = "use sk-" + "a".repeat(30) + " e ghp_" + "b".repeat(30) + " no cabeçalho"
        val redacted = SecretRedactor.redact(text)

        assertFalse(redacted.contains("aaaaaaaaaa"))
        assertFalse(redacted.contains("bbbbbbbbbb"))
        assertTrue(redacted.contains("[REDIGIDO]"))
    }

    @Test
    fun masksAssignedPasswordsButKeepsTheKeyName() {
        val redacted = SecretRedactor.redact("password = hunter2secret\nusuario = ana")

        assertTrue(redacted.contains("password = [REDIGIDO]"))
        assertTrue(redacted.contains("usuario = ana"))
        assertFalse(redacted.contains("hunter2secret"))
    }

    @Test
    fun masksPrivateKeyBlocks() {
        val block = "-----BEGIN RSA PRIVATE KEY-----\nMIIEabc123\n-----END RSA PRIVATE KEY-----"
        val redacted = SecretRedactor.redact("antes\n" + block + "\ndepois")

        assertFalse(redacted.contains("MIIEabc123"))
        assertTrue(redacted.contains("antes"))
        assertTrue(redacted.contains("depois"))
    }

    @Test
    fun leavesOrdinaryTextUntouched() {
        val text = "Função main() imprime olá.\nA senha é mencionada sem valor."
        assertEquals(text, SecretRedactor.redact(text))
    }
}
