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

    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun railMode_contentAreaClearsTheNavigationBarInset() {
        setShell(WindowLayout.Expanded)
        dispatchBottomInset(15)

        assertEquals(704f - 15f, bounds(CONTENT_TAG).bottom.value, 0.5f)
        // The rail pads its bottom too, so its destinations clear the inset as well.
        assertTrue(bounds(NAV_RAIL_TAG).bottom.value >= 704f - 0.5f)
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
