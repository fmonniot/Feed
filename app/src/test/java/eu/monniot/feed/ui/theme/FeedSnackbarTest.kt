package eu.monniot.feed.ui.theme

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import eu.monniot.feed.ui.feed.FeedScreenContent
import eu.monniot.feed.shared.ArticleItem
import eu.monniot.feed.shared.data.Density
import eu.monniot.feed.ui.shell.AdaptiveShellContent
import eu.monniot.feed.ui.shell.LocalShellSnackbarHostState
import eu.monniot.feed.ui.shell.NavRailWidth
import eu.monniot.feed.ui.shell.SHELL_SNACKBAR_HOST_TAG
import eu.monniot.feed.ui.shell.TabDestination
import eu.monniot.feed.ui.shell.WindowLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FeedSnackbarTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    // ── Tone — each tone renders the message ─────────────────────────────────

    @Test
    fun snackbar_info_rendersMessage() {
        composeTestRule.setContent {
            FeedTheme { FeedSnackbar(FeedTone.Info, "Sync complete") }
        }
        composeTestRule.onNodeWithText("Sync complete").assertIsDisplayed()
    }

    @Test
    fun snackbar_warn_rendersMessage() {
        composeTestRule.setContent {
            FeedTheme { FeedSnackbar(FeedTone.Warn, "Working offline") }
        }
        composeTestRule.onNodeWithText("Working offline").assertIsDisplayed()
    }

    @Test
    fun snackbar_err_rendersMessage() {
        composeTestRule.setContent {
            FeedTheme { FeedSnackbar(FeedTone.Err, "Sync failed") }
        }
        composeTestRule.onNodeWithText("Sync failed").assertIsDisplayed()
    }

    // ── Action ────────────────────────────────────────────────────────────────

    @Test
    fun snackbar_withAction_rendersActionLabel() {
        composeTestRule.setContent {
            FeedTheme { FeedSnackbar(FeedTone.Err, "Sync failed", action = "Retry" to {}) }
        }
        composeTestRule.onNodeWithText("Retry").assertIsDisplayed()
    }

    @Test
    fun snackbar_withAction_clickFiresCallback() {
        var fired = false
        composeTestRule.setContent {
            FeedTheme {
                FeedSnackbar(FeedTone.Err, "Sync failed", action = "Retry" to { fired = true })
            }
        }
        composeTestRule.onNodeWithText("Retry").performClick()
        assertTrue("Action callback must fire when Retry is tapped", fired)
    }

    @Test
    fun snackbar_withoutAction_noActionLabel() {
        composeTestRule.setContent {
            FeedTheme { FeedSnackbar(FeedTone.Info, "Sync complete") }
        }
        // The only text node present should be the message — no stray action label.
        composeTestRule.onNodeWithText("Sync complete").assertIsDisplayed()
        composeTestRule.onNodeWithText("Retry").assertDoesNotExist()
    }

    // ── #143: shell-level host on Medium / Expanded ──────────────────────────

    private lateinit var hostView: View
    private var contentHost: SnackbarHostState? = null

    /** Renders the shell for [layout]; the tab content posts one snackbar to the host it sees. */
    private fun setShell(layout: WindowLayout, selectedArticle: ArticleItem? = null) {
        contentHost = null
        composeTestRule.setContent {
            hostView = LocalView.current
            FeedTheme {
                AdaptiveShellContent(
                    layout = layout,
                    currentRoute = TabDestination.Unread.route,
                    selectedArticle = selectedArticle,
                    onTabSelected = {},
                    onCloseArticle = {},
                    reader = { _, _, _ -> Box(Modifier.fillMaxSize()) },
                ) {
                    val host = LocalShellSnackbarHostState.current
                    contentHost = host
                    LaunchedEffect(host) {
                        host?.showSnackbar(
                            FeedSnackbarVisuals(
                                tone = FeedTone.Info,
                                message = "Offline — cache only",
                                duration = SnackbarDuration.Indefinite,
                            ),
                        )
                    }
                    Box(Modifier.fillMaxSize())
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    private fun snackbar() = composeTestRule.onNodeWithTag(FeedSnackbarTestTag).getUnclippedBoundsInRoot()

    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_shellSnackbarIs560dp_centredOnTheContentAreaRightOfTheRail_16dpAboveTheBottom() {
        setShell(WindowLayout.Expanded)

        val bounds = snackbar()
        assertEquals(560f, (bounds.right - bounds.left).value, 0.5f)
        assertEquals(NavRailWidth.value + (933f - NavRailWidth.value) / 2f, (bounds.left + bounds.right).value / 2f, 0.5f)
        assertEquals(704f - 16f, bounds.bottom.value, 0.5f)
    }

    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_shellSnackbarClearsTheNavigationBarInset() {
        setShell(WindowLayout.Expanded)
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 15))
            .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
            .build()
        composeTestRule.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(hostView.rootView, insets) }
        composeTestRule.waitForIdle()

        assertEquals(704f - 15f - 16f, snackbar().bottom.value, 0.5f)
    }

    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_withAnArticleOpenSideBySide_shellSnackbarSpansBothPanes_notTheListPane() {
        val article = ArticleItem(
            id = "1", title = "Article 1", description = "<p>Body</p>", pubDate = "2h", source = "feed",
            url = "https://example.com/1", feedTitle = "Test Feed", feedId = 1, author = "J. Doe",
            excerpt = "Excerpt", minutesToRead = 3,
        )
        setShell(WindowLayout.Expanded, selectedArticle = article)

        // Centred on the whole content area (76 + (933 - 76) / 2), not on the 360dp list pane.
        val bounds = snackbar()
        assertEquals(560f, (bounds.right - bounds.left).value, 0.5f)
        assertEquals(NavRailWidth.value + (933f - NavRailWidth.value) / 2f, (bounds.left + bounds.right).value / 2f, 0.5f)
        assertEquals(704f - 16f, bounds.bottom.value, 0.5f)
    }

    @Test
    @Config(qualifiers = "w704dp-h933dp-port")
    fun medium_shellSnackbarIs560dp_centredOnTheContentAreaRightOfTheRail() {
        setShell(WindowLayout.Medium)

        val bounds = snackbar()
        assertEquals(560f, (bounds.right - bounds.left).value, 0.5f)
        assertEquals(NavRailWidth.value + (704f - NavRailWidth.value) / 2f, (bounds.left + bounds.right).value / 2f, 0.5f)
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp-port")
    fun compact_hasNoShellHost_screensKeepTheirOwn() {
        setShell(WindowLayout.Compact)

        assertNull("Compact content must not see a shell host", contentHost)
        composeTestRule.onNodeWithTag(SHELL_SNACKBAR_HOST_TAG).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun feedScreen_inTheShell_postsOfflineToTheShellHost_notIntoItsOwn() {
        composeTestRule.setContent {
            FeedTheme {
                AdaptiveShellContent(
                    layout = WindowLayout.Expanded,
                    currentRoute = TabDestination.Unread.route,
                    selectedArticle = null,
                    onTabSelected = {},
                    onCloseArticle = {},
                    reader = { _, _, _ -> },
                ) {
                    FeedScreenContent(
                        articleItems = emptyList(),
                        isRefreshing = false,
                        isOffline = true,
                        density = Density.Regular,
                        onArticleClick = { _, _ -> },
                        onRefresh = {},
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Exactly one node (a second would mean the screen also drew its own host), laid out
        // as the shell's centred 560dp host rather than inside the screen.
        composeTestRule.onNodeWithText("Offline — cache only").assertIsDisplayed()
        val bounds = snackbar()
        assertEquals(560f, (bounds.right - bounds.left).value, 0.5f)
        assertEquals(NavRailWidth.value + (933f - NavRailWidth.value) / 2f, (bounds.left + bounds.right).value / 2f, 0.5f)
    }
}
