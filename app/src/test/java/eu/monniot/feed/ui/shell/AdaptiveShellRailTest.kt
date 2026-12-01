package eu.monniot.feed.ui.shell

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import eu.monniot.feed.shared.ArticleItem
import eu.monniot.feed.shared.FeedUiItem
import eu.monniot.feed.shared.data.Density
import eu.monniot.feed.shared.data.KeepArticles
import eu.monniot.feed.shared.data.RefreshInterval
import eu.monniot.feed.shared.data.UserPrefs
import eu.monniot.feed.ui.feed.ArticleFilter
import eu.monniot.feed.ui.feed.FeedScreenContent
import eu.monniot.feed.ui.settings.SettingsScreenContent
import eu.monniot.feed.ui.subs.SubscriptionsScreenContent
import eu.monniot.feed.ui.reader.ReaderScreen
import eu.monniot.feed.ui.theme.FeedTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #139 (Fold 8 phase 3): from 600dp up the bottom tab bar becomes a 76dp left navigation rail
 * and Feeds / Settings are held to a 640dp centred column (VISUAL_SPEC §Mobile (Android) ·
 * Inner screen). Renders the stateless [AdaptiveShellContent] with a forced [WindowLayout]; the
 * qualifier-based tests also size the window like the Fold 8 inner screen so the column maths
 * runs against real widths (landscape 933dp, portrait 704dp). Robolectric's default density
 * is 1px = 1dp, so bounds read back in dp directly.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdaptiveShellRailTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var hostView: View

    private val article = ArticleItem(
        id = "1",
        title = "Article 1",
        description = "<p>Body</p>",
        pubDate = "2h",
        source = "feed",
        url = "https://example.com/1",
        feedTitle = "Test Feed",
        feedId = 1,
        author = "J. Doe",
        excerpt = "Excerpt",
        minutesToRead = 3,
    )

    private class Probe {
        val tabsTapped = mutableListOf<String>()
        var closeCount = 0
        var startInset: Dp? = null
        var selected: ArticleItem? = null
    }

    private fun setShell(
        layout: WindowLayout,
        route: String = TabDestination.Unread.route,
        initialSelection: ArticleItem? = null,
    ): Probe {
        val probe = Probe()
        composeTestRule.setContent {
            hostView = LocalView.current
            FeedTheme {
                var selected by remember { mutableStateOf(initialSelection) }
                probe.selected = selected
                AdaptiveShellContent(
                    layout = layout,
                    currentRoute = route,
                    selectedArticle = selected,
                    onTabSelected = { probe.tabsTapped += it },
                    onCloseArticle = {
                        probe.closeCount++
                        selected = null
                    },
                    topBar = { TabScreenHeader(title = "Header", subtitle = "sub") },
                    reader = { a, variant, _ ->
                        ReaderScreen(
                            article = a,
                            fontSize = 18,
                            onBack = { selected = null },
                            variant = variant,
                        )
                    },
                ) {
                    probe.startInset = LocalContentStartInset.current
                    Box(Modifier.fillMaxSize().testTag(CONTENT_TAG))
                }
            }
        }
        return probe
    }

    private val manyArticles = (1..30).map { i ->
        article.copy(id = "a$i", title = "Article $i", url = "https://example.com/a$i")
    }

    private val manyFeeds = (1..30).map { i ->
        FeedUiItem(
            id = i,
            displayTitle = "Feed $i",
            rawCustomTitle = null,
            url = "https://example.com/feed/$i",
            unreadCount = 0,
            isPaused = false,
            errorCount = 0,
            fetchIntervalMinutes = 60,
            categoryId = null,
        )
    }

    /**
     * The shell around the REAL scroll areas (Unread / All list, Feeds, Settings), each wrapped
     * in a [CONTENT_TAG] box so the test can read the viewport the shell gives them (BUG-66).
     */
    private fun setShellWithRealScreen(
        layout: WindowLayout,
        route: String,
        articles: List<ArticleItem> = manyArticles,
        feedCount: Int = 1,
    ) {
        composeTestRule.setContent {
            hostView = LocalView.current
            FeedTheme {
                AdaptiveShellContent(
                    layout = layout,
                    currentRoute = route,
                    selectedArticle = null,
                    onTabSelected = {},
                    onCloseArticle = {},
                    topBar = { TabScreenHeader(title = "Header", subtitle = "sub") },
                    reader = { _, _, _ -> },
                ) {
                    Box(Modifier.fillMaxSize().testTag(CONTENT_TAG)) {
                        when (route) {
                            TabDestination.Feeds.route -> SubscriptionsScreenContent(
                                feeds = manyFeeds,
                                categories = emptyList(),
                                isLoading = false,
                                errorMessage = null,
                                addFeedError = null,
                                addFeedLoading = false,
                                onAddFeed = { _, _ -> },
                                onRename = { _, _ -> },
                                onSetCategory = { _, _ -> },
                                onSetFeedInterval = { _, _ -> },
                                onTogglePaused = { _, _ -> },
                                onDelete = { _ -> },
                                onErrorDismiss = {},
                                onAddFeedErrorDismiss = {},
                            )
                            TabDestination.Settings.route -> SettingsScreenContent(
                                prefs = UserPrefs.Snapshot(
                                    fontSize = 18,
                                    density = Density.Regular,
                                    refreshInterval = RefreshInterval.Hour1,
                                    keepArticles = KeepArticles.Days90,
                                ),
                            )
                            else -> FeedScreenContent(
                                articleItems = articles,
                                feedCount = feedCount,
                                feedsLoaded = true,
                                isRefreshing = false,
                                density = Density.Regular,
                                initialFilter = ArticleFilter.All,
                                highlightOpenArticle = layout == WindowLayout.Expanded,
                                // What FeedScreen passes off Compact; the inset comes on top.
                                listBottomPadding = if (layout == WindowLayout.Compact) 0.dp else ListBottomPadding,
                                onArticleClick = { _, _ -> },
                                onRefresh = {},
                                onFirstRunPasteUrl = {},
                                onFirstRunImportOpml = {},
                            )
                        }
                    }
                }
            }
        }
    }

    private fun scrollContentTo(index: Int) {
        composeTestRule.onAllNodes(hasScrollAction() and hasAnyAncestor(hasTestTag(CONTENT_TAG)))
            .onFirst()
            .performScrollToIndex(index)
        composeTestRule.waitForIdle()
    }

    private fun item(route: String, container: String) =
        hasTestTag(navItemTag(route)) and hasAnyAncestor(hasTestTag(container))

    private fun dispatchBottomInset(px: Int) {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px))
            .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
            .build()
        composeTestRule.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(hostView.rootView, insets) }
        composeTestRule.waitForIdle()
    }

    private fun bounds(tag: String) = composeTestRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    // -----------------------------------------------------------------------
    // Rail vs tab bar per layout
    // -----------------------------------------------------------------------

    @Test
    fun compact_showsTheTabBarAndNoRail() {
        setShell(WindowLayout.Compact)

        composeTestRule.onNodeWithTag(TAB_BAR_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(NAV_RAIL_TAG).assertDoesNotExist()
    }

    @Test
    fun medium_showsTheRailAndNoTabBar() {
        setShell(WindowLayout.Medium)

        composeTestRule.onNodeWithTag(NAV_RAIL_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TAB_BAR_TAG).assertDoesNotExist()
    }

    @Test
    fun expanded_showsTheRailAndNoTabBar() {
        setShell(WindowLayout.Expanded)

        composeTestRule.onNodeWithTag(NAV_RAIL_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TAB_BAR_TAG).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun rail_is76dpWide_fullHeight_atTheLeftEdge_withTheWordmark() {
        setShell(WindowLayout.Expanded)

        val rail = bounds(NAV_RAIL_TAG)
        assertEquals(76f, (rail.right - rail.left).value, 0.5f)
        assertEquals(0f, rail.left.value, 0.5f)
        assertEquals(704f, (rail.bottom - rail.top).value, 0.5f)
        composeTestRule.onNode(hasText("Feed") and hasAnyAncestor(hasTestTag(NAV_RAIL_TAG)))
            .assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun rail_centresTheFourDestinationsVertically_inTheOrderOfTheTabBar() {
        setShell(WindowLayout.Expanded)

        val tops = tabDestinations.map {
            composeTestRule.onNode(item(it.route, NAV_RAIL_TAG)).getUnclippedBoundsInRoot()
        }
        assertEquals(
            "rail order matches the tab bar",
            listOf("unread", "all", "feeds", "settings"),
            tabDestinations.map { it.route },
        )
        assertTrue("destinations stack top to bottom", tops.zipWithNext().all { (a, b) -> a.bottom <= b.top + 0.5.dp })
        val groupCentre = (tops.first().top.value + tops.last().bottom.value) / 2f
        assertEquals("destinations centred between the rail paddings", 704f / 2f, groupCentre, 1f)
    }

    // -----------------------------------------------------------------------
    // Rail item geometry (story board `FoldRail`: lighter than the tab bar's Material item)
    // -----------------------------------------------------------------------

    private fun railLabelStyle(label: String): androidx.compose.ui.text.TextStyle {
        val node = composeTestRule.onNode(hasText(label) and hasAnyAncestor(hasTestTag(NAV_RAIL_TAG)), useUnmergedTree = true)
            .fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!(results)
        return results.single().layoutInput.style
    }

    /**
     * Each destination is 8 + 26 (pill: 4 + 18dp glyph + 4) + 3 + label + 8 dp tall, i.e. ~57dp
     * with the 12sp-line label, instead of the ~80dp Material item. Robolectric does not measure
     * the bundled fonts (a label comes back 35dp tall), so the label's height is read back
     * and only the fixed 45dp of padding / pill / gap around it is pinned; the label's own
     * 12sp line height is pinned in [railItems_use18dpGlyphs_and10spLabels_600WhenActive_500Otherwise].
     */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun railItems_areCompact_fullRailWide_withA4dpGap() {
        setShell(WindowLayout.Expanded)

        val items = tabDestinations.map {
            composeTestRule.onNode(item(it.route, NAV_RAIL_TAG)).getUnclippedBoundsInRoot()
        }
        tabDestinations.zip(items).forEach { (destination, it) ->
            assertEquals("rail item spans the rail", 76f, (it.right - it.left).value, 0.5f)
            val label = composeTestRule
                .onNode(hasText(destination.label) and hasAnyAncestor(hasTestTag(NAV_RAIL_TAG)), useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
            assertEquals(
                "8 + 26 pill + 3 + label + 8",
                45f + (label.bottom - label.top).value,
                (it.bottom - it.top).value,
                0.5f,
            )
            val glyph = composeTestRule.onNode(hasTestTag(railIconTag(destination.route)), useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
            assertEquals("8dp above the 4dp pill padding", it.top.value + 12f, glyph.top.value, 0.5f)
            assertEquals("label 4 + 3 below the glyph", glyph.bottom.value + 7f, label.top.value, 0.5f)
        }
        items.zipWithNext().forEach { (a, b) -> assertEquals("4dp between items", 4f, (b.top - a.bottom).value, 0.5f) }
    }

    @Test
    fun railItems_use18dpGlyphs_and10spLabels_600WhenActive_500Otherwise() {
        setShell(WindowLayout.Medium, route = TabDestination.Feeds.route)

        tabDestinations.forEach {
            val icon = composeTestRule.onNode(hasTestTag(railIconTag(it.route)), useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertEquals("18dp glyph", 18f, (icon.right - icon.left).value, 0.5f)
            assertEquals("18dp glyph", 18f, (icon.bottom - icon.top).value, 0.5f)
            val style = railLabelStyle(it.label)
            assertEquals("10sp label", 10.sp, style.fontSize)
            assertEquals("12sp line", 12.sp, style.lineHeight)
            assertEquals(
                "weight 600 when active, 500 otherwise",
                if (it == TabDestination.Feeds) FontWeight.SemiBold else FontWeight.Medium,
                style.fontWeight,
            )
        }
    }

    /** Compact keeps the Material bar item (the maintainer only flagged the rail). */
    @Test
    @Config(qualifiers = "w475dp-h751dp-port")
    fun compactTabBarItems_keepTheirMaterialSize() {
        setShell(WindowLayout.Compact)

        composeTestRule.onNodeWithTag(railIconTag(TabDestination.Unread.route)).assertDoesNotExist()
        val item = composeTestRule.onNode(item(TabDestination.Unread.route, TAB_BAR_TAG)).getUnclippedBoundsInRoot()
        assertTrue(
            "tab bar item is still the Material item (was ${(item.bottom - item.top).value}dp)",
            (item.bottom - item.top).value >= 64f,
        )
    }

    // -----------------------------------------------------------------------
    // Active styling + destination switching
    // -----------------------------------------------------------------------

    @Test
    fun activeDestination_isSelectedInTheRail_andOthersAreNot() {
        setShell(WindowLayout.Medium, route = TabDestination.Feeds.route)

        composeTestRule.onNode(item(TabDestination.Feeds.route, NAV_RAIL_TAG)).assertIsSelected()
        listOf(TabDestination.Unread, TabDestination.All, TabDestination.Settings).forEach {
            composeTestRule.onNode(item(it.route, NAV_RAIL_TAG)).assertIsNotSelected()
        }
    }

    /** The rail and the tab bar share one item composable, so the selected semantics agree. */
    @Test
    fun activeDestination_isSelectedInTheTabBarToo() {
        setShell(WindowLayout.Compact, route = TabDestination.All.route)

        composeTestRule.onNode(item(TabDestination.All.route, TAB_BAR_TAG)).assertIsSelected()
        composeTestRule.onNode(item(TabDestination.Unread.route, TAB_BAR_TAG)).assertIsNotSelected()
    }

    @Test
    fun tappingEachRailDestination_reportsItsRoute() {
        val probe = setShell(WindowLayout.Expanded)

        tabDestinations.forEach {
            composeTestRule.onNode(item(it.route, NAV_RAIL_TAG)).performClick()
        }

        assertEquals(tabDestinations.map { it.route }, probe.tabsTapped)
        assertEquals("no reader was open", 0, probe.closeCount)
    }

    // -----------------------------------------------------------------------
    // Content start inset
    // -----------------------------------------------------------------------

    @Test
    fun contentStartInset_isTheRailWidthUnderTheRail_andZeroOnCompact() {
        val medium = setShell(WindowLayout.Medium)
        composeTestRule.waitForIdle()
        assertEquals(NavRailWidth, medium.startInset)
    }

    @Test
    fun contentStartInset_isZeroOnCompact() {
        val compact = setShell(WindowLayout.Compact)
        composeTestRule.waitForIdle()
        assertEquals(0.dp, compact.startInset)
    }

    // -----------------------------------------------------------------------
    // Medium reader: covers the pane right of the rail (list-detail behaviour: AdaptiveShellListDetailTest)
    // -----------------------------------------------------------------------

    @Test
    @Config(qualifiers = "w704dp-h933dp-port")
    fun withAReaderOpen_theRailStaysAndTheReaderSitsRightOfIt() {
        setShell(WindowLayout.Medium, initialSelection = article)

        composeTestRule.onNodeWithTag(NAV_RAIL_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()
        val reader = bounds(READER_OVERLAY_TAG)
        assertEquals(76f, reader.left.value, 0.5f)
        assertEquals(704f - 76f, (reader.right - reader.left).value, 0.5f)
    }

    @Test
    fun tappingARailDestination_whileAReaderIsOpen_closesItAndSwitchesTab() {
        val probe = setShell(WindowLayout.Medium, initialSelection = article)

        composeTestRule.onNode(item(TabDestination.Feeds.route, NAV_RAIL_TAG)).performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, probe.closeCount)
        assertEquals(listOf(TabDestination.Feeds.route), probe.tabsTapped)
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertDoesNotExist()
    }

    // -----------------------------------------------------------------------
    // Bottom inset: tab bar in Compact, the content area in rail mode (never both)
    // -----------------------------------------------------------------------

    /**
     * BUG-66: the shell no longer pads the content box with the nav-bar inset, so the scroll
     * areas' viewport reaches the window bottom (rows scroll behind the gesture bar) ...
     */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun railMode_listViewportReachesTheWindowBottom_andItsEndClearsTheInsetPlus24() {
        setShellWithRealScreen(WindowLayout.Expanded, TabDestination.All.route)
        dispatchBottomInset(15)

        assertEquals("viewport reaches the window bottom", 704f, bounds(CONTENT_TAG).bottom.value, 0.5f)
        // The rail pads its bottom too, so its destinations clear the inset as well.
        assertTrue(bounds(NAV_RAIL_TAG).bottom.value >= 704f - 0.5f)

        // ... and only the END of the list is padded: inset (15) + 24 above the window bottom.
        scrollContentTo(manyArticles.lastIndex)
        val last = composeTestRule.onNodeWithText("Article 30").getUnclippedBoundsInRoot()
        assertTrue("last row is on screen", last.bottom.value > 0f)
        assertTrue(
            "last row ends >= inset + 24dp above the bottom (was ${last.bottom.value})",
            last.bottom.value <= 704f - 15f - 24f + 0.5f,
        )
    }

    @Test
    @Config(qualifiers = "w704dp-h933dp-port")
    fun mediumRailMode_listEndClearsTheInsetPlus24() {
        setShellWithRealScreen(WindowLayout.Medium, TabDestination.Unread.route)
        dispatchBottomInset(15)

        assertEquals(933f, bounds(CONTENT_TAG).bottom.value, 0.5f)
        scrollContentTo(manyArticles.lastIndex)
        val last = composeTestRule.onNodeWithText("Article 30").getUnclippedBoundsInRoot()
        assertTrue(last.bottom.value <= 933f - 15f - 24f + 0.5f)
    }

    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun railMode_feedsColumnReachesTheWindowBottom_andItsEndClearsTheInset() {
        setShellWithRealScreen(WindowLayout.Expanded, TabDestination.Feeds.route)
        dispatchBottomInset(15)

        assertEquals("viewport reaches the window bottom", 704f, bounds(CONTENT_TAG).bottom.value, 0.5f)
        // 30 feeds + the uncategorised header.
        scrollContentTo(manyFeeds.size)
        val last = composeTestRule.onNodeWithText("Feed 30").getUnclippedBoundsInRoot()
        assertTrue("last feed is on screen", last.bottom.value > 0f)
        assertTrue(
            "last feed ends >= inset above the bottom (was ${last.bottom.value})",
            last.bottom.value <= 704f - 15f + 0.5f,
        )
    }

    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun railMode_settingsReachesTheWindowBottom_andItsEndClearsTheInsetPlus24() {
        setShellWithRealScreen(WindowLayout.Expanded, TabDestination.Settings.route)
        dispatchBottomInset(15)

        assertEquals("viewport reaches the window bottom", 704f, bounds(CONTENT_TAG).bottom.value, 0.5f)
        composeTestRule.onAllNodes(hasScrollAction() and hasAnyAncestor(hasTestTag(CONTENT_TAG)))
            .onFirst()
            .performScrollToNode(hasTestTag("row_logout"))
        composeTestRule.waitForIdle()
        val logout = bounds("row_logout")
        assertTrue(
            "Logout row ends >= inset + 24dp above the bottom (was ${logout.bottom.value})",
            logout.bottom.value <= 704f - 15f - 24f + 0.5f,
        )
    }

    /** Not scroll areas: the first-run state must clear the gesture bar by itself. */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun railMode_bigMidPaneState_staysClearOfTheGestureBar() {
        setShellWithRealScreen(WindowLayout.Expanded, TabDestination.All.route, articles = emptyList(), feedCount = 0)
        dispatchBottomInset(15)

        val hint = composeTestRule.onNode(hasText("We don't maintain a starter pack", substring = true))
            .getUnclippedBoundsInRoot()
        assertTrue("hint ends above the inset (was ${hint.bottom.value})", hint.bottom.value <= 704f - 15f + 0.5f)
    }

    /** Compact: the tab bar carries the inset, so the list adds none of its own. */
    @Test
    @Config(qualifiers = "w475dp-h751dp-port")
    fun compact_listEndsAtTheTabBarWithNoExtraPadding() {
        setShellWithRealScreen(WindowLayout.Compact, TabDestination.All.route)
        dispatchBottomInset(15)

        scrollContentTo(manyArticles.lastIndex)
        val bar = bounds(TAB_BAR_TAG)
        val last = composeTestRule.onNodeWithText("Article 30").getUnclippedBoundsInRoot()
        assertTrue(
            "last row sits directly above the tab bar (row ${last.bottom.value}, bar ${bar.top.value})",
            last.bottom.value <= bar.top.value + 0.5f && last.bottom.value >= bar.top.value - 12f,
        )
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp-port")
    fun compact_contentEndsAtTheTabBar_theInsetIsNotCountedTwice() {
        setShell(WindowLayout.Compact)
        dispatchBottomInset(15)

        val bar = bounds(TAB_BAR_TAG)
        assertEquals("content sits directly above the tab bar", bar.top.value, bounds(CONTENT_TAG).bottom.value, 0.5f)
        // The bar itself extends under the nav bar: it carries the 15dp inset.
        assertEquals(751f, bar.bottom.value, 0.5f)
    }

    // -----------------------------------------------------------------------
    // Feeds / Settings column
    // -----------------------------------------------------------------------

    private fun assertHairlines(present: Boolean) {
        val left = composeTestRule.onNodeWithTag(CENTERED_COLUMN_LEFT_HAIRLINE_TAG)
        val right = composeTestRule.onNodeWithTag(CENTERED_COLUMN_RIGHT_HAIRLINE_TAG)
        if (present) {
            left.assertIsDisplayed()
            right.assertIsDisplayed()
        } else {
            left.assertDoesNotExist()
            right.assertDoesNotExist()
        }
    }

    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_feedsColumn_is640dp_centredRightOfTheRail_withHairlines() {
        setShell(WindowLayout.Expanded, route = TabDestination.Feeds.route)

        val column = bounds(CENTERED_COLUMN_TAG)
        assertEquals(640f, (column.right - column.left).value, 0.5f)
        // Pane = 933 - 76 = 857dp; centred -> (857 - 640) / 2 = 108.5dp gutter either side.
        assertEquals(76f + 108.5f, column.left.value, 0.5f)
        assertEquals(933f - 108.5f, column.right.value, 0.5f)
        assertHairlines(present = true)
        // The header is inside the column (its own 22dp side padding sits outside its tagged node).
        val header = bounds("tab_screen_header")
        assertEquals(column.left.value + 22f, header.left.value, 0.5f)
        assertEquals(column.right.value - 22f, header.right.value, 0.5f)
    }

    @Test
    @Config(qualifiers = "w704dp-h933dp-port")
    fun medium_feedsColumn_fillsThePane_withoutHairlines() {
        setShell(WindowLayout.Medium, route = TabDestination.Feeds.route)

        val column = bounds(CENTERED_COLUMN_TAG)
        // Pane = 704 - 76 = 628dp < 640dp: the column fills it, flush against the rail.
        assertEquals(628f, (column.right - column.left).value, 0.5f)
        assertEquals(76f, column.left.value, 0.5f)
        assertHairlines(present = false)
    }

    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_settingsColumn_isCappedAndCentredToo() {
        setShell(WindowLayout.Expanded, route = TabDestination.Settings.route)

        val column = bounds(CENTERED_COLUMN_TAG)
        assertEquals(640f, (column.right - column.left).value, 0.5f)
        assertEquals(76f + 108.5f, column.left.value, 0.5f)
        assertHairlines(present = true)
    }

    /**
     * Unread / All are list-detail territory (#140), not the 640dp column: no column hairlines,
     * and in Expanded the list is the 360dp pane (the panes are covered by AdaptiveShellListDetailTest).
     */
    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_unreadTab_isTheListPane_notTheCentredColumn() {
        setShell(WindowLayout.Expanded, route = TabDestination.Unread.route)

        val column = bounds(CENTERED_COLUMN_TAG)
        assertEquals(360f, (column.right - column.left).value, 0.5f)
        assertEquals(76f, column.left.value, 0.5f)
        assertHairlines(present = false)
    }

    @Test
    @Config(qualifiers = "w704dp-h933dp-port")
    fun medium_unreadTab_fillsThePane_withoutHairlines() {
        setShell(WindowLayout.Medium, route = TabDestination.Unread.route)

        val column = bounds(CENTERED_COLUMN_TAG)
        assertEquals(704f - 76f, (column.right - column.left).value, 0.5f)
        assertHairlines(present = false)
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp-port")
    fun compact_feedsIsFullWidth_withoutHairlines() {
        setShell(WindowLayout.Compact, route = TabDestination.Feeds.route)

        val column = bounds(CENTERED_COLUMN_TAG)
        assertEquals(475f, (column.right - column.left).value, 0.5f)
        assertEquals(0f, column.left.value, 0.5f)
        assertHairlines(present = false)
    }

    private companion object {
        const val CONTENT_TAG = "test_content"
    }
}
