package eu.monniot.feed.ui.reader

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Content-level regression tests for [htmlToContentSegments] (spec/ARTICLE_RENDERING_CASES.md,
 * category D: AR-21, AR-24, AR-28, AR-29, AR-32). Pure JVM: the converter only builds
 * [androidx.compose.ui.text.AnnotatedString]s.
 */
class ReaderContentTest {

    private fun segments(html: String, baseUri: String = ""): List<ContentSegment> =
        htmlToContentSegments(html, Color.Blue, baseUri)

    private fun render(html: String): String =
        segments(html).joinToString("|") { seg ->
            when (seg) {
                is ContentSegment.Text -> seg.annotatedString.text
                else -> "<${seg::class.simpleName}>"
            }
        }

    @Test
    fun ar21_aPlainTextBodyKeepsItsNewlines() {
        // Minko Gechev shape. The web converts these to <p>/<br> (shared plainTextBodyToHtml); Android
        // already renders the lines, and the HTML form of the same body must render identically.
        val text = "First line\nsecond line\n\nNew paragraph"
        assertEquals("First line\nsecond line\n\nNew paragraph", render(text))
        assertEquals(
            "First line\nsecond line\n\nNew paragraph",
            render(eu.monniot.feed.shared.util.plainTextBodyToHtml(text)),
        )
    }
}
