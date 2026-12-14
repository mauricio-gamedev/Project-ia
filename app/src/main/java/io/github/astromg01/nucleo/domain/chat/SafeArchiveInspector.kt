package io.github.astromg01.nucleo.domain.chat

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Reads archive metadata and bounded text previews without extracting entries to disk or
 * executing any contained content. Archive paths are treated as untrusted data.
 */
internal object SafeArchiveInspector {
    data class Result(
        val entries: List<String>,
        val extractedText: String,
        val skippedUnsafeEntries: Int,
        val truncated: Boolean,
        val totalBytesRead: Int,
    ) {
        fun summary(): String = buildString {
            append("Entradas seguras inspecionadas: ")
            append(entries.size)
            append(".")
            if (skippedUnsafeEntries > 0) {
                append(" Entradas com caminhos inseguros ignoradas: ")
                append(skippedUnsafeEntries)
                append(".")
            }
            if (truncated) append(" Inspeção limitada por segurança; parte do arquivo não foi lida.")
            if (entries.isNotEmpty()) {
                append("\nEstrutura:\n")
                entries.take(MAX_DISPLAY_ENTRIES).forEach { append("• ").append(it).append('\n') }
                if (entries.size > MAX_DISPLAY_ENTRIES) {
                    append("… e ").append(entries.size - MAX_DISPLAY_ENTRIES).append(" entrada(s).\n")
                }
            }
        }
    }

    fun inspect(input: InputStream): Result {
        val entries = mutableListOf<String>()
        val text = StringBuilder()
        var skippedUnsafe = 0
        var totalRead = 0
        var truncated = false

        ZipInputStream(input.buffered()).use { zip ->
            while (entries.size + skippedUnsafe < MAX_ENTRIES) {
                val entry = try {
                    zip.nextEntry
                } catch (_: Exception) {
                    truncated = true
                    break
                } ?: break

                val normalized = entry.name.replace('\\', '/')
                if (!isSafeEntryName(normalized)) {
                    skippedUnsafe++
                    truncated = true
                    break
                }

                entries += normalized.take(MAX_PATH_CHARS)
                if (entry.isDirectory) continue

                val remainingTotal = MAX_TOTAL_BYTES - totalRead
                if (remainingTotal <= 0) {
                    truncated = true
                    break
                }

                val captured = readCapped(
                    input = zip,
                    maxBytes = minOf(MAX_ENTRY_BYTES, remainingTotal),
                )
                totalRead += captured.bytes.size
                if (isTextEntry(normalized) && captured.bytes.isNotEmpty()) {
                    if (text.isNotEmpty()) text.append("\n\n")
                    text.append("### ").append(normalized).append('\n')
                    text.append(captured.bytes.toString(Charsets.UTF_8))
                    if (text.length > MAX_TEXT_CHARS) {
                        text.setLength(MAX_TEXT_CHARS)
                        text.append("\n[Prévia textual truncada pelo limite de segurança.]")
                        truncated = true
                    }
                }
                if (captured.truncated) {
                    truncated = true
                    break
                }
            }
        }

        return Result(
            entries = entries.toList(),
            extractedText = text.toString(),
            skippedUnsafeEntries = skippedUnsafe,
            truncated = truncated,
            totalBytesRead = totalRead,
        )
    }

    private fun isSafeEntryName(path: String): Boolean {
        if (path.isBlank() || path.startsWith("/") || path.startsWith("\\") || '\u0000' in path) return false
        if (Regex("^[A-Za-z]:").containsMatchIn(path)) return false
        return path.split('/').none { it == ".." || it == "." }
    }

    private fun isTextEntry(path: String): Boolean {
        val lower = path.lowercase()
        val extension = lower.substringAfterLast('.', "")
        return extension in TEXT_EXTENSIONS ||
            lower.endsWith("/word/document.xml") ||
            lower.endsWith("/xl/sharedstrings.xml")
    }

    private data class CappedBytes(val bytes: ByteArray, val truncated: Boolean)

    private fun readCapped(input: InputStream, maxBytes: Int): CappedBytes {
        val output = ByteArrayOutputStream(minOf(maxBytes, 16 * 1024))
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var remaining = maxBytes
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (read < 0) return CappedBytes(output.toByteArray(), false)
            output.write(buffer, 0, read)
            remaining -= read
        }
        val hasMore = input.read() >= 0
        return CappedBytes(output.toByteArray(), hasMore)
    }

    private const val MAX_ENTRIES = 100
    private const val MAX_ENTRY_BYTES = 384 * 1024
    private const val MAX_TOTAL_BYTES = 3 * 1024 * 1024
    private const val MAX_TEXT_CHARS = 36_000
    private const val MAX_DISPLAY_ENTRIES = 50
    private const val MAX_PATH_CHARS = 180
    private val TEXT_EXTENSIONS = setOf(
        "txt", "md", "markdown", "csv", "json", "xml", "yaml", "yml", "html", "htm",
        "kt", "kts", "java", "gradle", "properties", "toml", "ini", "log", "py",
        "js", "jsx", "ts", "tsx", "css", "scss", "sql", "sh", "bat", "rs", "go",
        "c", "h", "cpp", "hpp", "cs", "swift", "dart", "rb", "php",
    )
}
