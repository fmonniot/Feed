package eu.monniot.feed.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.monniot.feed.ui.theme.LocalFeedColors

/** Test tag on a rendered code block ([ContentSegment.Text] with `code` set). */
const val READER_CODE_TAG = "reader_code"

/**
 * A `<pre>` block (AR-32): monospace on a panel, lines never wrap, and a line longer than the column
 * scrolls the block sideways instead of breaking in the middle of a token.
 *
 * @param fontSize the reader's body font size in sp (the user preference); the code spans are `em`
 *   sizes of it (AR-29).
 * @param onTextLayout receives the text layout (the reader scrolls to in-page anchors with it).
 * @param textModifier applied to the text itself, inside the block's padding (position tracking for anchor scrolling).
 */
@Composable
fun ReaderCodeBlock(
    segment: ContentSegment.Text,
    fontSize: Int,
    modifier: Modifier = Modifier,
    textModifier: Modifier = Modifier,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    val colors = LocalFeedColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(colors.panel)
            .border(0.5.dp, colors.border, RoundedCornerShape(6.dp))
            .testTag(READER_CODE_TAG),
    ) {
        Text(
            text = segment.annotatedString,
            softWrap = false,
            onTextLayout = onTextLayout,
            style = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = fontSize.sp,
                lineHeight = (fontSize * 1.4).sp,
                letterSpacing = 0.sp,
                color = colors.ink,
            ),
            // [textModifier] comes last: position tracking must measure the text itself, below the
            // padding, or an in-page anchor scroll lands 10dp too high.
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .then(textModifier),
        )
    }
}
