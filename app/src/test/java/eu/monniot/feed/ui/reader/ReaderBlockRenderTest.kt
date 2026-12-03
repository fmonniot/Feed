package eu.monniot.feed.ui.reader

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import eu.monniot.feed.shared.ArticleItem
import eu.monniot.feed.ui.theme.FeedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Compose-level checks for the block segments of spec/ARTICLE_RENDERING_CASES.md category A:
 * [ReaderTable] shows every cell of a [ContentSegment.Table] (AR-04) and the reader draws a rule
 * for `<hr>` (AR-05). The look (borders, header fill, scrolling, rule colour) is manual verification.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReaderBlockRenderTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun ar04_everyCellOfTheGridIsRendered() {
        val table = htmlToContentSegments(
            "<table><tr><th>go</th><th>c++</th></tr><tr><td>1</td><td>2</td></tr></table>",
            Color.Blue,
        ).single() as ContentSegment.Table

        composeTestRule.setContent { FeedTheme { ReaderTable(table = table, fontSize = 18) } }

        composeTestRule.onNodeWithTag(READER_TABLE_TAG).assertIsDisplayed()
        listOf("go", "c++", "1", "2").forEach { composeTestRule.onNodeWithText(it).assertIsDisplayed() }
    }

    @Test
    fun ar05_hrIsDrawnAsADividerBetweenTheParagraphs() {
        val article = ArticleItem(
            id = "1", title = "T", description = "<p>above</p><hr><p>below</p>", pubDate = "1h",
            source = "feed", url = "https://example.com/a", feedTitle = "F", excerpt = "x", minutesToRead = 1,
        )

        composeTestRule.setContent { FeedTheme { ReaderScreen(article = article, fontSize = 18, onBack = {}) } }

        composeTestRule.onNodeWithText("above").assertExists()
        composeTestRule.onNodeWithTag(READER_DIVIDER_TAG).assertExists()
        composeTestRule.onNodeWithText("below").assertExists()
    }

    @Test
    fun ar24_aBodyHeadingThatRepeatsTheTitleIsNotShownTwice() {
        // Marc Brooker shape: the body starts with the title as an <h1>.
        val article = ArticleItem(
            id = "1", title = "Why Cloud Matters", description = "<h1>Why Cloud  Matters</h1><p>The body text</p>",
            pubDate = "1h", source = "feed", url = "https://example.com/a", feedTitle = "F", excerpt = "x", minutesToRead = 1,
        )

        composeTestRule.setContent { FeedTheme { ReaderScreen(article = article, fontSize = 18, onBack = {}) } }

        composeTestRule.onNodeWithText("The body text").assertExists()
        // Only the reader's own title: the body heading is gone (it would be a second node).
        composeTestRule.onAllNodesWithText("Why Cloud Matters", substring = true).assertCountEquals(1)
    }

    @Test
    fun ar32_aWideCodeLineIsNotWrappedAndTheBlockIsRendered() {
        // A 300-character line in a 120dp column: with soft wrap it would be many visual lines.
        val wide = "val x = " + "veryLongIdentifier + ".repeat(15) + "1"
        val code = htmlToContentSegments("<pre><code>$wide\nsecond line</code></pre>", Color.Blue)
            .single() as ContentSegment.Text
        var lines = -1

        composeTestRule.setContent {
            FeedTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.width(120.dp)) {
                    ReaderCodeBlock(segment = code, fontSize = 18, onTextLayout = { lines = it.lineCount })
                }
            }
        }

        composeTestRule.onNodeWithTag(READER_CODE_TAG).assertExists()
        composeTestRule.runOnIdle { assertEquals("one line per source line, no soft wrapping", 2, lines) }
    }

    @Test
    fun ar32_readerScreenShowsAPreAsACodeBlock() {
        val article = ArticleItem(
            id = "1", title = "T", description = "<p>above</p><pre>x = 1</pre><p>below</p>", pubDate = "1h",
            source = "feed", url = "https://example.com/a", feedTitle = "F", excerpt = "x", minutesToRead = 1,
        )

        composeTestRule.setContent { FeedTheme { ReaderScreen(article = article, fontSize = 18, onBack = {}) } }

        composeTestRule.onNodeWithTag(READER_CODE_TAG).assertExists()
        composeTestRule.onNodeWithText("above").assertExists()
        composeTestRule.onNodeWithText("below").assertExists()
    }

    @Test
    fun review_theCodeTextIsTrackedBelowThePanelPadding() {
        // Anchor scrolling uses the tracked position: it must be the text's, not the panel's.
        val code = htmlToContentSegments("<pre>x = 1</pre>", Color.Blue).single() as ContentSegment.Text
        var textTop = -1f
        var density = 1f

        composeTestRule.setContent {
            FeedTheme {
                density = androidx.compose.ui.platform.LocalDensity.current.density
                ReaderCodeBlock(
                    segment = code, fontSize = 18,
                    textModifier = androidx.compose.ui.Modifier.onGloballyPositioned { textTop = it.positionInRoot().y },
                )
            }
        }
        composeTestRule.waitForIdle()

        val panelTop = composeTestRule.onNodeWithTag(READER_CODE_TAG).fetchSemanticsNode().boundsInRoot.top
        // 10dp of padding inside the panel (the panel itself sits below its own 8dp outer padding).
        assertEquals(10f * density, textTop - panelTop, 0.5f)
    }
}
