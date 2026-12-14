package io.github.astromg01.nucleo.core.ai

internal val AiRequest.hasImages: Boolean
    get() = messages.any { it.imageDataUrls.isNotEmpty() }

/**
 * Drops visual inputs but leaves a short note in the text so the model knows something was omitted.
 * Used only after a model has explicitly refused image input, never silently.
 */
internal fun AiRequest.withoutImages(note: String): AiRequest = copy(
    messages = messages.map { message ->
        if (message.imageDataUrls.isEmpty()) {
            message
        } else {
            message.copy(content = message.content + "\n\n[" + note + "]", imageDataUrls = emptyList())
        }
    },
)
