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

    // ---------------------------------------------------------------------------
    // AR-09 — footnotes and in-page anchors
    // ---------------------------------------------------------------------------

    /** Dan Luu / Marc Brooker footnote shape. */
    private val footnoteArticle =
        """<p>claim<sup id="fnref1"><a rel="footnote" href="#fn1">1</a></sup>.</p>""" +
            """<ol><li id="fn1">the note <a href="#fnref1">&#8617;</a></li></ol>"""

    private fun links(s: AnnotatedString) = s.getStringAnnotations("URL", 0, s.length).map { it.item }

    @Test
    fun ar09_footnoteLinkAndItsBackLinkAreLinks() {
        val s = single(footnoteArticle)
        assertEquals(listOf("#fn1", "#fnref1"), links(s))
    }

    @Test
    fun ar09_anchorsMapToTheOffsetOfTheirElement() {
        val seg = texts(footnoteArticle).single()
        // (the list is a paragraph-style range, whose boundary is itself the line break: see AR-03)
        assertEquals("claim\u20091.\n1. the note \u21A9", seg.annotatedString.text)
        // <li id="fn1"> starts at its marker "1. "; <sup id="fnref1"> at the gap before the "1".
        assertEquals(seg.annotatedString.text.indexOf("1. the note"), seg.anchors["fn1"])
        assertEquals(seg.annotatedString.text.indexOf('\u2009'), seg.anchors["fnref1"])
    }

    @Test
    fun ar09_namedAnchorBeforeAHeading() {
        val seg = texts("""<p><a href="#sec">go</a></p><h2><a name="sec"></a>Section</h2><p>x</p>""").single()
        assertEquals(seg.annotatedString.text.indexOf("Section"), seg.anchors["sec"])
    }

    @Test
    fun ar09_linkToAMissingAnchorIsPlainText() {
        val s = single("""<p><a href="#nowhere">top</a> and <a href="#">up</a></p>""")
        assertEquals("top and up", s.text)
        assertTrue(links(s).isEmpty())
        assertTrue(s.getLinkAnnotations(0, s.length).isEmpty())
    }

    @Test
    fun ar09_anchorAfterTextAndBeforeAnImageSitsAtTheEndOfThatText() {
        val segs = segments("""<p><a href="#n">see</a></p><a id="n"></a><img src="https://example.com/i.png"><p>after</p>""")
        val first = segs.filterIsInstance<ContentSegment.Text>().first()
        assertEquals("see", first.annotatedString.text)
        assertEquals(3, first.anchors["n"])
    }

    @Test
    fun ar09_anchorBeforeALeadingImageMovesOnToTheNextText() {
        val segs = segments("""<a id="n"></a><img src="https://example.com/i.png"><p>after <a href="#n">x</a></p>""")
        val after = segs.filterIsInstance<ContentSegment.Text>().single()
        assertEquals(0, after.anchors["n"])
    }

    @Test
    fun ar09_anchorsAreOnlyRecordedWhenLinkedTo() {
        val seg = texts("""<p id="unused">a</p><p id="used">b</p><a href="#used">x</a>""").single()
        assertEquals(setOf("used"), seg.anchors.keys)
    }

    @Test
    fun ar09_externalLinksAreUntouched() {
        val s = single("""<p><a href="https://example.com/x#frag">x</a></p>""")
        assertEquals(listOf("https://example.com/x#frag"), links(s))
    }

    // ---------------------------------------------------------------------------
    // AR-10 — relative links are resolved against the article URL
    // ---------------------------------------------------------------------------

    private val articleUrl = "https://blog.example.com/2023/05/post/"

    private fun hrefs(html: String, baseUri: String = articleUrl) = links(single2(html, baseUri))

    private fun single2(html: String, baseUri: String): AnnotatedString = texts(html, baseUri).single().annotatedString

    @Test
    fun ar10_rootRelativeLinkGetsTheArticleOrigin() {
        // William Durand / Let's Encrypt shape. Was passed through as "/about".
        assertEquals(listOf("https://blog.example.com/about"), hrefs("""<p><a href="/about">a</a></p>"""))
    }

    @Test
    fun ar10_pathRelativeAndDotDotAndQueryLinks() {
        assertEquals(
            listOf(
                "https://blog.example.com/2023/05/post/next",
                "https://blog.example.com/2023/05/other",
                "https://blog.example.com/2023/05/post/?page=2",
            ),
            hrefs("""<p><a href="next">a</a> <a href="../other">b</a> <a href="?page=2">c</a></p>"""),
        )
    }

    @Test
    fun ar10_absoluteAndProtocolRelativeLinksWork() {
        assertEquals(
            listOf("https://other.example.org/x?a=1", "https://cdn.example.org/x"),
            hrefs("""<p><a href="https://other.example.org/x?a=1">a</a> <a href="//cdn.example.org/x">b</a></p>"""),
        )
        // Without a base, protocol-relative stays as written (the system decides).
        assertEquals(listOf("//cdn.example.org/x"), hrefs("""<p><a href="//cdn.example.org/x">b</a></p>""", baseUri = ""))
    }

    @Test
    fun ar10_withoutABaseRelativeLinksStayAsWritten() {
        assertEquals(listOf("/about"), hrefs("""<p><a href="/about">a</a></p>""", baseUri = ""))
    }

    @Test
    fun ar10_linksInATableCellAreResolvedToo() {
        val table = segments(
            """<table><tr><td><a href="/a">x</a></td><td>y</td></tr></table>""", articleUrl,
        ).filterIsInstance<ContentSegment.Table>().single()
        assertEquals(listOf("https://blog.example.com/a"), links(table.rows.single().first().text))
    }

    @Test
    fun ar10_unsafeSchemesAreNotLinks() {
        for (bad in listOf("javascript:alert(1)", " JaVaScRiPt:alert(1)", "java\tscript:alert(1)", "data:text/html,x", "vbscript:x")) {
            val s = single("""<p><a href="$bad">a</a></p>""")
            assertTrue("href $bad must not become a link: ${links(s)}", links(s).isEmpty())
        }
    }

    @Test
    fun ar10_badSourceUrlsDoNotCrash() {
        // Rust Blog 1437 shape: a typo'd scheme ("ttps:") is an unknown scheme, so plain text, not an exception.
        val s = single("""<p><a href="ttps://github.com/x">a</a></p>""")
        assertEquals("a", s.text)
        assertTrue(links(s).isEmpty())
    }

    // ---------------------------------------------------------------------------
    // AR-11 — mailto: and tel: links
    // ---------------------------------------------------------------------------

    @Test
    fun ar11_mailtoAndTelLinksStayLinksUntouchedByTheBaseUrl() {
        // Pins what Android already did, now that relative links are resolved (AR-10): a base must not touch them.
        val html = """<p><a href="mailto:support@example.org?subject=Hi%20there">mail</a> <a href="tel:+15551234567">call</a></p>"""
        assertEquals(
            listOf("mailto:support@example.org?subject=Hi%20there", "tel:+15551234567"),
            hrefs(html, "https://blog.example.com/p/"),
        )
        assertEquals(listOf("mailto:support@example.org?subject=Hi%20there", "tel:+15551234567"), hrefs(html, ""))
    }

    // ---------------------------------------------------------------------------
    // AR-14 — hidden content is dropped
    // ---------------------------------------------------------------------------

    @Test
    fun ar14_displayNoneSpanIsDropped() {
        // The doc's ✅-verified input: used to render "SECRET".
        assertEquals("a  b", text("""<p>a <span style="display:none">SECRET</span> b</p>"""))
    }

    @Test
    fun ar14_hiddenHeroImageIsNotAnImageSegment() {
        // Android Developers' Blog: an extra image above the real content.
        val segs = segments("""<img src="https://example.com/hero.png" style="display: none;" alt="hero"><div>Body</div>""")
        assertEquals(1, segs.size)
        assertTrue(segs.none { it is ContentSegment.Image })
        assertEquals("Body", (segs.single() as ContentSegment.Text).annotatedString.text)
    }

    @Test
    fun ar14_styleVariantsAreTolerated() {
        val hidden = listOf(
            "display:none", "display: none;", "DISPLAY : NONE", "display:none !important", "color:red; display:none; margin:0",
            "visibility:hidden", "Visibility: Hidden !IMPORTANT",
        )
        for (style in hidden) {
            assertEquals("style=\"$style\" must hide", "x", text("""<p>x</p><div style="$style">hidden</div>"""))
        }
    }

    @Test
    fun ar14_visibleStylesAreKept() {
        for (style in listOf("display:block", "display:inline-block", "color:red", "visibility:visible", "font-family: display, none")) {
            assertEquals("style=\"$style\" must stay", "shown", text("""<div style="$style">shown</div>"""))
        }
    }

    @Test
    fun ar14_hiddenAttributeAndAriaHiddenDropTheSubtree() {
        assertEquals("a", text("""<p>a</p><div hidden><p>one</p><div><b>two</b><img src="https://x.example/i.png"></div></div>"""))
        assertEquals("a", text("""<p>a</p><div hidden="hidden">gone</div>"""))
        assertEquals("a", text("""<p>a</p><span aria-hidden="true">&#128279;</span>"""))
        assertEquals("a", text("""<p>a</p><span ARIA-HIDDEN='TRUE'>x</span>"""))
    }

    @Test
    fun ar14_ariaHiddenFalseAndClassNamesAreNotHidden() {
        assertEquals("x", text("""<span aria-hidden="false">x</span>"""))
        assertEquals("x", text("""<p class="hidden" data-hidden="1" title="hidden">x</p>"""))
    }

    @Test
    fun ar14_hiddenElementsDoNotLeakAnchorsOrLinkTargets() {
        // A link to a hidden element has nowhere to go: plain text.
        val s = single("""<a href="#n">1</a><span id="n" style="display:none">x</span>""")
        assertEquals("1", s.text)
        assertTrue(links(s).isEmpty())
    }

    @Test
    fun ar14_hiddenContentInATableCellIsDropped() {
        val table = segments("""<table><tr><td>a<span style="display:none">SECRET</span></td><td>b</td></tr></table>""")
            .filterIsInstance<ContentSegment.Table>().single()
        assertEquals("a", table.rows.single().first().text.text)
    }

    // ---------------------------------------------------------------------------
    // Review of category B — link policy, anchors in cells and images
    // ---------------------------------------------------------------------------

    @Test
    fun review_onlyWebMailAndTelSchemesAreLinks() {
        // Same policy as the web client: anything else is plain text.
        for (bad in listOf(
            "file:///etc/passwd", "content://x/y", "intent://x#Intent;end", "android-app://com.x", "ftp://example.com/x",
            "sms:+1555", "javascript:alert(1)", "data:text/html,x", "market://details?id=x",
        )) {
            val s = single("""<p><a href="$bad">label</a></p>""")
            assertEquals("label", s.text)
            assertTrue("$bad must not be a link: ${links(s)}", links(s).isEmpty() && s.getLinkAnnotations(0, s.length).isEmpty())
        }
    }

    @Test
    fun review_allowedSchemesKeepWorkingInAnyCase() {
        assertEquals(
            listOf("HTTPS://example.com/x", "Mailto:a@b.org", "tel:+1555"),
            hrefs("""<p><a href="HTTPS://example.com/x">a</a> <a href=" Mailto:a@b.org ">b</a> <a href="tel:+1555">c</a></p>"""),
        )
    }

    @Test
    fun review_aPaddedFragmentIsStillAnAnchor() {
        // " #fn1": the anchor check used the trimmed value, the others the raw one.
        val seg = texts("""<p><a href=" #fn1 ">1</a></p><p id="fn1">note</p>""").single()
        assertEquals(listOf("#fn1"), links(seg.annotatedString))
        assertEquals(seg.annotatedString.text.indexOf("note"), seg.anchors["fn1"])
    }

    @Test
    fun review_aHostWithAPortIsNotAnAbsoluteLink() {
        // A browser reads "localhost:8080" as a scheme, so it is no link (as on the web client)...
        assertTrue(hrefs("""<p><a href="localhost:8080/x">a</a> <a href="posts:2024/x">b</a></p>""").isEmpty())
        // ...while a path that merely contains a colon later on is a relative link.
        assertEquals(listOf("https://blog.example.com/2023/05/post/a/b:c"), hrefs("""<p><a href="a/b:c">a</a></p>"""))
        assertEquals(listOf("https://blog.example.com/x:1"), hrefs("""<p><a href="/x:1">a</a></p>"""))
    }

    @Test
    fun review_anAnchorInsideATableCellPointsAtTheTextAboveTheTable() {
        val html = """<p>See <a href="#c">cell</a></p><table><tr><td id="c">x</td><td>y</td></tr></table><p>after</p>"""
        val segs = segments(html)
        val first = segs.first() as ContentSegment.Text
        assertEquals("See cell", first.annotatedString.text)
        assertEquals(first.annotatedString.text.length, first.anchors["c"])
        assertTrue(segs.any { it is ContentSegment.Table })
        assertEquals(listOf("#c"), links(first.annotatedString))
    }

    @Test
    fun review_anAnchorOnAnImageResolves() {
        val segs = segments("""<p>See <a href="#fig">figure</a></p><img id="fig" src="https://example.com/i.png"><p>after</p>""")
        val first = segs.first() as ContentSegment.Text
        assertEquals(first.annotatedString.text.length, first.anchors["fig"])
    }
}
