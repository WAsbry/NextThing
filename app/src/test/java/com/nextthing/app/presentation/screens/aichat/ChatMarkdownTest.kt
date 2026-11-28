package com.nextthing.app.presentation.screens.aichat

import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.node.*
import org.junit.Assert.*
import org.junit.Test

class ChatMarkdownTest {
    private fun descendants(node: Node): List<Node> = buildList {
        var child = node.firstChild
        while (child != null) {
            add(child)
            addAll(descendants(child))
            child = child.next
        }
    }

    @Test
    fun `task response separates table and following paragraph`() {
        val document = parseChatMarkdown(
            """
            **待办任务（2个）**

            | 任务 | 分类 | 紧急 | 截止时间 |
            | --- | --- | :---: | ---: |
            | 洗澡 | 生活 | 是 | 晚上11:30 |
            | 去公司上班 | 工作 | 是 | — |

            可以按分类继续筛选。
            """.trimIndent()
        )
        val nodes = descendants(document)
        assertEquals(1, nodes.filterIsInstance<TableBlock>().size)
        assertEquals(3, nodes.filterIsInstance<TableRow>().size)
        val cells = nodes.filterIsInstance<TableCell>()
        assertEquals(12, cells.size)
        assertTrue(cells.take(4).all { it.isHeader })
        assertEquals(TableCell.Alignment.CENTER, cells[2].alignment)
        assertTrue(document.lastChild is Paragraph)
    }

    @Test
    fun `library handles nested emphasis links and nested lists`() {
        val nodes = descendants(parseChatMarkdown(
            "1. **加粗与 *斜体***\n   - ~~删除~~ 与 [链接](https://example.com)\n"
        ))
        assertTrue(nodes.any { it is OrderedList })
        assertTrue(nodes.any { it is BulletList })
        assertTrue(nodes.any { it is StrongEmphasis })
        assertTrue(nodes.any { it is Emphasis })
        assertTrue(nodes.any { it is Strikethrough })
        assertTrue(nodes.any { it is Link })
    }

    @Test
    fun `escaped pipe remains in its cell`() {
        val nodes = descendants(parseChatMarkdown("| 名称 | 状态 |\n| --- | --- |\n| A\\|B | 完成 |"))
        assertEquals(4, nodes.filterIsInstance<TableCell>().size)
        assertTrue(nodes.filterIsInstance<Text>().any { it.literal == "A|B" })
    }

    @Test
    fun `unfinished streaming code fence stays code`() {
        val nodes = descendants(parseChatMarkdown("```kotlin\nval x = \"**文字**\""))
        assertEquals(1, nodes.filterIsInstance<FencedCodeBlock>().size)
        assertFalse(nodes.any { it is StrongEmphasis })
    }

    @Test
    fun `table prefix is reparsed once separator arrives`() {
        assertFalse(descendants(parseChatMarkdown("| 任务 | 状态 |\n| --")).any { it is TableBlock })
        assertTrue(descendants(parseChatMarkdown("| 任务 | 状态 |\n| --- | --- |\n| 洗澡 | 待办 |")).any { it is TableBlock })
    }

    @Test
    fun `only ordinary external link schemes are actionable`() {
        assertTrue(isChatMarkdownLinkAllowed("https://example.com"))
        assertTrue(isChatMarkdownLinkAllowed("mailto:user@example.com"))
        assertFalse(isChatMarkdownLinkAllowed("javascript:alert(1)"))
        assertFalse(isChatMarkdownLinkAllowed("file:///data/private"))
    }
}
