package eu.monniot.feed.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import eu.monniot.feed.ui.theme.LocalFeedColors

/** Max width of the Feeds / Settings column on Medium / Expanded (VISUAL_SPEC: 640dp, centred). */
val CenteredColumnMaxWidth: Dp = 640.dp

/** Test tag on the (possibly capped) column box of [CenteredColumnPane]. */
internal const val CENTERED_COLUMN_TAG = "centered_column"

/** Test tags on the column's side hairlines; present only when the pane is wider than the column. */
internal const val CENTERED_COLUMN_LEFT_HAIRLINE_TAG = "centered_column_hairline_left"
internal const val CENTERED_COLUMN_RIGHT_HAIRLINE_TAG = "centered_column_hairline_right"

/**
 * Feeds / Settings on the inner screen: header + body held to one reading-width column of at
 * most [CenteredColumnMaxWidth], centred in the space right of the rail. Side 1px `border`
 * hairlines appear only when the pane is wider than the column (Expanded, 857dp at 933): with
 * no gutter (Medium, 628dp) the left one would double the rail's border and the right one
 * would sit on the screen edge.
 *
 * When [enabled] is false (Compact, or a tab that isn't Feeds / Settings) the same nodes are
 * composed with no cap and no hairlines, so [content] keeps its composition position as the
 * route or the layout changes.
 */
@Composable
internal fun CenteredColumnPane(
    enabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val hairline = LocalFeedColors.current.border
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val gutters = enabled && maxWidth > CenteredColumnMaxWidth
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxHeight()
                .widthIn(max = if (enabled) CenteredColumnMaxWidth else Dp.Infinity)
                .fillMaxWidth()
                .testTag(CENTERED_COLUMN_TAG),
        ) {
            content()
            if (gutters) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .width(1.dp)
                        .background(hairline)
                        .testTag(CENTERED_COLUMN_LEFT_HAIRLINE_TAG),
                )
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(1.dp)
                        .background(hairline)
                        .testTag(CENTERED_COLUMN_RIGHT_HAIRLINE_TAG),
                )
            }
        }
    }
}
