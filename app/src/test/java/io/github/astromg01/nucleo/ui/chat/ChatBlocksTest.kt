package io.github.astromg01.nucleo.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatBlocksTest {
    @Test
    fun emptyInputProducesNoBlocks() {
        assertTrue(parseChatBlocks("").isEmpty())
        assertTrue(parseChatBlocks("\n\n").isEmpty())
    }

    @Test
    fun plainTextStaysASingleTextBlock() {
        val blocks = parseChatBlocks("Olá\n\n- item um\n- item dois")

        assertEquals(listOf<ChatBlock>(ChatBlock.Text("Olá\n\n- item um\n- item dois")), blocks)
    }

    @Test
    fun fencedCodeIsSeparatedFromSurroundingTextWithLanguage() {
        val blocks = parseChatBlocks(
            "Antes\n\u0060\u0060\u0060kotlin\nval total = 2\nprintln(total)\n\u0060\u0060\u0060\nDepois",
        )

        assertEquals(
            listOf(
                ChatBlock.Text("Antes"),
                ChatBlock.Code("kotlin", "val total = 2\nprintln(total)"),
                ChatBlock.Text("Depois"),
            ),
            blocks,
        )
    }

    @Test
    fun unterminatedFenceKeepsRemainingContentAsCode() {
        val blocks = parseChatBlocks("Veja:\n\u0060\u0060\u0060\nlinha 1\nlinha 2")

        assertEquals(
            listOf(ChatBlock.Text("Veja:"), ChatBlock.Code("", "linha 1\nlinha 2")),
            blocks,
        )
    }

    @Test
    fun shorterFenceInsideLongerFenceDoesNotCloseTheBlock() {
        val blocks = parseChatBlocks(
            "\u0060\u0060\u0060\u0060\n\u0060\u0060\u0060 not closing\nval x = 1\n\u0060\u0060\u0060\u0060",
        )

        assertEquals(
            listOf<ChatBlock>(ChatBlock.Code("", "\u0060\u0060\u0060 not closing\nval x = 1")),
            blocks,
        )
    }

    @Test
    fun inlineTripleBackticksOnOneLineStayText() {
        val blocks = parseChatBlocks("\u0060\u0060\u0060codigo\u0060\u0060\u0060 na mesma linha")

        assertEquals(
            listOf<ChatBlock>(ChatBlock.Text("\u0060\u0060\u0060codigo\u0060\u0060\u0060 na mesma linha")),
            blocks,
        )
    }

    @Test
    fun longLanguageLabelIsTruncated() {
        val blocks = parseChatBlocks("\u0060\u0060\u0060" + "a".repeat(60) + "\nx\n\u0060\u0060\u0060")

        val code = blocks.single() as ChatBlock.Code
        assertEquals(24, code.language.length)
    }
}
