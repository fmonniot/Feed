package eu.monniot.feed.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.monniot.feed.ui.theme.LocalFeedColors
import eu.monniot.feed.ui.theme.SourceSerif4

/** Test tag on a rendered [ContentSegment.Table]. */
const val READER_TABLE_TAG = "reader_table"

/** Narrowest a table column gets before the table scrolls sideways instead of squeezing further. */
private val TABLE_MIN_COLUMN_WIDTH: Dp = 96.dp

/** Table text relative to the body size, so it follows the user's font-size preference. */
private const val TABLE_TEXT_SCALE = 0.85f

/**
 * A [ContentSegment.Table] as a bordered grid. Columns share the available width equally;
 * when that would leave them narrower than [TABLE_MIN_COLUMN_WIDTH] the grid keeps that width
 * and scrolls horizontally. Header cells are semi-bold on the panel colour.
 *
 * @param fontSize the reader's body font size in sp (the user preference).
 */
@Composable
fun ReaderTable(
    table: ContentSegment.Table,
    fontSize: Int,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFeedColors.current
    BoxWithConstraints(modifier = modifier.fillMaxWidth().testTag(READER_TABLE_TAG)) {
        val columnWidth = maxOf(TABLE_MIN_COLUMN_WIDTH, maxWidth / table.columns)
        Column(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .border(1.dp, colors.border),
        ) {
            table.rows.forEach { row ->
                Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                    row.forEach { cell ->
                        Text(
                            text = cell.text,
                            style = TextStyle(
                                fontFamily = SourceSerif4,
                                fontWeight = if (cell.header) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = (fontSize * TABLE_TEXT_SCALE).sp,
                                lineHeight = (fontSize * TABLE_TEXT_SCALE * 1.4f).sp,
                                color = colors.ink,
                            ),
                            modifier = Modifier
                                .width(columnWidth * cell.colSpan)
                                .fillMaxHeight()
                                .then(if (cell.header) Modifier.background(colors.panel) else Modifier)
                                .border(0.5.dp, colors.border)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}
