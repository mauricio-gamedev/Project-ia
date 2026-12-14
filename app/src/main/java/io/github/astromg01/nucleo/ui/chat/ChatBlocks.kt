package io.github.astromg01.nucleo.ui.chat

/** A renderable piece of an assistant answer: running Markdown text or a fenced code block. */
internal sealed interface ChatBlock {
    data class Text(val markdown: String) : ChatBlock
    data class Code(val language: String, val code: String) : ChatBlock
}

private const val FENCE = '\u0060'
private const val MAX_LANGUAGE_LABEL_CHARS = 24

/**
 * Splits chat Markdown into text and fenced-code blocks so code can get its own card with a copy button.
 * Fence handling matches [formatChatMarkdown]: a closing fence must be at least as long as the opening one,
 * and an unterminated fence turns the rest of the message into code instead of dropping content.
 */
internal fun parseChatBlocks(markdown: String): List<ChatBlock> {
    val blocks = mutableListOf<ChatBlock>()
    val textLines = mutableListOf<String>()
    val codeLines = mutableListOf<String>()
    var inCode = false
    var fenceLength = 0
    var language = ""

    fun flushText() {
        val value = textLines.joinToString("\n").trim('\n')
        if (value.isNotBlank()) blocks += ChatBlock.Text(value)
        textLines.clear()
    }

    fun flushCode() {
        blocks += ChatBlock.Code(language, codeLines.joinToString("\n"))
        codeLines.clear()
    }

    for (rawLine in markdown.split('\n')) {
        val trimmed = rawLine.trimStart()
        val fenceTicks = trimmed.takeWhile { it == FENCE }.length
        if (fenceTicks >= 3) {
            val suffix = trimmed.drop(fenceTicks)
            if (!inCode && !suffix.contains(FENCE)) {
                flushText()
                inCode = true
                fenceLength = fenceTicks
                language = suffix.trim().takeWhile { !it.isWhitespace() }.take(MAX_LANGUAGE_LABEL_CHARS)
                continue
            }
            if (inCode && fenceTicks >= fenceLength && suffix.isBlank()) {
                flushCode()
                inCode = false
                fenceLength = 0
                language = ""
                continue
            }
        }
        if (inCode) codeLines += rawLine else textLines += rawLine
    }

    if (inCode) flushCode() else flushText()
    return blocks
}
