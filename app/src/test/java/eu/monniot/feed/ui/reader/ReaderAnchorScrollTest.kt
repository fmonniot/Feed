package eu.monniot.feed.ui.reader

import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import eu.monniot.feed.shared.ArticleItem
import eu.monniot.feed.ui.theme.FeedTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tapping a footnote link scrolls the reader to the note (AR-09) instead of handing `#fn1` to the
 * system. Real Compose layout under Robolectric; the scroll *animation* and how the target lands on
 * a device are manual verification.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReaderAnchorScrollTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private fun article(html: String) = ArticleItem(
        id = "1", title = "T", description = html, pubDate = "1h",
        source = "feed", url = "https://example.com/a", feedTitle = "F", excerpt = "x", minutesToRead = 1,
    )

    @Test
    fun ar09_tappingAFootnoteLinkScrollsToTheNote() {
        val filler = (1..60).joinToString("") { "<p>filler paragraph number $it with some words in it</p>" }
        val html = """<p>claim<sup id="fnref1"><a href="#fn1">1</a></sup>.</p>$filler<ol><li id="fn1">the note itself</li></ol>"""
        val scrollState = ScrollState(0)
        val opened = mutableListOf<String>()

        composeTestRule.setContent {
            FeedTheme {
                ReaderScreen(
                    article = article(html), fontSize = 18, onBack = {},
                    scrollState = scrollState,
                    onOpenExternally = { opened += it },
                )
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(0, scrollState.value)

        // Tap the "1" of the footnote marker: find its box from the node's real text layout.
        val node = composeTestRule.onNodeWithText("claim", substring = true)
        val results = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        val box = layout.getBoundingBox(layout.layoutInput.text.text.indexOf('1'))
        node.performTouchInput { click(box.center) }
        composeTestRule.waitForIdle()

        assertTrue("reader must have scrolled to the note, value=${scrollState.value}", scrollState.value > 0)
        assertTrue("an in-page link must not be opened as a URL: $opened", opened.isEmpty())
    }
}
