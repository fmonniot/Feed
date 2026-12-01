package eu.monniot.feed.ui.subs

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import eu.monniot.feed.shared.FeedUiItem
import eu.monniot.feed.ui.theme.FeedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #142 (NAV-5): "any open sheet" survives a fold. The Feeds sheets keep the *id* of the feed they
 * are about (saveable) and resolve it from the live list, so after the Activity is recreated a
 * rename sheet is still open and still renames the right feed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SubscriptionsSheetRestorationTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val restoration = StateRestorationTester(composeTestRule)

    private fun feed(id: Int, title: String) = FeedUiItem(
        id = id,
        displayTitle = title,
        rawCustomTitle = null,
        url = "https://example.com/$id",
        unreadCount = 0,
        isPaused = false,
        errorCount = 0,
        fetchIntervalMinutes = 60,
        categoryId = null,
    )

    private val broken = feed(3, "Broken Feed").copy(
        errorCount = 3,
        serverFeedStatus = "error",
        severity = "error",
        lastErrorKind = "http_4xx",
        lastHttpStatus = 404,
        consecutiveFailureCount = 3,
        lastAttempt = 1718900000L,
    )

    private val feeds = listOf(feed(1, "Field Notes"), feed(2, "The Loop"), broken)

    private fun render(onRename: (Int, String?) -> Unit = { _, _ -> }) {
        restoration.setContent {
            FeedTheme {
                SubscriptionsScreenContent(
                    feeds = feeds,
                    categories = emptyList(),
                    isLoading = false,
                    errorMessage = null,
                    addFeedError = null,
                    addFeedLoading = false,
                    onAddFeed = { _, _ -> },
                    onRename = onRename,
                    onSetCategory = { _, _ -> },
                    onSetFeedInterval = { _, _ -> },
                    onTogglePaused = { _, _ -> },
                    onDelete = {},
                    onErrorDismiss = {},
                    onAddFeedErrorDismiss = {},
                )
            }
        }
    }

    @Test
    fun renameSheet_staysOpenForTheSameFeedAfterRecreation() {
        var renamed: Pair<Int, String?>? = null
        render(onRename = { id, title -> renamed = id to title })

        composeTestRule.onNodeWithTag("overflow_menu_2").performClick()
        composeTestRule.onNodeWithTag("menu_rename_2").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Rename feed").assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Rename feed").assertIsDisplayed()
        val field = composeTestRule.onNodeWithTag("rename_feed_input")
        field.performTextClearance()
        field.performTextInput("Looped")
        composeTestRule.onNodeWithTag("rename_feed_confirm").performClick()
        composeTestRule.waitForIdle()

        assertEquals("the restored sheet is still about feed 2", 2 to "Looped", renamed)
    }

    @Test
    fun accordionExpansionSurvivesRecreation() {
        render()
        composeTestRule.onNodeWithTag("broken_feed_row_3").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("accordion_3").assertExists()

        restoration.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("accordion_3").assertExists()
    }
}
