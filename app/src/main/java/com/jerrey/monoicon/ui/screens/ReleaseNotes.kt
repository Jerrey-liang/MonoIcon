package com.jerrey.monoicon.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.node.*
import org.commonmark.parser.Parser
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.net.URI

private val notesParser = Parser.builder().extensions(listOf(StrikethroughExtension.create())).build()

internal fun parseReleaseNotes(source: String): Node = notesParser.parse(source)

@Composable
internal fun ReleaseNotes(source: String) {
    val document = remember(source) { parseReleaseNotes(source) }
    NoteBlocks(document)
}

private fun Node.children() = generateSequence(firstChild) { it.next }

@Composable
private fun NoteBlocks(parent: Node) {
    val colors = MiuixTheme.colorScheme
    val body = MiuixTheme.textStyles.body2.copy(color = colors.onSurface)
    val handler = LocalUriHandler.current
    val accent = colors.primary
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (block in parent.children()) {
            when (block) {
                is ListBlock -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    var number = (block as? OrderedList)?.markerStartNumber ?: 1
                    for (item in block.children()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BasicText(if (block is OrderedList) "${number++}." else "•", style = body.copy(color = accent))
                            NoteBlocks(item)
                        }
                    }
                }
                is BlockQuote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(accent, RoundedCornerShape(2.dp)))
                    Spacer(Modifier.width(10.dp))
                    NoteBlocks(block)
                }
                is ThematicBreak -> Box(Modifier.fillMaxWidth().height(1.dp).background(colors.onSurface.copy(alpha = 0.15f)))
                is FencedCodeBlock, is IndentedCodeBlock -> {
                    val code = if (block is FencedCodeBlock) block.literal else (block as IndentedCodeBlock).literal
                    BasicText(
                        code.trimEnd('\n'),
                        Modifier.fillMaxWidth().background(accent.copy(alpha = 0.08f), RoundedCornerShape(10.dp)).padding(10.dp),
                        style = body.copy(fontFamily = FontFamily.Monospace),
                    )
                }
                is HtmlBlock -> BasicText(block.literal.trimEnd(), style = body)
                else -> {
                    val text = remember(block, accent, handler) {
                        noteText(block, accent) { runCatching { handler.openUri(it) } }
                    }
                    if (block is Heading) {
                        val size = (21 - block.level).sp
                        BasicText(
                            text, Modifier.semantics { heading() },
                            style = body.copy(fontSize = size, lineHeight = (26 - block.level).sp, fontWeight = FontWeight.SemiBold),
                        )
                    } else {
                        BasicText(text, style = body)
                    }
                }
            }
        }
    }
}

internal fun noteText(block: Node, accent: Color, openUrl: (String) -> Unit) = buildAnnotatedString {
    fun render(parent: Node) {
        for (node in parent.children()) {
            when (node) {
                is Text -> append(node.literal)
                is SoftLineBreak, is HardLineBreak -> append('\n')
                is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { render(node) }
                is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { render(node) }
                is Strikethrough -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { render(node) }
                is Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = accent.copy(alpha = 0.1f))) {
                    append(node.literal)
                }
                is Link -> {
                    val uri = runCatching { URI(node.destination) }.getOrNull()
                    if (uri?.host != null && uri.scheme?.lowercase() in listOf("http", "https")) {
                        val styles = TextLinkStyles(SpanStyle(color = accent, textDecoration = TextDecoration.Underline))
                        withLink(LinkAnnotation.Url(node.destination, styles) { openUrl(node.destination) }) { render(node) }
                    } else {
                        render(node)
                    }
                }
                is HtmlInline -> if (node.literal.matches(Regex("(?i)<br\\s*/?>"))) append('\n') else append(node.literal)
                else -> render(node)
            }
        }
    }
    render(block)
}
