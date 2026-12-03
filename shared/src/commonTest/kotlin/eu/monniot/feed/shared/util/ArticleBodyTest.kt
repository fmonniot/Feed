package eu.monniot.feed.shared.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ArticleBodyTest {

    @Test
    fun ar21_singleNewlinesBecomeLineBreaksAndBlankLinesParagraphs() {
        // Minko Gechev shape (16266, 16284, ...): plain text, no tags.
        val body = "First line\nsecond line\n\nNew paragraph\n\n\nAnother one"
        assertEquals(
            "<p>First line<br>second line</p><p>New paragraph</p><p>Another one</p>",
            plainTextBodyToHtml(body),
        )
    }

    @Test
    fun ar21_windowsLineEndingsAndPaddingAreNormalised() {
        assertEquals("<p>a<br>b</p><p>c</p>", plainTextBodyToHtml("\r\n a \r\n b \r\n\r\n c \r\n"))
    }

    @Test
    fun ar21_angleBracketsInPlainTextAreEscapedAndEntitiesAreKept() {
        assertEquals("<p>1 &lt; 2 &amp;&amp; 3 &gt; 2</p>", plainTextBodyToHtml("1 < 2 &amp;&amp; 3 > 2"))
    }

    @Test
    fun ar21_aBodyWithMarkupIsReturnedUnchanged() {
        val html = "<p>a\nb</p>"
        assertEquals(html, plainTextBodyToHtml(html))
        assertEquals("a\n<br>b", plainTextBodyToHtml("a\n<br>b"))
        assertEquals("x\n<!-- c -->", plainTextBodyToHtml("x\n<!-- c -->"))
    }

    @Test
    fun ar21_blankBodyStaysAsItIs() {
        assertEquals("", plainTextBodyToHtml(""))
        assertEquals("  \n ", plainTextBodyToHtml("  \n "))
        assertFalse(isPlainTextBody(""))
        assertTrue(isPlainTextBody("just text"))
    }
}
