package eu.monniot.feed.web.ui.feed

import kotlinx.browser.document
import org.w3c.dom.HTMLElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Images and media regression tests for [sanitizeHtml] (spec/ARTICLE_RENDERING_CASES.md,
 * category C: AR-12, AR-13, AR-15, AR-16, AR-17, AR-19). Inputs are the shapes found in the
 * production database. Visual aspects (the `[data-reader-body]` rules in tokens.css) are verified
 * manually.
 */
class ReaderPaneMediaTest {

    private val articleUrl = "https://brooker.co.za/blog/2024/05/post.html"

    /** Parses [sanitizeHtml]'s output into a detached element, like the reader does with `unsafe { }`. */
    private fun dom(html: String, baseUrl: String? = articleUrl): HTMLElement {
        val el = document.createElement("div") as HTMLElement
        el.innerHTML = sanitizeHtml(html, baseUrl)
        return el
    }

    private fun imgSrc(html: String, baseUrl: String? = articleUrl): String? =
        dom(html, baseUrl).querySelector("img")?.getAttribute("src")

    // -------------------------------------------------------------------------
    // AR-12 — relative image URLs
    // -------------------------------------------------------------------------

    @Test
    fun ar12_rootRelativeImageIsResolvedAgainstTheArticleUrl() {
        // Marc Brooker shape. Was: src="/blog/images/x.png", which resolves against the app's origin.
        assertEquals("https://brooker.co.za/blog/images/x.png", imgSrc("""<img src="/blog/images/x.png" alt="x">"""))
    }

    @Test
    fun ar12_documentRelativeImageIsResolvedAgainstTheArticleUrl() {
        // The Observation Deck shape: `images/battletris-selfie.webp`.
        assertEquals(
            "https://dtrace.org/blogs/bmc/2023/post/images/battletris-selfie.webp",
            imgSrc("""<img src="images/battletris-selfie.webp">""", "https://dtrace.org/blogs/bmc/2023/post/"),
        )
        assertEquals(
            "https://brooker.co.za/blog/2024/05/pic.png",
            imgSrc("""<img src="pic.png">"""),
        )
        assertEquals("https://brooker.co.za/blog/2024/a.png", imgSrc("""<img src="../a.png">"""))
    }

    @Test
    fun ar12_absoluteProtocolRelativeAndDataUrlsAreUnchanged() {
        assertEquals("https://cdn.example.com/a.png", imgSrc("""<img src="https://cdn.example.com/a.png">"""))
        assertEquals("http://cdn.example.com/a.png", imgSrc("""<img src="http://cdn.example.com/a.png">"""))
        assertEquals("//cdn.example.com/a.png", imgSrc("""<img src="//cdn.example.com/a.png">"""))
        assertEquals("data:image/png;base64,abc123==", imgSrc("""<img src="data:image/png;base64,abc123==">"""))
    }

    @Test
    fun ar12_withoutABaseUrlTheSrcIsLeftAsWritten() {
        assertEquals("/blog/images/x.png", imgSrc("""<img src="/blog/images/x.png">""", baseUrl = null))
        assertEquals("/blog/images/x.png", imgSrc("""<img src="/blog/images/x.png">""", baseUrl = "not a url"))
    }

    @Test
    fun ar12_securityPolicyIsUnchangedWithABaseUrl() {
        // Still dropped, base or not: no javascript:, no data: other than images, no unknown schemes.
        assertNull(imgSrc("""<img src="javascript:alert(1)">"""))
        assertNull(imgSrc("""<img src=" JaVa	script:alert(1)">"""))
        assertNull(imgSrc("""<img src="data:text/html,evil">"""))
        assertNull(imgSrc("""<img src="vbscript:x">"""))
        assertNull(imgSrc("""<img src="file:///etc/passwd">"""))
    }

    @Test
    fun ar12_theReaderResolvesImagesAgainstTheArticleUrl() {
        val article = eu.monniot.feed.shared.ArticleItem(
            id = "a", title = "T", description = """<p><img src="/blog/images/x.png" alt="x"></p>""", pubDate = "1h",
            source = "Feed", url = "https://brooker.co.za/blog/2024/05/post.html", feedTitle = "F", feedId = 1,
            feedHue = 0, isRead = false, minutesToRead = 1, excerpt = "e",
        )
        val host = document.createElement("div") as HTMLElement
        eu.monniot.feed.web.ui.dom.render(host) { renderArticleView(article, fontSize = 18) }
        val img = host.querySelector("[data-reader-body] img")
        assertNotNull(img)
        assertEquals("https://brooker.co.za/blog/images/x.png", img.getAttribute("src"))
    }
}
