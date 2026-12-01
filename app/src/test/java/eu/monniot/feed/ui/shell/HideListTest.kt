package eu.monniot.feed.ui.shell

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import eu.monniot.feed.shared.ArticleItem
import eu.monniot.feed.shared.data.Density
import eu.monniot.feed.ui.feed.ARTICLE_OPEN_BAR_TAG_PREFIX
import eu.monniot.feed.ui.feed.ArticleFilter
import eu.monniot.feed.ui.feed.FeedScreenContent
import eu.monniot.feed.ui.reader.READER_BACK_TAG
import eu.monniot.feed.ui.reader.READER_EMPTY_PANE_TAG
import eu.monniot.feed.ui.reader.READER_TEXT_COLUMN_TAG
import eu.monniot.feed.ui.reader.READER_TOGGLE_LIST_SHOW_ICON_TAG
import eu.monniot.feed.ui.reader.READER_TOGGLE_LIST_TAG
import eu.monniot.feed.ui.reader.ReaderScreen
import eu.monniot.feed.ui.theme.FeedTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #141 (Fold 8 phase 5, NAV-6): hide / show the article list beside the reader on the Expanded
 * inner screen. Drives the stateless [AdaptiveShellContent] with the real [FeedScreenContent] /
 * [ReaderScreen]; the harness plays the VM (selection) and `MainTabShell`'s saveable `listHidden`
 * flag. Mirrors the "hide list" checks of `scripts/shots/fold-interaction.mjs`.
 *
 * Robolectric's default density is 1px = 1dp, so bounds read back in dp directly.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HideListTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    /** Long enough that the list scrolls on a 704dp-high screen. */
    private val articles = (1..40).map { i ->
        ArticleItem(
            id = i.toString(),
            title = "Article $i",
            description = "<p>Body of article $i</p>",
            pubDate = "2h",
            source = "feed",
            url = "https://example.com/$i",
            feedTitle = "Test Feed",
            feedId = 1,
            author = "J. Doe",
            excerpt = "Excerpt $i",
            minutesToRead = 3,
        )
    }

    private class Probe {
        var selected: String? = null
        var hidden: Boolean = false
        var closeCount = 0
    }

    /** Test-controlled layout: flipping it recomposes the same shell, like a fold does. */
    private var layout by mutableStateOf(WindowLayout.Expanded)

    private fun setShell(
        initialLayout: WindowLayout = WindowLayout.Expanded,
        initialSelection: String? = null,
        initialHidden: Boolean = false,
    ): Probe {
        layout = initialLayout
        val probe = Probe()
        composeTestRule.setContent {
            FeedTheme {
                var route by remember { mutableStateOf(TabDestination.Unread.route) }
                var selected by remember { mutableStateOf(initialSelection) }
                // What MainTabShell holds: the saveable flag, above the layout switch.
                var listHidden by rememberSaveable { mutableStateOf(initialHidden) }
                val unread = remember {
                    mutableStateListOf<String>().apply {
                        addAll(articles.map { it.id } - setOfNotNull(initialSelection))
                    }
                }
                probe.selected = selected
                probe.hidden = listHidden
                val shown = articles.map { it.copy(isRead = it.id !in unread) }
                AdaptiveShellContent(
                    layout = layout,
                    currentRoute = route,
                    selectedArticle = shown.firstOrNull { it.id == selected },
                    onTabSelected = { route = it },
                    onCloseArticle = {
                        probe.closeCount++
                        selected = null
                    },
                    topBar = { TabScreenHeader(title = "Unread", subtitle = "${unread.size} articles") },
                    listHidden = listHidden,
                    onListHiddenChange = { listHidden = it },
                    reader = { article, variant, toggle ->
                        ReaderScreen(
                            article = article,
                            fontSize = 18,
                            onBack = { selected = null },
                            variant = variant,
                            onToggleList = toggle?.onToggle,
                            listHidden = toggle?.listHidden ?: false,
                        )
                    },
                ) {
                    if (route == TabDestination.Unread.route) {
                        FeedScreenContent(
                            articleItems = shown,
                            feedCount = 1,
                            feedsLoaded = true,
                            isRefreshing = false,
                            density = Density.Regular,
                            initialFilter = ArticleFilter.All,
                            selectedArticleId = selected,
                            highlightOpenArticle = layout == WindowLayout.Expanded,
                            onArticleClick = { id, _ ->
                                selected = id
                                unread.remove(id)
                            },
                            onMarkAsRead = { id -> unread.remove(id) },
                            onFirstRunPasteUrl = {},
                            onFirstRunImportOpml = {},
                            onBrowseAll = {},
                            onRefresh = {},
                        )
                    } else {
                        Box(Modifier.fillMaxSize().testTag(OTHER_TAB_TAG))
                    }
                }
            }
        }
        return probe
    }

    private fun bounds(tag: String) = composeTestRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    private fun inList(text: String) = hasText(text) and hasAnyAncestor(hasTestTag(CENTERED_COLUMN_TAG))

    private fun inReaderPane(text: String) = hasText(text) and hasAnyAncestor(hasTestTag(READER_PANE_TAG))

    private fun railItem(route: String) =
        hasTestTag(navItemTag(route)) and hasAnyAncestor(hasTestTag(NAV_RAIL_TAG))

    private fun toggle() = composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_TAG)

    private fun clickToggle() {
        toggle().performClick()
        composeTestRule.waitForIdle()
    }

    private fun scrollList(toIndex: Int) {
        composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(toIndex)
        composeTestRule.waitForIdle()
    }

    private fun assertListGone() {
        // Still composed (see composedButNotPlaced) but takes no space and draws nothing.
        composeTestRule.onNode(inList("Article 1")).assertIsNotDisplayed()
        composeTestRule.onNodeWithTag(LIST_PANE_DIVIDER_TAG).assertDoesNotExist()
    }

    // -----------------------------------------------------------------------

    /** The left chevron hides the list; the reader fills everything right of the rail with its 600dp column centred. */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun hide_removesTheListAndTheReaderFillsTheAreaRightOfTheRail() {
        val probe = setShell(initialSelection = "2")
        toggle().assertIsDisplayed().assertContentDescriptionEquals("Hide list")
        // With the list shown the reader pane is the 497dp remainder.
        val before = bounds(READER_PANE_TAG)
        assertEquals(933f - 76f - 360f, (before.right - before.left).value, 0.5f)

        clickToggle()

        assertTrue(probe.hidden)
        assertListGone()
        composeTestRule.onNodeWithTag(NAV_RAIL_TAG).assertIsDisplayed()
        val pane = bounds(READER_PANE_TAG)
        assertEquals("reader starts at the rail's right edge", 76f, pane.left.value, 0.5f)
        assertEquals(933f, pane.right.value, 0.5f)
        val column = bounds(READER_TEXT_COLUMN_TAG)
        assertEquals("text column capped at 600dp", 600f, (column.right - column.left).value, 0.5f)
        assertEquals(
            "text column centred in the pane",
            (pane.left.value + pane.right.value) / 2f,
            (column.left.value + column.right.value) / 2f,
            0.5f,
        )
        // Same article, same reader; the button now offers to bring the list back.
        composeTestRule.onNode(inReaderPane("Article 2")).assertIsDisplayed()
        toggle().assertContentDescriptionEquals("Show list")
        composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_SHOW_ICON_TAG, useUnmergedTree = true).assertIsDisplayed()
    }

    /** NAV-6: a rail round trip keeps the list hidden and the button still reads "Show list". */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun hidden_survivesARailRoundTrip() {
        val probe = setShell(initialSelection = "2")
        clickToggle()

        composeTestRule.onNode(railItem(TabDestination.Feeds.route)).performClick()
        composeTestRule.waitForIdle()
        // The flag is ignored on a tab without a reader pane, not cleared.
        composeTestRule.onNodeWithTag(OTHER_TAB_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_PANE_TAG).assertDoesNotExist()
        assertTrue(probe.hidden)
        assertEquals("2", probe.selected)

        composeTestRule.onNode(railItem(TabDestination.Unread.route)).performClick()
        composeTestRule.waitForIdle()

        assertListGone()
        composeTestRule.onNode(inReaderPane("Article 2")).assertIsDisplayed()
        toggle().assertContentDescriptionEquals("Show list")
        assertEquals(76f, bounds(READER_PANE_TAG).left.value, 0.5f)
    }

    /** The right chevron restores the list at the same scroll position with the open row still highlighted. */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun show_restoresTheListAtTheSameScrollPositionWithTheOpenRowHighlighted() {
        setShell()
        scrollList(25)
        composeTestRule.onNode(inList("Article 26")).assertIsDisplayed()
        composeTestRule.onNode(inList("Article 1")).assertDoesNotExist()
        composeTestRule.onNode(inList("Article 27")).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ARTICLE_OPEN_BAR_TAG_PREFIX + "27").assertExists()

        clickToggle() // left chevron (hide)
        assertListGone()
        // Hiding must not have disposed the list: the same rows are still composed.
        composeTestRule.onNode(inList("Article 27")).assertExists()
        composeTestRule.onNode(inList("Article 1")).assertDoesNotExist()

        clickToggle() // right chevron (show)

        composeTestRule.onNode(inList("Article 26")).assertIsDisplayed()
        composeTestRule.onNode(inList("Article 1")).assertDoesNotExist()
        composeTestRule.onNodeWithTag(ARTICLE_OPEN_BAR_TAG_PREFIX + "27").assertExists()
        composeTestRule.onNodeWithTag(LIST_PANE_DIVIDER_TAG).assertIsDisplayed()
        val list = bounds(CENTERED_COLUMN_TAG)
        assertEquals(360f, (list.right - list.left).value, 0.5f)
        toggle().assertContentDescriptionEquals("Hide list")
    }

    /** System back restores the list (same scroll position, row highlighted) and keeps the selection. */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun systemBack_restoresTheList() {
        val probe = setShell()
        scrollList(25)
        composeTestRule.onNode(inList("Article 27")).performClick()
        composeTestRule.waitForIdle()
        clickToggle()
        assertListGone()

        composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        composeTestRule.waitForIdle()

        assertFalse(probe.hidden)
        assertEquals("back restores the list, it does not clear the selection", "27", probe.selected)
        assertEquals(0, probe.closeCount)
        composeTestRule.onNode(inList("Article 26")).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ARTICLE_OPEN_BAR_TAG_PREFIX + "27").assertExists()
        toggle().assertContentDescriptionEquals("Hide list")
        composeTestRule.onNode(inReaderPane("Article 27")).assertIsDisplayed()
    }

    /** No selection: no toggle, and the list is always shown, even if the flag is set. */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun nothingSelected_hasNoToggle_andTheListIsAlwaysShown() {
        setShell()
        toggle().assertDoesNotExist()
        composeTestRule.onNode(inList("Article 1")).assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_EMPTY_PANE_TAG).assertIsDisplayed()
    }

    /** A stale flag (the selection was cleared while hidden, e.g. logout) must not hide the list. */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun staleFlagWithNothingSelected_doesNotHideTheList() {
        setShell(initialHidden = true)

        toggle().assertDoesNotExist()
        composeTestRule.onNode(inList("Article 1")).assertIsDisplayed()
        composeTestRule.onNodeWithTag(LIST_PANE_DIVIDER_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_EMPTY_PANE_TAG).assertIsDisplayed()
    }

    /** Folding to Medium ignores the flag (reader covers the pane, no toggle) and unfolding applies it again. */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun flag_isIgnoredOnMedium_andAppliesAgainBackInExpanded() {
        val probe = setShell(initialSelection = "2")
        clickToggle()
        assertListGone()

        layout = WindowLayout.Medium
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_BACK_TAG).assertIsDisplayed()
        toggle().assertDoesNotExist()
        assertTrue("not cleared by the fold", probe.hidden)

        layout = WindowLayout.Expanded
        composeTestRule.waitForIdle()
        assertListGone()
        toggle().assertContentDescriptionEquals("Show list")
        assertEquals("2", probe.selected)
    }

    /** Medium started with the flag already on behaves exactly as #140: reader over the pane, `‹` back to the list. */
    @Test
    @Config(qualifiers = "w704dp-h933dp-port")
    fun medium_withTheFlagSet_behavesAsBefore() {
        setShell(initialLayout = WindowLayout.Medium, initialSelection = "2", initialHidden = true)

        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()
        toggle().assertDoesNotExist()
        composeTestRule.onNodeWithTag(READER_BACK_TAG).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNode(inList("Article 1")).assertIsDisplayed()
    }

    private companion object {
        const val OTHER_TAB_TAG = "other_tab"
    }
}
