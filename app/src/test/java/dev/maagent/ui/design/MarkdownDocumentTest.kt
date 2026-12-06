package dev.maagent.ui.design

import dev.maagent.ui.design.MarkdownDocument.Block
import dev.maagent.ui.design.MarkdownDocument.Role
import dev.maagent.ui.design.MarkdownDocument.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownDocumentTest {
    @Test fun rendersArabicAndEnglishUsingStructuralBlocks() {
        val input = "# خطة العمل\r\n\r\n1. **الموافقة**\r\n- Verify\r\n> *راجع النتائج*\r\n---\r\nParagraph line one\r\nالجزء الثاني"
        val result = MarkdownDocument.parse(input)

        assertEquals(listOf(
            Block.Heading(1, listOf(Span("خطة العمل"))),
            Block.ListItem("1.", listOf(Span("الموافقة", Role.Bold))),
            Block.ListItem("•", listOf(Span("Verify"))),
            Block.Quote(listOf(Span("راجع النتائج", Role.Italic))),
            Block.Rule,
            Block.Paragraph(listOf(Span("Paragraph line one\nالجزء الثاني"))),
        ), result.blocks)
        assertFalse(result.truncated)
    }

    @Test fun rendersFencedCodeWithoutParsingInstructionsAsFormatting() {
        val fence = "\u0060".repeat(3)
        val input = fence + "kotlin\n  check(\"*emphasis*\")\n" + fence + "\nAfter"
        assertEquals(listOf(
            Block.Code("  check(\"*emphasis*\")"),
            Block.Paragraph(listOf(Span("After"))),
        ), MarkdownDocument.parse(input).blocks)
    }

    @Test fun preservesInertHtmlAndLinkSyntaxAndStripsHiddenOverrides() {
        val input = "<script>call()</script> [رابط](javascript:alert(1)) ![remote](https://example.test/image.png)\u202E"
        assertEquals(listOf(Block.Paragraph(listOf(Span(input.dropLast(1))))),
            MarkdownDocument.parse(input).blocks)
    }

    @Test fun supportsInlineEscapesAndDoesNotChangeIdentifierUnderscores() {
        val input = "\\*literal\\* user_name_id **bold** ~~obsolete~~ \u0060a_b\u0060"
        val block = MarkdownDocument.parse(input).blocks.single() as Block.Paragraph
        assertEquals(listOf(
            Span("*literal* user_name_id "), Span("bold", Role.Bold), Span(" "),
            Span("obsolete", Role.Strike), Span(" "), Span("a_b", Role.Code),
        ), block.spans)
    }

    @Test fun boundsInputWithoutSplittingSurrogatesAndReportsBlockTruncation() {
        val first = MarkdownDocument.parse("x".repeat(MarkdownDocument.MAX_CHARS - 1) + "🌙")
        val paragraph = first.blocks.single() as Block.Paragraph
        assertEquals(MarkdownDocument.MAX_CHARS - 1, paragraph.spans.single().text.length)
        assertTrue(first.truncated)

        val second = MarkdownDocument.parse("# Step\n".repeat(MarkdownDocument.MAX_BLOCKS + 9))
        assertEquals(MarkdownDocument.MAX_BLOCKS, second.blocks.size)
        assertTrue(second.truncated)

        val exactBlockCount = MarkdownDocument.parse("# Step\n".repeat(MarkdownDocument.MAX_BLOCKS))
        assertFalse(exactBlockCount.truncated)
    }

    @Test fun largeDividerRemainsBoundedWithoutRegexRecursion() {
        val result = MarkdownDocument.parse("-".repeat(MarkdownDocument.MAX_CHARS))
        assertEquals(listOf(Block.Rule), result.blocks)
        assertFalse(result.truncated)
    }

    @Test fun limitsInlineLookaheadAndTreatsUnclosedMarkersAsText() {
        val input = "**" + "x".repeat(513) + " *unfinished"
        val paragraph = MarkdownDocument.parse(input).blocks.single() as Block.Paragraph
        assertEquals(listOf(Span(input)), paragraph.spans)
    }
}
