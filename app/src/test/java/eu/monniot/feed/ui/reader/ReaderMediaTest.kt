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

    // ---------------------------------------------------------------------------
    // AR-17 — embeds become tappable rows
    // ---------------------------------------------------------------------------

    private fun embeds(html: String, baseUri: String = articleUrl): List<ContentSegment.Embed> =
        segments(html, baseUri).filterIsInstance<ContentSegment.Embed>()

    /** `text|<Embed label>|text`: the document order of the segments. */
    private fun shape(html: String, baseUri: String = articleUrl): String =
        segments(html, baseUri).joinToString("|") { seg ->
            when (seg) {
                is ContentSegment.Text -> seg.annotatedString.text
                is ContentSegment.Embed -> "<${seg.label} ${seg.url}>"
                else -> "<${seg::class.simpleName}>"
            }
        }

    @Test
    fun ar17_youtubeIframeBecomesAWatchRowBetweenTheParagraphs() {
        // The doc's verified shape: `<p>before</p><iframe…></iframe><p>after</p>` used to be just before/after.
        val html = """<p>before</p><iframe width="560" height="315" src="https://www.youtube.com/embed/dQw4w9WgXcQ" title="Never Gonna Give You Up" frameborder="0" allowfullscreen></iframe><p>after</p>"""
        assertEquals("before|<▶ Watch on YouTube https://www.youtube.com/watch?v=dQw4w9WgXcQ>|after", shape(html))
        val embed = embeds(html).single()
        assertEquals("Never Gonna Give You Up", embed.title)
        assertEquals("youtube.com", embed.host)
        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", embed.thumbnailUrl)
    }

    @Test
    fun ar17_nocookieAndProtocolRelativeYoutubeIframes() {
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            embeds("""<iframe src="https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ"></iframe>""").single().url,
        )
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            embeds("""<iframe src="//www.youtube.com/embed/dQw4w9WgXcQ?rel=0"></iframe>""").single().url,
        )
    }

    @Test
    fun ar17_vimeoPodcastAndGenericIframes() {
        assertEquals("https://vimeo.com/123456789", embeds("""<iframe src="https://player.vimeo.com/video/123456789"></iframe>""").single().url)
        val podcast = embeds("""<iframe src="https://art19.com/shows/x/episodes/y/embed" title="Ep 1"></iframe>""").single()
        assertEquals("▶ Listen on Art19", podcast.label)
        val generic = embeds("""<iframe src="https://speakerdeck.com/player/abc"></iframe>""").single()
        assertEquals("Open embed", generic.label)
        assertEquals("https://speakerdeck.com/player/abc", generic.url)
        assertNull(generic.thumbnailUrl)
        assertNull(generic.title)
    }

    @Test
    fun ar17_aRelativeIframeSrcIsResolvedAgainstTheArticleUrl() {
        assertEquals("https://brooker.co.za/demos/sim.html", embeds("""<iframe src="/demos/sim.html"></iframe>""").single().url)
    }

    @Test
    fun ar17_iframesWithoutAUsableUrlGetNoRowAndLeakNoText() {
        // Dan Luu's widgets (srcdoc), about:blank placeholders, script URLs, trackers.
        for (iframe in listOf(
            """<iframe srcdoc="<p>interactive</p>"></iframe>""",
            """<iframe src="https://example.com/e" srcdoc="<p>x</p>"></iframe>""",
            """<iframe src="about:blank"></iframe>""",
            """<iframe src="javascript:alert(1)"></iframe>""",
            """<iframe src="data:text/html,<p>x</p>"></iframe>""",
            """<iframe></iframe>""",
            """<iframe src="https://example.com/p" width="0" height="0"></iframe>""",
            """<iframe src="https://www.googletagmanager.com/ns.html?id=GTM-ABC"></iframe>""",
            """<iframe src="https://example.com/e" style="display:none"></iframe>""",
            """<iframe src="https://example.com/e" hidden></iframe>""",
        )) {
            assertEquals(iframe, "a\n\nb", segments("<p>a</p>$iframe<p>b</p>").joinToString("|") { (it as ContentSegment.Text).annotatedString.text })
            assertTrue(iframe, embeds(iframe).isEmpty())
        }
    }

    @Test
    fun ar17_theFallbackTextInsideAnIframeIsNotRendered() {
        val html = """<p>a</p><iframe src="https://example.com/e">Your browser does not support iframes</iframe><p>b</p>"""
        assertFalse(segments(html).filterIsInstance<ContentSegment.Text>().any { it.annotatedString.text.contains("support") })
        assertEquals(1, embeds(html).size)
    }

    @Test
    fun ar17_videoBecomesAPlayRowWithoutItsFallbackText() {
        // Anno Union shape. Was: "Your browser doesn't support video".
        val html = """<p>a</p><video controls poster="/img/poster.jpg"><source src="/media/clip.mp4" type="video/mp4"><source src="/media/clip.webm">Your browser doesn't support video</video><p>b</p>"""
        val embed = embeds(html).single()
        assertEquals("https://brooker.co.za/media/clip.mp4", embed.url)
        assertEquals("▶ Play video", embed.label)
        assertEquals("https://brooker.co.za/img/poster.jpg", embed.thumbnailUrl)
        assertFalse(segments(html).filterIsInstance<ContentSegment.Text>().any { it.annotatedString.text.contains("support") })
    }

    @Test
    fun ar17_videoWithASrcAttributeAndNoSource() {
        assertEquals("https://cdn.example.com/c.mp4", embeds("""<video src="https://cdn.example.com/c.mp4" controls></video>""").single().url)
    }

    @Test
    fun ar17_videoWithoutAnyUrlIsDroppedWithItsFallback() {
        val segs = segments("""<p>a</p><video controls>Your browser doesn't support video</video><p>b</p>""")
        assertTrue(segs.none { it is ContentSegment.Embed })
        assertFalse(segs.filterIsInstance<ContentSegment.Text>().any { it.annotatedString.text.contains("support") })
    }

    @Test
    fun ar17_objectWithAnHttpDataUrlBecomesAnOpenEmbedRow() {
        // Public Object / Psychosomatic: a PDF or SVG in <object>.
        val embed = embeds("""<object data="/files/paper.pdf" type="application/pdf"><a href="/files/paper.pdf">Download</a></object>""").single()
        assertEquals("https://brooker.co.za/files/paper.pdf", embed.url)
        assertEquals("Open embed", embed.label)
    }

    @Test
    fun ar17_objectWithoutADataUrlKeepsItsFallbackContent() {
        val segs = segments("""<object type="application/x-shockwave-flash">Flash is required</object>""")
        assertTrue(segs.none { it is ContentSegment.Embed })
        assertEquals("Flash is required", (segs.single() as ContentSegment.Text).annotatedString.text)
    }

    @Test
    fun ar17_anIframeInsidePreIsNotCodeAndTablesWithEmbedsAreFlowed() {
        val inPre = segments("""<pre>code <iframe src="https://example.com/e">raw text</iframe> more</pre>""")
        assertFalse(inPre.filterIsInstance<ContentSegment.Text>().any { it.annotatedString.text.contains("raw text") })
        // A table holding an embed is a layout table: flowed, so the embed row survives.
        val table = segments("""<table><tr><td>a</td><td><iframe src="https://example.com/e"></iframe></td></tr></table>""")
        assertTrue(table.none { it is ContentSegment.Table })
        assertEquals(1, table.filterIsInstance<ContentSegment.Embed>().size)
    }

    // ---------------------------------------------------------------------------
    // AR-19 — MathML (KaTeX output)
    // ---------------------------------------------------------------------------

    private fun plainText(html: String): String =
        segments(html).filterIsInstance<ContentSegment.Text>().joinToString("\n") { it.annotatedString.text }

    /** James Sinclair's shape: KaTeX's MathML (with the TeX source as an annotation) next to its aria-hidden HTML copy. */
    private val katex =
        """<p>The cost is <span class="katex"><span class="katex-mathml"><math xmlns="http://www.w3.org/1998/Math/MathML"><semantics><mrow>""" +
            """<mi>O</mi><mo stretchy="false">(</mo><msup><mi>n</mi><mn>2</mn></msup><mo stretchy="false">)</mo></mrow>""" +
            """<annotation encoding="application/x-tex">O(n^2)</annotation></semantics></math></span>""" +
            """<span class="katex-html" aria-hidden="true"><span class="base"><span class="mord mathnormal">O</span>(n<span class="msupsub">2</span>)</span></span></span> in the worst case.</p>"""

    @Test
    fun ar19_theTexAnnotationIsNotShownNextToTheFormula() {
        // The doc's verified input `…n^2</annotation>` rendered as "n2n^2".
        assertEquals("The cost is O(n2) in the worst case.", plainText(katex))
        assertEquals("n2", plainText("""<math><semantics><mrow><msup><mi>n</mi><mn>2</mn></msup></mrow><annotation encoding="application/x-tex">n^2</annotation></semantics></math>"""))
    }

    @Test
    fun ar19_annotationXmlIsDroppedToo() {
        val html = """<math><semantics><mi>x</mi><annotation-xml encoding="application/xhtml+xml"><p>x as html</p></annotation-xml></semantics></math>"""
        assertEquals("x", plainText(html))
    }

    @Test
    fun ar19_exponentsAreRaisedAndIndicesLowered() {
        val s = (segments("""<math><msup><mi>n</mi><mn>2</mn></msup><msub><mi>a</mi><mi>i</mi></msub></math>""").single() as ContentSegment.Text).annotatedString
        assertEquals("n2ai", s.text)
        val raised = s.spanStyles.single { it.item.baselineShift == androidx.compose.ui.text.style.BaselineShift.Superscript }
        assertEquals(1, raised.start)
        assertEquals(2, raised.end)
        val lowered = s.spanStyles.single { it.item.baselineShift == androidx.compose.ui.text.style.BaselineShift.Subscript }
        assertEquals(3, lowered.start)
        assertEquals(4, lowered.end)
        // A single-letter variable is italic.
        assertTrue(s.spanStyles.any { it.item.fontStyle == androidx.compose.ui.text.font.FontStyle.Italic && it.start == 0 })
    }

    @Test
    fun ar19_fractionsAndRootsReadAsText() {
        assertEquals("1/2", plainText("""<math><mfrac><mn>1</mn><mn>2</mn></mfrac></math>"""))
        assertEquals("\u221Ax+1", plainText("""<math><msqrt><mi>x</mi><mo>+</mo><mn>1</mn></msqrt></math>"""))
    }

    @Test
    fun ar19_displayMathIsItsOwnParagraph() {
        assertEquals("a\n\nx\n\nb", plainText("""<p>a</p><math display="block"><mi>x</mi></math><p>b</p>"""))
    }


    // ---------------------------------------------------------------------------
    // Review of category C
    // ---------------------------------------------------------------------------

    @Test
    fun review_anEmbedWhoseAuthorityHidesAnotherHostIsNeverLabelledWithTheTrustedOne() {
        // jsoup's absUrl already drops the userinfo (the row then honestly says evil.com); a URL it
        // leaves alone is rejected by the shared parser. Either way the label and host are the real host.
        for (src in listOf("https://art19.com:x@evil.com/phish", "https://www.youtube.com@evil.com/embed/dQw4w9WgXcQ")) {
            for (embed in embeds("""<iframe src="$src"></iframe>""")) {
                assertEquals("evil.com", embed.host)
                assertEquals("Open embed", embed.label)
                assertTrue(embed.url, embed.url.startsWith("https://evil.com/"))
                assertNull(embed.thumbnailUrl)
            }
        }
        assertEquals(1, embeds("""<iframe src="https://art19.com:8443/shows/x"></iframe>""").size)
    }

    @Test
    fun review_aTitleIsDecodedOnceOnAndroid() {
        // jsoup already turns `&amp;lt;` into the text "&lt;"; it must stay that way.
        assertEquals("Use &lt; for less-than", images("""<img src="https://e.com/a.png" title="Use &amp;lt; for less-than">""").single().caption)
        assertEquals("Use &lt; here", embeds("""<iframe src="https://example.com/e" title="Use &amp;lt; here"></iframe>""").single().title)
        assertEquals("Use &lt; here", embeds("""<video src="https://example.com/e.mp4" title="Use &amp;lt; here"></video>""").single().title)
        // A single level of encoding still decodes.
        assertEquals("a & b", images("""<img src="https://e.com/a.png" title="a &amp; b">""").single().caption)
    }

    @Test
    fun review_aMatrixKeepsItsCellsAndRowsApart() {
        // KaTeX [[1,2],[3,4]]. Was: "1234".
        val html = """<math><mrow><mo>(</mo><mtable><mtr><mtd><mn>1</mn></mtd><mtd><mn>2</mn></mtd></mtr><mtr><mtd><mn>3</mn></mtd><mtd><mn>4</mn></mtd></mtr></mtable><mo>)</mo></mrow></math>"""
        assertEquals("(1 2\n3 4)", plainText(html))
    }
}
