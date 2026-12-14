package io.github.astromg01.nucleo.domain.chat

/**
 * Best-effort masking of credential-looking strings before file content or tool output leaves the device.
 * It reduces accidental leaks; it cannot recognize every secret format.
 */
internal object SecretRedactor {
    private const val MASK = "[REDIGIDO]"

    private val standalone = listOf(
        Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----"),
        Regex("\\bsk-[A-Za-z0-9_-]{16,}"),
        Regex("\\bgh[pousr]_[A-Za-z0-9]{20,}"),
        Regex("\\bgithub_pat_[A-Za-z0-9_]{20,}"),
        Regex("\\bAKIA[0-9A-Z]{16}\\b"),
        Regex("\\beyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}"),
        Regex("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]{16,}"),
    )

    private val assignment = Regex(
        "(?i)((?:api[_-]?key|secret|token|passw(?:or)?d|authorization|private[_-]?key)[\"']?\\s*[:=]\\s*[\"']?)([^\\s\"',;]{6,})",
    )

    fun redact(text: String): String {
        var result = text
        standalone.forEach { result = it.replace(result, MASK) }
        return assignment.replace(result) { match -> match.groupValues[1] + MASK }
    }
}
