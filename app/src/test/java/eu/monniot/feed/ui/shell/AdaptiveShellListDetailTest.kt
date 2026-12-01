package eu.monniot.feed.ui.shell

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import eu.monniot.feed.shared.ArticleItem
import eu.monniot.feed.shared.data.Density
import eu.monniot.feed.ui.feed.ARTICLE_OPEN_BAR_TAG_PREFIX
import eu.monniot.feed.ui.feed.ArticleFilter
import eu.monniot.feed.ui.feed.FeedScreenContent
import eu.monniot.feed.ui.reader.READER_BACK_TAG
import eu.monniot.feed.ui.reader.READER_EMPTY_PANE_TAG
import eu.monniot.feed.ui.reader.READER_EMPTY_PANE_TEXT
import eu.monniot.feed.ui.reader.READER_TOGGLE_LIST_TAG
import eu.monniot.feed.ui.reader.ReaderScreen
import eu.monniot.feed.ui.theme.FeedTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #140 (Fold 8 phase 4): Unread / All as list-detail on the Expanded inner screen (list 360dp +
 * reader pane, NAV-3, FEED-9, READ-6) and as push-inside-the-pane on Medium (NAV-4). Mirrors the
 * checks of `scripts/shots/fold-interaction.mjs` against the stateless [AdaptiveShellContent] with
 * the real [FeedScreenContent] / [ReaderScreen]. The harness plays the part of the VM: opening a
 * row selects it and marks it read, and the Unread list keeps the selected article (the VM's
 * `ArticleFilter.UnreadOnly(keepArticleId)`), so FEED-9's drop-out-on-next-open is exercised.
 *
 * Robolectric's default density is 1px = 1dp, so bounds read back in dp directly.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdaptiveShellListDetailTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val articles = (1..6).map { i ->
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

    /** What the harness observed through the shell's callbacks. */
    private class Probe {
        var selected: String? = null
        var route: String = TabDestination.Unread.route
        var closeCount = 0
    }

    /**
     * Renders the shell for [layout]. [initialUnreadIds] are the unread articles (default: all);
     * the harness filters Unread like the VM does (unread, plus the selected one).
     */
    private fun setShell(
        layout: WindowLayout,
        initialRoute: String = TabDestination.Unread.route,
        initialSelection: String? = null,
        initialUnreadIds: Set<String> = articles.map { it.id }.toSet() - setOfNotNull(initialSelection),
        items: List<ArticleItem> = articles,
        feedCount: Int = 1,
    ): Probe {
        val probe = Probe()
        composeTestRule.setContent {
            FeedTheme {
                var route by remember { mutableStateOf(initialRoute) }
                var selected by remember { mutableStateOf(initialSelection) }
                val unread = remember { mutableStateListOf<String>().apply { addAll(initialUnreadIds) } }
                probe.selected = selected
                probe.route = route
                val shown = items.map { it.copy(isRead = it.id !in unread) }
                val selectedArticle = shown.firstOrNull { it.id == selected }
                AdaptiveShellContent(
                    layout = layout,
                    currentRoute = route,
                    selectedArticle = selectedArticle,
                    onTabSelected = { route = it },
                    onCloseArticle = {
                        probe.closeCount++
                        selected = null
                    },
                    topBar = {
                        TabScreenHeader(
                            title = if (route == TabDestination.All.route) "All" else "Unread",
                            subtitle = "${unread.size} articles",
                        )
                    },
                    reader = { article, variant ->
                        ReaderScreen(
                            article = article,
                            fontSize = 18,
                            onBack = { selected = null },
                            variant = variant,
                        )
                    },
                ) {
                    if (route == TabDestination.Unread.route || route == TabDestination.All.route) {
                        FeedScreenContent(
                            articleItems = shown,
                            feedCount = feedCount,
                            feedsLoaded = true,
                            isRefreshing = false,
                            density = Density.Regular,
                            initialFilter = if (route == TabDestination.All.route) ArticleFilter.All else ArticleFilter.Unread,
                            selectedArticleId = selected,
                            highlightOpenArticle = layout == WindowLayout.Expanded,
                            onArticleClick = { id, _ ->
                                selected = id
                                unread.remove(id)
                            },
                            onMarkAsRead = { id -> unread.remove(id) },
                            onFirstRunPasteUrl = {},
                            onFirstRunImportOpml = {},
                            onBrowseAll = { route = TabDestination.All.route },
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

    private fun inReaderPane(text: String) =
        hasText(text) and hasAnyAncestor(hasTestTag(READER_PANE_TAG))

    private fun inReaderOverlay(text: String) =
        hasText(text) and hasAnyAncestor(hasTestTag(READER_OVERLAY_TAG))

    private fun railItem(route: String) =
        hasTestTag(navItemTag(route)) and hasAnyAncestor(hasTestTag(NAV_RAIL_TAG))

    // -----------------------------------------------------------------------
    // Expanded: list-detail (NAV-3, FEED-9, READ-6)
    // -----------------------------------------------------------------------

    /** READ-6: nothing is auto-selected; the reader pane shows the empty state beside the list. */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_onArrival_showsTheListAndTheEmptyReaderPane() {
        val probe = setShell(WindowLayout.Expanded)

        composeTestRule.onNodeWithText("Article 1").assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_EMPTY_PANE_TAG).assertIsDisplayed()
        composeTestRule.onNode(hasText(READER_EMPTY_PANE_TEXT) and hasAnyAncestor(hasTestTag(READER_PANE_TAG)))
            .assertIsDisplayed()
        assertNull("nothing is auto-selected", probe.selected)
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(NAV_RAIL_TAG).assertIsDisplayed()
    }

    /** The panes: rail 76 | list 360 (1px right border) | reader fills the remaining 497. */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_panesAreLaidOutRailListReader() {
        setShell(WindowLayout.Expanded)

        val list = bounds(CENTERED_COLUMN_TAG)
        val reader = bounds(READER_PANE_TAG)
        val divider = bounds(LIST_PANE_DIVIDER_TAG)
        assertEquals(76f, list.left.value, 0.5f)
        assertEquals(360f, (list.right - list.left).value, 0.5f)
        assertEquals(76f + 360f, reader.left.value, 0.5f)
        assertEquals(933f, reader.right.value, 0.5f)
        assertEquals(1f, (divider.right - divider.left).value, 0.5f)
        assertEquals(76f + 360f - 1f, divider.left.value, 0.5f)
    }

    /** NAV-3: tapping a row shows it in the reader pane while the list stays, row highlighted, no ✓. */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_tappingARow_opensItBesideTheList_andHighlightsTheRow() {
        val probe = setShell(WindowLayout.Expanded)
        val checksBefore = composeTestRule.onAllNodesWithText("✓").fetchSemanticsNodes().size
        assertTrue("several unread rows show their check", checksBefore >= 3)

        composeTestRule.onNodeWithText("Article 2").performClick()
        composeTestRule.waitForIdle()

        assertEquals("2", probe.selected)
        // The reader pane shows it (title in the body) in the SideBySide variant ...
        composeTestRule.onNode(inReaderPane("Article 2")).assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_EMPTY_PANE_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(READER_BACK_TAG).assertDoesNotExist()
        // ... while the list stays: the open row is highlighted and has no ✓, other rows keep theirs.
        composeTestRule.onNodeWithText("Article 3").assertIsDisplayed()
        composeTestRule.onNodeWithTag(ARTICLE_OPEN_BAR_TAG_PREFIX + "2").assertExists()
        composeTestRule.onNodeWithTag(ARTICLE_OPEN_BAR_TAG_PREFIX + "3").assertDoesNotExist()
        composeTestRule.onAllNodesWithText("✓").assertCountEquals(checksBefore - 1)
    }

    /** FEED-9: opening another article lets the previous one drop out of Unread; the count decrements. */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_openingASecondArticle_dropsTheFirstFromUnread() {
        setShell(WindowLayout.Expanded)
        composeTestRule.onNodeWithText("6 articles").assertIsDisplayed()

        composeTestRule.onNodeWithText("Article 1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("5 articles").assertIsDisplayed()
        // Still listed (and open) until another article is opened.
        composeTestRule.onNode(hasText("Article 1") and hasAnyAncestor(hasTestTag(CENTERED_COLUMN_TAG))).assertIsDisplayed()

        composeTestRule.onNodeWithText("Article 2").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("4 articles").assertIsDisplayed()
        composeTestRule.onNode(hasText("Article 1") and hasAnyAncestor(hasTestTag(CENTERED_COLUMN_TAG)))
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag(ARTICLE_OPEN_BAR_TAG_PREFIX + "2").assertExists()
        composeTestRule.onNode(inReaderPane("Article 2")).assertIsDisplayed()
    }

    /** Mark-read via ✓ never selects (VISUAL_SPEC: "Marking a row read does not select it"). */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_markingARowRead_doesNotSelectIt() {
        val probe = setShell(WindowLayout.Expanded)

        // The first ✓ belongs to the first row.
        composeTestRule.onAllNodesWithText("✓")[0].performClick()
        composeTestRule.waitForIdle()

        assertNull(probe.selected)
        composeTestRule.onNodeWithTag(READER_EMPTY_PANE_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithText("5 articles").assertIsDisplayed()
    }

    /** NAV-3: a rail round trip to Feeds and back shows the same article; Feeds has no reader pane. */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_railRoundTrip_keepsTheSelection() {
        val probe = setShell(WindowLayout.Expanded)
        composeTestRule.onNodeWithText("Article 2").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNode(railItem(TabDestination.Feeds.route)).performClick()
        composeTestRule.waitForIdle()

        assertEquals(TabDestination.Feeds.route, probe.route)
        assertEquals("selection survives the tab switch", "2", probe.selected)
        assertEquals(0, probe.closeCount)
        composeTestRule.onNodeWithTag(OTHER_TAB_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_PANE_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertDoesNotExist()

        composeTestRule.onNode(railItem(TabDestination.Unread.route)).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNode(inReaderPane("Article 2")).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ARTICLE_OPEN_BAR_TAG_PREFIX + "2").assertExists()
    }

    /** The selection is shared by Unread and All (one open article, as in the story board). */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_switchingBetweenUnreadAndAll_keepsTheOpenArticle() {
        val probe = setShell(WindowLayout.Expanded)
        composeTestRule.onNodeWithText("Article 3").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNode(railItem(TabDestination.All.route)).performClick()
        composeTestRule.waitForIdle()

        assertEquals("3", probe.selected)
        composeTestRule.onNode(inReaderPane("Article 3")).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ARTICLE_OPEN_BAR_TAG_PREFIX + "3").assertExists()
    }

    /** Decision: back in Expanded is normal back behaviour; it never clears the selection. */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_systemBack_doesNotClearTheSelection() {
        val probe = setShell(WindowLayout.Expanded, initialSelection = "2")
        composeTestRule.onNode(inReaderPane("Article 2")).assertIsDisplayed()

        composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        composeTestRule.waitForIdle()

        assertEquals("2", probe.selected)
        assertEquals(0, probe.closeCount)
    }

    /** No hide-list button until #141 wires a toggle: nothing dead ships in the reader top bar. */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_readerHasNoHideListButtonUntilItIsWired() {
        setShell(WindowLayout.Expanded, initialSelection = "2")

        composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_TAG).assertDoesNotExist()
    }

    /** A fold into Expanded with a selection: the selected article shows in the pane, row highlighted. */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_withAnInitialSelection_showsItHighlighted() {
        setShell(WindowLayout.Expanded, initialSelection = "4")

        composeTestRule.onNode(inReaderPane("Article 4")).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ARTICLE_OPEN_BAR_TAG_PREFIX + "4").assertExists()
    }

    // -----------------------------------------------------------------------
    // Expanded: big mid-pane states span list + reader (moved here from #143)
    // -----------------------------------------------------------------------

    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_inboxZero_replacesBothPanes_andSpansTheAreaRightOfTheRail() {
        setShell(
            WindowLayout.Expanded,
            items = articles,
            initialUnreadIds = emptySet(),
            feedCount = 3,
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("You're caught up.").assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_PANE_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(READER_EMPTY_PANE_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(LIST_PANE_DIVIDER_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(NAV_RAIL_TAG).assertIsDisplayed()
        // The pane is the whole 857dp right of the rail, not the 360dp list ...
        val pane = bounds(CENTERED_COLUMN_TAG)
        assertEquals(76f, pane.left.value, 0.5f)
        assertEquals(933f - 76f, (pane.right - pane.left).value, 0.5f)
        // ... and the state is centred in it (76 + 857/2).
        val title = composeTestRule.onNodeWithText("You're caught up.").getUnclippedBoundsInRoot()
        assertEquals(76f + 857f / 2f, (title.left.value + title.right.value) / 2f, 1.5f)
    }

    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_firstRun_replacesBothPanes() {
        setShell(WindowLayout.Expanded, items = emptyList(), initialUnreadIds = emptySet(), feedCount = 0)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Start by adding a feed.").assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_PANE_TAG).assertDoesNotExist()
        val pane = bounds(CENTERED_COLUMN_TAG)
        assertEquals(933f - 76f, (pane.right - pane.left).value, 0.5f)
    }

    /** Leaving the state brings the split back (the report resets when the state leaves). */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_afterTheBigStateGoesAway_theSplitReturns() {
        setShell(WindowLayout.Expanded, initialUnreadIds = emptySet(), feedCount = 3)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("You're caught up.").assertIsDisplayed()

        composeTestRule.onNodeWithText("Browse all articles").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(READER_PANE_TAG).assertIsDisplayed()
        assertEquals(360f, (bounds(CENTERED_COLUMN_TAG).let { it.right - it.left }).value, 0.5f)
    }

    /** Medium has one pane anyway: the big state fills it and nothing special happens. */
    @Test
    @Config(qualifiers = "w704dp-h933dp-port")
    fun medium_inboxZero_fillsThePane() {
        setShell(WindowLayout.Medium, initialUnreadIds = emptySet(), feedCount = 3)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("You're caught up.").assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_PANE_TAG).assertDoesNotExist()
    }

    // -----------------------------------------------------------------------
    // Medium: push inside the pane (NAV-4, FEED-9)
    // -----------------------------------------------------------------------

    @Test
    @Config(qualifiers = "w704dp-h933dp-port")
    fun medium_startsOnTheList_withNoReaderPane() {
        setShell(WindowLayout.Medium)

        composeTestRule.onNodeWithText("Article 1").assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_PANE_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(READER_EMPTY_PANE_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertDoesNotExist()
        val list = bounds(CENTERED_COLUMN_TAG)
        assertEquals(704f - 76f, (list.right - list.left).value, 0.5f)
    }

    /** NAV-4: tap -> reader with `‹ {feed}` replaces the list in the pane, rail stays, no hide-list. */
    @Test
    @Config(qualifiers = "w704dp-h933dp-port")
    fun medium_tappingARow_pushesTheReaderInsideThePane() {
        val probe = setShell(WindowLayout.Medium)

        composeTestRule.onNodeWithText("Article 2").performClick()
        composeTestRule.waitForIdle()

        assertEquals("2", probe.selected)
        composeTestRule.onNodeWithTag(NAV_RAIL_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()
        val reader = bounds(READER_OVERLAY_TAG)
        assertEquals("the reader covers the pane right of the rail", 76f, reader.left.value, 0.5f)
        assertEquals(704f - 76f, (reader.right - reader.left).value, 0.5f)
        composeTestRule.onNode(inReaderOverlay("‹ Test Feed")).assertIsDisplayed()
        composeTestRule.onNode(inReaderOverlay("Article 2")).assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(READER_PANE_TAG).assertDoesNotExist()
        // No open-row highlight: the list isn't visible while the reader is open.
        composeTestRule.onNodeWithTag(ARTICLE_OPEN_BAR_TAG_PREFIX + "2").assertDoesNotExist()
    }

    /** FEED-9 (below 840dp): `‹` returns to the list and the opened article has dropped out of Unread. */
    @Test
    @Config(qualifiers = "w704dp-h933dp-port")
    fun medium_backChevron_returnsToTheList_withoutTheOpenedArticle() {
        val probe = setShell(WindowLayout.Medium)
        composeTestRule.onNodeWithText("Article 2").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNode(inReaderOverlay("‹ Test Feed")).performClick()
        composeTestRule.waitForIdle()

        assertNull(probe.selected)
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithText("5 articles").assertIsDisplayed()
        composeTestRule.onNodeWithText("Article 1").assertIsDisplayed()
        composeTestRule.onNodeWithText("Article 2").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w704dp-h933dp-port")
    fun medium_systemBack_closesTheReader() {
        val probe = setShell(WindowLayout.Medium, initialSelection = "2")
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()

        composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        composeTestRule.waitForIdle()

        assertNull(probe.selected)
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertDoesNotExist()
    }

    /** NAV-4: a rail tap while a reader is open lands on the destination with the selection cleared. */
    @Test
    @Config(qualifiers = "w704dp-h933dp-port")
    fun medium_railTap_withAReaderOpen_switchesTabAndClearsTheSelection() {
        val probe = setShell(WindowLayout.Medium)
        composeTestRule.onNodeWithText("Article 3").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()

        composeTestRule.onNode(railItem(TabDestination.Settings.route)).performClick()
        composeTestRule.waitForIdle()

        assertEquals(TabDestination.Settings.route, probe.route)
        assertNull(probe.selected)
        assertEquals(1, probe.closeCount)
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(OTHER_TAB_TAG).assertIsDisplayed()
    }

    /** A selection carried over from Expanded stays dormant under Feeds / Settings on Medium. */
    @Test
    @Config(qualifiers = "w704dp-h933dp-port")
    fun medium_aSelectionUnderFeeds_doesNotCoverTheTab() {
        val probe = setShell(
            WindowLayout.Medium,
            initialRoute = TabDestination.Feeds.route,
            initialSelection = "2",
        )

        composeTestRule.onNodeWithTag(OTHER_TAB_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertDoesNotExist()
        assertNotNull(probe.selected)
    }

    private companion object {
        const val OTHER_TAB_TAG = "other_tab"
    }
}
