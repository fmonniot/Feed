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
}
