package eu.monniot.feed.ui.shell

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import eu.monniot.feed.shared.ArticleItem
import eu.monniot.feed.shared.data.Density
import eu.monniot.feed.ui.feed.ArticleFilter
import eu.monniot.feed.ui.feed.FeedScreenContent
import eu.monniot.feed.ui.reader.ReaderScreen
import eu.monniot.feed.ui.theme.FeedTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #138 (Fold 8 phase 2): on [WindowLayout.Compact] an open article is drawn full-screen over
 * the shell with the tab bar hidden, and back clears the selection (VISUAL_SPEC / FEATURES
 * READ-1b, READ-1c). Renders the stateless [AdaptiveShellContent] with fixtures and the real
 * [FeedScreenContent] / [ReaderScreen], so the selection lives in the harness exactly like the
 * VM's `selectedArticle` does in [MainTabShell].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdaptiveShellCompactTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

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

    /** What the harness observed through the shell's callbacks. */
    private class Probe {
        var selected: ArticleItem? = null
        var tabsTapped = mutableListOf<String>()
    }

    private fun setShell(
        layout: WindowLayout = WindowLayout.Compact,
        initialSelection: ArticleItem? = null,
    ): Probe {
        val probe = Probe()
        composeTestRule.setContent {
            FeedTheme {
                var selected by remember { mutableStateOf(initialSelection) }
                probe.selected = selected
                AdaptiveShellContent(
                    layout = layout,
                    currentRoute = TabDestination.Unread.route,
                    selectedArticle = selected,
                    onTabSelected = { probe.tabsTapped += it },
                    onCloseArticle = { selected = null },
                    topBar = { TabScreenHeader(title = "Unread", subtitle = "${articles.size} articles") },
                    reader = { article ->
                        ReaderScreen(
                            article = article,
                            fontSize = 18,
                            onBack = { selected = null },
                        )
                    },
                ) {
                    FeedScreenContent(
                        articleItems = articles,
                        isRefreshing = false,
                        density = Density.Regular,
                        initialFilter = ArticleFilter.All,
                        onArticleClick = { id, _ -> selected = articles.first { it.id == id } },
                        onRefresh = {},
                    )
                }
            }
        }
        return probe
    }

    private fun inReader(text: String) =
        hasText(text) and hasAnyAncestor(hasTestTag(READER_OVERLAY_TAG))

    private fun scrollListTo(title: String) {
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText(title))
    }

    @Test
    fun withNoSelection_listAndTabBarShowAndNoReader() {
        setShell()

        composeTestRule.onNodeWithTag(TAB_BAR_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithText("Article 1").assertIsDisplayed()
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertDoesNotExist()
    }

    @Test
    fun tappingATabInTheBarReportsItsRoute() {
        val probe = setShell()

        composeTestRule.onNode(
            hasText("Feeds") and hasAnyAncestor(hasTestTag(TAB_BAR_TAG)),
        ).performClick()

        assertEquals(listOf(TabDestination.Feeds.route), probe.tabsTapped)
    }

    /** READ-1b: tapping a row opens the full-screen reader and hides the tab bar. */
    @Test
    fun tappingARow_showsTheReaderFullScreenAndHidesTheTabBar() {
        val probe = setShell()

        composeTestRule.onNodeWithText("Article 2").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()
        composeTestRule.onNode(inReader("Article 2")).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TAB_BAR_TAG).assertDoesNotExist()
        assertEquals("2", probe.selected?.id)
    }

    /** READ-1b also holds when the shell is first composed with a selection (e.g. after a fold). */
    @Test
    fun withAnInitialSelection_theReaderIsShownAndTheTabBarIsGone() {
        setShell(initialSelection = articles[4])

        composeTestRule.onNode(inReader("Article 5")).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TAB_BAR_TAG).assertDoesNotExist()
    }

    /** READ-1b/1c: system back clears the selection and the list + tab bar come back. */
    @Test
    fun systemBack_clearsTheSelectionAndReturnsToTheList() {
        val probe = setShell(initialSelection = articles[1])
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()

        composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        composeTestRule.waitForIdle()

        assertNull("back must clear the selection", probe.selected)
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(TAB_BAR_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithText("Article 1").assertIsDisplayed()
    }

    /** READ-1c: the reader's top-bar back chevron returns to the list too. */
    @Test
    fun readerBackChevron_clearsTheSelectionAndReturnsToTheList() {
        val probe = setShell(initialSelection = articles[1])

        composeTestRule.onNode(inReader("← Test Feed")).performClick()
        composeTestRule.waitForIdle()

        assertNull(probe.selected)
        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(TAB_BAR_TAG).assertIsDisplayed()
    }

    /**
     * READ-1c: "Returns to the list at the same scroll position." The tab content stays
     * composed under the reader, so its scroll state survives an open/close round trip.
     */
    @Test
    fun backReturnsToTheListAtTheSameScrollPosition() {
        val probe = setShell()
        scrollListTo("Article 30")
        composeTestRule.onNodeWithText("Article 30").assertIsDisplayed()
        composeTestRule.onNodeWithText("Article 1").assertDoesNotExist()

        composeTestRule.onNodeWithText("Article 30").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNode(inReader("Article 30")).assertIsDisplayed()

        composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        composeTestRule.waitForIdle()

        assertNull(probe.selected)
        composeTestRule.onNodeWithText("Article 30").assertIsDisplayed()
        composeTestRule.onNodeWithText("Article 1").assertDoesNotExist()
    }

    /**
     * Until #140 (list-detail) lands, Medium and Expanded cover the content area with the
     * reader (the rail, added by #139, stays visible beside it; see AdaptiveShellRailTest).
     * Pins the interim behaviour so that ticket changes it on purpose.
     */
    @Test
    fun medium_currentlyCoversTheContentAreaWithTheReader() {
        setShell(layout = WindowLayout.Medium, initialSelection = articles[2])

        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TAB_BAR_TAG).assertDoesNotExist()
    }

    @Test
    fun expanded_currentlyCoversTheContentAreaWithTheReader() {
        setShell(layout = WindowLayout.Expanded, initialSelection = articles[2])

        composeTestRule.onNodeWithTag(READER_OVERLAY_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TAB_BAR_TAG).assertDoesNotExist()
    }
}
