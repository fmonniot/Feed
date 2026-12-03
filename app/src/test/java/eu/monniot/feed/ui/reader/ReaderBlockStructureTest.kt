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
}
