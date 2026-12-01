package eu.monniot.feed.ui.subs

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import eu.monniot.feed.ui.shell.LocalContentStartInset
import eu.monniot.feed.ui.shell.NavRailWidth
import eu.monniot.feed.ui.shell.ProvideWindowLayout
import eu.monniot.feed.ui.theme.FeedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #143 (Fold 8 phase 7): on Medium / Expanded the bottom sheet is capped at 560dp and centred on
 * the content area right of the 76dp rail, while the scrim still covers the whole window. The
 * sheet lives in a `Dialog` (a separate window), so these also prove `LocalWindowLayout` /
 * `LocalContentStartInset` reach it. Layout comes from the Robolectric window qualifier through
 * the real [ProvideWindowLayout]; Robolectric's density is 1px = 1dp, so bounds read in dp.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FeedBottomSheetLayoutTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun setSheet(startInset: androidx.compose.ui.unit.Dp) {
        composeTestRule.setContent {
            FeedTheme {
                ProvideWindowLayout {
                    CompositionLocalProvider(LocalContentStartInset provides startInset) {
                        FeedBottomSheet(title = "Rename feed", onDismiss = {}) {
                            Text("body")
                        }
                    }
                }
            }
        }
    }

    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_sheetIs560dp_centredOnTheContentAreaRightOfTheRail_scrimCoversTheWholeWindow() {
        setSheet(NavRailWidth)

        val sheet = composeTestRule.onNodeWithTag("sheet", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(560f, (sheet.right - sheet.left).value, 0.5f)
        assertEquals(NavRailWidth.value + (933f - NavRailWidth.value) / 2f, (sheet.left + sheet.right).value / 2f, 0.5f)
        assertEquals("sheet stays anchored to the bottom", 704f, sheet.bottom.value, 0.5f)

        val scrim = composeTestRule.onNodeWithTag("sheet_scrim", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals("scrim reaches the left window edge (rail included)", 0f, scrim.left.value, 0.5f)
        assertEquals(933f, scrim.right.value, 0.5f)
    }

    @Test
    @Config(qualifiers = "w704dp-h933dp-port")
    fun medium_sheetIs560dp_centredOnTheContentAreaRightOfTheRail() {
        setSheet(NavRailWidth)

        val sheet = composeTestRule.onNodeWithTag("sheet", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(560f, (sheet.right - sheet.left).value, 0.5f)
        assertEquals(NavRailWidth.value + (704f - NavRailWidth.value) / 2f, (sheet.left + sheet.right).value / 2f, 0.5f)
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp-port")
    fun compact_sheetIsFullWidth() {
        setSheet(0.dp)

        val sheet = composeTestRule.onNodeWithTag("sheet", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(0f, sheet.left.value, 0.5f)
        assertEquals(475f, sheet.right.value, 0.5f)
    }
}
