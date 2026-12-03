package eu.monniot.feed.ui.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Content-level regression tests for [htmlToContentSegments] (spec/ARTICLE_RENDERING_CASES.md,
 * category D: AR-21, AR-24, AR-28, AR-29, AR-32). Pure JVM: the converter only builds
 * [androidx.compose.ui.text.AnnotatedString]s.
 */
class ReaderContentTest {

    private fun segments(html: String, baseUri: String = ""): List<ContentSegment> =
        htmlToContentSegments(html, Color.Blue, baseUri)

    private fun render(html: String): String =
        segments(html).joinToString("|") { seg ->
            when (seg) {
                is ContentSegment.Text -> seg.annotatedString.text
                else -> "<${seg::class.simpleName}>"
            }
        }

    @Test
    fun ar21_aPlainTextBodyKeepsItsNewlines() {
        // Minko Gechev shape. The web converts these to <p>/<br> (shared plainTextBodyToHtml); Android
        // already renders the lines, and the HTML form of the same body must render identically.
        val text = "First line\nsecond line\n\nNew paragraph"
        assertEquals("First line\nsecond line\n\nNew paragraph", render(text))
        assertEquals(
            "First line\nsecond line\n\nNew paragraph",
            render(eu.monniot.feed.shared.util.plainTextBodyToHtml(text)),
        )
    }

    // ---------------------------------------------------------------------------
    // AR-28 — empty paragraphs and <br> runs
    // ---------------------------------------------------------------------------

    @Test
    fun ar28_brRunsBetweenParagraphsMakeOneGap() {
        // Was: a + six blank lines + b.
        assertEquals("a\n\nb", render("<p>a</p><br><br><br><br><p>b</p>"))
    }

    @Test
    fun ar28_brRunsInsideTextAreCappedAtAParagraphGap() {
        // À la fortune du mot shape.
        assertEquals("a\n\nb", render("a<br><br><br><br>b"))
        assertEquals("a\nb", render("a<br>b"))
        assertEquals("a\n\nb", render("a<br><br>b"))
        assertEquals("a\n\nb", render("a<br>\n<br>\n<br> <br>b"))
    }

    @Test
    fun ar28_emptyNbspAndBrParagraphsCollapse() {
        // Metadata / Android Developers' Blog shapes.
        assertEquals("a\n\nb", render("<p>a</p><p>&nbsp;</p><p><br></p><p></p><p> </p><p>b</p>"))
        assertEquals("a\n\nb", render("<p>a</p><p><br><br></p><p>&nbsp;&nbsp;</p><p>b</p>"))
    }

    @Test
    fun ar28_bloggerSpacerDivsCollapse() {
        assertEquals("a\n\nb", render("<div>a</div><div><br></div><div><br></div><div><br></div><div>b</div>"))
    }

    @Test
    fun ar28_leadingBreaksAndLeadingNbspParagraphsAreDropped() {
        assertEquals("a", render("<br><br><p>&nbsp;</p><p>a</p>"))
    }

    @Test
    fun ar28_aBreakAfterAnImageDoesNotLeaveABlankLine() {
        assertEquals("<Image>|a", render("""<img src="https://e.com/a.png"><br><br><p>a</p>"""))
    }

    @Test
    fun ar28_codeKeepsEveryLineBreak() {
        assertEquals("a\n\n\n\nb", render("<pre>a<br><br><br><br>b</pre>"))
        assertEquals("a\n\n\nb", render("<pre>a\n\n\nb</pre>"))
    }

    @Test
    fun ar28_aSpacerParagraphWithAnImageIsContent() {
        assertEquals("a|<Image>|b", render("""<p>a</p><p><img src="https://e.com/a.png"></p><p>b</p>"""))
    }

    // ---------------------------------------------------------------------------
    // AR-29 — heading and code sizes follow the body font-size preference
    // ---------------------------------------------------------------------------

    private fun firstText(html: String): AnnotatedString =
        segments(html).filterIsInstance<ContentSegment.Text>().first().annotatedString

    /** The font size of the span covering [word], as written in the span (null when it has none). */
    private fun sizeOf(html: String, word: String): TextUnit? {
        val text = firstText(html)
        val at = text.text.indexOf(word)
        return text.spanStyles.filter { it.start <= at && it.end >= at + word.length }
            .mapNotNull { it.item.fontSize.takeIf { size -> size.isSpecified } }.lastOrNull()
    }

    /** What an `em` span size resolves to for a body font size of [base] sp. */
    private fun resolved(size: TextUnit, base: Int): Float {
        assertEquals("a size must be relative (em), not a fixed sp", true, size.isEm)
        return size.value * base
    }

    @Test
    fun ar29_headingsAndCodeSizesAreRelativeToTheBodySize() {
        for ((html, word) in listOf(
            "<h1>Head</h1>" to "Head", "<h2>Head</h2>" to "Head", "<h3>Head</h3>" to "Head",
            "<pre>code here</pre>" to "code", "<p>a <code>code</code></p>" to "code",
            "<p>press <kbd>Ctrl</kbd></p>" to "Ctrl", "<p>out <samp>text</samp></p>" to "text",
        )) {
            val size = sizeOf(html, word)
            assertEquals("$html must carry a size", true, size != null)
            // The same span at two body sizes must scale with them (it would not with a fixed sp).
            assertEquals(html, resolved(size!!, 24) / resolved(size, 14), 24f / 14f, 0.001f)
        }
    }

    @Test
    fun ar29_aSectionHeadingIsLargerThanTheParagraphAtEveryBodySize() {
        val h2 = sizeOf("<h2>Head</h2>", "Head")!!
        val h3 = sizeOf("<h3>Head</h3>", "Head")!!
        val h1 = sizeOf("<h1>Head</h1>", "Head")!!
        for (base in listOf(14, 16, 18, 20, 22, 24)) {
            // Was: h2 = 18sp, so at a 22sp body the heading was *smaller* than the text under it.
            assertEquals("h2 at $base", true, resolved(h2, base) > base)
            assertEquals("h3 at $base", true, resolved(h3, base) > base)
            assertEquals("h2 > h3 at $base", true, resolved(h2, base) > resolved(h3, base))
            assertEquals("h1 > h2 at $base", true, resolved(h1, base) > resolved(h2, base))
        }
    }

    @Test
    fun ar29_codeIsMonospaceAndNotLargerThanTheBody() {
        val text = firstText("<p>a <code>code</code></p>")
        val at = text.text.indexOf("code")
        assertEquals(true, text.spanStyles.any { it.start <= at && it.end >= at + 4 && it.item.fontFamily != null })
        assertEquals(true, resolved(sizeOf("<p>a <code>code</code></p>", "code")!!, 18) <= 18f)
    }

    @Test
    fun ar29_codeInsidePreIsNotShrunkTwice() {
        // `<pre><code>`: the relative size must be applied once, spans compound in Compose.
        val text = firstText("<pre><code>val x = 1</code></pre>")
        val sizes = text.spanStyles.mapNotNull { it.item.fontSize.takeIf { s -> s.isSpecified } }
        assertEquals(1, sizes.size)
        assertEquals(true, text.spanStyles.any { it.item.fontFamily != null })
    }

    // ---------------------------------------------------------------------------
    // AR-32 — wide <pre> is its own scrollable code block
    // ---------------------------------------------------------------------------

    @Test
    fun ar32_aPreIsItsOwnCodeSegmentBetweenTheParagraphs() {
        val wide = "val x = " + "veryLongIdentifier + ".repeat(20) + "1"
        val texts = segments("<p>before</p><pre><code>$wide\nsecond</code></pre><p>after</p>").filterIsInstance<ContentSegment.Text>()
        assertEquals(listOf("before", "$wide\nsecond", "after"), texts.map { it.annotatedString.text })
        assertEquals(listOf(false, true, false), texts.map { it.code })
    }

    @Test
    fun ar32_theCodeSegmentEndsWithItsLastLine() {
        val code = segments("<pre>a\nb\n\n</pre>").single() as ContentSegment.Text
        assertEquals("a\nb", code.annotatedString.text)
        assertEquals(true, code.code)
    }

    @Test
    fun ar32_anEmptyPreDoesNotSplitTheTextAroundIt() {
        assertEquals("a\n\nb", render("<p>a</p><pre> </pre><p>b</p>"))
    }

    @Test
    fun ar32_inlineCodeStaysInTheText() {
        val segs = segments("<p>call <code>f(x)</code> now</p>")
        assertEquals(1, segs.size)
        assertEquals(false, (segs.single() as ContentSegment.Text).code)
    }

    @Test
    fun ar32_theHtmlToAnnotatedStringWrapperKeepsTheGapAroundCode() {
        assertEquals("a\n\ncode\n\nb", htmlToAnnotatedString("<p>a</p><pre>code</pre><p>b</p>", Color.Blue).text)
    }

    // ---------------------------------------------------------------------------
    // Review of category D
    // ---------------------------------------------------------------------------

    @Test
    fun review_aListItemStartingWithAPreKeepsItsNumber() {
        val texts = segments("<ol><li><pre>npm install</pre></li><li>Then run it</li></ol>")
            .filterIsInstance<ContentSegment.Text>()
        assertEquals(listOf("1.", "npm install", "2. Then run it"), texts.map { it.annotatedString.text.trim() })
        assertEquals(listOf(false, true, false), texts.map { it.code })
        val bullet = segments("<ul><li><pre>make</pre></li></ul>").filterIsInstance<ContentSegment.Text>()
        assertEquals(listOf("•", "make"), bullet.map { it.annotatedString.text.trim() })
    }

    @Test
    fun review_aTableCellKeepsAPreApartFromTheProseAroundIt() {
        val html = "<table><tr><td>Run:<pre>make</pre>then wait</td><td>x</td></tr><tr><td>a</td><td>b</td></tr></table>"
        val table = segments(html).single() as ContentSegment.Table
        assertEquals("Run:\n\nmake\n\nthen wait", table.rows[0][0].text.text)
    }

    @Test
    fun review_nbspIndentationAfterABreakIsKept() {
        // Deliberate indentation: the NBSPs sit in their own element or text node.
        assertEquals("first line\n\u00A0\u00A0\u00A0\u00A0indented", render("first line<br><span>&nbsp;&nbsp;&nbsp;&nbsp;</span>indented"))
        assertEquals("first line\n\u00A0\u00A0indented", render("first line<br>&nbsp;&nbsp;indented"))
        assertEquals("first line\n\u00A0\u00A0indented", render("first line<br>&nbsp;&nbsp;<b>indented</b>"))
    }

    @Test
    fun review_spacerParagraphsWithNbspAndBrStillCollapse() {
        assertEquals("a\n\nb", render("<p>a</p><p>&nbsp;<br></p><p>&nbsp;</p><p>b</p>"))
    }
}
