package eu.monniot.feed.web.ui.feed

import kotlinx.browser.document
import org.w3c.dom.HTMLElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Tag scanning in [sanitizeHtml] (spec/ARTICLE_RENDERING_CASES.md AR-30): a `>` inside a quoted
 * attribute value does not end a tag, tag names end at a delimiter, and the strip passes only match
 * real tags. Inputs are shaped after the production articles (Ben Lesh's `<data-lsp>`, Dan Luu's
 * `<abbr title>`).
 */
class ReaderPaneTagScanTest {

    private fun dom(html: String, baseUrl: String? = null): HTMLElement {
        val el = document.createElement("div") as HTMLElement
        el.innerHTML = sanitizeHtml(html, baseUrl)
        return el
    }

    @Test
    fun ar30_dataLspTooltipWithAGreaterThanDoesNotLeakIntoTheText() {
        // Ben Lesh 14585-14589: the signature used to appear in the body after the first `>`.
        val input = """<p>Call <data-lsp lsp="(method) Array&lt;User>.forEach(callbackfn: (value: User) => void): void">forEach</data-lsp> now</p>"""
        assertEquals("<p>Call forEach now</p>", sanitizeHtml(input))
    }

    @Test
    fun ar30_abbrTitleWithAGreaterThanIsKeptWhole() {
        // Dan Luu 6119.
        val el = dom("""<p><abbr title="a > b">AB</abbr> rest</p>""")
        val abbr = el.querySelector("abbr")
        assertNotNull(abbr)
        assertEquals("a > b", abbr.getAttribute("title"))
        assertEquals("AB rest", el.textContent)
    }

    @Test
    fun ar30_singleQuotedValueAndAnUnquotedOneAfterIt() {
        assertEquals(
            "<p>x</p>",
            sanitizeHtml("""<p data-x='a > b' data-y=c>x</p>"""),
        )
    }

    @Test
    fun ar30_theImageCaptionKeepsTheTextAfterAGreaterThan() {
        // AR-15's known limitation: `title="a -> b"` was truncated at the `>`.
        val el = dom("""<img src="https://e.com/a.png" title="a -> b and more" alt="x">""")
        assertEquals("a -> b and more", el.querySelector("[data-image-caption]")?.textContent)
        assertEquals(1, el.querySelectorAll("img").length)
        assertEquals("", el.textContent?.replace("a -> b and more", ""))
    }

    @Test
    fun ar30_aHiddenElementWithAGreaterThanInAnAttributeIsStillDropped() {
        assertEquals("<p>kept</p>", sanitizeHtml("""<span title="a > b" style="display:none">SECRET</span><p>kept</p>"""))
    }

    @Test
    fun ar30_anAnchorTargetBehindAGreaterThanIsFound() {
        val input = """<p><a href="#n1">1</a></p><span title="x > y" id="n1">note</span>"""
        val result = sanitizeHtml(input)
        assertTrue(result.contains("href=\"#article-anchor-n1\""), result)
        assertTrue(result.contains("id=\"article-anchor-n1\""), result)
    }

    @Test
    fun ar30_tagNamesEndAtADelimiter() {
        // `<b-x>` is a custom element, not `<b>`; `<scriptfoo>` is not a script.
        assertEquals("<p>ab</p>", sanitizeHtml("<p><b-x>a</b-x><scriptfoo>b</scriptfoo></p>"))
        assertEquals("<p>x</p>y", sanitizeHtml("<p>x</p><scriptfoo>y</scriptfoo>"))
    }

    @Test
    fun ar30_aRealScriptIsStillStrippedWhateverItsClosingTagLooksLike() {
        assertEquals("<p>a</p><p>b</p>", sanitizeHtml("<p>a</p><script>alert(1)</script ><p>b</p>"))
        assertEquals("<p>a</p><p>b</p>", sanitizeHtml("<p>a</p><SCRIPT src=\"x\">alert(1)</Script\n><p>b</p>"))
    }

    @Test
    fun ar30_aScriptTagIsNotFoundInsideAnAttributeValue() {
        // The old pass cut from the middle of the attribute to the next `</script>`.
        val result = sanitizeHtml("""<p>a</p><img src="https://e.com/a.png" alt="<script>">b<p>c</p>""")
        assertTrue(result.contains("<img "), result)
        assertTrue(result.contains("<p>c</p>"), result)
        assertFalse(result.contains("<script"), result)
    }

    @Test
    fun ar30_aTagPrefixedByScriptDoesNotSwallowTheArticle() {
        val result = sanitizeHtml("<p>a</p><scripts>b</scripts><p>c</p>")
        assertEquals("<p>a</p>b<p>c</p>", result)
    }

    @Test
    fun ar30_anUnbalancedScriptStillStripsToTheEndOfTheDocument() {
        // Pinned on purpose (browsers do the same): nothing after an unclosed <script> is shown.
        val result = sanitizeHtml("<p>a</p><script>alert(1)<p>b</p>")
        assertEquals("<p>a</p>", result)
    }

    @Test
    fun ar30_aTagThatNeverEndsIsDropped() {
        assertEquals("<p>a</p>", sanitizeHtml("""<p>a</p><img src="x" onerror="alert(1)"""))
    }

    @Test
    fun ar30_aStrayQuoteDoesNotSwallowTheRestOfTheArticle() {
        // The quote never closes: fall back to the first `>` as before instead of losing the article.
        val result = sanitizeHtml("""<p class="oops>kept</p><p>also kept</p>""")
        assertTrue(result.contains("also kept"), result)
    }

    @Test
    fun ar30_attributeValuesAreStillOnlyEmittedEscaped() {
        val result = sanitizeHtml("""<a href="https://e.com/?a=1&b=<2>" onclick="x>y">l</a>""")
        assertFalse(result.contains("onclick"), result)
        assertFalse(result.contains("<2>"), result)
        assertEquals(1, dom(result).querySelectorAll("a").length)
    }

    @Test
    fun ar30_listAttributesAreReadByNameNotBySubstring() {
        // `reversed` / `open` / `start` inside another attribute's value must not count.
        assertEquals("<ol><li>a</li></ol>", sanitizeHtml("""<ol title="reversed start=5"><li>a</li></ol>"""))
        assertEquals("<details>x</details>", sanitizeHtml("""<details title="not open">x</details>"""))
        assertEquals("<ol start=\"3\" reversed><li>a</li></ol>", sanitizeHtml("""<ol reversed start=3><li>a</li></ol>"""))
    }

    @Test
    fun ar30_videoSourceWithAGreaterThanInItsAttributesStillGivesARow() {
        val result = sanitizeHtml("""<video controls><source title="a > b" src="https://e.com/v.mp4"></video>""")
        assertTrue(result.contains("https://e.com/v.mp4"), result)
    }
}
