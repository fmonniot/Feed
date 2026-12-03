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

    // -------------------------------------------------------------------------
    // AR-13 — tracking pixels and tiny images
    // -------------------------------------------------------------------------

    @Test
    fun ar13_mediumStatPixelIsDropped() {
        // Netflix / Medium shape. Was: loaded (the server learns the article was read).
        val html = """<p>Text</p><img src="https://medium.com/_/stat?event=post.clientViewed&amp;referrerSource=full_rss&amp;postId=abc" width="1" height="1" alt="">"""
        val result = sanitizeHtml(html, articleUrl)
        assertEquals("<p>Text</p>", result)
    }

    @Test
    fun ar13_oneByOneAndKnownStatPixelsAreDroppedWhateverTheirMarkup() {
        for (img in listOf(
            """<img src="https://example.com/p.gif" width="1" height="1">""",
            """<img src="https://example.com/p.gif" height="1" style="border:0">""",
            """<img src="https://example.com/p.gif" width="2px">""",
            """<img src="https://medium.com/_/stat?event=post.clientViewed">""",
            """<img src="http://feeds.feedburner.com/~r/Blog/~4/xyz" alt="">""",
            """<img src="/p.gif" width="1" height="1">""",
        )) {
            assertEquals("", sanitizeHtml(img, articleUrl), img)
        }
    }

    @Test
    fun ar13_realImagesAreKept() {
        assertEquals(1, dom("""<img src="https://example.com/photo.jpg" width="800" height="600">""").querySelectorAll("img").length)
        assertEquals(1, dom("""<img src="https://example.com/photo.jpg" width="100%" height="auto">""").querySelectorAll("img").length)
        assertEquals(1, dom("""<img src="https://medium.com/max/1200/photo.png">""").querySelectorAll("img").length)
    }

    @Test
    fun ar13_largeImagesAreOnlyCappedToTheColumnWidth() {
        val result = sanitizeHtml("""<img src="https://example.com/photo.jpg" width="800" height="600" alt="p">""")
        assertEquals("""<img src="https://example.com/photo.jpg" alt="p" style="max-width:100%;height:auto">""", result)
    }

    @Test
    fun ar13_smallDeclaredIconsKeepTheirDeclaredSize() {
        // AddToAny share icon shape (Please Listen to Me).
        val icon = dom("""<img src="https://static.addtoany.com/buttons/a2a.png" width="32" height="32" alt="Share" class="x" onload="evil()">""").querySelector("img")
        assertNotNull(icon)
        val style = icon.getAttribute("style") ?: ""
        assertTrue(style.contains("width:32px") && style.contains("height:32px"), style)
        assertTrue(style.contains("max-width:100%"), style)
        assertNull(icon.getAttribute("onload"))
        assertNull(icon.getAttribute("width"))
        // One side only.
        assertTrue(sanitizeHtml("""<img src="https://e.com/i.png" width="16px">""").contains("width:16px;height:auto"))
        assertTrue(sanitizeHtml("""<img src="https://e.com/i.png" height="24">""").contains("width:auto;height:24px"))
    }

    @Test
    fun ar13_dimensionsCannotInjectMarkup() {
        val result = sanitizeHtml("""<img src="https://e.com/i.png" width='32" onerror="alert(1)' height="32">""")
        assertFalse(result.contains("onerror"), result)
        assertFalse(result.contains("alert"), result)
    }

    @Test
    fun ar13_srcEntitiesAreDecodedSoQueryStringsSurvive() {
        // `&amp;` in a src is how every serializer writes a query string. Was: double-escaped to `&amp;amp;`.
        assertEquals(
            "https://cdn.example.com/i.png?w=1&h=2",
            imgSrc("""<img src="https://cdn.example.com/i.png?w=1&amp;h=2">"""),
        )
    }

    @Test
    fun ar13_entityEncodedJavascriptSrcIsStillBlocked() {
        // Decoding happens before the scheme check, so the spelling cannot hide the scheme.
        assertNull(imgSrc("""<img src="&#106;avascript:alert(1)">"""))
        assertNull(imgSrc("""<img src="java&#9;script:alert(1)">"""))
        assertEquals("", sanitizeHtml("""<img src="javascript:alert(1)">""", articleUrl))
    }

    @Test
    fun ar13_aDroppedImageThatIsALinkTargetKeepsItsAnchor() {
        val result = sanitizeHtml("""<p><a href="#px">x</a></p><img id="px" src="https://example.com/p.gif" width="1" height="1">""")
        assertTrue(result.contains("""<a id="${ANCHOR_ID_PREFIX}px"></a>"""), result)
        assertFalse(result.contains("<img"), result)
    }

    // -------------------------------------------------------------------------
    // AR-15 — <img title> as a caption
    // -------------------------------------------------------------------------

    @Test
    fun ar15_xkcdTitleBecomesACaptionUnderTheImage() {
        // xkcd shape. Was: the `title` was dropped.
        val el = dom("""<img src="https://imgs.xkcd.com/comics/x.png" title="I&#39;m not saying &quot;it&quot; &amp; so on" alt="The Alt">""")
        val caption = el.querySelector("[data-image-caption]")
        assertNotNull(caption)
        assertEquals("""I'm not saying "it" & so on""", caption.textContent)
        // Right after the image, in document order.
        assertEquals(el.querySelector("img"), caption.previousElementSibling)
        assertEquals("The Alt", el.querySelector("img")?.getAttribute("alt"))
        assertNull(el.querySelector("img")?.getAttribute("title"))
    }

    @Test
    fun ar15_noCaptionWhenTheTitleIsMissingBlankOrTheAlt() {
        assertNull(dom("""<img src="https://e.com/a.png" alt="x">""").querySelector("[data-image-caption]"))
        assertNull(dom("""<img src="https://e.com/a.png" title="  " alt="x">""").querySelector("[data-image-caption]"))
        assertNull(dom("""<img src="https://e.com/a.png" title="Same" alt="same">""").querySelector("[data-image-caption]"))
    }

    @Test
    fun ar15_theCaptionIsEscapedAndCannotInjectMarkup() {
        val result = sanitizeHtml("""<img src="https://e.com/a.png" title="&lt;script&gt;alert(1)&lt;/script&gt; <b>x</b>">""")
        assertFalse(result.contains("<script"), result)
        assertFalse(result.contains("<b>"), result)
        val el = dom("""<img src="https://e.com/a.png" title="&lt;script&gt;alert(1)&lt;/script&gt;">""")
        assertEquals("<script>alert(1)</script>", el.querySelector("[data-image-caption]")?.textContent)
        assertNull(el.querySelector("script"))
    }

    @Test
    fun ar15_longTitlesAreCapped() {
        val title = "x".repeat(5000)
        val caption = dom("""<img src="https://e.com/a.png" title="$title">""").querySelector("[data-image-caption]")?.textContent ?: ""
        assertTrue(caption.length in 900..1001, "${caption.length}")
    }

    @Test
    fun ar15_aDroppedTrackingPixelHasNoCaption() {
        assertEquals("", sanitizeHtml("""<img src="https://e.com/a.gif" width="1" height="1" title="spy">""", articleUrl))
    }

    // -------------------------------------------------------------------------
    // AR-16 — image formats (data:image/svg+xml)
    // -------------------------------------------------------------------------

    private fun b64(text: String): String = js("btoa(unescape(encodeURIComponent(text)))") as String

    private val cleanSvg = """<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"><rect width="10" height="10" fill="red"/></svg>"""

    @Test
    fun ar16_aBase64SvgDataUriIsKeptInAnImg() {
        // V8 blog 11767 shape: `<img src="data:image/svg+xml;base64,…">`. Was: dropped (blank image).
        val src = "data:image/svg+xml;base64,${b64(cleanSvg)}"
        assertEquals(src, imgSrc("""<img src="$src" alt="chart">"""))
        val charset = "data:image/svg+xml;charset=utf-8;base64,${b64(cleanSvg)}"
        assertEquals(charset, imgSrc("""<img src="$charset">"""))
        // Case of the scheme / media type does not matter to a browser.
        val upper = "DATA:IMAGE/SVG+XML;BASE64,${b64(cleanSvg)}"
        assertEquals(upper, imgSrc("""<img src="$upper">"""))
    }

    @Test
    fun ar16_aBase64SvgWithScriptOrHandlersIsDropped() {
        val evil = listOf(
            """<svg xmlns="http://www.w3.org/2000/svg"><script>alert(1)</script></svg>""",
            """<svg xmlns="http://www.w3.org/2000/svg" onload="alert(1)"></svg>""",
            """<svg xmlns="http://www.w3.org/2000/svg"><SCRIPT>alert(1)</SCRIPT></svg>""",
            """<svg xmlns="http://www.w3.org/2000/svg"><foreignObject><iframe src="javascript:alert(1)"></iframe></foreignObject></svg>""",
            """<svg xmlns="http://www.w3.org/2000/svg"><a href="javascript:alert(1)"><rect width="9" height="9"/></a></svg>""",
            """<svg xmlns="http://www.w3.org/2000/svg"><rect width="9" height="9" onmouseover = "x()"/></svg>""",
        )
        for (svg in evil) {
            assertNull(imgSrc("""<img src="data:image/svg+xml;base64,${b64(svg)}">"""), svg)
        }
    }

    @Test
    fun ar16_onlyTheWellFormedBase64FormIsAccepted() {
        // Raw / percent-encoded payloads put markup in the attribute; the sanitizer cannot reason about it.
        assertNull(imgSrc("""<img src="data:image/svg+xml,%3Csvg%20xmlns='http://www.w3.org/2000/svg'%3E%3C/svg%3E">"""))
        assertNull(imgSrc("""<img src="data:image/svg+xml;utf8,<svg/>">"""))
        // Not base64 characters, empty payload, not an SVG once decoded, extra parameters.
        assertNull(imgSrc("""<img src="data:image/svg+xml;base64,@@@@">"""))
        assertNull(imgSrc("""<img src="data:image/svg+xml;base64,">"""))
        assertNull(imgSrc("""<img src="data:image/svg+xml;base64,${b64("<html><body>hi</body></html>")}">"""))
        assertNull(imgSrc("""<img src="data:image/svg+xml;foo=bar;base64,${b64(cleanSvg)}">"""))
        // Another media type that merely starts the same way.
        assertNull(imgSrc("""<img src="data:image/svgz;base64,${b64(cleanSvg)}">"""))
        assertNull(imgSrc("""<img src="data:text/html;base64,${b64(cleanSvg)}">"""))
    }

    @Test
    fun ar16_anOversizedSvgDataUriIsDropped() {
        val big = """<svg xmlns="http://www.w3.org/2000/svg"><!--${"a".repeat(800_000)}--></svg>"""
        assertNull(imgSrc("""<img src="data:image/svg+xml;base64,${b64(big)}">"""))
        val ok = """<svg xmlns="http://www.w3.org/2000/svg"><!--${"a".repeat(1000)}--></svg>"""
        assertNotNull(imgSrc("""<img src="data:image/svg+xml;base64,${b64(ok)}">"""))
    }

    @Test
    fun ar16_svgDataUrisAreStillRejectedEverywhereElse() {
        val src = "data:image/svg+xml;base64,${b64(cleanSvg)}"
        // Not as a link target: only <img src> may carry a data: URL.
        assertFalse(sanitizeHtml("""<a href="$src">x</a>""", articleUrl).contains("data:"))
        assertFalse(sanitizeHtml("""<p style="background:url($src)">x</p>""", articleUrl).contains("data:"))
    }

    // -------------------------------------------------------------------------
    // AR-17 — embeds become link rows
    // -------------------------------------------------------------------------

    private fun embedRows(html: String, baseUrl: String? = articleUrl): List<org.w3c.dom.Element> {
        val rows = dom(html, baseUrl).querySelectorAll("a[data-embed]")
        return (0 until rows.length).map { rows.item(it) as org.w3c.dom.Element }
    }

    @Test
    fun ar17_youtubeIframeBecomesAWatchRowBetweenTheParagraphs() {
        // The doc's verified shape: `<p>before</p><iframe…></iframe><p>after</p>` used to be just before/after.
        val html = """<p>before</p><iframe width="560" height="315" src="https://www.youtube.com/embed/dQw4w9WgXcQ" title="Never Gonna Give You Up" frameborder="0" allowfullscreen></iframe><p>after</p>"""
        val el = dom(html)
        assertEquals("P", el.children.item(0)?.tagName)
        assertEquals("A", el.children.item(1)?.tagName)
        assertEquals("P", el.children.item(2)?.tagName)
        val row = embedRows(html).single()
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", row.getAttribute("href"))
        assertEquals("_blank", row.getAttribute("target"))
        assertEquals("noopener noreferrer", row.getAttribute("rel"))
        assertEquals("Never Gonna Give You Up", row.querySelector("[data-embed-title]")?.textContent)
        assertEquals("▶ Watch on YouTube", row.querySelector("[data-embed-label]")?.textContent)
        assertEquals("youtube.com", row.querySelector("[data-embed-host]")?.textContent)
        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", row.querySelector("img[data-embed-thumb]")?.getAttribute("src"))
        // No iframe ever comes out.
        assertFalse(sanitizeHtml(html, articleUrl).contains("<iframe"))
    }

    @Test
    fun ar17_nocookieAndProtocolRelativeYoutubeIframes() {
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            embedRows("""<iframe src="https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ"></iframe>""").single().getAttribute("href"),
        )
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            embedRows("""<iframe src="//www.youtube.com/embed/dQw4w9WgXcQ?rel=0&amp;start=3"></iframe>""").single().getAttribute("href"),
        )
    }

    @Test
    fun ar17_vimeoPodcastAndGenericIframes() {
        assertEquals("https://vimeo.com/123456789", embedRows("""<iframe src="https://player.vimeo.com/video/123456789"></iframe>""").single().getAttribute("href"))
        assertEquals("▶ Listen on Art19", embedRows("""<iframe src="https://art19.com/shows/x/episodes/y/embed" title="Ep 1"></iframe>""").single().querySelector("[data-embed-label]")?.textContent)
        val generic = embedRows("""<iframe src="https://speakerdeck.com/player/abc?x=1&amp;y=2"></iframe>""").single()
        assertEquals("https://speakerdeck.com/player/abc?x=1&y=2", generic.getAttribute("href"))
        assertEquals("Open embed", generic.querySelector("[data-embed-label]")?.textContent)
        assertNull(generic.querySelector("img"))
        assertNull(generic.querySelector("[data-embed-title]"))
    }

    @Test
    fun ar17_aRelativeIframeSrcIsResolvedAgainstTheArticleUrl() {
        assertEquals("https://brooker.co.za/demos/sim.html", embedRows("""<iframe src="/demos/sim.html"></iframe>""").single().getAttribute("href"))
        // Nothing to resolve against: no row.
        assertEquals(0, embedRows("""<iframe src="/demos/sim.html"></iframe>""", baseUrl = null).size)
    }

    @Test
    fun ar17_iframesWithoutAUsableUrlGetNoRowAndLeakNothing() {
        // Dan Luu's srcdoc widgets (with markup, quotes and `>` inside the attribute), about:blank, script URLs, trackers.
        for (iframe in listOf(
            """<iframe srcdoc="<p class='x'>interactive &gt; thing</p><script>alert(1)</script>"></iframe>""",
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
            assertEquals("<p>a</p><p>b</p>", sanitizeHtml("<p>a</p>$iframe<p>b</p>", articleUrl), iframe)
        }
    }

    @Test
    fun ar17_theFallbackTextInsideAnIframeIsNotRendered() {
        val result = sanitizeHtml("""<p>a</p><iframe src="https://example.com/e">Your browser does not support iframes</iframe><p>b</p>""", articleUrl)
        assertFalse(result.contains("support"), result)
    }

    @Test
    fun ar17_videoBecomesAPlayRowWithoutItsFallbackText() {
        // Anno Union shape. Was: "Your browser doesn't support video".
        val html = """<p>a</p><video controls poster="/img/poster.jpg"><source src="/media/clip.mp4" type="video/mp4"><source src="/media/clip.webm">Your browser doesn't support video</video><p>b</p>"""
        val row = embedRows(html).single()
        assertEquals("https://brooker.co.za/media/clip.mp4", row.getAttribute("href"))
        assertEquals("▶ Play video", row.querySelector("[data-embed-label]")?.textContent)
        assertEquals("https://brooker.co.za/img/poster.jpg", row.querySelector("img[data-embed-thumb]")?.getAttribute("src"))
        val result = sanitizeHtml(html, articleUrl)
        assertFalse(result.contains("support"), result)
        assertFalse(result.contains("<video"), result)
        assertFalse(result.contains("<source"), result)
    }

    @Test
    fun ar17_videoWithASrcAttributeAndVideoWithoutAnyUrl() {
        assertEquals("https://cdn.example.com/c.mp4", embedRows("""<video src="https://cdn.example.com/c.mp4" controls></video>""").single().getAttribute("href"))
        assertEquals("<p>a</p><p>b</p>", sanitizeHtml("""<p>a</p><video controls>Your browser doesn't support video</video><p>b</p>""", articleUrl))
    }

    @Test
    fun ar17_objectWithAnHttpDataUrlBecomesAnOpenEmbedRow() {
        // Public Object / Psychosomatic: a PDF or SVG in <object>.
        val row = embedRows("""<object data="/files/paper.pdf" type="application/pdf"><a href="/files/paper.pdf">Download</a></object>""").single()
        assertEquals("https://brooker.co.za/files/paper.pdf", row.getAttribute("href"))
        assertEquals("Open embed", row.querySelector("[data-embed-label]")?.textContent)
    }

    @Test
    fun ar17_objectWithoutADataUrlKeepsItsFallbackContent() {
        assertEquals(
            "Flash is required",
            sanitizeHtml("""<object type="application/x-shockwave-flash">Flash is required</object>""", articleUrl),
        )
    }

    @Test
    fun ar17_embedMarkupFromTheArticleCannotForgeARow() {
        // `data-embed` is only ever produced by the sanitizer.
        val result = sanitizeHtml("""<a data-embed href="https://evil.example/x" onclick="x()">free video</a>""", articleUrl)
        assertEquals("""<a href="https://evil.example/x" rel="noopener noreferrer" target="_blank">free video</a>""", result)
    }

    @Test
    fun ar17_aTitleCannotInjectMarkupIntoTheRow() {
        val result = sanitizeHtml("""<iframe src="https://example.com/e" title="&lt;img src=x onerror=alert(1)&gt;"></iframe>""", articleUrl)
        assertFalse(result.contains("<img src=x"), result)
        assertEquals("<img src=x onerror=alert(1)>", embedRows("""<iframe src="https://example.com/e" title="&lt;img src=x onerror=alert(1)&gt;"></iframe>""").single().querySelector("[data-embed-title]")?.textContent)
    }

    @Test
    fun ar17_anArticleCannotCollideWithTheEmbedPlaceholders() {
        // Text that looks like the internal marker stays text; the real row still appears.
        val html = """<p>feedembed0_</p><iframe src="https://example.com/e"></iframe>"""
        val el = dom(html)
        assertEquals("feedembed0_", el.querySelector("p")?.textContent)
        assertEquals(1, el.querySelectorAll("a[data-embed]").length)
    }

    @Test
    fun ar17_twoEmbedsKeepTheirOwnRowsInOrder() {
        val html = """<iframe src="https://www.youtube.com/embed/dQw4w9WgXcQ"></iframe><p>x</p><iframe src="https://player.vimeo.com/video/42"></iframe>"""
        assertEquals(
            listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "https://vimeo.com/42"),
            embedRows(html).map { it.getAttribute("href") },
        )
    }

    // -------------------------------------------------------------------------
    // AR-19 — MathML (KaTeX output)
    // -------------------------------------------------------------------------

    /** James Sinclair's shape: KaTeX's MathML (with the TeX source as an annotation) next to its aria-hidden HTML copy. */
    private val katex =
        """<p>The cost is <span class="katex"><span class="katex-mathml"><math xmlns="http://www.w3.org/1998/Math/MathML"><semantics><mrow>""" +
            """<mi>O</mi><mo stretchy="false">(</mo><msup><mi>n</mi><mn>2</mn></msup><mo stretchy="false">)</mo></mrow>""" +
            """<annotation encoding="application/x-tex">O(n^2)</annotation></semantics></math></span>""" +
            """<span class="katex-html" aria-hidden="true"><span class="base"><span class="mord mathnormal">O</span>(n<span class="msupsub">2</span>)</span></span></span> in the worst case.</p>"""

    @Test
    fun ar19_theTexAnnotationIsNotShownNextToTheFormula() {
        // Was: "n2n^2" (and, with the aria-hidden copy, the formula three times).
        assertEquals("<p>The cost is O(n<sup>2</sup>) in the worst case.</p>", sanitizeHtml(katex))
        assertEquals(
            "n<sup>2</sup>",
            sanitizeHtml("""<math><semantics><mrow><msup><mi>n</mi><mn>2</mn></msup></mrow><annotation encoding="application/x-tex">n^2</annotation></semantics></math>"""),
        )
    }

    @Test
    fun ar19_annotationXmlIsDroppedToo() {
        val html = """<math><semantics><mi>x</mi><annotation-xml encoding="application/xhtml+xml"><p>x as html</p></annotation-xml></semantics></math>"""
        assertEquals("x", sanitizeHtml(html))
    }

    @Test
    fun ar19_indicesFractionsAndRootsKeepTheirMarks() {
        assertEquals("a<sub>i</sub>", sanitizeHtml("""<math><msub><mi>a</mi><mi>i</mi></msub></math>"""))
        assertEquals("x<sub>i</sub><sup>2</sup>", sanitizeHtml("""<math><msubsup><mi>x</mi><mi>i</mi><mn>2</mn></msubsup></math>"""))
        assertEquals("1/2", sanitizeHtml("""<math><mfrac><mn>1</mn><mn>2</mn></mfrac></math>"""))
        assertEquals("\u221Ax+1", sanitizeHtml("""<math><msqrt><mi>x</mi><mo>+</mo><mn>1</mn></msqrt></math>"""))
        // A compound exponent stays inside one <sup>.
        assertEquals("e<sup>x+1</sup>", sanitizeHtml("""<math><msup><mi>e</mi><mrow><mi>x</mi><mo>+</mo><mn>1</mn></mrow></msup></math>"""))
        // Self-closing token elements do not unbalance the tracking.
        assertEquals("ab<sup>2</sup>", sanitizeHtml("""<math><mi>a</mi><mspace width="1em"/><msup><mi>b</mi><mn>2</mn></msup></math>"""))
    }

    @Test
    fun ar19_noMathElementIsEverEmitted() {
        val result = sanitizeHtml(katex)
        for (tag in listOf("<math", "<mi", "<mn", "<mo", "<msup", "<semantics", "<mrow", "<annotation")) {
            assertFalse(result.contains(tag), "$tag in $result")
        }
        // Hostile attributes / content on MathML elements stay inert.
        val hostile = sanitizeHtml("""<math onclick="x()" href="javascript:alert(1)"><mi xlink:href="javascript:alert(1)">x</mi><annotation-xml><script>alert(1)</script></annotation-xml></math>""")
        assertEquals("x", hostile)
    }

    @Test
    fun ar19_anUnclosedAnnotationLosesOnlyItsOwnTag() {
        assertEquals("<p>a</p><p>kept</p>", sanitizeHtml("""<p>a</p><annotation encoding="x"><p>kept</p>"""))
    }

    // -------------------------------------------------------------------------
    // Review of category C
    // -------------------------------------------------------------------------

    /** Names of the attributes of every element of [html] once the browser has parsed it. */
    private fun attributeNames(html: String): Set<String> {
        val names = mutableSetOf<String>()
        val all = dom(html).querySelectorAll("*")
        for (i in 0 until all.length) {
            val el = all.item(i) as org.w3c.dom.Element
            for (j in 0 until el.attributes.length) names += el.attributes.item(j)!!.name
        }
        return names
    }

    @Test
    fun review_anIframeInsideAnAttributeValueCannotInjectAnAttribute() {
        // The reported exploit: the row's markup was spliced into `alt`, giving the img an `onerror`.
        val html = """<img src="missing.png" alt="<iframe src='https://evil.com/onerror=alert(1)//'></iframe>">"""
        val names = attributeNames(html)
        assertFalse("onerror" in names, "attributes: $names")
        assertFalse(names.any { it.startsWith("on") }, "attributes: $names")
        assertFalse(names.any { it.startsWith("data-embed") }, "no row may come out of an attribute: $names")
        val img = dom(html).querySelector("img")
        assertNotNull(img)
        assertNull(img.getAttribute("onerror"))
    }

    @Test
    fun review_anIframeInsideAnyAttributeOfAnyTagIsInert() {
        for (html in listOf(
            """<a href="https://example.com/x" title="<iframe src='https://evil.com/onerror=alert(1)//'></iframe>">link</a>""",
            """<p title='<video src="https://evil.com/x.mp4" onerror="alert(1)"></video>'>text</p>""",
            """<img src="a.png" title="<object data='https://evil.com/onerror=alert(1)//'></object>">""",
            """<span data-x="<iframe src='https://evil.com/'></iframe>"><iframe src="https://example.com/e"></iframe></span>""",
        )) {
            val names = attributeNames(html)
            assertFalse(names.any { it.startsWith("on") }, "$html -> $names")
            assertNull(dom(html).querySelector("iframe, object, video, [onerror]"), html)
        }
        // The real embed next to such an attribute still gets its row.
        assertEquals(
            1,
            embedRows("""<span data-x="<iframe src='https://evil.com/'></iframe>"><iframe src="https://example.com/e"></iframe></span>""").size,
        )
    }

    @Test
    fun review_aRealEmbedAfterATagWithAGreaterThanInItsAttributeStillGetsItsRow() {
        val rows = embedRows("""<p title="a > b"><iframe src="https://example.com/e"></iframe></p>""")
        assertEquals(1, rows.size)
        assertEquals("https://example.com/e", rows.single().getAttribute("href"))
    }

    @Test
    fun review_anEmbedInsideALinkDoesNotNestAnchors() {
        val html = """<a href="https://example.com/post" id="top"><iframe src="https://www.youtube.com/embed/dQw4w9WgXcQ"></iframe> Read more</a>"""
        val el = dom(html)
        assertNull(el.querySelector("a a"), sanitizeHtml(html, articleUrl))
        assertEquals(1, el.querySelectorAll("a[data-embed]").length)
        // The text after the video is still a working link to the post.
        val outer = (0 until el.querySelectorAll("a[href='https://example.com/post']").length)
            .map { el.querySelectorAll("a[href='https://example.com/post']").item(it) as org.w3c.dom.Element }
        assertTrue(outer.any { it.textContent?.contains("Read more") == true })
        // Reopening the anchor does not duplicate its id.
        assertTrue(Regex("""id="[^"]*top"""").findAll(sanitizeHtml(html, articleUrl)).count() <= 1)
    }

    @Test
    fun review_aRowAfterTheLinkHasClosedIsNotSplit() {
        val html = """<a href="https://example.com/post">Post</a><iframe src="https://example.com/e"></iframe><a href="https://example.com/b">B</a>"""
        val result = sanitizeHtml(html, articleUrl)
        assertEquals(3, Regex("""<a\b""").findAll(result).count(), result)
        assertFalse(result.contains("</a><a href=\"https://example.com/post\""), result)
    }

    @Test
    fun review_anEmbedWhoseAuthorityHidesAnotherHostGetsNoRow() {
        assertEquals(0, embedRows("""<iframe src="https://art19.com:x@evil.com/phish"></iframe>""").size)
        assertEquals(0, embedRows("""<iframe src="https://www.youtube.com@evil.com/embed/dQw4w9WgXcQ"></iframe>""").size)
        assertEquals(1, embedRows("""<iframe src="https://art19.com:8443/shows/x"></iframe>""").size)
    }

    @Test
    fun review_aTitleIsDecodedOnceOnTheWeb() {
        // The web reads the raw attribute, so it decodes exactly once: `&amp;lt;` is the text "&lt;".
        assertEquals(
            "Use &lt; for less-than",
            dom("""<img src="https://e.com/a.png" title="Use &amp;lt; for less-than">""").querySelector("[data-image-caption]")?.textContent,
        )
        assertEquals(
            "Use &lt; here",
            embedRows("""<iframe src="https://example.com/e" title="Use &amp;lt; here"></iframe>""").single().querySelector("[data-embed-title]")?.textContent,
        )
        assertEquals(
            "a & b",
            dom("""<img src="https://e.com/a.png" title="a &amp; b">""").querySelector("[data-image-caption]")?.textContent,
        )
    }

    @Test
    fun review_aMatrixKeepsItsCellsAndRowsApart() {
        // Same input as Android's test: cells split by a space, rows by a line break (`\n` on Android, `<br>` here).
        val html = """<math><mrow><mo>(</mo><mtable><mtr><mtd><mn>1</mn></mtd><mtd><mn>2</mn></mtd></mtr><mtr><mtd><mn>3</mn></mtd><mtd><mn>4</mn></mtd></mtr></mtable><mo>)</mo></mrow></math>"""
        assertEquals("(1 2<br>3 4)", sanitizeHtml(html))
    }
}
