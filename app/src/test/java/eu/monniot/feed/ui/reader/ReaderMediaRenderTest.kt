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
import eu.monniot.feed.shared.util.pixelsToDp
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

    /** A `data:` URI of a solid [width] x [height] px PNG: a real image Coil can decode without a network. */
    private fun pngDataUri(width: Int, height: Int): String {
        val image = java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val bytes = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(image, "png", it) }.toByteArray()
        return "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(bytes)
    }

    @Test
    fun ar13_aDeclaredIconIsNotStretchedToTheColumnWidth() {
        composeTestRule.setContent {
            FeedTheme {
                Column {
                    ReaderImage(ContentSegment.Image(src = "file:///does-not-exist-icon.png", alt = "Share", width = 32, height = 32))
                }
            }
        }

        val icon = composeTestRule.onNodeWithTag(READER_IMAGE_TAG)
        icon.assertWidthIsEqualTo(32.dp)
        icon.assertHeightIsEqualTo(32.dp)
    }

    @Test
    fun review_anUndeclaredSmallImageIsShownAtItsNaturalSizeInDpOnceLoaded() {
        composeTestRule.setContent { FeedTheme { Column { ReaderImage(ContentSegment.Image(src = pngDataUri(40, 24), alt = "icon")) } } }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag(READER_IMAGE_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        val density = composeTestRule.density.density
        val node = composeTestRule.onNodeWithTag(READER_IMAGE_TAG)
        node.assertWidthIsEqualTo(pixelsToDp(40, density).dp)
        node.assertHeightIsEqualTo(pixelsToDp(24, density).dp)
    }

    @Test
    fun review_anUndeclaredLargeImageFillsTheColumnOnceLoaded() {
        composeTestRule.setContent { FeedTheme { Column { ReaderImage(ContentSegment.Image(src = pngDataUri(1200, 800), alt = "photo")) } } }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag(READER_IMAGE_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        val density = composeTestRule.density.density
        val widthPx = composeTestRule.onNodeWithTag(READER_IMAGE_TAG).fetchSemanticsNode().size.width
        org.junit.Assert.assertTrue("a large image fills the column ($widthPx px)", widthPx > 64 * density * 2)
    }

    @Test
    fun ar15_theCaptionIsShownUnderTheImage() {
        composeTestRule.setContent {
            FeedTheme {
                Column { ReaderImage(ContentSegment.Image(src = pngDataUri(200, 120), alt = "Alt", caption = "The punchline")) }
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag(READER_IMAGE_TAG).fetchSemanticsNodes().isNotEmpty()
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
