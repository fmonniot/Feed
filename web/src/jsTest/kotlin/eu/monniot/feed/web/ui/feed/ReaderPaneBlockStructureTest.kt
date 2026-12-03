package eu.monniot.feed.web.ui.feed

import kotlinx.browser.document
import org.w3c.dom.HTMLElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Block-structure regression tests for [sanitizeHtml] (spec/ARTICLE_RENDERING_CASES.md,
 * category A: AR-01 … AR-07). Inputs are the shapes found in the production database.
 * Visual aspects (the `[data-reader-body]` rules in tokens.css) are verified manually.
 */
class ReaderPaneBlockStructureTest {

    /** Parses [sanitizeHtml]'s output into a detached element, like the reader does with `unsafe { }`. */
    private fun dom(html: String): HTMLElement {
        val el = document.createElement("div") as HTMLElement
        el.innerHTML = sanitizeHtml(html)
        return el
    }

    // -------------------------------------------------------------------------
    // AR-01 — block containers stay block elements
    // -------------------------------------------------------------------------

    @Test
    fun ar01_divsAreKeptAsBlocksWithoutAttributes() {
        val input = """<div class="x" style="color:red" onclick="a()">first</div><div>second</div>"""
        assertEquals("<div>first</div><div>second</div>", sanitizeHtml(input))
    }

    @Test
    fun ar01_blockBetweenInlineTextKeepsItsOwnElement() {
        assertEquals("intro text<div>block</div>tail", sanitizeHtml("intro text<div>block</div>tail"))
    }

    @Test
    fun ar01_adjacentDivsParseAsTwoBlockChildren() {
        val body = dom("<div>first</div><div>second</div>")
        assertEquals(2, body.children.length)
        assertEquals("first", body.children.item(0)?.textContent)
        assertEquals("second", body.children.item(1)?.textContent)
    }

    @Test
    fun ar01_bloggerDivsWithBrSpacers() {
        val input = "<div>para one</div><div><br/></div><div>para two</div>"
        assertEquals("<div>para one</div><div><br></div><div>para two</div>", sanitizeHtml(input))
    }

    @Test
    fun ar01_sectionLikeContainersAreKept() {
        val input = "<section>a</section><aside>b</aside><footer>c</footer><figure><figcaption>cap</figcaption></figure>"
        assertEquals(input, sanitizeHtml(input))
    }

    @Test
    fun ar01_containersInsidePreStillBecomeLines() {
        // Existing Blogger fix must keep working with divs now being allowed elements.
        val result = sanitizeHtml("<pre><div>val x = 1</div><div>val y = 2</div></pre>")
        assertEquals("<pre>val x = 1\nval y = 2\n</pre>", result)
        assertFalse(result.contains("<div"))
    }

    @Test
    fun ar01_preDepthResetsAfterThePreBlock() {
        val result = sanitizeHtml("<pre><div>code</div></pre><div>prose</div>")
        assertTrue(result.endsWith("<div>prose</div>"), "div after </pre> is a normal block: $result")
    }

    // -------------------------------------------------------------------------
    // AR-02 — headings h1 and h4–h6
    // -------------------------------------------------------------------------

    @Test
    fun ar02_allHeadingLevelsAreKept() {
        for (level in 1..6) {
            val input = "<h$level>Heading</h$level><p>Body</p>"
            assertEquals(input, sanitizeHtml(input), "h$level must survive")
        }
    }

    @Test
    fun ar02_headingAttributesAreStripped() {
        assertEquals("<h1>Title</h1>", sanitizeHtml("""<h1 id="x" class="y" onclick="z()">Title</h1>"""))
    }

    @Test
    fun ar02_headingsParseAsHeadingElements() {
        val body = dom("<h1>Talk title</h1><h4>Sub</h4>")
        assertEquals("H1", body.children.item(0)?.tagName)
        assertEquals("H4", body.children.item(1)?.tagName)
    }

    // -------------------------------------------------------------------------
    // AR-03 — lists
    // -------------------------------------------------------------------------

    @Test
    fun ar03_orderedListKeepsStartAndReversed() {
        assertEquals("<ol start=\"5\"><li>a</li></ol>", sanitizeHtml("""<ol start="5" class="x"><li>a</li></ol>"""))
        assertEquals("<ol reversed><li>a</li></ol>", sanitizeHtml("<ol reversed><li>a</li></ol>"))
        assertEquals("<ol type=\"a\"><li>a</li></ol>", sanitizeHtml("""<ol type="a"><li>a</li></ol>"""))
    }

    @Test
    fun ar03_listNumberingAttributesAreValidated() {
        assertEquals("<ol><li>a</li></ol>", sanitizeHtml("""<ol start="javascript:1" type="x"><li>a</li></ol>"""))
        assertEquals("<ol><li value=\"3\">a</li></ol>", sanitizeHtml("""<ol><li value="3" onclick="x()">a</li></ol>"""))
    }

    @Test
    fun ar03_nestedAndLooseListsKeepTheirStructure() {
        val input = "<ul><li>a<ul><li>b</li></ul></li><li><p>c</p></li></ul>"
        assertEquals(input, sanitizeHtml(input))
    }

    @Test
    fun ar03_browserNumbersOrderedListsFromStart() {
        val body = dom("""<ol start="5"><li>a</li><li>b</li></ol>""")
        val ol = body.firstElementChild as org.w3c.dom.HTMLOListElement
        assertEquals(5, ol.start)
        assertEquals(2, ol.children.length)
    }

    // -------------------------------------------------------------------------
    // AR-04 — tables
    // -------------------------------------------------------------------------

    @Test
    fun ar04_tableIsKeptAndWrappedInAScrollContainer() {
        val input = "<table><tr><th>go</th><th>c++</th></tr><tr><td>1</td><td>2</td></tr></table>"
        assertEquals(
            "<div data-table-scroll><table><tr><th>go</th><th>c++</th></tr><tr><td>1</td><td>2</td></tr></table></div>",
            sanitizeHtml(input),
        )
    }

    @Test
    fun ar04_tableStructureAndSpansSurvive() {
        val input = """<table border="1" width="100%" style="color:red"><caption>C</caption><thead><tr><th colspan="2" align="right" onclick="x()">h</th></tr></thead><tbody><tr><td rowspan="2">a</td><td>b</td></tr></tbody></table>"""
        val result = sanitizeHtml(input)
        assertTrue(result.contains("<caption>C</caption>"), result)
        assertTrue(result.contains("<th colspan=\"2\">h</th>"), result)
        assertTrue(result.contains("<td rowspan=\"2\">a</td>"), result)
        assertFalse(result.contains("border"), result)
        assertFalse(result.contains("onclick"), result)
        assertFalse(result.contains("style"), result)
    }

    @Test
    fun ar04_spanValuesAreValidated() {
        assertEquals("<td>x</td>", sanitizeHtml("""<td colspan="2;evil" rowspan="99999">x</td>""").replace("<div data-table-scroll>", ""))
    }

    @Test
    fun ar04_browserParsesCellsIntoRowsAndColumns() {
        val body = dom("<table><tr><th>go</th><th>c++</th></tr><tr><td>1</td><td>2</td></tr></table>")
        val table = body.querySelector("div[data-table-scroll] > table") as org.w3c.dom.HTMLTableElement
        assertEquals(2, table.rows.length)
        assertEquals(2, table.rows.item(1)!!.asDynamic().cells.length)
    }

    @Test
    fun ar04_tableTagsInsidePreAreFlattened() {
        assertEquals("<pre>a\t\n</pre>", sanitizeHtml("<pre><table><tr><td>a</td></tr></table></pre>"))
    }

    // -------------------------------------------------------------------------
    // AR-05 — hr, figcaption, dl, details, center/font, custom tags, noscript
    // -------------------------------------------------------------------------

    @Test
    fun ar05_hrIsKept() {
        assertEquals("<p>a</p><hr><p>b</p>", sanitizeHtml("<p>a</p><hr/><p>b</p>"))
        assertEquals("<hr>", sanitizeHtml("""<hr class="x" onclick="y()">"""))
    }

    @Test
    fun ar05_figureCaptionDefinitionListAndDetailsAreKept() {
        val input = "<figure><img src=\"https://e.com/a.png\" alt=\"\"><figcaption>Cap</figcaption></figure>" +
            "<dl><dt>Term</dt><dd>Def</dd></dl><details><summary>Click</summary>Hidden</details>"
        val result = sanitizeHtml(input)
        assertTrue(result.contains("<figcaption>Cap</figcaption>"), result)
        assertTrue(result.contains("<dl><dt>Term</dt><dd>Def</dd></dl>"), result)
        assertTrue(result.contains("<details><summary>Click</summary>Hidden</details>"), result)
    }

    @Test
    fun ar05_detailsKeepsOpenAttributeOnly() {
        assertEquals("<details open><summary>s</summary>b</details>", sanitizeHtml("""<details open class="x"><summary>s</summary>b</details>"""))
    }

    @Test
    fun ar05_centerBecomesACenteredBlockAndFontIsTransparent() {
        assertEquals(
            "<div style=\"text-align:center\">c f</div>after",
            sanitizeHtml("""<center>c <font color="red">f</font></center>after"""),
        )
    }

    @Test
    fun ar05_customTagsAndNoscriptKeepTheirText() {
        assertEquals("a b c", sanitizeHtml("""<read-more>a</read-more> <name content="IMG">b</name> <noscript>c</noscript>"""))
    }

    // -------------------------------------------------------------------------
    // AR-06 — code: <xmp>, nbsp-indented div code, <pre> with block children
    // -------------------------------------------------------------------------

    @Test
    fun ar06_xmpBecomesAnEscapedPre() {
        // ONGOING DEV 13335 shape: the code contains angle brackets that must stay literal.
        val result = sanitizeHtml("<p>before</p><xmp>if (a < b && c > d) {\n  x();\n}</xmp><p>after</p>")
        assertEquals("<p>before</p><pre>if (a &lt; b &amp;&amp; c &gt; d) {\n  x();\n}</pre><p>after</p>", result)
    }

    @Test
    fun ar06_xmpMarkupIsNotParsedAsElements() {
        val body = dom("<xmp><b>not bold</b><script>alert(1)</script></xmp>")
        val pre = body.firstElementChild!!
        assertEquals("PRE", pre.tagName)
        assertEquals("<b>not bold</b><script>alert(1)</script>", pre.textContent)
        assertEquals(0, pre.children.length)
    }

    @Test
    fun ar06_unterminatedAndUppercaseXmpAreHandled() {
        assertEquals("<pre>a &lt; b</pre>", sanitizeHtml("<XMP class=\"c\">a < b"))
        assertEquals("<pre>x</pre><p>y</p>", sanitizeHtml("<xmp>x</XMP><p>y</p>"))
    }

    @Test
    fun ar06_nbspIndentedDivCodeKeepsItsLinesAndIndent() {
        val input = "<div>void f() {</div><div>&nbsp;&nbsp;g();</div><div>}</div>"
        assertEquals(input, sanitizeHtml(input))
    }

    @Test
    fun ar06_preWithHighlightSpansKeepsTextAndWhitespace() {
        val result = sanitizeHtml("<pre><span class=\"k\">fun</span> main() {\n    x()\n}</pre>")
        assertEquals("<pre>fun main() {\n    x()\n}</pre>", result)
    }

    // -------------------------------------------------------------------------
    // AR-07 — blockquotes
    // -------------------------------------------------------------------------

    @Test
    fun ar07_blockquoteWithParagraphsIsKept() {
        val input = "<blockquote><p>a</p><p>b</p></blockquote>"
        assertEquals(input, sanitizeHtml(input))
    }

    @Test
    fun ar07_nestedBlockquotesKeepTheirNesting() {
        val body = dom("<blockquote><p>outer</p><blockquote><p>inner</p></blockquote></blockquote>")
        val outer = body.querySelector("blockquote")!!
        assertEquals(1, outer.querySelectorAll("blockquote > blockquote").length)
        assertEquals("inner", outer.querySelector("blockquote blockquote p")?.textContent)
    }

    @Test
    fun ar07_blockquoteAttributesAreStripped() {
        assertEquals(
            "<blockquote><p>q</p></blockquote>",
            sanitizeHtml("""<blockquote class="twitter-tweet" data-lang="en" style="x"><p>q</p></blockquote>"""),
        )
    }

    // -------------------------------------------------------------------------
    // Review of category A
    // -------------------------------------------------------------------------

    @Test
    fun review_xmpAfterALengthChangingLowercaseCharacter() {
        // "İ".lowercase() is two chars, which used to shift every later index.
        assertEquals("İstanbul <pre>code</pre>", sanitizeHtml("İstanbul <xmp>code</xmp>"))
    }

    @Test
    fun review_scriptStrippingAfterALengthChangingLowercaseCharacter() {
        assertEquals("İstanbul <p>ok</p>", sanitizeHtml("İstanbul <script>alert(1)</script><p>ok</p>"))
    }

    @Test
    fun review_cellsOfATableInsidePreAreSeparated() {
        assertEquals(
            "<pre>a\tb\t\nc\td\t\n</pre>",
            sanitizeHtml("<pre><table><tr><td>a</td><td>b</td></tr><tr><td>c</td><th>d</th></tr></table></pre>"),
        )
    }
}
