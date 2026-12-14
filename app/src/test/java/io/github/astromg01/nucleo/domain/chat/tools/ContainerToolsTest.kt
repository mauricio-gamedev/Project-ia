package io.github.astromg01.nucleo.domain.chat.tools

import io.github.astromg01.nucleo.core.ai.AiMessage
import io.github.astromg01.nucleo.core.ai.AiResponse
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ContainerToolsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val fence = "\u0060\u0060\u0060"

    private fun textFile(name: String, content: String): ContainerFile {
        val file = temp.newFile(name)
        file.writeText(content)
        return ContainerFile(name, "TEXT", "text/plain", file)
    }

    private fun zipFile(name: String, vararg entries: Pair<String, String>): ContainerFile {
        val file: File = temp.newFile(name)
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (entryName, content) ->
                zip.putNextEntry(ZipEntry(entryName))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return ContainerFile(name, "ARCHIVE", "application/zip", file)
    }

    private fun call(name: String, vararg args: Pair<String, String>) = ContainerToolCall(name, args.toMap())

    @Test
    fun parseCallReadsAFencedToolBlock() {
        val text = "Vou ler.\n" + fence + "tool\n{\"tool\":\"read_file\",\"args\":{\"file\":\"a.txt\",\"start\":3}}\n" + fence
        val parsed = ContainerToolProtocol.parseCall(text)

        assertNotNull(parsed)
        assertEquals("read_file", parsed!!.name)
        assertEquals("a.txt", parsed.args["file"])
        assertEquals("3", parsed.args["start"])
    }

    @Test
    fun parseCallAcceptsABareJsonObject() {
        val parsed = ContainerToolProtocol.parseCall("{\"tool\":\"list_files\"}")

        assertNotNull(parsed)
        assertEquals("list_files", parsed!!.name)
        assertTrue(parsed.args.isEmpty())
    }

    @Test
    fun parseCallIgnoresOrdinaryAnswersAndUnknownTools() {
        assertNull(ContainerToolProtocol.parseCall("O arquivo contém três linhas."))
        assertNull(ContainerToolProtocol.parseCall("{\"tool\":\"run_shell\",\"args\":{\"cmd\":\"ls\"}}"))
        assertNull(ContainerToolProtocol.parseCall(fence + "kotlin\nprintln(1)\n" + fence))
    }

    @Test
    fun readFileReturnsANumberedWindowWithContinuationHint() {
        val file = textFile("notas.txt", (1..10).joinToString("\n") { "l$it" })
        val result = ContainerToolExecutor(listOf(file)).execute(
            call("read_file", "file" to "notas.txt", "start" to "3", "lines" to "2"),
        )

        assertFalse(result.isError)
        assertTrue(result.text.contains("    3| l3"))
        assertTrue(result.text.contains("    4| l4"))
        assertFalse(result.text.contains("l5"))
        assertTrue(result.text.contains("start=5"))
    }

    @Test
    fun missingFileProducesAHelpfulErrorListingAvailableNames() {
        val file = textFile("notas.txt", "oi")
        val result = ContainerToolExecutor(listOf(file)).execute(call("read_file", "file" to "nada.txt"))

        assertTrue(result.isError)
        assertTrue(result.text.contains("notas.txt"))
    }

    @Test
    fun fileNameMatchingIsCaseInsensitiveAndAcceptsUniquePartialNames() {
        val file = textFile("Relatorio-Final.txt", "conteudo")
        val executor = ContainerToolExecutor(listOf(file))

        assertFalse(executor.execute(call("read_file", "file" to "relatorio-final.TXT")).isError)
        assertFalse(executor.execute(call("read_file", "file" to "relatorio")).isError)
    }

    @Test
    fun binaryFilesAreRefusedAsText() {
        val file = temp.newFile("dados.bin")
        file.writeBytes(byteArrayOf(1, 2, 0, 3, 4))
        val container = ContainerFile("dados.bin", "OTHER", "application/octet-stream", file)
        val result = ContainerToolExecutor(listOf(container)).execute(call("read_file", "file" to "dados.bin"))

        assertTrue(result.isError)
        assertTrue(result.text.contains("binário"))
    }

    @Test
    fun searchFindsMatchesInPlainFilesAndInsideArchives() {
        val notes = textFile("notas.txt", "primeira\nTem um ERRO aqui\nfim")
        val archive = zipFile("pacote.zip", "src/App.kt" to "fun x() {}\n// erro de login\n")
        val result = ContainerToolExecutor(listOf(notes, archive)).execute(call("search", "query" to "erro"))

        assertFalse(result.isError)
        assertTrue(result.text.contains("notas.txt:2:"))
        assertTrue(result.text.contains("pacote.zip!src/App.kt:2:"))
    }

    @Test
    fun zipListSkipsUnsafeEntriesAndZipReadRefusesThem() {
        val archive = zipFile(
            "pacote.zip",
            "../evil.txt" to "nao ler",
            "ok/readme.md" to "# titulo\ntexto seguro",
        )
        val executor = ContainerToolExecutor(listOf(archive))
        val listing = executor.execute(call("zip_list", "file" to "pacote.zip"))

        assertFalse(listing.isError)
        assertTrue(listing.text.contains("ok/readme.md"))
        assertFalse(listing.text.contains("evil.txt"))
        assertTrue(listing.text.contains("inseguro"))

        val refused = executor.execute(call("zip_read", "file" to "pacote.zip", "entry" to "../evil.txt"))
        assertTrue(refused.isError)
        assertFalse(refused.text.contains("nao ler"))

        val allowed = executor.execute(call("zip_read", "file" to "pacote.zip", "entry" to "ok/readme.md"))
        assertFalse(allowed.isError)
        assertTrue(allowed.text.contains("texto seguro"))
    }

    @Test
    fun officeXmlEntriesAreReadAsPlainText() {
        val archive = zipFile(
            "doc.docx",
            "word/document.xml" to "<w:document><w:p><w:t>Olá mundo</w:t></w:p><w:p><w:t>Segunda</w:t></w:p></w:document>",
        )
        val result = ContainerToolExecutor(listOf(archive)).execute(
            call("zip_read", "file" to "doc.docx", "entry" to "word/document.xml"),
        )

        assertFalse(result.isError)
        assertTrue(result.text.contains("Olá mundo"))
        assertTrue(result.text.contains("Segunda"))
        assertFalse(result.text.contains("<w:"))
    }

    @Test
    fun toolOutputIsRedactedBeforeItReachesTheModel() {
        val file = textFile("config.txt", "api_key = sk-" + "z".repeat(30) + "\nnome = app")
        val result = ContainerToolExecutor(listOf(file)).execute(call("read_file", "file" to "config.txt"))

        assertFalse(result.isError)
        assertFalse(result.text.contains("zzzzzzzzzz"))
        assertTrue(result.text.contains("nome = app"))
    }

    @Test
    fun loopRunsToolCallsAndReturnsTheFinalAnswer() = runBlocking {
        val file = textFile("notas.txt", "alpha\nbeta")
        val replies = ArrayDeque(
            listOf(
                fence + "tool\n{\"tool\":\"read_file\",\"args\":{\"file\":\"notas.txt\"}}\n" + fence,
                "O arquivo contém alpha e beta.",
            ),
        )
        var lastMessageCount = 0
        val announced = mutableListOf<String>()
        val result = ContainerToolLoop(ContainerToolExecutor(listOf(file))).run(
            baseMessages = listOf(AiMessage("user", "Resuma")),
            onToolCall = { announced += it.describe() },
        ) { messages ->
            lastMessageCount = messages.size
            AiResponse(replies.removeFirst(), "fake", "modelo")
        }

        assertEquals("O arquivo contém alpha e beta.", result.response.text)
        assertEquals(1, result.calls.size)
        assertEquals(listOf("read_file(notas.txt)"), announced)
        assertEquals(3, lastMessageCount)
        assertFalse(result.exhausted)
    }

    @Test
    fun loopStopsAtTheStepLimitInsteadOfLoopingForever() = runBlocking {
        val file = textFile("notas.txt", "alpha")
        val always = fence + "tool\n{\"tool\":\"list_files\"}\n" + fence
        var generations = 0
        val result = ContainerToolLoop(ContainerToolExecutor(listOf(file)), maxSteps = 2).run(
            baseMessages = listOf(AiMessage("user", "Analise")),
        ) {
            generations++
            AiResponse(always, "fake", "modelo")
        }

        assertTrue(result.exhausted)
        assertEquals(2, result.calls.size)
        assertEquals(4, generations)
        assertFalse(ContainerToolProtocol.parseCall(result.response.text) != null)
    }
}
