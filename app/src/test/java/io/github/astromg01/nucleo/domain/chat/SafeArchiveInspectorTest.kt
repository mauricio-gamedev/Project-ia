package io.github.astromg01.nucleo.domain.chat

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeArchiveInspectorTest {
    @Test
    fun listsEntriesAndExtractsOnlyBoundedTextWithoutWritingFiles() {
        val archive = zipOf(
            "src/Main.kt" to "fun main() = println(\"safe\")",
            "assets/logo.bin" to "binary-placeholder",
        )
        val result = SafeArchiveInspector.inspect(ByteArrayInputStream(archive))
        assertEquals(2, result.entries.size)
        assertTrue(result.entries.contains("src/Main.kt"))
        assertTrue(result.extractedText.contains("fun main()"))
        assertFalse(result.extractedText.contains("assets/logo.bin\nbinary-placeholder"))
        assertFalse(result.truncated)
    }

    @Test
    fun stopsWhenAnUnsafePathIsEncountered() {
        val archive = zipOf(
            "../outside.txt" to "must not be read",
            "safe/readme.md" to "this is safe",
        )
        val result = SafeArchiveInspector.inspect(ByteArrayInputStream(archive))
        assertEquals(1, result.skippedUnsafeEntries)
        assertTrue(result.entries.isEmpty())
        assertTrue(result.truncated)
        assertFalse(result.extractedText.contains("must not be read"))
        assertFalse(result.extractedText.contains("this is safe"))
    }

    @Test
    fun capsLargeEntriesAndReportsTruncation() {
        val archive = zipOf("large.txt" to "A".repeat(500_000))
        val result = SafeArchiveInspector.inspect(ByteArrayInputStream(archive))
        assertTrue(result.truncated)
        assertTrue(result.totalBytesRead <= 384 * 1024)
    }

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }
}
