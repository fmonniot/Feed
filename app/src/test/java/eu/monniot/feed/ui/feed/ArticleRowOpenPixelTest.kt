package eu.monniot.feed.ui.feed

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import eu.monniot.feed.shared.ArticleItem
import eu.monniot.feed.shared.data.Density
import eu.monniot.feed.ui.theme.FeedColors
import eu.monniot.feed.ui.theme.FeedTheme
import eu.monniot.feed.ui.theme.LocalFeedColors
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #140: pixel-level check of the open-row styling ([ArticleRow]'s `isOpen`): a 2px accent bar on
 * the left edge over a `panel` background, versus the plain `bg` row. Uses Robolectric's NATIVE
 * graphics mode so `captureToImage` returns real pixels (the 2dp bar is 2px at the default
 * 1px = 1dp density).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ArticleRowOpenPixelTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val article = ArticleItem(
        id = "px-1",
        title = "Pixel Article",
        description = "<p>Content.</p>",
        pubDate = "1h ago",
        source = "feed",
        url = "https://example.com/1",
        feedTitle = "Feed One",
        isRead = true,
        minutesToRead = 4,
        excerpt = "Short excerpt.",
    )

    private lateinit var colors: FeedColors

    private fun render(isOpen: Boolean, isSelected: Boolean = false, selectionMode: Boolean = false): ImageBitmap {
        composeTestRule.setContent {
            FeedTheme {
                colors = LocalFeedColors.current
                ArticleRow(
                    article = article,
                    density = Density.Regular,
                    onClick = {},
                    isOpen = isOpen,
                    isSelected = isSelected,
                    selectionMode = selectionMode,
                    onToggleSelect = {},
                    modifier = Modifier.testTag("row"),
                )
            }
        }
        return composeTestRule.onNodeWithTag("row").captureToImage()
    }

    private fun ImageBitmap.pixel(x: Int, y: Int): Color = toPixelMap()[x, y]

    private fun assertColor(expected: Color, actual: Color) {
        assertEquals("red", expected.red, actual.red, 0.02f)
        assertEquals("green", expected.green, actual.green, 0.02f)
        assertEquals("blue", expected.blue, actual.blue, 0.02f)
    }

    @Test
    fun openRow_hasAnAccentBarOnTheLeftEdge_andAPanelBackground() {
        val image = render(isOpen = true)
        val y = image.height / 2

        assertColor(colors.accent, image.pixel(0, y))
        assertColor(colors.accent, image.pixel(1, y))
        // The bar is 2px: the third column is the panel background again.
        assertColor(colors.panel, image.pixel(2, y))
        assertColor(colors.panel, image.pixel(image.width - 3, y))
    }

    @Test
    fun plainRow_hasNoBar_andTheBgBackground() {
        val image = render(isOpen = false)
        val y = image.height / 2

        assertColor(colors.bg, image.pixel(0, y))
        assertColor(colors.bg, image.pixel(image.width - 3, y))
    }

    @Test
    fun multiSelectedRow_winsOverOpen_noBar_noPanel() {
        val image = render(isOpen = true, isSelected = true, selectionMode = true)
        val y = image.height / 2

        assertColor(colors.bg, image.pixel(0, y))
    }
}
