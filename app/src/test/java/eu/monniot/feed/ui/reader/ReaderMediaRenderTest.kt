package eu.monniot.feed.ui.reader

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.assertHeightIsEqualTo
import eu.monniot.feed.ui.theme.FeedTheme
import eu.monniot.feed.shared.ArticleItem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Compose-level checks for the media segments of spec/ARTICLE_RENDERING_CASES.md category C.
 * Layout sizes are asserted here; what the images and rows *look* like is manual verification.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReaderMediaRenderTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun ar13_anIconIsNotStretchedToTheColumnWidth() {
        composeTestRule.setContent {
            FeedTheme {
                Column {
                    ReaderImage(ContentSegment.Image(src = "file:///does-not-exist-icon.png", alt = "Share", width = 32, height = 32))
                    ReaderImage(ContentSegment.Image(src = "file:///does-not-exist-photo.png", alt = "Photo"))
                }
            }
        }

        val images = composeTestRule.onAllNodesWithTag(READER_IMAGE_TAG)
        images[0].assertWidthIsEqualTo(32.dp)
        images[0].assertHeightIsEqualTo(32.dp)
        val photoWidth = images[1].fetchSemanticsNode().size.width
        val iconWidth = images[0].fetchSemanticsNode().size.width
        org.junit.Assert.assertTrue("a normal image fills the column ($photoWidth px), an icon does not ($iconWidth px)", photoWidth > iconWidth * 4)
    }

    @Test
    fun ar15_theCaptionIsShownUnderTheImage() {
        composeTestRule.setContent {
            FeedTheme {
                ReaderImage(ContentSegment.Image(src = "file:///does-not-exist.png", alt = "Alt", caption = "The punchline"))
            }
        }
        composeTestRule.onNodeWithTag(READER_IMAGE_CAPTION_TAG).assertTextEquals("The punchline")
        val image = composeTestRule.onNodeWithTag(READER_IMAGE_TAG).fetchSemanticsNode().boundsInRoot
        val caption = composeTestRule.onNodeWithTag(READER_IMAGE_CAPTION_TAG).fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue("caption ($caption) is below the image ($image)", caption.top >= image.bottom)
    }

    @Test
    fun ar15_noCaptionNodeWithoutATitle() {
        composeTestRule.setContent {
            FeedTheme { ReaderImage(ContentSegment.Image(src = "file:///does-not-exist.png", alt = "Alt")) }
        }
        composeTestRule.onNodeWithTag(READER_IMAGE_CAPTION_TAG).assertDoesNotExist()
    }

    @Test
    fun ar17_tappingAnEmbedRowOpensItsUrl() {
        val opened = mutableListOf<String>()
        val handler = object : UriHandler {
            override fun openUri(uri: String) { opened += uri }
        }
        val embed = ContentSegment.Embed(
            url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            title = "Never Gonna Give You Up",
            label = "▶ Watch on YouTube",
            host = "youtube.com",
            thumbnailUrl = "file:///does-not-exist-thumb.jpg",
        )
        composeTestRule.setContent {
            FeedTheme { CompositionLocalProvider(LocalUriHandler provides handler) { ReaderEmbed(embed) } }
        }

        composeTestRule.onNodeWithText("Never Gonna Give You Up").assertExists()
        composeTestRule.onNodeWithText("▶ Watch on YouTube").assertExists()
        composeTestRule.onNodeWithText("youtube.com").assertExists()
        composeTestRule.onNodeWithTag(READER_EMBED_THUMBNAIL_TAG, useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag(READER_EMBED_TAG).performClick()
        assertEquals(listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ"), opened)
    }

    @Test
    fun ar17_aGenericEmbedRowHasNoThumbnailAndNoTitleLine() {
        val embed = ContentSegment.Embed("https://speakerdeck.com/player/abc", null, "Open embed", "speakerdeck.com", null)
        composeTestRule.setContent { FeedTheme { ReaderEmbed(embed) } }
        composeTestRule.onNodeWithText("Open embed").assertExists()
        composeTestRule.onNodeWithTag(READER_EMBED_THUMBNAIL_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun ar17_theReaderShowsTheRowInPlaceOfTheIframe() {
        val article = ArticleItem(
            id = "1", title = "T",
            description = """<p>before</p><iframe src="https://www.youtube.com/embed/dQw4w9WgXcQ" title="Clip"></iframe><p>after</p>""",
            pubDate = "1h", source = "feed", url = "https://example.com/a", feedTitle = "F", excerpt = "x", minutesToRead = 1,
        )
        composeTestRule.setContent { FeedTheme { ReaderScreen(article = article, fontSize = 18, onBack = {}) } }
        composeTestRule.onNodeWithText("before").assertExists()
        composeTestRule.onNodeWithText("▶ Watch on YouTube").assertExists()
        composeTestRule.onNodeWithText("after").assertExists()
    }
}
