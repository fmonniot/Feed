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

    // ---------------------------------------------------------------------------
    // AR-13 — tracking pixels and tiny images
    // ---------------------------------------------------------------------------

    @Test
    fun ar13_mediumStatPixelIsDropped() {
        // Netflix / Medium shape: the last thing in every article. Was: an image segment.
        val html = """<p>Text</p><img src="https://medium.com/_/stat?event=post.clientViewed&referrerSource=full_rss&postId=abc" width="1" height="1" alt="">"""
        val segs = segments(html)
        assertTrue(segs.none { it is ContentSegment.Image })
        assertEquals("Text", (segs.single() as ContentSegment.Text).annotatedString.text)
    }

    @Test
    fun ar13_oneByOneAndKnownStatPixelsAreDroppedWhateverTheirMarkup() {
        assertEquals(0, images("""<img src="https://example.com/p.gif" width="1" height="1">""").size)
        assertEquals(0, images("""<img src="https://example.com/p.gif" height="1" style="border:0">""").size)
        assertEquals(0, images("""<img src="https://example.com/p.gif" width="2px">""").size)
        // No dimensions at all, but a known stat endpoint.
        assertEquals(0, images("""<img src="https://medium.com/_/stat?event=post.clientViewed">""").size)
        assertEquals(0, images("""<img src="http://feeds.feedburner.com/~r/Blog/~4/xyz" alt="">""").size)
    }

    @Test
    fun ar13_aDroppedPixelDoesNotSplitTheSurroundingText() {
        val segs = segments("""<p>before <img src="https://example.com/p.gif" width="1" height="1"> after</p>""")
        assertEquals("before  after", (segs.single() as ContentSegment.Text).annotatedString.text)
    }

    @Test
    fun ar13_realImagesAreKept() {
        assertEquals(1, images("""<img src="https://example.com/photo.jpg" width="800" height="600">""").size)
        assertEquals(1, images("""<img src="https://example.com/photo.jpg" width="100%" height="auto">""").size)
        assertEquals(1, images("""<img src="https://example.com/photo.jpg">""").size)
        assertEquals(1, images("""<img src="https://medium.com/max/1200/photo.png">""").size)
    }

    @Test
    fun ar13_smallDeclaredIconsKeepTheirDeclaredSize() {
        // AddToAny share icon shape (Please Listen to Me): used to be stretched to the column width.
        val icon = images("""<a href="https://www.addtoany.com/"><img src="https://static.addtoany.com/buttons/a2a.png" width="32" height="32" alt="Share"></a>""").single()
        assertEquals(32, icon.width)
        assertEquals(32, icon.height)
        val photo = images("""<img src="https://example.com/photo.jpg" width="800" height="600">""").single()
        assertNull(photo.width)
        assertNull(photo.height)
        assertNull(images("""<img src="https://example.com/photo.jpg">""").single().width)
        // Larger than an icon: fills the column as before.
        assertNull(images("""<img src="https://example.com/b.png" width="128" height="128">""").single().width)
    }

    // ---------------------------------------------------------------------------
    // AR-15 — <img title> as a caption
    // ---------------------------------------------------------------------------

    @Test
    fun ar15_xkcdTitleBecomesTheCaption() {
        // xkcd shape: the punchline is in `title`. Was: dropped.
        val html = """<img src="https://imgs.xkcd.com/comics/x.png" title="I&#39;m not saying &quot;it&quot; &amp; so on" alt="The Alt">"""
        val image = images(html).single()
        assertEquals("""I'm not saying "it" & so on""", image.caption)
        assertEquals("The Alt", image.alt)
    }

    @Test
    fun ar15_noCaptionWhenTheTitleIsMissingBlankOrTheAlt() {
        assertNull(images("""<img src="https://e.com/a.png" alt="x">""").single().caption)
        assertNull(images("""<img src="https://e.com/a.png" title="  " alt="x">""").single().caption)
        assertNull(images("""<img src="https://e.com/a.png" title="Same" alt="same">""").single().caption)
    }

    @Test
    fun ar15_longTitlesAreCapped() {
        val title = "x".repeat(5000)
        val caption = images("""<img src="https://e.com/a.png" title="$title">""").single().caption!!
        assertTrue(caption.length <= 1001)
    }
}
