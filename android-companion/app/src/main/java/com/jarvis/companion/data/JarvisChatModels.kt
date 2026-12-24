package com.jarvis.companion.data

enum class AppMode(val label: String) {
    CHAT("Chat"),
    AGENT("Agent")
}

data class ModelCatalogItem(
    val id: String,
    val provider: String,
    val displayName: String,
    val category: String,
    val description: String,
    val available: Boolean,
    val requiresClientKey: Boolean,
    val isSimulated: Boolean
)

data class ConversationSummary(
    val id: String,
    val title: String,
    val modelId: String = "",
    val updatedAt: String = "",
    val messageCount: Int = 0
)

sealed class MarkdownSegment {
    data class Text(val content: String) : MarkdownSegment()
    data class CodeBlock(val language: String, val code: String) : MarkdownSegment()
}

/**
 * Splits a markdown reply into plain text and fenced code blocks (```lang ... ```).
 */
fun parseMarkdownSegments(input: String): List<MarkdownSegment> {
    if (!input.contains("```")) return listOf(MarkdownSegment.Text(input))
    val out = mutableListOf<MarkdownSegment>()
    var idx = 0
    while (idx < input.length) {
        val open = input.indexOf("```", idx)
        if (open == -1) {
            val tail = input.substring(idx)
            if (tail.isNotEmpty()) out.add(MarkdownSegment.Text(tail))
            break
        }
        if (open > idx) {
            out.add(MarkdownSegment.Text(input.substring(idx, open)))
        }
        val lineEnd = input.indexOf('\n', open + 3)
        if (lineEnd == -1) {
            out.add(MarkdownSegment.Text(input.substring(open)))
            break
        }
        val lang = input.substring(open + 3, lineEnd).trim()
        val close = input.indexOf("```", lineEnd + 1)
        if (close == -1) {
            out.add(MarkdownSegment.CodeBlock(lang, input.substring(lineEnd + 1).trimEnd()))
            break
        }
        out.add(MarkdownSegment.CodeBlock(lang, input.substring(lineEnd + 1, close).trimEnd()))
        idx = close + 3
    }
    return out
}
