package eu.monniot.feed.ui.shell

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The shell-level snackbar host (#143), or null when the screen should use its own.
 *
 * On Medium / Expanded the snackbar is capped at 560dp and centred on the content area right of
 * the rail, so it can't live inside a screen that only owns part of that area (Expanded's 360dp
 * list pane, #140). `AdaptiveShellContent` provides one [SnackbarHostState] here and draws its
 * host over the content area; `FeedScreen` / `SubscriptionsScreen` post to it when present and
 * keep their own in-screen host when it is null (Compact, where the host sits 16dp above the
 * tab bar, and standalone screen tests / previews).
 */
val LocalShellSnackbarHostState = compositionLocalOf<SnackbarHostState?> { null }

/** Maximum width of a snackbar (and bottom sheet) on Medium / Expanded windows. */
val OverlayMaxWidth: Dp = 560.dp

/** Test tag on the shell-level snackbar host. */
internal const val SHELL_SNACKBAR_HOST_TAG = "shell_snackbar_host"
