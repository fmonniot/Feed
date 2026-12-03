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

    // --- AR-24: the title repeated as the first block ---

    @Test
    fun ar24_aLeadingH1WithTheTitleIsDropped() {
        // Marc Brooker 1535 shape.
        assertEquals(
            "<p>Body</p>",
            dropLeadingTitle("<h1>Why Cloud   Matters</h1>\n<p>Body</p>", "Why Cloud Matters"),
        )
    }

    @Test
    fun ar24_h2AndPAreDroppedToo_withEntitiesCaseAndCurlyQuotes() {
        assertEquals("<p>x</p>", dropLeadingTitle("<h2 class=\"t\">Tom &amp; Jerry&#8217;s</h2><p>x</p>", "tom & jerry's"))
        assertEquals("<p>x</p>", dropLeadingTitle("<p><strong>The morning paper</strong></p><p>x</p>", "The Morning Paper"))
        assertEquals("<p>x</p>", dropLeadingTitle("<!-- c --> <h1><a href=\"/p\">A “b” — c</a></h1><p>x</p>", "A \"b\" - c"))
    }

    @Test
    fun ar24_onlyTheFirstBlockIsConsidered() {
        val html = "<p>Intro</p><h1>Title</h1><p>x</p>"
        assertEquals(html, dropLeadingTitle(html, "Title"))
        val twice = "<h1>Title</h1><h1>Title</h1><p>x</p>"
        assertEquals("<h1>Title</h1><p>x</p>", dropLeadingTitle(twice, "Title"))
    }

    @Test
    fun ar24_aDifferentHeadingStays() {
        val html = "<h1>Title, part two</h1><p>x</p>"
        assertEquals(html, dropLeadingTitle(html, "Title"))
        assertEquals("<p>x</p>", dropLeadingTitle("<h1>Titles</h1><p>x</p>", "Titles"))
        assertEquals("<h1>Titles</h1><p>x</p>", dropLeadingTitle("<h1>Titles</h1><p>x</p>", "Title"))
    }

    @Test
    fun ar24_aBodyThatWouldBecomeEmptyIsKept() {
        val onlyTitle = "<h1>Title</h1>"
        assertEquals(onlyTitle, dropLeadingTitle(onlyTitle, "Title"))
        assertEquals(onlyTitle + "<p> </p>", dropLeadingTitle(onlyTitle + "<p> </p>", "Title"))
        // ...but an image after it is content.
        assertEquals("<img src=\"a.png\">", dropLeadingTitle("<h1>Title</h1><img src=\"a.png\">", "Title"))
    }

    @Test
    fun ar24_aParagraphHoldingAnImageIsNotATitle() {
        val html = "<p><img src=\"a.png\" alt=\"Title\"></p><p>x</p>"
        assertEquals(html, dropLeadingTitle(html, "Title"))
    }

    @Test
    fun ar24_untitledAndBlankTitlesNeverMatch() {
        val html = "<h1>Untitled</h1><p>x</p>"
        assertEquals(html, dropLeadingTitle(html, "Untitled"))
        assertEquals(html, dropLeadingTitle(html, ""))
    }

    @Test
    fun ar24_articleBodyHtmlCombinesBothFixes() {
        assertEquals("<p>x</p>", articleBodyHtml("<h1>T</h1><p>x</p>", "T"))
        assertEquals("<p>a<br>b</p>", articleBodyHtml("a\nb", "T"))
    }

    // --- review of category D ---

    @Test
    fun review_angleBracketsThatAreNotTagsStayPlainText() {
        assertEquals(
            "<p>Use List&lt;String&gt; here</p><p>Next paragraph</p>",
            plainTextBodyToHtml("Use List<String> here\n\nNext paragraph"),
        )
        assertEquals("<p>Mail &lt;john@example.com&gt;<br>bye</p>", plainTextBodyToHtml("Mail <john@example.com>\nbye"))
        assertEquals("<p>a &lt;b</p>", plainTextBodyToHtml("a <b"))
        assertTrue(isPlainTextBody("a <b"))
        assertTrue(isPlainTextBody("x <scripts> y"))
    }

    @Test
    fun review_realHtmlStillCountsAsMarkup() {
        for (html in listOf(
            "<p>a</p>", "a<br>b", "a<br/>b", "a <B>b</B>", "x</p>", "<!-- c -->", "<!DOCTYPE html><p>a",
            "<img src=x>", "<a href=\"u\">l</a>", "<h2 class=\"t\">T</h2>", "<div\nclass=a>x", "<table><tr><td>1",
        )) {
            assertFalse(isPlainTextBody(html), html)
            assertEquals(html, plainTextBodyToHtml(html))
        }
    }

    @Test
    fun review_aTitleBlockWithAnIdIsAnAnchorTargetAndStays() {
        val html = "<h1 id=\"top\">Title</h1><p>x</p>"
        assertEquals(html, dropLeadingTitle(html, "Title"))
        assertEquals("<p>x</p>", dropLeadingTitle("<h1 class=\"id\" data-id=\"1\">Title</h1><p>x</p>", "Title"))
    }

    @Test
    fun review_theRestOfAnHtmlBodyIsNotTurnedIntoPlainText() {
        // The source wraps its lines: dropping the title block must not turn them into hard <br>s.
        val body = "<h1>Title</h1>\nSome wrapped\ntext"
        assertEquals("Some wrapped\ntext", articleBodyHtml(body, "Title"))
        // A real plain-text body is still converted.
        assertEquals("<p>Some wrapped<br>text</p>", articleBodyHtml("Some wrapped\ntext", "Title"))
    }
}
