package eu.monniot.feed.web.ui.feed

import eu.monniot.feed.shared.ArticleItem
import kotlinx.browser.document
import org.w3c.dom.HTMLElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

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
}
