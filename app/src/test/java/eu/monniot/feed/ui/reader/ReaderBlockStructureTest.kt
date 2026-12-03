package eu.monniot.feed.ui.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.isSpecified
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Block-structure regression tests for [htmlToContentSegments] (spec/ARTICLE_RENDERING_CASES.md,
 * category A: AR-01 … AR-07). Inputs are the shapes found in the production database; the
 * expected text is the flat text of the resulting [ContentSegment.Text] segments.
 *
 * Pure JVM (no Compose runtime needed): the converter only builds [androidx.compose.ui.text.AnnotatedString]s.
 */
class ReaderBlockStructureTest {

    private fun segments(html: String, baseUri: String = ""): List<ContentSegment> =
        htmlToContentSegments(html, Color.Blue, baseUri)

    /** Concatenated text of the text segments (images become a `|` so order stays visible). */
    private fun render(html: String): String =
        segments(html).joinToString("|") { seg ->
            when (seg) {
                is ContentSegment.Text -> seg.annotatedString.text
                else -> "<${seg::class.simpleName}>"
            }
        }

    // ---------------------------------------------------------------------------
    // AR-01 — block containers produce line / paragraph breaks
    // ---------------------------------------------------------------------------

    @Test
    fun ar01_adjacentDivsAreOnSeparateLines() {
        // Was: "firstsecond"
        assertEquals("first\nsecond", render("<div>first</div><div>second</div>"))
    }

    @Test
    fun ar01_blockBetweenInlineTextBreaksBothSides() {
        // Was: "intro textblocktail"
        assertEquals("intro text\nblock\ntail", render("intro text<div>block</div>tail"))
    }

    @Test
    fun ar01_bloggerDivsWithBrSpacerGiveOneParagraphGap() {
        // Android Developers' Blog: every paragraph is <div>…</div><div><br/></div>
        val html = "<div>para one</div><div><br/></div><div>para two</div>"
        assertEquals("para one\n\npara two", render(html))
    }

    @Test
    fun ar01_sectionLikeBlocksGetAParagraphGap() {
        assertEquals("a\n\nb\n\nc", render("<section>a</section><aside>b</aside><footer>c</footer>"))
    }

    @Test
    fun ar01_nestedBlocksCollapseToASingleGap() {
        // </p></div><div><p> must not stack up into four newlines.
        assertEquals("a\n\nb", render("<div><div><p>a</p></div></div><div><p>b</p></div>"))
    }

    @Test
    fun ar01_sourceNewlinesBetweenBlocksAreNotContent() {
        assertEquals("first\nsecond", render("<div>first</div>\n<div>second</div>\n"))
    }

    @Test
    fun ar01_figureAndCaptionAreSeparatedFromFollowingText() {
        // Medium: <figure><img><figcaption>…</figcaption></figure><p>next</p>
        assertEquals(
            "<Image>|Caption here\n\nnext",
            render("""<figure><img src="https://e.com/a.png"><figcaption>Caption here</figcaption></figure><p>next</p>"""),
        )
    }

    @Test
    fun ar01_inlineContainersStayTransparent() {
        assertEquals("x y z", render("<div>x <span>y</span> <font>z</font></div>"))
    }

    @Test
    fun ar01_paragraphsKeepTheirGap() {
        assertEquals("a\n\nb", render("<p>a</p><p>b</p>"))
    }

    // ---------------------------------------------------------------------------
    // AR-02 — headings h1 and h4–h6
    // ---------------------------------------------------------------------------

    private fun firstText(html: String): androidx.compose.ui.text.AnnotatedString =
        segments(html).filterIsInstance<ContentSegment.Text>().first().annotatedString

    @Test
    fun ar02_h4IsNotGluedToTheNextParagraph() {
        // Was: "HeadingBody text"
        assertEquals("Heading\n\nBody text", render("<h4>Heading</h4><p>Body text</p>"))
    }

    @Test
    fun ar02_h1IsNotGluedToTheNextParagraph() {
        assertEquals("Title\n\nBody text", render("<h1>Title</h1><p>Body text</p>"))
    }

    @Test
    fun ar02_everyHeadingLevelIsBoldAndBreaksFromItsNeighbours() {
        for (level in 1..6) {
            val text = firstText("<p>before</p><h$level>Head $level</h$level><p>after</p>")
            assertEquals("before\n\nHead $level\n\nafter", text.text)
            val start = text.text.indexOf("Head")
            val bold = text.spanStyles.any {
                it.item.fontWeight != null && it.item.fontWeight!!.weight >= 600 &&
                    it.start <= start && it.end >= start + "Head $level".length
            }
            assertEquals("h$level must be at least semi-bold", true, bold)
        }
    }

    @Test
    fun ar02_h1SizeIsRelativeToBodySizeNotFixedSp() {
        val text = firstText("<h1>Title</h1>")
        val size = text.spanStyles.mapNotNull { it.item.fontSize.takeIf { s -> s.isSpecified } }.single()
        assertEquals("h1 size must be in em (follows the font-size preference)", true, size.isEm)
        assertEquals(true, size.value > 1f)
    }

    @Test
    fun ar02_minorHeadingsKeepBodySize() {
        val text = firstText("<h4>Sub</h4>")
        assertEquals(true, text.spanStyles.none { it.item.fontSize.isSpecified })
    }

    // ---------------------------------------------------------------------------
    // AR-03 — lists: numbering, nesting, hanging indent, <li><p>
    // ---------------------------------------------------------------------------

    /**
     * Flat text with a `⏎` wherever a paragraph-style range starts or ends. Compose breaks the
     * line at those boundaries by itself, so list items carry no `\n` of their own.
     */
    private fun structure(html: String): String =
        segments(html).joinToString("|") { seg ->
            when (seg) {
                is ContentSegment.Text -> seg.annotatedString.withBoundaries()
                else -> "<${seg::class.simpleName}>"
            }
        }

    private fun androidx.compose.ui.text.AnnotatedString.withBoundaries(): String {
        val cuts = paragraphStyles.flatMap { listOf(it.start, it.end) }
            .filter { it in 1 until length }.toSortedSet()
        val sb = StringBuilder(text)
        cuts.reversed().forEach { sb.insert(it, "⏎") }
        return sb.toString()
    }

    private fun paragraphIndents(html: String): List<Pair<Float, Float>> =
        segments(html).filterIsInstance<ContentSegment.Text>().flatMap { seg ->
            seg.annotatedString.paragraphStyles.map {
                val ti = it.item.textIndent!!
                ti.firstLine.value to ti.restLine.value
            }
        }

    @Test
    fun ar03_orderedListIsNumbered() {
        // Was: "• one⏎• two"
        assertEquals("1. one⏎2. two", structure("<ol><li>one</li><li>two</li></ol>"))
    }

    @Test
    fun ar03_orderedListHonoursStart() {
        assertEquals("5. a⏎6. b", structure("""<ol start="5"><li>a</li><li>b</li></ol>"""))
    }

    @Test
    fun ar03_orderedListHonoursReversed() {
        assertEquals("3. a⏎2. b⏎1. c", structure("<ol reversed><li>a</li><li>b</li><li>c</li></ol>"))
    }

    @Test
    fun ar03_unorderedListKeepsBullets() {
        assertEquals("• a⏎• b", structure("<ul><li>a</li><li>b</li></ul>"))
    }

    @Test
    fun ar03_nestedListItemsAreNotGluedAndAreIndentedDeeper() {
        // Was: "• a• b" with no indent
        val html = "<ul><li>a<ul><li>b</li></ul></li></ul>"
        assertEquals("• a⏎◦ b", structure(html))
        val (outer, inner) = paragraphIndents(html)
        assertEquals("nested item starts further right", true, inner.first > outer.first)
    }

    @Test
    fun ar03_wrappedLinesHangUnderTheText() {
        val (first, rest) = paragraphIndents("<ul><li>a long item</li></ul>").single()
        assertEquals("continuation lines are indented past the marker", true, rest > first)
    }

    @Test
    fun ar03_numberHangGrowsWithTheWidestNumber() {
        val items = (1..10).joinToString("") { "<li>x</li>" }
        val one = paragraphIndents("<ol><li>x</li></ol>").first()
        val ten = paragraphIndents("<ol>$items</ol>").first()
        assertEquals(true, (ten.second - ten.first) > (one.second - one.first))
    }

    @Test
    fun ar03_itemWithParagraphDoesNotAddBlankLines() {
        // Was: "• a⏎⏎⏎• b" (three newlines between items)
        assertEquals(
            "• a⏎• b",
            structure("<ul><li><p>a</p></li><li><p>b</p></li></ul>"),
        )
    }

    @Test
    fun ar03_listIsSeparatedFromSurroundingParagraphs() {
        assertEquals(
            "intro\n⏎1. a⏎2. b⏎\nafter",
            structure("<p>intro</p><ol><li>a</li><li>b</li></ol><p>after</p>"),
        )
    }

    @Test
    fun ar03_listStyleSurvivesAnImageInsideAnItem() {
        val segs = segments("""<ul><li>before <img src="https://e.com/a.png"> after</li></ul>""")
        assertEquals(3, segs.size)
        val after = (segs[2] as ContentSegment.Text).annotatedString
        val indent = after.paragraphStyles.single().item.textIndent!!
        assertEquals("text after the image sits at the hanging position", indent.firstLine, indent.restLine)
    }

    // ---------------------------------------------------------------------------
    // AR-04 — tables
    // ---------------------------------------------------------------------------

    private fun ContentSegment.Table.cellTexts(): List<List<String>> =
        rows.map { row -> row.map { it.text.text } }

    @Test
    fun ar04_dataTableBecomesAGridSegment() {
        // Was: "goc++12" (cells concatenated)
        val html = "<table><tr><th>go</th><th>c++</th></tr><tr><td>1</td><td>2</td></tr></table>"
        val table = segments(html).single() as ContentSegment.Table
        assertEquals(listOf(listOf("go", "c++"), listOf("1", "2")), table.cellTexts())
        assertEquals(2, table.columns)
        assertEquals(listOf(true, true), table.rows[0].map { it.header })
        assertEquals(listOf(false, false), table.rows[1].map { it.header })
    }

    @Test
    fun ar04_theadTbodyAndCaptionAreHandled() {
        val html = """<p>before</p>
            <table><caption>Results</caption><thead><tr><th>a</th><th>b</th></tr></thead>
            <tbody><tr><td>1</td><td>2</td></tr></tbody></table><p>after</p>"""
        val segs = segments(html)
        assertEquals(
            listOf("Text", "Table", "Text"),
            segs.map { it::class.simpleName },
        )
        // the caption is read as a paragraph above the grid
        assertEquals("before\n\nResults", (segs[0] as ContentSegment.Text).annotatedString.text)
        assertEquals(listOf(listOf("a", "b"), listOf("1", "2")), (segs[1] as ContentSegment.Table).cellTexts())
        assertEquals("after", (segs[2] as ContentSegment.Text).annotatedString.text)
    }

    @Test
    fun ar04_colspanAndShortRowsArePaddedToAGrid() {
        val html = """<table><tr><td colspan="2">wide</td><td>x</td></tr><tr><td>1</td><td>2</td></tr></table>"""
        val table = segments(html).single() as ContentSegment.Table
        assertEquals(3, table.columns)
        assertEquals(listOf(2, 1), table.rows[0].map { it.colSpan })
        // second row: 2 cells + 1 padding cell spanning the missing column
        assertEquals(3, table.rows[1].sumOf { it.colSpan })
    }

    @Test
    fun ar04_cellKeepsLinksAndInlineStyle() {
        val html = """<table><tr><td><a href="https://e.com/x">link</a></td><td><b>bold</b></td></tr></table>"""
        val table = segments(html).single() as ContentSegment.Table
        val link = table.rows[0][0].text
        assertEquals("https://e.com/x", link.getStringAnnotations("URL", 0, link.length).single().item)
        assertEquals(true, table.rows[0][1].text.spanStyles.any { it.item.fontWeight?.weight == 700 })
    }

    @Test
    fun ar04_layoutTableWithImageIsFlowedNotDropped() {
        // Old HTML often lays pages out with tables; the image must survive.
        val html = """<table><tr><td>left text</td><td><img src="https://e.com/a.png"></td></tr></table>"""
        assertEquals("left text|<Image>", render(html))
    }

    @Test
    fun ar04_singleColumnTableIsFlowedOneCellPerLine() {
        assertEquals("one\ntwo", render("<table><tr><td>one</td></tr><tr><td>two</td></tr></table>"))
    }

    @Test
    fun ar04_emptyTableProducesNothing() {
        assertEquals("", render("<table><tr><td></td><td> </td></tr></table>"))
    }

    // ---------------------------------------------------------------------------
    // AR-05 — hr, figcaption, dl, details, center/font, custom tags, noscript
    // ---------------------------------------------------------------------------

    @Test
    fun ar05_hrIsADividerSegmentBetweenTheTexts() {
        val segs = segments("<p>a</p><hr><p>b</p>")
        assertEquals(
            listOf("Text", "Divider", "Text"),
            segs.map { if (it is ContentSegment.Divider) "Divider" else it::class.simpleName },
        )
        assertEquals("a", (segs[0] as ContentSegment.Text).annotatedString.text)
        assertEquals("b", (segs[2] as ContentSegment.Text).annotatedString.text)
    }

    @Test
    fun ar05_hrInsideADivWithTextAroundIt() {
        assertEquals("one|<Divider>|two", render("<div>one<hr/>two</div>"))
    }

    @Test
    fun ar05_figcaptionIsNotGluedToTheNextText() {
        // Was: "Caption herenext"
        assertEquals("Caption here\n\nnext", render("<figcaption>Caption here</figcaption>next"))
    }

    @Test
    fun ar05_definitionListPutsTermAndDefinitionOnSeparateLines() {
        // Was: "TermDef"
        val text = firstText("<dl><dt>Term</dt><dd>Def</dd><dt>Two</dt><dd>Def two</dd></dl>")
        assertEquals("Term\nDef\nTwo\nDef two", text.text)
        assertEquals(true, text.spanStyles.any { it.item.fontWeight?.weight == 600 && it.start == 0 && it.end == 4 })
    }

    @Test
    fun ar05_detailsSummaryAndBodyAreSeparated() {
        // Was: "ClickHidden stuffafter"; the body is shown expanded (no disclosure on Android).
        val text = firstText("<details><summary>Click</summary>Hidden stuff</details>after")
        assertEquals("Click\nHidden stuff\n\nafter", text.text)
        assertEquals(true, text.spanStyles.any { it.item.fontWeight?.weight == 600 && it.end == "Click".length })
    }

    @Test
    fun ar05_centerBreaksFromFollowingText() {
        // Was: "cfafter"
        assertEquals("cf\nafter", render("<center>c<font>f</font></center>after"))
    }

    @Test
    fun ar05_customTagsRenderTheirChildren() {
        assertEquals("a b c", render("""<read-more>a</read-more> <data-lsp lsp="x">b</data-lsp> <name content="IMG">c</name>"""))
    }

    @Test
    fun ar05_noscriptFallbackStaysVisible() {
        // Decision: we never run scripts, so the <noscript> fallback is what a script-less
        // browser shows; keep rendering it (Rust Blog 15586).
        assertEquals("before\n\nNOSCRIPT TEXT", render("<p>before</p><noscript>NOSCRIPT TEXT</noscript>"))
    }

    // ---------------------------------------------------------------------------
    // AR-06 — code: <xmp>, nbsp-indented div code, <pre> with block children
    // ---------------------------------------------------------------------------

    private fun hasMonospace(text: androidx.compose.ui.text.AnnotatedString, from: Int, to: Int) =
        text.spanStyles.any {
            it.item.fontFamily == androidx.compose.ui.text.font.FontFamily.Monospace && it.start <= from && it.end >= to
        }

    @Test
    fun ar06_xmpContentIsRenderedAsACodeBlock() {
        // Was: nothing at all (jsoup keeps <xmp> content as raw data, not text nodes)
        val code = "int x = a < b;\n  return x;"
        // AR-32: a code block is its own segment between the two paragraphs.
        val texts = segments("<p>before</p><xmp>$code</xmp><p>after</p>").filterIsInstance<ContentSegment.Text>()
        assertEquals(listOf("before", code, "after"), texts.map { it.annotatedString.text })
        assertEquals(listOf(false, true, false), texts.map { it.code })
        assertEquals(true, hasMonospace(texts[1].annotatedString, 0, code.length))
    }

    @Test
    fun ar06_xmpKeepsMarkupLiterally() {
        assertEquals("<b>not bold</b>", render("<xmp><b>not bold</b></xmp>"))
    }

    @Test
    fun ar06_nbspIndentedDivCodeKeepsOneLinePerDiv() {
        // Android Developers' Blog 4244/4251: code lines are <div>s indented with &nbsp;
        val html = "<div>void f() {</div><div>&nbsp;&nbsp;g();</div><div>}</div>"
        assertEquals("void f() {\n\u00a0\u00a0g();\n}", render(html))
    }

    @Test
    fun ar06_preWithDivChildrenDoesNotDoubleTheBreaks() {
        val html = "<pre><div>a</div><div>b</div></pre><p>after</p>"
        assertEquals("a\nb|after", render(html))
    }

    @Test
    fun ar06_preWithHighlightedSpansKeepsTextAndIndent() {
        val html = """<pre><span class="k">fun</span> <span class="n">main</span>() {
    println(1)
}</pre>"""
        assertEquals("fun main() {\n    println(1)\n}", render(html))
    }

    // ---------------------------------------------------------------------------
    // AR-07 — blockquotes
    // ---------------------------------------------------------------------------

    @Test
    fun ar07_quoteWithParagraphsHasNoExtraBlankLines() {
        // Was: "a⏎⏎b⏎⏎⏎" (three newlines after)
        assertEquals("a\n\nb", render("<blockquote><p>a</p><p>b</p></blockquote>"))
    }

    @Test
    fun ar07_quoteIsSeparatedFromSurroundingParagraphs() {
        assertEquals(
            "before\n⏎quoted⏎\nafter",
            structure("<p>before</p><blockquote><p>quoted</p></blockquote><p>after</p>"),
        )
    }

    @Test
    fun ar07_quoteIsIndentedOnEveryLineAndStaysItalic() {
        val text = firstText("<blockquote><p>quoted</p></blockquote>")
        val indent = text.paragraphStyles.single().item.textIndent!!
        assertEquals(true, indent.firstLine.value > 0f)
        assertEquals("first and wrapped lines share the same indent", indent.firstLine, indent.restLine)
        assertEquals(true, text.spanStyles.any { it.item.fontStyle == androidx.compose.ui.text.font.FontStyle.Italic })
    }

    @Test
    fun ar07_nestedQuotesAreIndentedDeeperThanTheirParent() {
        val html = "<blockquote>outer<blockquote>inner</blockquote></blockquote>"
        assertEquals("outer⏎inner", structure(html))
        val (outer, inner) = paragraphIndents(html)
        assertEquals(true, inner.first > outer.first)
    }

    @Test
    fun ar07_listInsideAQuoteIsIndentedPastTheQuote() {
        val quoted = paragraphIndents("<blockquote><ul><li>a</li></ul></blockquote>").single()
        val plain = paragraphIndents("<ul><li>a</li></ul>").single()
        assertEquals(true, quoted.first > plain.first)
    }

    @Test
    fun ar07_textAfterAQuoteIsNotIndented() {
        val segs = segments("<blockquote>q</blockquote>after")
        val text = (segs.single() as ContentSegment.Text).annotatedString
        val afterAt = text.text.indexOf("after")
        assertEquals(true, text.paragraphStyles.all { it.end <= afterAt })
    }

    // ---------------------------------------------------------------------------
    // Review of category A — consecutive block boundaries collapse
    // ---------------------------------------------------------------------------

    @Test
    fun review_runsOfEmptyParagraphsCollapseToOneGap() {
        // Was: 5 blank lines (each empty <p> added another "\n\n")
        assertEquals("a\n\nb", render("<p>a</p><p></p><p></p><p>b</p>"))
    }

    @Test
    fun review_runsOfEmptyPreCollapseToOneGap() {
        assertEquals("a\n\nb", render("<p>a</p><pre></pre><pre></pre><p>b</p>"))
    }

    @Test
    fun review_tableWithRowspanIsFlowedInsteadOfMisaligned() {
        val html = """<table><tr><td rowspan="2">a</td><td>b</td></tr><tr><td>c</td></tr></table>"""
        val segs = segments(html)
        assertEquals(true, segs.none { it is ContentSegment.Table })
        assertEquals("a\nb\nc", render(html))
    }

    @Test
    fun review_rowspanOfOneStillMakesAGrid() {
        val html = """<table><tr><td rowspan="1">a</td><td>b</td></tr></table>"""
        assertEquals(true, segments(html).single() is ContentSegment.Table)
    }

    @Test
    fun review_tableInsideAListItemDoesNotStrandTheMarker() {
        val html = "<ul><li><table><tr><td>a</td><td>b</td></tr></table></li></ul>"
        assertEquals(listOf("Table"), segments(html).map { it::class.simpleName })
    }

    @Test
    fun review_imageOnlyListItemDoesNotStrandTheMarker() {
        assertEquals("<Image>", render("""<ul><li><img src="https://e.com/a.png"></li></ul>"""))
    }

    @Test
    fun review_listItemWithTextBeforeAnImageKeepsItsMarker() {
        assertEquals("• look|<Image>", render("""<ul><li>look <img src="https://e.com/a.png"></li></ul>""").replace(" |", "|"))
    }
}
