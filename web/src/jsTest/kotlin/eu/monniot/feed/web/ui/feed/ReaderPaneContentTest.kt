package eu.monniot.feed.web.ui.feed

import eu.monniot.feed.shared.ArticleItem
import kotlinx.browser.document
import org.w3c.dom.HTMLElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Content-level regression tests for the web reader (spec/ARTICLE_RENDERING_CASES.md, category D:
 * AR-21, AR-24, AR-28, AR-32), through [renderArticleView]. Visual aspects (CSS in tokens.css) are
 * verified manually.
 */
class ReaderPaneContentTest {

    private fun article(description: String, title: String = "T") = ArticleItem(
        id = "a", title = title, description = description, pubDate = "1h",
        source = "Feed", url = "https://blog.example.com/post", feedTitle = "F", feedId = 1,
        feedHue = 0, isRead = false, minutesToRead = 1, excerpt = "e",
    )

    private fun render(article: ArticleItem): HTMLElement {
        val host = document.createElement("div") as HTMLElement
        eu.monniot.feed.web.ui.dom.render(host) { renderArticleView(article, fontSize = 18) }
        val body = host.querySelector("[data-reader-body]")
        assertNotNull(body)
        return body as HTMLElement
    }

    @Test
    fun theExcerptIsNotRenderedBetweenTheTitleAndTheActionRow() {
        val host = document.createElement("div") as HTMLElement
        val withExcerpt = article("<p>The body text</p>").copy(excerpt = "A distinctive excerpt")
        eu.monniot.feed.web.ui.dom.render(host) { renderArticleView(withExcerpt, fontSize = 18) }
        assertNull(host.querySelector("[data-reader-dek]"))
        assertTrue(host.textContent?.contains("A distinctive excerpt") != true)
        // The action row and body are still there.
        assertNotNull(host.querySelector("#reader-mark-unread-btn"))
        assertNotNull(host.querySelector("[data-reader-body]"))
    }

    @Test
    fun ar21_aPlainTextBodyKeepsItsLinesAndParagraphs() {
        // Minko Gechev shape: plain text with newlines, no tags.
        val body = render(article("First line\nsecond line\n\nNew paragraph 1 < 2 > 0 & stuff"))
        assertEquals(2, body.querySelectorAll("p").length)
        assertEquals(1, body.querySelectorAll("p br").length)
        assertEquals("New paragraph 1 < 2 > 0 & stuff", body.querySelectorAll("p").item(1)?.textContent)
    }

    @Test
    fun ar21_aBodyWithMarkupIsNotRewrapped() {
        val body = render(article("<p>a\nb</p>"))
        assertEquals(1, body.querySelectorAll("p").length)
        assertEquals(0, body.querySelectorAll("br").length)
    }

    @Test
    fun ar24_aBodyHeadingThatRepeatsTheTitleIsNotShownTwice() {
        val body = render(article("<h1>Why Cloud  Matters</h1><p>The body text</p>", title = "Why Cloud Matters"))
        assertEquals(0, body.querySelectorAll("h1").length)
        assertEquals("The body text", body.textContent)
    }

    @Test
    fun ar24_aDifferentFirstHeadingIsKept() {
        val body = render(article("<h1>Part one</h1><p>The body text</p>", title = "Why Cloud Matters"))
        assertEquals(1, body.querySelectorAll("h1").length)
    }

    // -------------------------------------------------------------------------
    // AR-28 — empty paragraphs and <br> runs
    // -------------------------------------------------------------------------

    @Test
    fun ar28_spacerParagraphsAreDropped() {
        // Metadata / Android Developers' Blog shapes.
        assertEquals(
            "<p>a</p><p>b</p>",
            sanitizeHtml("<p>a</p><p></p><p>&nbsp;</p><p><br></p><p> </p><p>\u00A0<br/>&#160;</p><p>b</p>"),
        )
    }

    @Test
    fun ar28_aParagraphWithContentOrAnAnchorIdStays() {
        assertEquals("<p>x</p>", sanitizeHtml("<p>x</p>"))
        assertEquals("<p><img src=\"https://e.com/a.png\" alt=\"\" style=\"max-width:100%;height:auto\"></p>", sanitizeHtml("""<p><img src="https://e.com/a.png"></p>"""))
        val withAnchor = sanitizeHtml("""<a href="#n1">1</a><p id="n1"></p>""")
        assertTrue(withAnchor.contains("<p id=\"article-anchor-n1\"></p>"), withAnchor)
    }

    @Test
    fun ar28_runsOfBrAreCappedAtAParagraphGap() {
        // À la fortune du mot shape.
        assertEquals("a<br><br>b", sanitizeHtml("a<br><br><br><br><br>b"))
        assertEquals("a<br>b", sanitizeHtml("a<br>b"))
        assertEquals(2, sanitizeHtml("a<br>\n<br> <br/>\n<br>b").split("<br>").size - 1)
        // Text in between ends the run.
        assertEquals("a<br><br>b<br><br>c", sanitizeHtml("a<br><br><br>b<br><br><br>c"))
    }

    @Test
    fun ar28_codeKeepsEveryBrAndSpacerDivRunsCollapse() {
        assertEquals("<pre>a<br><br><br><br>b</pre>", sanitizeHtml("<pre>a<br><br><br><br>b</pre>"))
        assertEquals(
            "<div>a</div><div><br></div><div>b</div>",
            sanitizeHtml("<div>a</div><div><br/></div><div><br/></div><div><br/></div><div>b</div>"),
        )
    }

    // -------------------------------------------------------------------------
    // AR-32 — very long tokens and wide code
    // -------------------------------------------------------------------------

    @Test
    fun ar32_theBodyWrapsAnUnbrokenTokenInsteadOfOverflowing() {
        // Coeur de Sylva 2622 shape: a ruler of 200 dashes.
        val ruler = "-".repeat(200)
        val host = document.createElement("div") as HTMLElement
        host.style.width = "300px"
        document.body?.appendChild(host)
        try {
            eu.monniot.feed.web.ui.dom.render(host) { renderArticleView(article("<p>$ruler</p>"), fontSize = 18) }
            val body = host.querySelector("[data-reader-body]") as HTMLElement
            assertEquals("anywhere", body.style.getPropertyValue("overflow-wrap"))
            // Laid out: the token wrapped inside the 300px host instead of widening it.
            assertTrue(body.scrollWidth <= 300, "scrollWidth=${body.scrollWidth}")
        } finally {
            document.body?.removeChild(host)
        }
    }

    @Test
    fun ar32_aWidePreStaysOneLineAndKeepsItsOwnScroll() {
        val wide = "val x = " + "veryLongIdentifier + ".repeat(20) + "1"
        val body = render(article("<pre><code>$wide</code></pre>"))
        val pre = body.querySelector("pre")
        assertNotNull(pre)
        assertEquals(wide, pre.textContent)
        // Not flattened into prose: the element that tokens.css gives `overflow-x: auto` is still there.
        assertEquals(1, body.querySelectorAll("pre > code").length)
    }
}
