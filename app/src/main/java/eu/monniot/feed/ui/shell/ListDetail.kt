package eu.monniot.feed.ui.shell

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Width of the article list pane in the Expanded list-detail layout (VISUAL_SPEC: 360dp). */
val ListPaneWidth: Dp = 360.dp

/** Bottom scroll padding of an article list that has no tab bar below it (VISUAL_SPEC: inset + 24). */
val ListBottomPadding: Dp = 24.dp

/**
 * Navigation-bar (gesture bar) bottom inset that a scroll area must add to its OWN bottom content
 * padding so its last row clears the bar while the rows scroll behind it (BUG-66). Non-zero in
 * rail mode only (Medium / Expanded: no tab bar below the content, so nothing else clears the
 * bar); 0dp on Compact, where the tab bar already carries the inset, so it is never counted
 * twice. The shell deliberately does not pad the content box with it: that would shrink the
 * viewport and leave a blank strip under the gesture handle.
 */
@Composable
internal fun railBottomInset(): Dp =
    if (LocalWindowLayout.current == WindowLayout.Compact) 0.dp
    else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

/** Test tag on the 1px hairline between the list pane and the reader pane (Expanded). */
internal const val LIST_PANE_DIVIDER_TAG = "list_pane_divider"

/** Test tag on the container that draws the reader pane beside the list (Expanded). */
internal const val READER_PANE_TAG = "shell_reader_pane"

/**
 * How the list pane tells the shell it is showing a big mid-pane state (first run, inbox zero,
 * …). In Expanded such a state replaces BOTH the list and the reader pane (VISUAL_SPEC: rail
 * stays; same text column as the cover, vertically centred), so the shell must not draw the
 * 360dp split. Only the pane that builds the state knows it is showing one; the shell reads
 * the report. Defaults to a no-op so previews and tests that don't host a shell are unaffected.
 */
internal val LocalReportBigMidPaneState = compositionLocalOf<(Boolean) -> Unit> { {} }

/**
 * Report from the composition that shows a big mid-pane state: `true` while [active], reset to
 * `false` when this call leaves the composition (or [active] flips).
 */
@Composable
fun ReportBigMidPaneState(active: Boolean) {
    val report = LocalReportBigMidPaneState.current
    DisposableEffect(active) {
        report(active)
        onDispose { report(false) }
    }
}

/**
 * NAV-6: the hide-list toggle the shell hands to the side-by-side reader (null for the other
 * variants, which have no list beside them). [listHidden] flips the button to a right chevron / "Show list".
 */
internal class ReaderListToggle(val listHidden: Boolean, val onToggle: () -> Unit)

/**
 * Keeps this subtree composed and measured as a [width]-wide pane but gives it no space and
 * places nothing: no pixels, no hit targets, no accessibility nodes. Used to hide the article list
 * (NAV-6) without disposing it, so the list's scroll position and the inner NavHost's state
 * survive and "show list" restores it as it was. Not an animation: it flips in one frame.
 */
internal fun Modifier.composedButNotPlaced(width: Dp): Modifier = layout { measurable, constraints ->
    val w = width.roundToPx()
    measurable.measure(
        Constraints(
            minWidth = w,
            maxWidth = w,
            minHeight = if (constraints.hasBoundedHeight) constraints.maxHeight else 0,
            maxHeight = constraints.maxHeight,
        ),
    )
    layout(0, if (constraints.hasBoundedHeight) constraints.maxHeight else 0) {}
}
