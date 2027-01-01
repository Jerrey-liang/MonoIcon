package com.jerrey.monoicon.ui.screens

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import org.commonmark.node.BulletList
import org.commonmark.node.Heading
import org.junit.Assert.*
import org.junit.Test

class ReleaseNotesTest {
    @Test
    fun bilingualReleaseWithFormattedList() {
        val document = parseReleaseNotes("## 中文\n\n- **修复** `图标`\n- 第二项\n\n## English")
        val heading = document.firstChild as Heading
        assertEquals(2, heading.level)
        val list = heading.next as BulletList
        assertNotNull(list.firstChild.next)
        assertTrue(list.next is Heading)
        val text = noteText(list.firstChild.firstChild, Color.Blue) {}
        assertEquals("修复 图标", text.text)
        assertTrue(text.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertTrue(text.spanStyles.any { it.item.fontFamily == FontFamily.Monospace })
    }

    @Test
    fun onlyWebLinksAreInteractive() {
        val block = parseReleaseNotes(
            "[说明](https://github.com/Jerrey-liang/MonoIcon#readme) [local](file:///tmp) ![icon](https://example.org/icon.png)"
        ).firstChild
        var opened = ""
        val text = noteText(block, Color.Blue) { opened = it }
        assertEquals("说明 local icon", text.text)
        val link = text.getLinkAnnotations(0, text.length).single().item as LinkAnnotation.Url
        assertEquals("", opened)
        link.linkInteractionListener!!.onClick(link)
        assertEquals("https://github.com/Jerrey-liang/MonoIcon#readme", opened)
    }

    @Test
    fun preservesLineBreaksAndStrikethrough() {
        val block = parseReleaseNotes("第一行\r\n~~旧内容~~<br>新内容").firstChild
        val text = noteText(block, Color.Blue) {}
        assertEquals("第一行\n旧内容\n新内容", text.text)
        assertEquals(TextDecoration.LineThrough, text.spanStyles.single().item.textDecoration)
    }
}
