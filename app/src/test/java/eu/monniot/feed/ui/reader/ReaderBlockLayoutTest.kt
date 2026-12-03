package eu.monniot.feed.ui.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Lays the converter's output out with Compose's real text layout (Robolectric) and counts
 * the *visual lines* produced by hard breaks. This pins the interplay between `\n` and
 * paragraph-style boundaries (list items, quotes): a boundary breaks the line by itself and
 * a `\n` next to it adds a blank line, so the converter must not emit both.
 *
 * Only newline-driven line counts are asserted. Robolectric has no real font metrics, so
 * soft wrapping (and therefore the hanging indent's look) needs a device: manual verification.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReaderBlockLayoutTest {

    private fun visualLines(html: String): Int {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val measurer = TextMeasurer(createFontFamilyResolver(context), Density(2f), LayoutDirection.Ltr)
        val text = htmlToContentSegments(html, Color.Blue).filterIsInstance<ContentSegment.Text>().single().annotatedString
        return measurer.measure(
            text = text,
            style = TextStyle(fontSize = 16.sp, lineHeight = 26.sp),
            constraints = Constraints(maxWidth = 100_000),
        ).lineCount
    }

    @Test
    fun ar03_listItemsAreOneLineEach() {
        assertEquals(2, visualLines("<ul><li>a</li><li>b</li></ul>"))
    }

    @Test
    fun ar03_listIsSeparatedFromParagraphsByExactlyOneBlankLine() {
        // intro / blank / 1. a / 2. b / blank / after
        assertEquals(6, visualLines("<p>intro</p><ol><li>a</li><li>b</li></ol><p>after</p>"))
    }

    @Test
    fun ar03_nestedListAddsNoBlankLines() {
        assertEquals(3, visualLines("<ul><li>a<ul><li>b</li><li>c</li></ul></li></ul>"))
    }

    @Test
    fun ar03_paragraphsKeepOneBlankLineBetweenThem() {
        assertEquals(3, visualLines("<p>a</p><p>b</p>"))
    }

    @Test
    fun ar07_quoteIsSeparatedFromParagraphsByExactlyOneBlankLine() {
        // before / blank / quoted / blank / after
        assertEquals(5, visualLines("<p>before</p><blockquote><p>quoted</p></blockquote><p>after</p>"))
    }

    @Test
    fun ar07_quoteParagraphsKeepTheirGapAndNothingMore() {
        // a / blank / b
        assertEquals(3, visualLines("<blockquote><p>a</p><p>b</p></blockquote>"))
    }
}
