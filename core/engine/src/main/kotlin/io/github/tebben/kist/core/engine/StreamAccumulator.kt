package io.github.tebben.kist.core.engine

/**
 * Joins streamed model output. LiteRT-LM emits new text per chunk; should a runtime emit the whole reply so far
 * instead, a chunk that starts with everything received replaces it, so the answer is never doubled.
 */
object StreamAccumulator {
    fun append(text: StringBuilder, chunk: String) {
        if (chunk.isEmpty()) return
        if (text.isNotEmpty() && chunk.length > text.length && chunk.startsWith(text)) {
            text.setLength(0)
        }
        text.append(chunk)
    }
}
