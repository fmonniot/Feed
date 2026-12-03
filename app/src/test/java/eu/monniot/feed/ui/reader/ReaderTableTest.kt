package eu.monniot.feed.ui.reader

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import eu.monniot.feed.ui.theme.FeedTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * AR-04: [ReaderTable] shows every cell of a [ContentSegment.Table]. Cell text is the
 * assertion; the grid's look (borders, header fill, horizontal scroll) is manual verification.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReaderTableTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun ar04_everyCellOfTheGridIsRendered() {
        val table = htmlToContentSegments(
            "<table><tr><th>go</th><th>c++</th></tr><tr><td>1</td><td>2</td></tr></table>",
            Color.Blue,
        ).single() as ContentSegment.Table

        composeTestRule.setContent { FeedTheme { ReaderTable(table = table, fontSize = 18) } }

        composeTestRule.onNodeWithTag(READER_TABLE_TAG).assertIsDisplayed()
        listOf("go", "c++", "1", "2").forEach { composeTestRule.onNodeWithText(it).assertIsDisplayed() }
    }
}
