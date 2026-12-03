package eu.monniot.feed.ui.reader

import androidx.compose.ui.graphics.Color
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
}
