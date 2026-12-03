package eu.monniot.feed.shared.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExcerptTest {

    // --- stripHtml ---

    @Test
    fun stripHtmlRemovesTags() {
        assertEquals("Hello world", stripHtml("<p>Hello <b>world</b></p>"))
    }

    @Test
    fun stripHtmlDecodesCommonEntities() {
        assertEquals("a & b", stripHtml("a &amp; b"))
        assertEquals("<tag>", stripHtml("&lt;tag&gt;"))
        assertEquals("\"quoted\"", stripHtml("&quot;quoted&quot;"))
    }

    @Test
    fun stripHtmlCollapseWhitespace() {
        val result = stripHtml("<p>  Hello   world  </p>")
        assertEquals("Hello world", result)
    }

    @Test
    fun stripHtmlEmptyInput() {
        assertEquals("", stripHtml(""))
        assertEquals("", stripHtml("   "))
    }

    @Test
    fun stripHtmlPlainTextUnchanged() {
        assertEquals("plain text", stripHtml("plain text"))
    }

    // --- excerpt ---

    @Test
    fun excerptReturnsFullTextWhenShort() {
        val text = "Short text"
        assertEquals(text, excerpt("<p>$text</p>"))
    }

    @Test
    fun excerptTruncatesLongText() {
        val longHtml = "<p>${"word ".repeat(100)}</p>"
        val result = excerpt(longHtml)
        assertTrue(result.length <= 181, "Excerpt should be ≤ 180 chars + ellipsis: ${result.length}")
        assertTrue(result.endsWith("…"), "Truncated excerpt should end with '…'")
    }

    @Test
    fun excerptDoesNotTruncateExactly180Chars() {
        val text = "a".repeat(180)
        val result = excerpt("<p>$text</p>")
        assertEquals(text, result)
        assertFalse(result.endsWith("…"))
    }

    @Test
    fun excerptTruncatesAt181Chars() {
        val text = "a".repeat(181)
        val result = excerpt("<p>$text</p>")
        assertTrue(result.endsWith("…"))
        assertEquals(181, result.length) // 180 chars + "…"
    }

    // --- minutesToRead ---

    @Test
    fun minutesToReadMinimumIsOne() {
        assertEquals(1, minutesToRead(""))
        assertEquals(1, minutesToRead("<p></p>"))
        assertEquals(1, minutesToRead("<p>Hello world</p>"))
    }

    @Test
    fun minutesToReadCalculatesCorrectly() {
        // 220 words = 1 minute, 440 words = 2 minutes
        val words440 = "word ".repeat(440).trim()
        assertEquals(2, minutesToRead("<p>$words440</p>"))
    }

    @Test
    fun minutesToReadRoundsDown() {
        // 439 words / 220 = 1 (integer division)
        val words439 = "word ".repeat(439).trim()
        assertEquals(1, minutesToRead("<p>$words439</p>"))
    }

    @Test
    fun minutesToReadForLongContent() {
        // 1100 words = 5 minutes
        val words1100 = "word ".repeat(1100).trim()
        assertEquals(5, minutesToRead("<p>$words1100</p>"))
    }

    // --- AR-25: entities, non-prose elements, reading time ---

    @Test
    fun ar25_namedAndNumericEntitiesAreDecoded() {
        // Design Milk / Stark Raving Finkle / ReLIFE shapes.
        assertEquals("It’s “quoted” … – —", stripHtml("It&rsquo;s &ldquo;quoted&rdquo; &hellip; &ndash; &mdash;"))
        assertEquals("It’s fine", stripHtml("It&#8217;s&nbsp;fine"))
        assertEquals("It’s don't ©", stripHtml("It&#x2019;s don&apos;t &copy;"))
        // Decoded once: the text "&lt;" survives a "&amp;lt;".
        assertEquals("&lt; <b>", stripHtml("&amp;lt; &lt;b&gt;"))
    }

    @Test
    fun ar25_styleScriptSvgTitleNoscriptAndCommentsAreDropped() {
        // ONGOING DEV / V8 / William Durand: the body starts with a stylesheet or a script.
        assertEquals("Real text", stripHtml("<style>.a { color: red; }</style><p>Real text</p>"))
        assertEquals("Real text", stripHtml("<script type=\"text/javascript\">var x = 1 < 2;</script>Real text"))
        assertEquals("Real text", stripHtml("<svg viewBox=\"0 0 1 1\"><title>Icon</title><path d=\"M0\"/></svg>Real text"))
        assertEquals("Real text", stripHtml("<noscript>enable js</noscript>Real text<!-- a comment -->"))
        assertEquals("a b", stripHtml("a<STYLE>x{}</STYLE> b"))
    }

    @Test
    fun ar25_anElementNothingClosesLosesOnlyItsTag() {
        assertEquals("keep this", stripHtml("<style>keep this"))
        assertEquals("a", stripHtml("a <p class=\"x"))
    }

    @Test
    fun ar25_aGreaterThanInsideAnAttributeDoesNotLeak() {
        assertEquals("forEach now", stripHtml("""<data-lsp lsp="Array&lt;User>.forEach(cb: (v) => void)">forEach</data-lsp> now"""))
        assertEquals("a < b and 2 > 1", stripHtml("a < b and 2 > 1"))
    }

    @Test
    fun ar25_excerptOfAStyleFirstBodyIsTheProse() {
        val html = "<style>body { margin: 0 }</style><script>var a = 1;</script><p>The &ldquo;real&rdquo; text.</p>"
        assertEquals("The “real” text.", excerpt(html))
    }

    @Test
    fun ar25_imageOnlyBodiesHaveAnEmptyExcerptAndReadAsOneMinute() {
        // xkcd / Design Milk shape.
        val html = "<p><img src=\"https://e.com/a.png\" title=\"punchline\" alt=\"x\"></p>"
        assertEquals("", excerpt(html))
        assertEquals(1, minutesToRead(html))
    }

    @Test
    fun ar25_cssAndJsAreNotCountedAsReadingTime() {
        val css = "a { color: red; } ".repeat(500)
        val js = "var x = 1; ".repeat(500)
        assertEquals(1, minutesToRead("<style>$css</style><script>$js</script><p>Two words</p>"))
        // And real prose still counts: 440 words = 2 minutes.
        val words440 = "word ".repeat(440).trim()
        assertEquals(2, minutesToRead("<style>$css</style><p>$words440</p>"))
    }

    @Test
    fun ar25_excerptNeverSplitsASurrogatePair() {
        val text = "a".repeat(179) + "😀" + "tail"
        val result = excerpt("<p>$text</p>")
        assertTrue(result.endsWith("…"))
        assertFalse(result.dropLast(1).last().isHighSurrogate())
    }
}
