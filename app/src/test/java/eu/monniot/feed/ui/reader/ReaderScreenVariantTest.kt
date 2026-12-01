package eu.monniot.feed.ui.reader

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.unit.dp
import eu.monniot.feed.shared.ArticleItem
import eu.monniot.feed.ui.theme.FeedColors
import eu.monniot.feed.ui.theme.FeedTheme
import eu.monniot.feed.ui.theme.LocalFeedColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #140: the three [ReaderVariant]s (Fold 8 adaptive layout) — Push (Compact), PaneWithBack
 * (Medium) and SideBySide (Expanded): back chevron vs hide-list button, no top-bar bottom border
 * beside the list, 32/32/56 vs 24/24/80 body padding and the 600dp text-column cap. Hosts the
 * reader in a box of the pane width under test (Robolectric default density: 1px = 1dp). NATIVE
 * graphics so the top-bar border can be read back from real pixels.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w933dp-h704dp-land")
class ReaderScreenVariantTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var colors: FeedColors

    private val article = ArticleItem(
        id = "7",
        title = "Variant Article",
        description = "<p>Body paragraph.</p>",
        pubDate = "2h ago",
        source = "feed",
        url = "https://example.com/7",
        feedTitle = "Test Feed",
        feedId = 1,
        author = "J. Doe",
        excerpt = "A dek.",
        minutesToRead = 3,
    )

    private fun setReader(
        variant: ReaderVariant,
        hostWidthDp: Int = 857,
        onBack: () -> Unit = {},
        onToggleList: (() -> Unit)? = null,
        listHidden: Boolean = false,
    ) {
        composeTestRule.setContent {
            FeedTheme {
                colors = LocalFeedColors.current
                Box(Modifier.width(hostWidthDp.dp).fillMaxHeight()) {
                    ReaderScreen(
                        article = article,
                        fontSize = 18,
                        onBack = onBack,
                        variant = variant,
                        onToggleList = onToggleList,
                        listHidden = listHidden,
                    )
                }
            }
        }
    }

    private fun textColumn() = composeTestRule.onNodeWithTag(READER_TEXT_COLUMN_TAG).getUnclippedBoundsInRoot()

    // -----------------------------------------------------------------------
    // Back chevron vs hide-list button
    // -----------------------------------------------------------------------

    @Test
    fun push_hasTheBackChevron_withTheNewGlyph() {
        setReader(ReaderVariant.Push)

        composeTestRule.onNodeWithText("‹ Test Feed").assertIsDisplayed().assertHasClickAction()
        composeTestRule.onNodeWithTag(READER_BACK_TAG).assertIsDisplayed()
        composeTestRule.onAllNodesWithText("← Test Feed").assertCountEquals(0)
        composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_TAG).assertDoesNotExist()
    }

    @Test
    fun paneWithBack_hasTheBackChevron_andNeverTheHideListButton() {
        var backs = 0
        // Even with a toggle wired, only SideBySide shows it.
        setReader(ReaderVariant.PaneWithBack, hostWidthDp = 628, onBack = { backs++ }, onToggleList = {})

        composeTestRule.onNodeWithText("‹ Test Feed").performClick()

        assertEquals(1, backs)
        composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_TAG).assertDoesNotExist()
    }

    @Test
    fun sideBySide_hasNoBack_andShowsTheFeedNameAsPlainText() {
        setReader(ReaderVariant.SideBySide)

        composeTestRule.onNodeWithTag(READER_BACK_TAG).assertDoesNotExist()
        composeTestRule.onAllNodesWithText("‹ Test Feed").assertCountEquals(0)
        composeTestRule.onNodeWithText("Test Feed").assertIsDisplayed().assertHasNoClickAction()
    }

    /** The button is rendered only when #141's callback is wired: no dead control ships. */
    @Test
    fun sideBySide_hasNoHideListButton_whenNoToggleIsWired() {
        setReader(ReaderVariant.SideBySide, onToggleList = null)

        composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Hide list").assertDoesNotExist()
    }

    @Test
    fun sideBySide_hideListButton_firesTheToggle_andReadsHideList() {
        var toggles = 0
        setReader(ReaderVariant.SideBySide, onToggleList = { toggles++ })

        composeTestRule.onNodeWithContentDescription("Hide list").assertIsDisplayed()
        // A left chevron icon (not the old "⇤" text glyph), sized like the neighbouring glyphs.
        composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_HIDE_ICON_TAG, useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_SHOW_ICON_TAG, useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onAllNodesWithText("⇤").assertCountEquals(0)
        val icon = composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_HIDE_ICON_TAG, useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertEquals(20f, (icon.right - icon.left).value, 0.5f)
        assertEquals(20f, (icon.bottom - icon.top).value, 0.5f)
        val button = composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_TAG).getUnclippedBoundsInRoot()
        assertEquals("same 32dp chrome as the text buttons", 32f, (button.bottom - button.top).value, 0.5f)
        composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_TAG).performClick()

        assertEquals(1, toggles)
    }

    @Test
    fun sideBySide_withTheListHidden_theButtonReadsShowList() {
        setReader(ReaderVariant.SideBySide, onToggleList = {}, listHidden = true)

        composeTestRule.onNodeWithContentDescription("Show list").assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_SHOW_ICON_TAG, useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_HIDE_ICON_TAG, useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onAllNodesWithText("⇥").assertCountEquals(0)
    }

    @Test
    fun sideBySide_keepsTheActionCluster() {
        setReader(ReaderVariant.SideBySide, onToggleList = {})

        composeTestRule.onNodeWithText("↩").assertExists()
        composeTestRule.onNodeWithText("Aa").assertExists()
        composeTestRule.onNodeWithText("↗ Open").assertExists()
    }

    // -----------------------------------------------------------------------
    // System back
    // -----------------------------------------------------------------------

    @Test
    fun paneWithBack_systemBack_invokesOnBack() {
        var backs = 0
        setReader(ReaderVariant.PaneWithBack, hostWidthDp = 628, onBack = { backs++ })

        composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        composeTestRule.waitForIdle()

        assertEquals(1, backs)
    }

    /** Expanded: the list is on screen, so back keeps its normal meaning and never closes the reader. */
    @Test
    fun sideBySide_systemBack_doesNotInvokeOnBack() {
        var backs = 0
        setReader(ReaderVariant.SideBySide, onBack = { backs++ })

        composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        composeTestRule.waitForIdle()

        assertEquals(0, backs)
    }

    // -----------------------------------------------------------------------
    // Body: padding + 600dp text-column cap
    // -----------------------------------------------------------------------

    @Test
    fun push_bodyIsUncapped_with24dpSidePadding() {
        setReader(ReaderVariant.Push)

        val column = textColumn()
        assertEquals(24f, column.left.value, 0.5f)
        assertEquals(857f - 48f, (column.right - column.left).value, 0.5f)
    }

    /** VISUAL_SPEC measure: with the list hidden the cap engages, 600dp centred in the 857dp area. */
    @Test
    fun sideBySide_capsTheTextColumnAt600dp_andCentresIt() {
        setReader(ReaderVariant.SideBySide, hostWidthDp = 857)

        val column = textColumn()
        assertEquals(600f, (column.right - column.left).value, 0.5f)
        assertEquals((857f - 600f) / 2f, column.left.value, 0.5f)
    }

    /** With the list shown (497dp pane) the cap does not engage: 497 - 2 * 32 = 433dp. */
    @Test
    fun sideBySide_beside360dpList_columnIsPaneLimited_with32dpPadding() {
        setReader(ReaderVariant.SideBySide, hostWidthDp = 933 - 76 - 360)

        val column = textColumn()
        assertEquals(32f, column.left.value, 0.5f)
        assertEquals(497f - 64f, (column.right - column.left).value, 0.5f)
    }

    /** Medium: 628dp pane -> 564dp column, cap not reached, 32dp padding. */
    @Test
    fun paneWithBack_inTheMediumPane_columnIs564dp() {
        setReader(ReaderVariant.PaneWithBack, hostWidthDp = 628)

        val column = textColumn()
        assertEquals(32f, column.left.value, 0.5f)
        assertEquals(564f, (column.right - column.left).value, 0.5f)
    }

    @Test
    fun paneWithBack_capsAt600dp_inAWiderHost() {
        setReader(ReaderVariant.PaneWithBack, hostWidthDp = 857)

        assertEquals(600f, (textColumn().let { it.right - it.left }).value, 0.5f)
    }

    // -----------------------------------------------------------------------
    // Top-bar bottom border: present on Push / PaneWithBack, absent beside the list
    // -----------------------------------------------------------------------

    /** Reads the last pixel row of the top bar, mid-width (clear of the back text and the buttons). */
    private fun topBarBottomEdge(): Pair<Color, Color> {
        val image = composeTestRule.onNodeWithTag(READER_TOP_BAR_TAG).captureToImage().toPixelMap()
        return image[image.width / 2, image.height - 1] to colors.bg
    }

    private fun Color.differsFrom(other: Color) =
        kotlin.math.abs(red - other.red) + kotlin.math.abs(green - other.green) + kotlin.math.abs(blue - other.blue) > 0.03f

    @Test
    fun push_topBarHasABottomBorder() {
        setReader(ReaderVariant.Push)
        val (edge, bg) = topBarBottomEdge()
        assertTrue("Push top bar draws its 1px bottom border", edge.differsFrom(bg))
    }

    @Test
    fun paneWithBack_topBarHasABottomBorder() {
        setReader(ReaderVariant.PaneWithBack, hostWidthDp = 628)
        val (edge, bg) = topBarBottomEdge()
        assertTrue("PaneWithBack top bar draws its 1px bottom border", edge.differsFrom(bg))
    }

    @Test
    fun sideBySide_topBarHasNoBottomBorder() {
        setReader(ReaderVariant.SideBySide)
        val (edge, bg) = topBarBottomEdge()
        assertFalse("SideBySide top bar has no bottom border", edge.differsFrom(bg))
    }
}
