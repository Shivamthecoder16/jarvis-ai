package com.jarvis.companion.ui.components

import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jarvis.companion.data.MarkdownSegment
import com.jarvis.companion.data.parseMarkdownSegments
import com.jarvis.companion.ui.theme.JarvisCyan

/**
 * Renders assistant messages with rich Markdown (headings, bold/italic, inline code,
 * bullet lists, tables), copyable code blocks, and live HTML/SVG Artifact previews.
 */
@Composable
fun MarkdownMessage(content: String, modifier: Modifier = Modifier) {
    val cleanedContent = remember(content) {
        content
            .replace(Regex("!\\[[^\\]]*]\\(https?://image\\.pollinations\\.ai/[^)]*\\)", RegexOption.IGNORE_CASE), "")
            .trim()
    }
    val segments = remember(cleanedContent) { parseMarkdownSegments(cleanedContent) }
    val clipboard = LocalClipboardManager.current
    var previewArtifact by remember { mutableStateOf<Pair<String, String>?>(null) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        segments.forEach { seg ->
            when (seg) {
                is MarkdownSegment.Text -> {
                    val trimmed = seg.content.trim()
                    if (trimmed.isNotEmpty()) {
                        RichMarkdownTextBlock(trimmed)
                    }
                }
                is MarkdownSegment.CodeBlock -> {
                    var copied by remember(seg.code) { mutableStateOf(false) }
                    val lang = seg.language.trim().lowercase()
                    val canPreview = lang == "html" || lang == "svg" || lang == "htm"
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = seg.language.ifBlank { "code" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (canPreview) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(JarvisCyan.copy(alpha = 0.16f))
                                                .border(1.dp, JarvisCyan.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                                                .clickable {
                                                    val html = if (lang == "svg") {
                                                        "<!DOCTYPE html><html><body style='margin:0;background:#0b0f1a;display:flex;align-items:center;justify-content:center;min-height:100vh;'>${seg.code}</body></html>"
                                                    } else seg.code
                                                    previewArtifact = Pair(seg.language.uppercase(), html)
                                                }
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Visibility,
                                                contentDescription = "Preview artifact",
                                                tint = JarvisCyan,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Text(
                                                text = "Preview",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = JarvisCyan,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = if (copied) "Copied" else "Copy",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        IconButton(
                                            onClick = {
                                                clipboard.setText(AnnotatedString(seg.code))
                                                copied = true
                                            }
                                        ) {
                                            Icon(
                                                imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                                contentDescription = "Copy code",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = seg.code,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    val activeArtifact = previewArtifact
    if (activeArtifact != null) {
        Dialog(
            onDismissRequest = { previewArtifact = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF0A0F1C),
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF131A2E))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Live Artifact Preview (${activeArtifact.first})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                        IconButton(onClick = { previewArtifact = null }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close preview", tint = Color.White)
                        }
                    }
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = false
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                loadDataWithBaseURL(null, activeArtifact.second, "text/html", "utf-8", null)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(420.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RichMarkdownTextBlock(block: String) {
    val lines = block.lines()
    val tableBuffer = mutableListOf<String>()

    fun flushTableRows(rows: List<String>): List<List<String>> {
        return rows
            .filterNot { Regex("^\\s*\\|?[\\s:\\-|]+\\|?\\s*$").matches(it) }
            .map { line ->
                line.trim().trim('|').split('|').map { it.trim() }
            }
            .filter { it.isNotEmpty() }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            if (trimmed.startsWith("|") && trimmed.endsWith("|") && trimmed.count { it == '|' } >= 2) {
                tableBuffer.clear()
                while (i < lines.size && lines[i].trim().startsWith("|") && lines[i].trim().endsWith("|")) {
                    tableBuffer.add(lines[i])
                    i++
                }
                val parsed = flushTableRows(tableBuffer)
                if (parsed.isNotEmpty()) {
                    MarkdownTable(parsed)
                }
                continue
            }
            when {
                trimmed.startsWith("### ") -> Text(
                    text = formatInlineMarkdown(trimmed.removePrefix("### ")),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 4.dp)
                )
                trimmed.startsWith("## ") -> Text(
                    text = formatInlineMarkdown(trimmed.removePrefix("## ")),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 6.dp)
                )
                trimmed.startsWith("# ") -> Text(
                    text = formatInlineMarkdown(trimmed.removePrefix("# ")),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 6.dp)
                )
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> Text(
                    text = formatInlineMarkdown("•  " + trimmed.substring(2)),
                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 23.sp),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(start = 4.dp)
                )
                trimmed.isEmpty() -> Unit
                else -> Text(
                    text = formatInlineMarkdown(trimmed),
                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 23.sp),
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            i++
        }
    }
}

@Composable
private fun MarkdownTable(rows: List<List<String>>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
    ) {
        rows.forEachIndexed { rIdx, cols ->
            val isHeader = rIdx == 0
            Row(
                modifier = Modifier
                    .background(if (isHeader) Color.White.copy(alpha = 0.09f) else Color.Transparent)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                cols.forEach { cell ->
                    Text(
                        text = formatInlineMarkdown(cell),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isHeader) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private fun formatInlineMarkdown(input: String): AnnotatedString {
    val pattern = Regex("(\\*\\*([^*]+)\\*\\*|`([^`]+)`|\\*([^*]+)\\*)")
    return buildAnnotatedString {
        var cursor = 0
        for (match in pattern.findAll(input)) {
            if (match.range.first > cursor) {
                append(input.substring(cursor, match.range.first))
            }
            val bold = match.groupValues[2]
            val code = match.groupValues[3]
            val italic = match.groupValues[4]
            when {
                bold.isNotEmpty() -> {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    append(bold)
                    pop()
                }
                code.isNotEmpty() -> {
                    pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = JarvisCyan))
                    append(code)
                    pop()
                }
                italic.isNotEmpty() -> {
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    append(italic)
                    pop()
                }
            }
            cursor = match.range.last + 1
        }
        if (cursor < input.length) {
            append(input.substring(cursor))
        }
    }
}
