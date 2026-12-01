package eu.monniot.feed.ui.shell

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable

/**
 * The shell's fold-surviving UI state (NAV-5), in one place.
 *
 * Folding / unfolding / rotating the Fold 8 recreates the Activity (no `android:configChanges`),
 * and the new window width may select another layout. `rememberSaveable` keys its saved value by
 * the composition position of the call site, so state declared *inside* a layout-specific branch
 * (the Compact reader overlay vs. the Expanded reader pane, a list that only exists while it has
 * rows) is looked up at a different position after the fold and silently reset. Everything the
 * user would notice losing therefore lives here, created once at the top of [MainTabShell] —
 * above every layout-dependent branch — and handed down:
 *
 * - [unreadListState] / [allListState]: one list position per tab (VISUAL_SPEC: "list scroll").
 * - [readerScrollState]: the open article's reading position, keyed by article id so another
 *   article starts at the top.
 * - [fontPickerOpen]: the reader's `Aa` popover, keyed by article id like the scroll.
 * - [listHidden]: NAV-6, ignored by the shell wherever the list can't be hidden.
 * - [showAddFeedDialog] / [showNewCategorySheet] / [showMarkAllReadDialog]: the sheets the shell
 *   owns, so one stays open across a fold.
 *
 * The selected article itself is not here: it is `FeedViewModel` state, and the VM survives
 * recreation. The active tab is the tab `NavController`'s (also saved).
 *
 * Create with [rememberShellState]; tests wrap [AdaptiveShellContent] in the same holder so they
 * exercise the real hoisting.
 */
@Stable
class ShellState internal constructor(
    val unreadListState: LazyListState,
    val allListState: LazyListState,
    val readerScrollState: ScrollState,
    val fontPickerOpen: MutableState<Boolean>,
    val listHidden: MutableState<Boolean>,
    val showAddFeedDialog: MutableState<Boolean>,
    val showNewCategorySheet: MutableState<Boolean>,
    val showMarkAllReadDialog: MutableState<Boolean>,
) {
    /** The list position for a tab route, or null for tabs without an article list. */
    fun listStateFor(route: String): LazyListState? = when (route) {
        TabDestination.Unread.route -> unreadListState
        TabDestination.All.route -> allListState
        else -> null
    }
}

/**
 * Creates the saveable [ShellState]. Call it once, at the top of the shell, before anything that
 * depends on the window layout.
 *
 * @param selectedArticleId the open article, or null; reader scroll and the font popover start
 *   afresh when it changes (a different article opens at the top).
 */
@Composable
fun rememberShellState(selectedArticleId: String?): ShellState {
    val unreadListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val allListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val readerScrollState = rememberSaveable(selectedArticleId, saver = ScrollState.Saver) { ScrollState(0) }
    val fontPickerOpen = rememberSaveable(selectedArticleId) { mutableStateOf(false) }
    val listHidden = rememberSaveable { mutableStateOf(false) }
    val showAddFeedDialog = rememberSaveable { mutableStateOf(false) }
    val showNewCategorySheet = rememberSaveable { mutableStateOf(false) }
    val showMarkAllReadDialog = rememberSaveable { mutableStateOf(false) }
    return ShellState(
        unreadListState = unreadListState,
        allListState = allListState,
        readerScrollState = readerScrollState,
        fontPickerOpen = fontPickerOpen,
        listHidden = listHidden,
        showAddFeedDialog = showAddFeedDialog,
        showNewCategorySheet = showNewCategorySheet,
        showMarkAllReadDialog = showMarkAllReadDialog,
    )
}
