package eu.monniot.feed.web.ui.feed

import kotlinx.browser.document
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
}
