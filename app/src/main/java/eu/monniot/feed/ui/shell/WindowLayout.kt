package eu.monniot.feed.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The single width-derived layout value every Galaxy Z Fold 8 adaptive phase reads
 * (VISUAL_SPEC §Mobile layout (Android · Galaxy Z Fold 8)):
 *
 * - [Compact]  < 600dp  — cover screen (~475dp): bottom tab bar.
 * - [Medium]   600–839dp — inner portrait (~704dp): 76dp rail, one pane.
 * - [Expanded] >= 840dp  — inner landscape (~933dp): 76dp rail, list + reader panes.
 *
 * Derived from the window width, never from the device model or fold state.
 */
enum class WindowLayout { Compact, Medium, Expanded }

/** Width (dp) at which [WindowLayout.Medium] starts. */
const val MEDIUM_BREAKPOINT_DP = 600

/** Width (dp) at which [WindowLayout.Expanded] starts. */
const val EXPANDED_BREAKPOINT_DP = 840

/** Pure mapping from a window width in dp to its [WindowLayout] (600 / 840 breakpoints). */
fun windowLayoutFor(widthDp: Int): WindowLayout = when {
    widthDp < MEDIUM_BREAKPOINT_DP -> WindowLayout.Compact
    widthDp < EXPANDED_BREAKPOINT_DP -> WindowLayout.Medium
    else -> WindowLayout.Expanded
}

/** Width of the navigation rail shown in [WindowLayout.Medium] and [WindowLayout.Expanded]. */
val NavRailWidth: Dp = 76.dp

/**
 * The current [WindowLayout]. Defaults to [WindowLayout.Compact] so previews and tests
 * that don't provide it behave like the cover screen (today's layout).
 */
val LocalWindowLayout = compositionLocalOf { WindowLayout.Compact }

/**
 * Start inset of the content area: [NavRailWidth] under the rail (provided by AdaptiveShellContent
 * on Medium / Expanded), 0 otherwise.
 * Lets sheets and snackbars centre on the content area right of the rail. Defaults to 0.dp.
 */
val LocalContentStartInset = compositionLocalOf { 0.dp }

/**
 * Provides [LocalWindowLayout] (derived from the window width in [LocalWindowInfo]) and
 * [LocalContentStartInset] to [content]. Call from inside the theme at the top of `setContent`.
 */
@Composable
fun ProvideWindowLayout(content: @Composable () -> Unit) {
    val widthPx = LocalWindowInfo.current.containerSize.width
    val density = LocalDensity.current
    val widthDp = with(density) { widthPx.toDp() }.value.toInt()
    val layout = windowLayoutFor(widthDp)
    // Only the area right of the rail has a start inset: AdaptiveShellContent re-provides
    // NavRailWidth there (#139). Outside the shell (login) there is no rail, so 0.dp.
    val startInset = 0.dp
    CompositionLocalProvider(
        LocalWindowLayout provides layout,
        LocalContentStartInset provides startInset,
        content = content,
    )
}
