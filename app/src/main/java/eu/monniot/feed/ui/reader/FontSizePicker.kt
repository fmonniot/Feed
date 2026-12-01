package eu.monniot.feed.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.monniot.feed.ui.theme.IbmPlexSans
import eu.monniot.feed.ui.theme.LocalFeedColors

/**
 * The values offered by the reader's `Aa` popover: VISUAL_SPEC §Reader / Font-size picker, six
 * fixed steps over the 14..24 range `UserPrefs.setFontSize` clamps to. Same set as the Settings
 * "Reader font size" segmented control.
 */
val FONT_SIZE_OPTIONS: List<Int> = listOf(14, 16, 18, 20, 22, 24)

/** Test tag on the popover container. */
const val FONT_SIZE_PICKER_TAG = "font_size_picker"

/** Test tag for one option cell; the value is appended (`font_size_option_18`). */
fun fontSizeOptionTag(value: Int): String = "font_size_option_$value"

/**
 * The `Aa` popover (READ-3): one 30dp cell per [FONT_SIZE_OPTIONS] value, the active one
 * (`ink` background, `panel` text) being [current].
 *
 * Draws inside its parent, over everything else the parent shows, and anchors to the parent's
 * top-right at `top-inset + 42`, `right 16` (VISUAL_SPEC §Mobile (Android) · Reader: the top bar
 * is taller than the desktop's because it clears the status bar, so a fixed 56 would cover the
 * buttons). Hosted by [ReaderScreen] on its own bounds, so the side-by-side reader's popover
 * sits at the *pane's* top-right rather than the window's.
 *
 * A tap anywhere outside the cells dismisses it ([onDismiss]); picking a value calls
 * [onSelect] (the host persists it and closes the popover).
 */
@Composable
internal fun FontSizePickerPopover(
    current: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFeedColors.current
    val shape = RoundedCornerShape(4.dp)

    // Full-size transparent catcher so an outside tap closes the popover and never reaches the
    // reader body underneath.
    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(top = 42.dp, end = 16.dp)
                .testTag(FONT_SIZE_PICKER_TAG)
                // 0 8px 24px rgba(0,0,0,.08)
                .shadow(
                    elevation = 8.dp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = 0.08f),
                    spotColor = Color.Black.copy(alpha = 0.08f),
                )
                .background(colors.panel, shape)
                .border(1.dp, colors.borderStrong, shape)
                .padding(6.dp)
                .pointerInput(Unit) { detectTapGestures { } },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FONT_SIZE_OPTIONS.forEach { value ->
                val active = value == current
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(30.dp)
                        .background(if (active) colors.ink else Color.Transparent, shape)
                        .clickable { onSelect(value) }
                        .semantics {
                            role = Role.RadioButton
                            selected = active
                            contentDescription = "Font size $value"
                        }
                        .testTag(fontSizeOptionTag(value)),
                ) {
                    Text(
                        text = value.toString(),
                        style = TextStyle(
                            fontFamily = IbmPlexSans,
                            fontWeight = FontWeight.Normal,
                            fontSize = 12.sp,
                            fontFeatureSettings = "tnum",
                            textAlign = TextAlign.Center,
                            color = if (active) colors.panel else colors.ink2,
                        ),
                    )
                }
            }
        }
    }
}
