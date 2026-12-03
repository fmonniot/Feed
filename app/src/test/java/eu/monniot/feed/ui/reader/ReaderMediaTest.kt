package eu.monniot.feed.ui.reader

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Images and media regression tests for [htmlToContentSegments]
 * (spec/ARTICLE_RENDERING_CASES.md category C: AR-12, AR-13, AR-15, AR-16, AR-17, AR-19).
 * Inputs are the shapes found in the production database. Pure JVM, like
 * [ReaderBlockStructureTest]: the converter only builds [androidx.compose.ui.text.AnnotatedString]s
 * and segment models. How the segments *look* (image sizing, embed rows) is verified manually.
 */
class ReaderMediaTest {

    private val articleUrl = "https://brooker.co.za/blog/2024/05/post.html"

    private fun segments(html: String, baseUri: String = articleUrl): List<ContentSegment> =
        htmlToContentSegments(html, Color.Blue, baseUri)

    private fun images(html: String, baseUri: String = articleUrl): List<ContentSegment.Image> =
        segments(html, baseUri).filterIsInstance<ContentSegment.Image>()

    // ---------------------------------------------------------------------------
    // AR-12 — relative image URLs
    // ---------------------------------------------------------------------------

    @Test
    fun ar12_rootRelativeImageIsResolvedAgainstTheArticleUrl() {
        // Marc Brooker shape.
        assertEquals(
            "https://brooker.co.za/blog/images/x.png",
            images("""<p>a</p><img src="/blog/images/x.png" alt="x">""").single().src,
        )
    }

    @Test
    fun ar12_documentRelativeImageIsResolvedAgainstTheArticleUrl() {
        // The Observation Deck shape: `images/battletris-selfie.webp`.
        assertEquals(
            "https://dtrace.org/blogs/bmc/2023/post/images/battletris-selfie.webp",
            images("""<img src="images/battletris-selfie.webp">""", "https://dtrace.org/blogs/bmc/2023/post/").single().src,
        )
        assertEquals("https://brooker.co.za/blog/2024/a.png", images("""<img src="../a.png">""").single().src)
    }

    @Test
    fun ar12_absoluteAndProtocolRelativeUrlsStayAbsolute() {
        assertEquals("https://cdn.example.com/a.png", images("""<img src="https://cdn.example.com/a.png">""").single().src)
        assertEquals("https://cdn.example.com/a.png", images("""<img src="//cdn.example.com/a.png">""").single().src)
    }

    @Test
    fun ar12_withoutABaseUriTheSrcIsKeptAsWritten() {
        assertEquals("/blog/images/x.png", images("""<img src="/blog/images/x.png">""", baseUri = "").single().src)
    }
}
