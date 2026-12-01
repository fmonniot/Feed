package eu.monniot.feed.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.monniot.feed.ui.theme.LocalFeedColors
import eu.monniot.feed.ui.theme.SourceSerif4

/** Test tag on [ReaderEmptyPane]. */
const val READER_EMPTY_PANE_TAG = "reader_empty_pane"

/** READ-6 copy, shared verbatim with the web reader pane. */
const val READER_EMPTY_PANE_TEXT = "Select an article to begin reading."

/**
 * READ-6: the reader pane of the Expanded list-detail layout while nothing is selected
 * (VISUAL_SPEC §Mobile (Android) · Inner screen, "Nothing selected"): a 32sp `ink2` serif
 * em-dash over serif italic 16sp `ink3` copy, centred both ways. Nothing is auto-selected on
 * arrival, so this is what the pane shows until the user taps a row.
 */
@Composable
fun ReaderEmptyPane(modifier: Modifier = Modifier) {
    val colors = LocalFeedColors.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag(READER_EMPTY_PANE_TAG),
    ) {
        Text(
            text = "—",
            style = TextStyle(fontFamily = SourceSerif4, fontSize = 32.sp, lineHeight = 32.sp, color = colors.ink2),
        )
        Text(
            text = READER_EMPTY_PANE_TEXT,
            style = TextStyle(
                fontFamily = SourceSerif4,
                fontStyle = FontStyle.Italic,
                fontSize = 16.sp,
                color = colors.ink3,
            ),
        )
    }
}
