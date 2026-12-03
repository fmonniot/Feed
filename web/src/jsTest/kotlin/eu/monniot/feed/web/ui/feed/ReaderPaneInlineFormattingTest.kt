package eu.monniot.feed.web.ui.feed

import kotlinx.browser.document
import kotlinx.browser.window
import org.w3c.dom.HTMLElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Inline formatting and link regression tests for [sanitizeHtml] (spec/ARTICLE_RENDERING_CASES.md,
 * category B: AR-08, AR-09, AR-10, AR-11, AR-14). Inputs are the shapes found in the production
 * database. Visual aspects (the `[data-reader-body]` rules in tokens.css) are verified manually.
 */
class ReaderPaneInlineFormattingTest {

    /** Parses [sanitizeHtml]'s output into a detached element, like the reader does with `unsafe { }`. */
    private fun dom(html: String): HTMLElement {
        val el = document.createElement("div") as HTMLElement
        el.innerHTML = sanitizeHtml(html)
        return el
    }

    // -------------------------------------------------------------------------
    // AR-08 — inline formatting is kept
    // -------------------------------------------------------------------------

    @Test
    fun ar08_formattingTagsAreKeptWithoutAttributes() {
        // The doc's prod shape (Metadata 836: struck-through "AI"), plus every other tag of the allowlist.
        val tags = listOf("b", "i", "u", "del", "strike", "s", "sup", "sub", "small", "mark", "cite", "q")
        for (tag in tags) {
            val input = """<p>a <$tag class="x" style="color:red" onclick="a()">b</$tag> c</p>"""
            assertEquals("<p>a <$tag>b</$tag> c</p>", sanitizeHtml(input), "<$tag> must survive without attributes")
        }
    }

    @Test
    fun ar08_strikeStaysAnElementSoItRendersStruckThrough() {
        val el = dom("<p><strike>AI</strike>, sorry Gary, Neurosymbolic AI</p>")
        assertEquals("AI", el.querySelector("strike")?.textContent)
    }

    @Test
    fun ar08_abbrKeepsOnlyAValidatedTitle() {
        assertEquals("<abbr title=\"World Health Organization\">WHO</abbr>",
            sanitizeHtml("""<abbr title="World Health Organization" onclick="x()">WHO</abbr>"""))
        // A quote in the title cannot break out of the attribute.
        val result = sanitizeHtml("""<abbr title='a" onmouseover="alert(1)'>x</abbr>""")
        assertFalse(result.contains("onmouseover=\"alert"), "attribute injection: $result")
        assertEquals("<abbr>x</abbr>", sanitizeHtml("<abbr>x</abbr>"))
    }

    @Test
    fun ar08_footnoteMarkerShape() {
        val input = """<p>as claimed<sup id="fnref1"><a rel="footnote" href="/p#fn1">1</a></sup>.</p>"""
        val el = dom(input)
        assertEquals("1", el.querySelector("sup > a")?.textContent)
    }

    @Test
    fun ar08_unknownInlineTagsAreStillStripped() {
        assertEquals("<p>a b</p>", sanitizeHtml("<p>a <blink>b</blink></p>"))
    }

    // -------------------------------------------------------------------------
    // AR-09 — footnotes and in-page anchors
    // -------------------------------------------------------------------------

    /** Dan Luu / Marc Brooker footnote shape: a numbered reference, and the note with a back link. */
    private val footnoteArticle =
        """<p>claim<sup id="fnref1"><a rel="footnote" href="#fn1">1</a></sup>.</p>""" +
            """<ol><li id="fn1">the note <a href="#fnref1">&#8617;</a></li></ol>"""

    @Test
    fun ar09_footnoteLinkIsInPageAndKeepsItsTarget() {
        val result = sanitizeHtml(footnoteArticle)
        // Was: <a href="#fn1" rel=… target="_blank"> and every id stripped.
        assertTrue(result.contains("""<a href="#${ANCHOR_ID_PREFIX}fn1">1</a>"""), result)
        assertTrue(result.contains("""<li id="${ANCHOR_ID_PREFIX}fn1">"""), result)
        assertFalse(result.contains("_blank"), "in-page links must not open a new tab: $result")
    }

    @Test
    fun ar09_backLinkTargetsTheReferenceMarker() {
        val result = sanitizeHtml(footnoteArticle)
        assertTrue(result.contains("""<sup id="${ANCHOR_ID_PREFIX}fnref1">"""), result)
        assertTrue(result.contains("""href="#${ANCHOR_ID_PREFIX}fnref1""""), result)
    }

    @Test
    fun ar09_everyInPageLinkResolvesToAnElementInTheDom() {
        val body = dom(footnoteArticle)
        val links = body.querySelectorAll("a[href^='#']")
        assertTrue(links.length > 0)
        for (i in 0 until links.length) {
            val id = (links.item(i) as org.w3c.dom.Element).getAttribute("href")!!.removePrefix("#")
            assertTrue(body.querySelector("[id=\"$id\"]") != null, "no element with id $id")
        }
    }

    @Test
    fun ar09_namedAnchorsBecomeTargets() {
        // Juho Snellman style: <a name="x"></a> then a link to it.
        val result = sanitizeHtml("""<p><a href="#sec">go</a></p><h2><a name="sec"></a>Section</h2>""")
        assertTrue(result.contains("""<a id="${ANCHOR_ID_PREFIX}sec"></a>"""), result)
        assertTrue(result.contains("""href="#${ANCHOR_ID_PREFIX}sec""""), result)
    }

    @Test
    fun ar09_targetOnAnElementOfADroppedTagLeavesAMarker() {
        val result = sanitizeHtml("""<a href="#n1">1</a> <span id="n1">note</span>""")
        assertTrue(result.contains("""<a id="${ANCHOR_ID_PREFIX}n1"></a>note"""), result)
    }

    @Test
    fun ar09_linkWithoutATargetIsPlainText() {
        // Was a link to <app origin>/#missing in a new tab.
        assertEquals("<p><a>top</a></p>", sanitizeHtml("""<p><a href="#missing">top</a></p>"""))
        assertEquals("<p><a>top</a></p>", sanitizeHtml("""<p><a href="#">top</a></p>"""))
    }

    @Test
    fun ar09_idsNobodyLinksToAreDropped() {
        assertEquals("<p>a</p>", sanitizeHtml("""<p id="reader-body" class="x">a</p>"""))
    }

    @Test
    fun ar09_articleIdsCannotShadowTheAppsOwnIds() {
        // The prefix keeps `id="reader-body"` from an article away from the reader's own element.
        val result = sanitizeHtml("""<a href="#reader-open-btn">x</a><p id="reader-open-btn">y</p>""")
        assertFalse(result.contains("""id="reader-open-btn""""), result)
        assertTrue(result.contains("""id="${ANCHOR_ID_PREFIX}reader-open-btn""""), result)
    }

    @Test
    fun ar09_idsWithUnsafeCharactersAreNeverEmitted() {
        val result = sanitizeHtml("""<a href="#a b">x</a><p id="a b">y</p><a href="#q&quot;">z</a>""")
        assertFalse(result.contains("id=\"" + ANCHOR_ID_PREFIX + "a b"), result)
    }

    @Test
    fun ar09_clickOnAFootnoteLinkScrollsTheReaderWithoutNavigating() {
        val scroller = document.createElement("div") as HTMLElement
        scroller.setAttribute("style", "height:100px;overflow-y:auto;position:fixed;top:0;left:0;width:300px")
        val body = document.createElement("div") as HTMLElement
        body.innerHTML = sanitizeHtml(
            """<p><a href="#fn1">1</a></p><div id="spacer"></div><ol><li id="fn1">note</li></ol>""",
        )
        // The sanitizer drops `style`, so the spacer is sized after the fact.
        (body.querySelector("div") as HTMLElement).style.height = "2000px"
        scroller.appendChild(body)
        document.body!!.appendChild(scroller)
        try {
            wireReaderBodyAnchors(body)
            val hashBefore = window.location.hash
            val link = body.querySelector("a")!!
            val event = org.w3c.dom.events.MouseEvent("click", org.w3c.dom.events.MouseEventInit(bubbles = true, cancelable = true))
            link.dispatchEvent(event)
            assertTrue(event.defaultPrevented, "navigation must be cancelled")
            assertEquals(hashBefore, window.location.hash, "the router's hash must not change")
            assertTrue(scroller.scrollTop > 500, "reader must have scrolled to the note, scrollTop=${scroller.scrollTop}")
        } finally {
            document.body!!.removeChild(scroller)
        }
    }

    // -------------------------------------------------------------------------
    // AR-10 — relative links are resolved against the article URL
    // -------------------------------------------------------------------------

    private val articleUrl = "https://blog.example.com/2023/05/post/"

    private fun hrefOf(html: String, base: String? = articleUrl): String? {
        val el = document.createElement("div") as HTMLElement
        el.innerHTML = sanitizeHtml(html, base)
        return el.querySelector("a")?.getAttribute("href")
    }

    @Test
    fun ar10_rootRelativeLinkGetsTheArticleOrigin() {
        // William Durand / Let's Encrypt shape: href="/path". Was resolved against the app's origin.
        assertEquals("https://blog.example.com/about", hrefOf("""<a href="/about">a</a>"""))
    }

    @Test
    fun ar10_pathRelativeAndDotDotLinksResolveAgainstTheArticlePath() {
        assertEquals("https://blog.example.com/2023/05/post/next", hrefOf("""<a href="next">a</a>"""))
        assertEquals("https://blog.example.com/2023/05/other", hrefOf("""<a href="../other">a</a>"""))
        assertEquals("https://blog.example.com/2023/05/post/?page=2", hrefOf("""<a href="?page=2">a</a>"""))
    }

    @Test
    fun ar10_absoluteAndProtocolRelativeLinksAreUntouched() {
        assertEquals("https://other.example.org/x?a=1", hrefOf("""<a href="https://other.example.org/x?a=1">a</a>"""))
        assertEquals("//cdn.example.org/x", hrefOf("""<a href="//cdn.example.org/x">a</a>"""))
    }

    @Test
    fun ar10_withoutABaseRelativeLinksStayAsTheyAre() {
        assertEquals("/about", hrefOf("""<a href="/about">a</a>""", base = null))
        assertEquals("/about", hrefOf("""<a href="/about">a</a>""", base = ""))
        assertEquals("/about", hrefOf("""<a href="/about">a</a>""", base = "not a url"))
    }

    @Test
    fun ar10_aBaseThatIsNotWebDoesNotTurnLinksIntoOtherSchemes() {
        assertEquals("/about", hrefOf("""<a href="/about">a</a>""", base = "ftp://example.com/x/"))
    }

    @Test
    fun ar10_unsafeSchemesAreStillStrippedWithABase() {
        for (bad in listOf("javascript:alert(1)", " JaVaScRiPt:alert(1)", "java\tscript:alert(1)", "data:text/html,x", "vbscript:x")) {
            assertEquals(null, hrefOf("""<a href="$bad">a</a>"""), "href $bad must be dropped")
        }
    }

    @Test
    fun ar10_inPageLinksAreNotResolved() {
        // `#fn1` must stay an in-reader scroll, not become https://blog.example.com/…/post/#fn1 in a new tab.
        val result = sanitizeHtml("""<a href="#fn1">1</a><p id="fn1">n</p>""", articleUrl)
        assertTrue(result.contains("""href="#${ANCHOR_ID_PREFIX}fn1""""), result)
        assertFalse(result.contains("blog.example.com"), result)
    }

    @Test
    fun ar10_resolvedUrlsAreEscapedInTheAttribute() {
        val result = sanitizeHtml("""<a href='/x"onmouseover="alert(1)'>a</a>""", articleUrl)
        assertFalse(result.contains("onmouseover=\"alert"), result)
    }

    @Test
    fun ar10_theReaderResolvesLinksAgainstTheArticleUrl() {
        val article = eu.monniot.feed.shared.ArticleItem(
            id = "a", title = "T", description = """<p><a href="/about">about</a></p>""", pubDate = "1h",
            source = "Feed", url = "https://blog.example.com/2023/post/", feedTitle = "F", feedId = 1,
            feedHue = 0, isRead = false, minutesToRead = 1, excerpt = "e",
        )
        val host = document.createElement("div") as HTMLElement
        eu.monniot.feed.web.ui.dom.render(host) { renderArticleView(article, fontSize = 18) }
        val link = host.querySelector("[data-reader-body] a")
        assertEquals("https://blog.example.com/about", link?.getAttribute("href"))
    }

    // -------------------------------------------------------------------------
    // AR-11 — mailto: and tel: links
    // -------------------------------------------------------------------------

    @Test
    fun ar11_mailtoLinkKeepsItsHref() {
        // Let's Encrypt / The Third Bit shape. Was: the href was dropped and the address became plain text.
        val result = sanitizeHtml("""<p>Mail <a href="mailto:support@example.org?subject=Hi%20there">us</a>.</p>""")
        assertEquals(
            """<p>Mail <a href="mailto:support@example.org?subject=Hi%20there" rel="noopener noreferrer">us</a>.</p>""",
            result,
        )
    }

    @Test
    fun ar11_telLinkKeepsItsHref() {
        assertEquals(
            """<a href="tel:+15551234567" rel="noopener noreferrer">call</a>""",
            sanitizeHtml("""<a href="tel:+15551234567">call</a>"""),
        )
    }

    @Test
    fun ar11_mailAndTelAreCaseInsensitiveAndNotOpenedInANewTab() {
        val result = sanitizeHtml("""<a href=" MAILTO:a@b.org">x</a>""")
        assertTrue(result.contains("""href="MAILTO:a@b.org""""), result)
        assertFalse(result.contains("target"), "mail links must not open a blank tab: $result")
    }

    @Test
    fun ar11_emptyMailtoAndTelAreDropped() {
        assertEquals("<a>x</a>", sanitizeHtml("""<a href="mailto:">x</a>"""))
        assertEquals("<a>x</a>", sanitizeHtml("""<a href="tel:">x</a>"""))
    }

    @Test
    fun ar11_mailtoAttributeCannotBreakOut() {
        val result = sanitizeHtml("""<a href='mailto:a@b.org" onclick="alert(1)'>x</a>""")
        assertFalse(result.contains("onclick=\"alert"), result)
    }

    @Test
    fun ar11_otherSchemesAreStillRejected() {
        for (bad in listOf("javascript:alert(1)", "data:text/html,x", "vbscript:x", "ftp://example.com/x", "file:///etc/passwd", "sms:+1555", "mailto-evil:x")) {
            assertEquals("<a>x</a>", sanitizeHtml("""<a href="$bad">x</a>"""), "$bad must be dropped")
        }
    }

    @Test
    fun ar11_mailtoIsNotResolvedAgainstTheArticleUrl() {
        assertEquals(
            """<a href="mailto:a@b.org" rel="noopener noreferrer">x</a>""",
            sanitizeHtml("""<a href="mailto:a@b.org">x</a>""", "https://blog.example.com/p/"),
        )
    }

    // -------------------------------------------------------------------------
    // AR-14 — hidden content is dropped
    // -------------------------------------------------------------------------

    @Test
    fun ar14_displayNoneSpanIsDropped() {
        // The doc's ✅ input; used to render "SECRET".
        assertEquals("<p>a  b</p>", sanitizeHtml("""<p>a <span style="display:none">SECRET</span> b</p>"""))
    }

    @Test
    fun ar14_hiddenHeroImageIsDropped() {
        // Android Developers' Blog: 54 articles start with a hidden hero image.
        val result = sanitizeHtml("""<img src="https://example.com/hero.png" style="display: none;" alt="hero"><p>Body</p>""")
        assertEquals("<p>Body</p>", result)
    }

    @Test
    fun ar14_styleVariantsAreTolerated() {
        val hidden = listOf(
            "display:none", "display: none;", "DISPLAY : NONE", "display:none !important", "color:red; display:none; margin:0",
            "visibility:hidden", "Visibility: Hidden !IMPORTANT",
        )
        for (style in hidden) {
            assertEquals("<p>x</p>", sanitizeHtml("""<p>x</p><div style="$style">hidden</div>"""), "style=\"$style\" must hide")
        }
    }

    @Test
    fun ar14_visibleStylesAreKept() {
        for (style in listOf("display:block", "display:inline-block", "color:red", "visibility:visible", "font-family: display, none")) {
            assertEquals("<div>shown</div>", sanitizeHtml("""<div style="$style">shown</div>"""), "style=\"$style\" must stay")
        }
    }

    @Test
    fun ar14_hiddenAttributeAndAriaHiddenDropTheSubtree() {
        assertEquals("<p>a</p>", sanitizeHtml("""<p>a</p><div hidden><p>one</p><div><b>two</b></div></div>"""))
        assertEquals("<p>a</p>", sanitizeHtml("""<p>a</p><div hidden="hidden">gone</div>"""))
        assertEquals("<p>a</p>", sanitizeHtml("""<p>a</p><span aria-hidden="true">&#128279;</span>"""))
        assertEquals("<p>a</p>", sanitizeHtml("""<p>a</p><span ARIA-HIDDEN='TRUE'>x</span>"""))
    }

    @Test
    fun ar14_ariaHiddenFalseAndClassNamesAreNotHidden() {
        assertEquals("<b>x</b>", sanitizeHtml("""<b aria-hidden="false">x</b>"""))
        // `class="hidden"` is a CSS hook we cannot apply: the content stays.
        assertEquals("<p>x</p>", sanitizeHtml("""<p class="hidden" data-hidden="1" title="hidden">x</p>"""))
    }

    @Test
    fun ar14_nestedSameTagsAreDroppedAsAWhole() {
        val result = sanitizeHtml("""<div>a<div hidden>x<div>y</div>z</div>b</div>""")
        assertEquals("<div>ab</div>", result)
    }

    @Test
    fun ar14_theWholeSubtreeGoesIncludingLinksAndImages() {
        val result = sanitizeHtml("""<div style="display:none"><a href="https://x.example/">l</a><img src="https://x.example/i.png"></div><p>k</p>""")
        assertEquals("<p>k</p>", result)
    }

    @Test
    fun ar14_anUnclosedHiddenElementStopsAtItsParent() {
        // Optional end tags: `<p hidden>` without `</p>` must not swallow the rest of the article.
        val result = sanitizeHtml("""<div><p hidden>gone<ul><li>x</li></ul></div><p>after</p>""")
        assertTrue(result.endsWith("<p>after</p>"), result)
        assertFalse(result.contains("gone"), result)
    }

    @Test
    fun ar14_hiddenVoidElementsDropOnlyThemselves() {
        assertEquals("a<br>b", sanitizeHtml("""a<br>b<hr hidden>"""))
        assertEquals("<p>a</p><p>b</p>", sanitizeHtml("""<p>a</p><br style="display:none"><p>b</p>"""))
    }

    @Test
    fun ar14_hiddenFootnoteTargetsDoNotCountAsTargets() {
        // A link to a hidden element has nowhere to go: plain text.
        assertEquals("<a>1</a>", sanitizeHtml("""<a href="#n">1</a><span id="n" style="display:none">x</span>"""))
    }

    // -------------------------------------------------------------------------
    // Review of category B — hidden elements with omissible end tags, comments
    // -------------------------------------------------------------------------

    @Test
    fun review_hiddenParagraphWithoutEndTagStopsAtTheNextParagraph() {
        // Was: `sameTag` counted the next <p> as nested and the rest of the article went with it.
        assertEquals("<div><p>b</div><p>rest</p>", sanitizeHtml("""<div><p hidden>a<p>b</div><p>rest</p>"""))
    }

    @Test
    fun review_hiddenListItemWithoutEndTagStopsAtTheNextItem() {
        val result = sanitizeHtml("""<ul><li hidden>x<li>y</ul><p>The whole article</p>""")
        assertEquals("<ul><li>y</ul><p>The whole article</p>", result)
    }

    @Test
    fun review_hiddenItemKeepsItsNestedListsAndStopsAtItsOwnEndTag() {
        val result = sanitizeHtml("""<ul><li hidden>x<ul><li>nested</li></ul></li><li>y</li></ul>""")
        assertEquals("<ul><li>y</li></ul>", result)
    }

    @Test
    fun review_hiddenTableCellsAndDefinitionsEndAtTheirSiblings() {
        assertEquals(
            "<div data-table-scroll><table><tr><td>b</tr></table></div>",
            sanitizeHtml("""<table><tr><td hidden>a<td>b</tr></table>"""),
        )
        assertEquals("<dl><dd>two</dl>", sanitizeHtml("""<dl><dt hidden>one<dd>two</dl>"""))
    }

    @Test
    fun review_aHiddenOpenSpanCannotDeleteTheRestOfTheArticle() {
        // Nothing closes the span at all: only the text up to the next tag goes.
        assertEquals("<p>a</p><p>kept</p>", sanitizeHtml("""<p>a</p><span style="display:none">secret<p>kept</p>"""))
        assertEquals("<p>kept</p>", sanitizeHtml("""<span hidden>secret"""  + """<p>kept</p>"""))
    }

    @Test
    fun review_tagsInsideCommentsAreNotElements() {
        // Outlook conditional comment: the hidden span inside never closes.
        val result = sanitizeHtml("""<!--[if mso]><span style="display:none">x<![endif]--><p>Real content</p>""")
        assertEquals("<p>Real content</p>", result)
    }

    @Test
    fun review_commentsAreRemovedAndAnUnterminatedOneRunsToTheEnd() {
        assertEquals("<p>a</p><p>b</p>", sanitizeHtml("<p>a</p><!-- more --><p>b</p>"))
        assertEquals("<p>a</p>", sanitizeHtml("<p>a</p><!-- never closed <p>b</p>"))
    }

    @Test
    fun review_aDataHrefAttributeIsNotTheLinksHref() {
        // `<a data-href="#fn1" href="/real">` was read as an in-page link.
        val result = sanitizeHtml("""<a data-href="#fn1" href="/real">x</a><p id="fn1">n</p>""")
        assertEquals("""<a href="/real" rel="noopener noreferrer" target="_blank">x</a><p>n</p>""", result)
        // And the other way round: only data-href, no href at all.
        assertEquals("<a>x</a>", sanitizeHtml("""<a data-href="https://example.com/">x</a>"""))
    }

    @Test
    fun review_tableAndCenterTargetsKeepTheirId() {
        val table = sanitizeHtml("""<a href="#t1">see</a><table id="t1"><tr><td>a</td></tr></table>""")
        assertTrue(table.contains("""<table id="${ANCHOR_ID_PREFIX}t1">"""), table)
        val center = sanitizeHtml("""<a href="#c1">see</a><center id="c1">mid</center>""")
        assertTrue(center.contains("""id="${ANCHOR_ID_PREFIX}c1""""), center)
    }

    @Test
    fun review_everyLiveInPageLinkHasATargetEvenInsidePre() {
        val html = """<a href="#t1">1</a><a href="#d1">2</a><a href="#c1">3</a>""" +
            """<table id="t1"><tr><td>a</td></tr></table><pre><div id="d1">x</div></pre><center id="c1">m</center>"""
        val body = dom(html)
        val links = body.querySelectorAll("a[href^='#']")
        assertEquals(3, links.length)
        for (i in 0 until links.length) {
            val id = (links.item(i) as org.w3c.dom.Element).getAttribute("href")!!.removePrefix("#")
            assertTrue(body.querySelector("[id=\"$id\"]") != null, "no element with id $id")
        }
    }

    /** A scrolling reader pane with a footnote link at the top and its note far below. */
    private fun withFootnoteReader(block: (scroller: HTMLElement, link: org.w3c.dom.Element) -> Unit) {
        val scroller = document.createElement("div") as HTMLElement
        scroller.setAttribute("style", "height:100px;overflow-y:auto;position:fixed;top:0;left:0;width:300px")
        val body = document.createElement("div") as HTMLElement
        body.innerHTML = sanitizeHtml("""<p><a href="#fn1">1</a></p><div></div><ol><li id="fn1">note</li></ol>""")
        (body.querySelector("div") as HTMLElement).style.height = "2000px"
        scroller.appendChild(body)
        document.body!!.appendChild(scroller)
        try {
            wireReaderBodyAnchors(body)
            block(scroller, body.querySelector("a")!!)
        } finally {
            document.body!!.removeChild(scroller)
        }
    }

    @Test
    fun review_modifiedClicksAreCancelledAndDoNotNavigate() {
        withFootnoteReader { scroller, link ->
            val hashBefore = window.location.hash
            val event = org.w3c.dom.events.MouseEvent(
                "click", org.w3c.dom.events.MouseEventInit(ctrlKey = true, bubbles = true, cancelable = true),
            )
            link.dispatchEvent(event)
            assertTrue(event.defaultPrevented, "ctrl-click must not open a new tab at the app URL")
            assertEquals(hashBefore, window.location.hash)
            assertEquals(0.0, scroller.scrollTop, "a modified click does not scroll")
        }
    }

    @Test
    fun review_middleClickIsCancelled() {
        withFootnoteReader { _, link ->
            val event = org.w3c.dom.events.MouseEvent(
                "auxclick", org.w3c.dom.events.MouseEventInit(button = 1, bubbles = true, cancelable = true),
            )
            link.dispatchEvent(event)
            assertTrue(event.defaultPrevented, "middle-click must not open a background tab")
        }
    }

    @Test
    fun review_plainClickStillScrolls() {
        withFootnoteReader { scroller, link ->
            val event = org.w3c.dom.events.MouseEvent("click", org.w3c.dom.events.MouseEventInit(bubbles = true, cancelable = true))
            link.dispatchEvent(event)
            assertTrue(event.defaultPrevented)
            assertTrue(scroller.scrollTop > 500, "scrollTop=${scroller.scrollTop}")
        }
    }
}
