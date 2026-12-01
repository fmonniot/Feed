package eu.monniot.feed

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import eu.monniot.feed.shared.api.Article
import eu.monniot.feed.store.RoomArticleStore
import eu.monniot.feed.ui.feed.ARTICLE_OPEN_BAR_TAG_PREFIX
import eu.monniot.feed.ui.reader.READER_BACK_TAG
import eu.monniot.feed.ui.reader.READER_TOGGLE_LIST_TAG
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val COVER = "w475dp-h751dp-port"
private const val INNER_LANDSCAPE = "w933dp-h704dp-land"

/**
 * #142 (NAV-5): the real recreation path. Launches `MainActivity` (real `FeedApplication`, real
 * Room database, real `FeedViewModel` behind `by viewModels`), opens an article mid-scroll on the
 * cover, then changes the Robolectric qualifiers to the inner screen's and `recreate()`s the
 * Activity, as folding / rotating does: new window width -> new layout, and the whole composition
 * is rebuilt from the saved instance state. `FoldContinuityTest` covers each row of the *Fold
 * continuity* table with a hand-wired harness; this one proves `MainTabShell` itself is wired to
 * the hoisted state.
 *
 * The Application starts a session probe against the default server URL (which nothing answers);
 * a connectivity failure keeps the persisted session, so the shell stays up on the seeded cache.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = COVER)
class MainActivityRecreationTest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private fun seedLoggedInWithArticles() {
        val app = ApplicationProvider.getApplicationContext<Context>() as FeedApplication
        app.sessionManager.setLoggedIn(true)
        app.sessionManager.setUsername("tester")
        val db = FeedDatabase.getDatabase(app)
        val store = RoomArticleStore(db, db.articleStoreDao())
        val longBody = (1..60).joinToString("") { p -> "<p>Paragraph $p. ${"Lorem ipsum ".repeat(12)}</p>" }
        runBlocking {
            store.clear()
            store.upsert(
                (1..40).map { i ->
                    Article(
                        id = i,
                        feed_id = 1,
                        guid = "guid-$i",
                        title = "Article $i",
                        content = longBody,
                        link = "https://example.com/$i",
                        author = "J. Doe",
                        published = 1_000_000L + i,
                        is_read = false,
                        fetched_at = 2_000_000L + i,
                        seq = i.toLong(),
                    )
                },
            )
        }
    }

    private fun awaitText(text: String) {
        composeTestRule.waitUntil(timeoutMillis = 15_000) {
            composeTestRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun verticalScrollValue(node: SemanticsNodeInteraction): Float =
        node.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun readerScroller(containerTag: String) =
        composeTestRule.onNode(hasScrollAction() and !hasScrollToIndexAction() and hasAnyAncestor(hasTestTag(containerTag)))

    @Test
    fun readerOpenMidScroll_survivesUnfoldRotateAndFoldBack() {
        seedLoggedInWithArticles()
        RuntimeEnvironment.setQualifiers(COVER)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            // ---- Cover: list scrolled, article 24 open, reader scrolled ----
            // The list is newest-first: row 0 is article 40, row 18 is article 24.
            awaitText("Article 40")
            composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(15)
            composeTestRule.waitForIdle()
            awaitText("Article 24")
            composeTestRule.onNode(hasText("Article 24")).performClick()
            composeTestRule.waitUntil(timeoutMillis = 15_000) {
                composeTestRule.onAllNodesWithTag(READER_BACK_TAG).fetchSemanticsNodes().isNotEmpty()
            }
            readerScroller("shell_reader_overlay").performTouchInput { swipeUp() }
            composeTestRule.waitForIdle()
            val readerPos = verticalScrollValue(readerScroller("shell_reader_overlay"))
            assertTrue("precondition: the reader is scrolled (was $readerPos)", readerPos > 0f)

            // ---- Unfold: inner landscape (Expanded) ----
            RuntimeEnvironment.setQualifiers(INNER_LANDSCAPE)
            scenario.recreate()
            composeTestRule.waitForIdle()
            awaitText("Article 24")

            composeTestRule.onNodeWithTag("shell_reader_pane").assertIsDisplayed()
            composeTestRule.onNodeWithTag(READER_TOGGLE_LIST_TAG).assertIsDisplayed()
            composeTestRule.onNodeWithTag(ARTICLE_OPEN_BAR_TAG_PREFIX + "24").assertExists()
            assertEquals(
                "reader position survives the unfold",
                readerPos,
                verticalScrollValue(readerScroller("shell_reader_pane")),
                0.5f,
            )
            // The list is where the user left it: scrolled, so the newest rows are not composed.
            composeTestRule.onAllNodesWithText("Article 40").assertCountEquals(0)

            // ---- Fold back to the cover ----
            RuntimeEnvironment.setQualifiers(COVER)
            scenario.recreate()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("shell_reader_overlay").assertIsDisplayed()
            composeTestRule.onNodeWithTag(READER_BACK_TAG).assertIsDisplayed()
            assertEquals(
                "reader position survives the fold",
                readerPos,
                verticalScrollValue(readerScroller("shell_reader_overlay")),
                0.5f,
            )
        }
    }

}
