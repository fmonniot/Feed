package eu.monniot.feed.ui.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.TextUnitType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Inline formatting and link regression tests for [htmlToContentSegments]
 * (spec/ARTICLE_RENDERING_CASES.md category B: AR-08, AR-09, AR-10, AR-11, AR-14).
 * Inputs are the shapes found in the production database. Pure JVM, like
 * [ReaderBlockStructureTest]: the converter only builds [AnnotatedString]s.
 */
class ReaderInlineFormattingTest {

    private fun segments(html: String, baseUri: String = ""): List<ContentSegment> =
        htmlToContentSegments(html, Color.Blue, baseUri)

    private fun texts(html: String, baseUri: String = ""): List<ContentSegment.Text> =
        segments(html, baseUri).filterIsInstance<ContentSegment.Text>()

    private fun text(html: String, baseUri: String = ""): String =
        texts(html, baseUri).joinToString("\n") { it.annotatedString.text }

    /** The merged span style covering the first occurrence of [needle] in [s]. */
    private fun styleAt(s: AnnotatedString, needle: String): SpanStyle {
        val i = s.text.indexOf(needle)
        assertTrue("'$needle' not in '${s.text}'", i >= 0)
        val links = s.getLinkAnnotations(i, i + 1)
            .mapNotNull { (it.item as? LinkAnnotation.Url)?.styles?.style }
        val spans = s.spanStyles.filter { it.start <= i && i < it.end }.map { it.item }
        return (links + spans).fold(SpanStyle()) { acc, r -> acc.merge(r) }
    }

    /** The decoration of the link annotation alone covering [needle] (what Compose draws for the link). */
    private fun linkDecoration(s: AnnotatedString, needle: String): TextDecoration? {
        val i = s.text.indexOf(needle)
        return s.getLinkAnnotations(i, i + 1).firstNotNullOf { (it.item as? LinkAnnotation.Url)?.styles?.style }.textDecoration
    }

    private fun single(html: String): AnnotatedString = texts(html).single().annotatedString

    // ---------------------------------------------------------------------------
    // AR-08 — inline formatting
    // ---------------------------------------------------------------------------

    @Test
    fun ar08_deletedAndUnderlinedAndSubscriptTextCarrySpans() {
        // The doc's ✅-verified input: used to flatten to "a b c H2O" with no spans at all.
        val s = single("<p>a <del>b</del> <u>c</u> H<sub>2</sub>O</p>")
        assertEquals("a b c H2O", s.text)
        assertEquals(TextDecoration.LineThrough, styleAt(s, "b").textDecoration)
        assertEquals(TextDecoration.Underline, styleAt(s, "c").textDecoration)
        assertEquals(null, styleAt(s, "a").textDecoration)
        assertEquals(BaselineShift.Subscript, styleAt(s, "2").baselineShift)
    }

    @Test
    fun ar08_strikeAndSAreStrikeThroughToo() {
        // Metadata 836/839: "<strike>AI</strike>, sorry Gary" reads as nonsense without the strike.
        val s = single("<p><strike>AI</strike>, sorry Gary, <s>Neuro</s>symbolic</p>")
        assertEquals("AI, sorry Gary, Neurosymbolic", s.text)
        assertEquals(TextDecoration.LineThrough, styleAt(s, "AI").textDecoration)
        assertEquals(TextDecoration.LineThrough, styleAt(s, "Neuro").textDecoration)
        assertEquals(null, styleAt(s, "symbolic").textDecoration)
    }

    @Test
    fun ar08_superscriptIsRaisedAndRelativelySmaller() {
        val s = single("<p>E=mc<sup>2</sup></p>")
        val style = styleAt(s, "2")
        assertEquals(BaselineShift.Superscript, style.baselineShift)
        // em, not sp: follows the reader's font-size preference.
        assertTrue(style.fontSize.isSpecified)
        assertEquals(TextUnitType.Em, style.fontSize.type)
        assertTrue(style.fontSize.value < 1f)
    }

    @Test
    fun ar08_footnoteMarkerIsSeparatedFromTheWord() {
        // Dan Luu / Marc Brooker: the number used to be glued to the word ("text1.").
        val s = single("""<p>as claimed<sup id="fnref1"><a rel="footnote" href="#fn1">1</a></sup>.</p><ol><li id="fn1">note</li></ol>""")
        assertEquals("as claimed 1.", s.text.lines().first())
        assertEquals(BaselineShift.Superscript, styleAt(s, "1").baselineShift)
    }

    @Test
    fun ar08_plainSuperscriptHasNoGap() {
        // Exponents must stay attached to their base.
        assertEquals("10" + "2", single("<p>10<sup>2</sup></p>").text)
    }

    @Test
    fun ar08_smallAndMarkGetStyles() {
        val s = single("<p>a <small>fine</small> <mark>hit</mark></p>")
        val small = styleAt(s, "fine")
        assertEquals(TextUnitType.Em, small.fontSize.type)
        assertTrue(small.fontSize.value < 1f)
        assertNotNull(styleAt(s, "hit").background.takeIf { it != Color.Unspecified })
        assertEquals(Color.Unspecified, styleAt(s, "a").background)
    }

    @Test
    fun ar08_strikeInsideLinkKeepsBothDecorations() {
        val s = single("""<p><a href="https://example.com/x">see <del>old</del> new</a></p>""")
        val both = styleAt(s, "old").textDecoration!!
        assertTrue(both.contains(TextDecoration.LineThrough))
        assertTrue(both.contains(TextDecoration.Underline))
        assertEquals(TextDecoration.Underline, styleAt(s, "new").textDecoration)
    }

    @Test
    fun ar08_linkInsideStrikeStaysStruckThrough() {
        val s = single("""<p><del>was <a href="https://example.com/x">here</a></del></p>""")
        val d = linkDecoration(s, "here")!!
        assertTrue(d.contains(TextDecoration.LineThrough))
        assertTrue(d.contains(TextDecoration.Underline))
    }

    @Test
    fun ar08_citeIsItalicAndQuotesGetTypographicMarks() {
        val s = single("<p>He said <q>hi</q> in <cite>Dune</cite>.</p>")
        assertEquals("He said “hi” in Dune.", s.text)
        assertEquals(androidx.compose.ui.text.font.FontStyle.Italic, styleAt(s, "Dune").fontStyle)
    }

    @Test
    fun ar08_unknownInlineTagsStillFlowThrough() {
        assertEquals("a b", text("<p>a <abbr title=\"x\">b</abbr></p>"))
        assertFalse(texts("<p>a <abbr>b</abbr></p>").single().annotatedString.spanStyles.any { it.item.textDecoration != null })
    }
}
