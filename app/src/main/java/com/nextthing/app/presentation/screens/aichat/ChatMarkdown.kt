package com.nextthing.app.presentation.screens.aichat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.*
import org.commonmark.node.*
import org.commonmark.node.Paragraph as MarkdownParagraph
import org.commonmark.node.Text as MarkdownText
import org.commonmark.parser.Parser
import java.net.URI

// 只配置一次解析器；分块、嵌套和转义规则全部由 CommonMark 处理。
private val chatMarkdownParser = Parser.builder()
    .extensions(listOf(TablesExtension.create(), StrikethroughExtension.create(), AutolinkExtension.create()))
    .build()

internal fun parseChatMarkdown(text: String): Node = chatMarkdownParser.parse(text)

private fun Node.children(): List<Node> = buildList {
    var child = firstChild
    while (child != null) {
        add(child)
        child = child.next
    }
}

private data class MarkdownColors(val text: Color, val muted: Color, val code: Color, val link: Color)

internal fun isChatMarkdownLinkAllowed(destination: String): Boolean =
    runCatching { URI(destination).scheme?.lowercase() in setOf("https", "http", "mailto") }.getOrDefault(false)

private fun inlineMarkdown(node: Node, colors: MarkdownColors): AnnotatedString = buildAnnotatedString {
    fun appendNode(current: Node) {
        fun appendChildren() { current.children().forEach { appendNode(it) } }
        fun appendLink(destination: String, image: Boolean = false) {
            if (image) append("图片：")
            if (isChatMarkdownLinkAllowed(destination)) {
                withLink(
                    LinkAnnotation.Url(
                        destination,
                        TextLinkStyles(SpanStyle(color = colors.link, textDecoration = TextDecoration.Underline))
                    )
                ) {
                    if (current.firstChild == null) append(destination) else appendChildren()
                }
            } else {
                appendChildren()
            }
        }
        when (current) {
            is MarkdownText -> append(current.literal)
            is SoftLineBreak -> append(" ")
            is HardLineBreak -> append('\n')
            is Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = colors.code)) {
                append(current.literal)
            }
            is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendChildren() }
            is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendChildren() }
            is Strikethrough -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { appendChildren() }
            is Link -> appendLink(current.destination)
            // 图片以可点击说明显示，不自动下载对话里的远程图片。
            is Image -> appendLink(current.destination, image = true)
            is HtmlInline -> {
                if (current.literal.lowercase() in setOf("<br>", "<br/>", "<br />")) append('\n')
                else append(current.literal)
            }
            else -> appendChildren()
        }
    }
    appendNode(node)
}

@Composable
internal fun ChatMarkdown(
    text: String,
    modifier: Modifier = Modifier,
    textColor: Color,
    secondaryColor: Color,
    codeBackground: Color
) {
    val colors = MarkdownColors(
        textColor, secondaryColor, codeBackground,
        if (codeBackground.luminance() < 0.5f) Color(0xFF8DB5FF) else Color(0xFF3478F6)
    )
    // 流式文字变化时在后台解析，完成前继续显示上一版，避免清空回复闪烁。
    val document by produceState<Node?>(initialValue = null, key1 = text) {
        value = withContext(Dispatchers.Default) { parseChatMarkdown(text) }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        document?.children()?.forEachIndexed { index, block ->
            // 后端将直接答案放在首段；略放大字号，具体重点仍由 Markdown 加粗表达。
            MarkdownBlock(block, colors, leadingParagraph = index == 0 && block is MarkdownParagraph)
        }
    }
}

@Composable
private fun MarkdownBlock(
    node: Node,
    colors: MarkdownColors,
    leadingParagraph: Boolean = false,
    supplementary: Boolean = false
) {
    when (node) {
        is Heading -> Text(
            inlineMarkdown(node, colors), color = colors.text,
            fontSize = (if (supplementary) 14 else if (node.level <= 2) 18 else 16).sp,
            fontWeight = FontWeight.SemiBold, lineHeight = if (supplementary) 22.sp else 26.sp
        )
        is MarkdownParagraph -> Text(
            inlineMarkdown(node, colors), color = colors.text,
            fontSize = if (supplementary) 13.sp else if (leadingParagraph) 16.sp else 15.sp,
            lineHeight = if (supplementary) 21.sp else if (leadingParagraph) 26.sp else 24.sp
        )
        is ThematicBreak -> HorizontalDivider(color = colors.muted.copy(alpha = 0.2f))
        is FencedCodeBlock -> MarkdownCode(node.literal, node.info.orEmpty(), colors)
        is IndentedCodeBlock -> MarkdownCode(node.literal, "", colors)
        is TableBlock -> MarkdownTable(node, colors)
        is BulletList, is OrderedList -> {
            val start = (node as? OrderedList)?.markerStartNumber ?: 1
            val delimiter = (node as? OrderedList)?.markerDelimiter ?: "."
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                node.children().forEachIndexed { index, item ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (node is OrderedList) "${start + index}$delimiter" else "•",
                            color = colors.muted,
                            fontSize = if (supplementary) 13.sp else 15.sp,
                            lineHeight = if (supplementary) 21.sp else 24.sp
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            item.children().forEach { MarkdownBlock(it, colors, supplementary = supplementary) }
                        }
                    }
                }
            }
        }
        is BlockQuote -> Column(
            Modifier.drawBehind {
                drawLine(colors.muted.copy(alpha = 0.35f), Offset.Zero, Offset(0f, size.height), 2.dp.toPx())
            }.padding(start = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // 引用块由后端显式标记，避免按段落位置猜测并弱化主要答案。
            node.children().forEach {
                MarkdownBlock(it, colors.copy(text = colors.muted), supplementary = true)
            }
        }
        // 不执行 HTML；保留原文，避免引入 WebView 或隐藏内容。
        is HtmlBlock -> Text(node.literal, color = colors.muted, fontSize = 14.sp, lineHeight = 22.sp)
        else -> node.children().forEach { MarkdownBlock(it, colors, supplementary = supplementary) }
    }
}

@Composable
private fun MarkdownCode(code: String, language: String, colors: MarkdownColors) {
    Surface(shape = RoundedCornerShape(10.dp), color = colors.code) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            if (language.isNotBlank()) {
                Text(language, color = colors.muted, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
            }
            Text(
                code.removeSuffix("\n"), Modifier.horizontalScroll(rememberScrollState()),
                color = colors.text, fontFamily = FontFamily.Monospace,
                fontSize = 13.sp, lineHeight = 20.sp, softWrap = false
            )
        }
    }
}

@Composable
private fun MarkdownTable(table: TableBlock, colors: MarkdownColors) {
    val rows = remember(table) {
        table.children().flatMap { section -> section.children() }
            .filterIsInstance<TableRow>()
            .map { row -> row.children().filterIsInstance<TableCell>() }
    }
    val columnCount = rows.firstOrNull()?.size ?: return
    if (columnCount == 0) return
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    // 由列数决定列宽，不随着流式单元格内容变化而抖动。
    val widths = remember(columnCount, fontScale) {
        List(columnCount) { column -> ((if (column == 0) 160 else 104) * fontScale).dp }
    }
    val lineColor = colors.muted.copy(alpha = 0.18f)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val overflow = widths.sumOf { it.value.toDouble() } > maxWidth.value
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Surface(shape = RoundedCornerShape(10.dp), color = Color.Transparent) {
                Column(Modifier.horizontalScroll(rememberScrollState())) {
                    rows.forEach { row ->
                        Row(Modifier.height(IntrinsicSize.Min)) {
                            repeat(columnCount) { column ->
                                val cell = row.getOrNull(column)
                                Text(
                                    cell?.let { inlineMarkdown(it, colors) } ?: AnnotatedString(""),
                                    modifier = Modifier.width(widths[column]).fillMaxHeight()
                                        .background(if (cell?.isHeader == true) colors.code else Color.Transparent)
                                        .border(0.5.dp, lineColor)
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    color = colors.text, fontSize = 13.sp, lineHeight = 21.sp,
                                    fontWeight = if (cell?.isHeader == true) FontWeight.SemiBold else FontWeight.Normal,
                                    textAlign = when (cell?.alignment) {
                                        TableCell.Alignment.CENTER -> TextAlign.Center
                                        TableCell.Alignment.RIGHT -> TextAlign.End
                                        else -> TextAlign.Start
                                    }
                                )
                            }
                        }
                    }
                }
            }
            if (overflow) Text("左右滑动查看表格", color = colors.muted, fontSize = 11.sp)
        }
    }
}
