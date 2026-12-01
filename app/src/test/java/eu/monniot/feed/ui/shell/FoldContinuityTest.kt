package eu.monniot.feed.ui.shell

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import eu.monniot.feed.shared.ArticleItem
import eu.monniot.feed.shared.data.Density
import eu.monniot.feed.ui.feed.ARTICLE_OPEN_BAR_TAG_PREFIX
import eu.monniot.feed.ui.feed.ArticleFilter
import eu.monniot.feed.ui.feed.FeedScreenContent
import eu.monniot.feed.ui.reader.FONT_SIZE_PICKER_TAG
import eu.monniot.feed.ui.reader.fontSizeOptionTag
import eu.monniot.feed.ui.reader.READER_BACK_TAG
import eu.monniot.feed.ui.reader.READER_EMPTY_PANE_TAG
import eu.monniot.feed.ui.reader.READER_FONT_SIZE_BUTTON_TAG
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
 * #142 (Fold 8 phase 6, NAV-5): the VISUAL_SPEC *Fold continuity* table, one test per row.
 *
 * Folding recreates the Activity, so each scenario is "save instance state -> switch the layout ->
 * restore" via [StateRestorationTester.emulateSavedInstanceStateRestore], which throws the whole
 * composition away and builds it again from the saved registry, exactly as a recreated Activity
 * does. The harness stands in for `MainTabShell`'s wiring: the same [rememberShellState] holder
 * above [AdaptiveShellContent], a real tab `NavController` + `NavHost` inside it, and the real
 * [FeedScreenContent] / [ReaderScreen]. What survives in the real app because it lives in the
 * `FeedViewModel` (the selection, the font-size preference) lives in plain fields of this class,
 * outside the composition. Whatever the table promises must come back from saved state alone.
 *
 * The real-Activity path (qualifier change + `recreate()` on `MainActivity`) is
 * `MainActivityRecreationTest`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w933dp-h704dp-land")
class FoldContinuityTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val restoration = StateRestorationTester(composeTestRule)

    /** Long enough that the list and the reader both scroll. */
    private val articles = (1..40).map { i ->
        ArticleItem(
            id = i.toString(),
            title = "Article $i",
            description = (1..60).joinToString("") { p -> "<p>Paragraph $p of article $i. ${"Lorem ipsum ".repeat(12)}</p>" },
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

    // The ViewModel's part of the state: survives the "recreation" because it is outside the
    // composition.
    private var layout by mutableStateOf(WindowLayout.Compact)
    private var selected by mutableStateOf<String?>(null)
    private var fontSize by mutableIntStateOf(18)

    /** Whatever the latest composition handed out, to read state the UI does not expose. */
    private class Probe {
        lateinit var shell: ShellState
        var route: String = ""
    }

    private val probe = Probe()

    private fun setShell(initialLayout: WindowLayout, initialSelection: String? = null) {
        layout = initialLayout
        selected = initialSelection
        restoration.setContent {
            FeedTheme {
                val navController = rememberNavController()
                val entry by navController.currentBackStackEntryAsState()
                val route = entry?.destination?.route ?: TabDestination.Unread.route
                // What MainTabShell does first: the hoisted, saveable holder.
                val shell = rememberShellState(selected)
                probe.shell = shell
                probe.route = route
                AdaptiveShellContent(
                    layout = layout,
                    currentRoute = route,
                    selectedArticle = articles.firstOrNull { it.id == selected },
                    onTabSelected = { target ->
                        navController.navigate(target) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onCloseArticle = { selected = null },
                    topBar = { TabScreenHeader(title = "Unread", subtitle = "${articles.size} articles") },
                    listHidden = shell.listHidden.value,
                    onListHiddenChange = { shell.listHidden.value = it },
                    reader = { article, variant, toggle ->
                        ReaderScreen(
                            article = article,
                            fontSize = fontSize,
                            onFontSizeChange = { fontSize = it },
                            onBack = { selected = null },
                            variant = variant,
                            onToggleList = toggle?.onToggle,
                            listHidden = toggle?.listHidden ?: false,
                            scrollState = shell.readerScrollState,
                            fontPickerOpen = shell.fontPickerOpen,
                        )
                    },
                ) {
                    NavHost(navController, startDestination = TabDestination.Unread.route) {
                        composable(TabDestination.Unread.route) { List(ArticleFilter.Unread, shell.unreadListState) }
                        composable(TabDestination.All.route) { List(ArticleFilter.All, shell.allListState) }
                        composable(TabDestination.Feeds.route) { Box(Modifier.fillMaxSize().testTag("other_tab")) }
                    }
                }
            }
        }
    }

    @Composable
    private fun List(filter: ArticleFilter, listState: LazyListState) {
        FeedScreenContent(
            articleItems = articles,
            feedCount = 1,
            feedsLoaded = true,
            isRefreshing = false,
            density = Density.Regular,
            initialFilter = filter,
            selectedArticleId = selected,
            highlightOpenArticle = layout == WindowLayout.Expanded,
            onArticleClick = { id, _ -> selected = id },
            onRefresh = {},
            listState = listState,
        )
    }

    /** Folds / unfolds / rotates: new layout, then the Activity-recreation cycle. */
    private fun refold(to: WindowLayout) {
        layout = to
        restoration.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()
    }

    private fun scrollList(toIndex: Int) {
        composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(toIndex)
        composeTestRule.waitForIdle()
    }

    private fun scrollReader() {
        composeTestRule.onNode(hasScrollAction() and !hasScrollToIndexAction())
            .performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
    }

    private val readerScroll get() = probe.shell.readerScrollState.value
    private val unreadIndex get() = probe.shell.unreadListState.firstVisibleItemIndex

    private fun assertReaderPaneShows(id: String) {
        // The reader is scrolled, so its title is above the viewport: composed, not displayed.
        composeTestRule.onNode(
            hasText("Article $id") and hasAnyAncestor(hasTestTag(READER_PANE_TAG)),
        ).assertExists()
    }

    // -----------------------------------------------------------------------
    // Cover · reader open on X
    // -----------------------------------------------------------------------

    /** Cover · reader open on X -> inner landscape: list + reader, X selected, its row highlighted. */
    @Test
    fun coverReader_toInnerLandscape_listPlusReaderWithXHighlighted() {
        setShell(WindowLayout.Compact, initialSelection = null)
        scrollList(20)
        composeTestRule.onNode(hasText("Article 22")).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()
        scrollReader()
        val readerPos = readerScroll
        val listIndex = unreadIndex
        assertTrue("precondition: the reader is scrolled", readerPos > 0)
        assertEquals("precondition: the list is scrolled", 20, listIndex)

        refold(WindowLayout.Expanded)

        assertEquals("22", selected)
        composeTestRule.onNodeWithTag(READER_PANE_TAG).assertIsDisplayed()
        assertReaderPaneShows("22")
        composeTestRule.onNodeWithTag(ARTICLE_OPEN_BAR_TAG_PREFIX + "22").assertExists()
        assertEquals("list position survives", listIndex, unreadIndex)
        assertEquals("reader position survives", readerPos, readerScroll)
        assertEquals(TabDestination.Unread.route, probe.route)
    }

    /** Cover · reader open on X -> inner portrait: reader X pushed inside the pane; `‹` returns to the list. */
    @Test
    fun coverReader_toInnerPortrait_readerInThePaneWithBack() {
        setShell(WindowLayout.Compact)
        scrollList(15)
        composeTestRule.onNode(hasText("Article 17")).performClick()
        composeTestRule.waitForIdle()
        scrollReader()
        val readerPos = readerScroll
        assertTrue(readerPos > 0)

        refold(WindowLayout.Medium)

        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(NAV_RAIL_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_BACK_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_TAG).assertDoesNotExist()
        composeTestRule.onNode(hasText("Article 17") and hasAnyAncestor(hasTestTag(READER_OVERLAY_TAG)))
            .assertExists()
        assertEquals("reader position survives", readerPos, readerScroll)

        // `‹` returns to the list, which is where the user left it.
        composeTestRule.onNodeWithTag(READER_BACK_TAG).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertDoesNotExist()
        assertEquals(15, unreadIndex)
    }

    // -----------------------------------------------------------------------
    // Cover · list
    // -----------------------------------------------------------------------

    /** Cover · list -> inner landscape: list + the empty reader pane (READ-6), position kept. */
    @Test
    fun coverList_toInnerLandscape_listPlusEmptyReaderPane() {
        setShell(WindowLayout.Compact)
        scrollList(12)

        refold(WindowLayout.Expanded)

        composeTestRule.onNodeWithTag(READER_EMPTY_PANE_TAG).assertIsDisplayed()
        assertEquals(12, unreadIndex)
        assertEquals(null, selected)
    }

    // -----------------------------------------------------------------------
    // Inner landscape · X selected / nothing selected / list hidden
    // -----------------------------------------------------------------------

    /** Inner landscape · X selected -> cover: the list with reader X pushed on top; back returns to the list. */
    @Test
    fun landscapeSelected_toCover_readerPushedOnTheList_backReturnsToTheList() {
        setShell(WindowLayout.Expanded)
        scrollList(18)
        composeTestRule.onNode(hasText("Article 20")).performClick()
        composeTestRule.waitForIdle()
        scrollReader()
        val readerPos = readerScroll
        assertTrue(readerPos > 0)

        refold(WindowLayout.Compact)

        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TAB_BAR_TAG).assertDoesNotExist()
        assertEquals("reader position survives", readerPos, readerScroll)

        composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(TAB_BAR_TAG).assertIsDisplayed()
        assertEquals("the list is where it was", 18, unreadIndex)
    }

    /** Inner landscape · nothing selected -> cover: the list. */
    @Test
    fun landscapeNothingSelected_toCover_isJustTheList() {
        setShell(WindowLayout.Expanded)
        scrollList(9)

        refold(WindowLayout.Compact)

        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(READER_PANE_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(TAB_BAR_TAG).assertIsDisplayed()
        assertEquals(9, unreadIndex)
    }

    /**
     * Inner landscape · X open, list hidden -> cover (and inner portrait): reader X pushed, back
     * returns to the list; unfolding / rotating back to landscape restores the hidden list.
     */
    @Test
    fun landscapeHiddenList_toCoverAndPortrait_andBackToLandscape_isStillHidden() {
        setShell(WindowLayout.Expanded)
        scrollList(10)
        composeTestRule.onNode(hasText("Article 12")).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_TAG).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(LIST_PANE_DIVIDER_TAG).assertDoesNotExist()
        assertTrue(probe.shell.listHidden.value)

        // -> cover: reader pushed (the hide flag is inert here)
        refold(WindowLayout.Compact)
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()
        assertTrue("the flag is kept, not cleared", probe.shell.listHidden.value)

        // -> inner portrait: reader pushed inside the pane
        refold(WindowLayout.Medium)
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_BACK_TAG).assertIsDisplayed()

        // -> inner landscape again: still hidden, reader fills the area right of the rail
        refold(WindowLayout.Expanded)
        composeTestRule.onNodeWithTag(READER_PANE_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(LIST_PANE_DIVIDER_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_TAG).assertIsDisplayed()
        assertTrue(probe.shell.listHidden.value)
        assertEquals("12", selected)

        // And back at the cover the list is one back press away at its old position.
        refold(WindowLayout.Compact)
        composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertDoesNotExist()
        assertEquals(10, unreadIndex)
    }

    // -----------------------------------------------------------------------
    // Inner portrait <-> landscape
    // -----------------------------------------------------------------------

    /** Inner portrait <-> landscape: same tab, same article, same positions; only the arrangement changes. */
    @Test
    fun portraitToLandscapeAndBack_sameTabSameArticle() {
        setShell(WindowLayout.Medium)
        scrollList(14)
        composeTestRule.onNode(hasText("Article 16")).performClick()
        composeTestRule.waitForIdle()
        scrollReader()
        val readerPos = readerScroll
        assertTrue(readerPos > 0)

        refold(WindowLayout.Expanded)
        assertReaderPaneShows("16")
        assertEquals(readerPos, readerScroll)
        assertEquals(14, unreadIndex)

        refold(WindowLayout.Medium)
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()
        assertEquals(readerPos, readerScroll)
        assertEquals("16", selected)
    }

    // -----------------------------------------------------------------------
    // Active tab, per-tab list positions, flags
    // -----------------------------------------------------------------------

    /** The active tab and each tab's own list position survive; All is not reset to Unread's position. */
    @Test
    fun activeTabAndPerTabListPositionsSurvive() {
        setShell(WindowLayout.Expanded)
        scrollList(8)
        composeTestRule.onNode(hasTestTag(navItemTag(TabDestination.All.route)) and hasAnyAncestor(hasTestTag(NAV_RAIL_TAG)))
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(TabDestination.All.route, probe.route)
        scrollList(25)
        assertEquals(25, probe.shell.allListState.firstVisibleItemIndex)

        refold(WindowLayout.Compact)

        assertEquals("the All tab is still the active one", TabDestination.All.route, probe.route)
        assertEquals(25, probe.shell.allListState.firstVisibleItemIndex)
        assertEquals("Unread keeps its own position", 8, unreadIndex)
    }

    /** The shell-owned sheet flags and the reader's `Aa` popover survive a fold. */
    @Test
    fun sheetFlagsAndFontPopoverSurviveAFold() {
        setShell(WindowLayout.Compact)
        composeTestRule.onNode(hasText("Article 3")).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(READER_FONT_SIZE_BUTTON_TAG).performClick()
        composeTestRule.onNodeWithTag(FONT_SIZE_PICKER_TAG).assertIsDisplayed()
        composeTestRule.runOnIdle {
            probe.shell.showAddFeedDialog.value = true
            probe.shell.showNewCategorySheet.value = true
            probe.shell.showMarkAllReadDialog.value = true
        }

        refold(WindowLayout.Expanded)

        composeTestRule.onNodeWithTag(FONT_SIZE_PICKER_TAG).assertIsDisplayed()
        assertTrue(probe.shell.showAddFeedDialog.value)
        assertTrue(probe.shell.showNewCategorySheet.value)
        assertTrue(probe.shell.showMarkAllReadDialog.value)

        // Another article starts with the popover closed and at the top.
        composeTestRule.runOnIdle { selected = "4" }
        composeTestRule.waitForIdle()
        assertFalse(probe.shell.fontPickerOpen.value)
        assertEquals(0, readerScroll)
    }

    /** The new font size is global state: the reader shows it after a fold, nothing is "local". */
    @Test
    fun pickedFontSizeIsStillInForceAfterAFold() {
        setShell(WindowLayout.Compact)
        composeTestRule.onNode(hasText("Article 3")).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(READER_FONT_SIZE_BUTTON_TAG).performClick()
        composeTestRule.onNodeWithTag(fontSizeOptionTag(22)).performClick()
        assertEquals("the reader reported it to the (VM-backed) preference", 22, fontSize)

        refold(WindowLayout.Expanded)

        assertEquals(22, fontSize)
        composeTestRule.onNodeWithTag(READER_FONT_SIZE_BUTTON_TAG).performClick()
        composeTestRule.onNodeWithTag(fontSizeOptionTag(22)).assertIsSelected()
    }

    /** System back with the popover open closes the popover only, in every layout that has a covering reader. */
    @Test
    fun systemBackWithThePopoverOpen_closesOnlyThePopover() {
        setShell(WindowLayout.Compact)
        composeTestRule.onNode(hasText("Article 3")).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(READER_FONT_SIZE_BUTTON_TAG).performClick()

        composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(FONT_SIZE_PICKER_TAG).assertDoesNotExist()
        assertEquals("the reader stays open", "3", selected)
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()
    }
}
