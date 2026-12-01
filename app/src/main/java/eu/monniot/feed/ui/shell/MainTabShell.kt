package eu.monniot.feed.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import eu.monniot.feed.FeedViewModel
import eu.monniot.feed.shared.ArticleItem
import eu.monniot.feed.shared.UiState
import eu.monniot.feed.shared.data.Density
import eu.monniot.feed.ui.feed.ArticleFilter
import eu.monniot.feed.ui.feed.FeedScreenContent
import eu.monniot.feed.ui.reader.ReaderEmptyPane
import eu.monniot.feed.ui.reader.ReaderScreen
import eu.monniot.feed.ui.reader.ReaderVariant
import eu.monniot.feed.shared.FeedUiItem
import eu.monniot.feed.shared.api.Category
import eu.monniot.feed.ui.subs.SubscriptionsScreenContent
import eu.monniot.feed.ui.subs.FeedBottomSheet
import eu.monniot.feed.ui.theme.FeedSnackbarHost
import eu.monniot.feed.ui.theme.FeedTheme
import eu.monniot.feed.ui.theme.LocalFeedColors
import eu.monniot.feed.ui.theme.LocalFeedTypography
import eu.monniot.feed.ui.theme.SourceSerif4

// ---------------------------------------------------------------------------
// Tab destinations
// ---------------------------------------------------------------------------

internal sealed class TabDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    data object Unread : TabDestination("unread", "Unread", Icons.Default.RadioButtonChecked)
    data object All : TabDestination("all", "All", Icons.AutoMirrored.Filled.FormatListBulleted)
    data object Feeds : TabDestination("feeds", "Feeds", Icons.Default.RssFeed)
    data object Settings : TabDestination("settings", "Settings", Icons.Default.Settings)
}

internal val tabDestinations = listOf(
    TabDestination.Unread,
    TabDestination.All,
    TabDestination.Feeds,
    TabDestination.Settings,
)

// ---------------------------------------------------------------------------
// Ticket #9: "Mark all as read" confirmation threshold
// ---------------------------------------------------------------------------

/**
 * Above this many unread articles, "Mark all as read" requires an explicit
 * confirmation dialog before firing — guards against an accidental tap wiping
 * out a large unread queue. At or below this count, the action fires directly.
 */
internal const val MARK_ALL_READ_CONFIRM_THRESHOLD = 50

/**
 * Pure decision function for whether tapping "Mark all as read" with
 * [unreadCount] unread articles should show a confirmation dialog first.
 * Extracted so the threshold logic can be unit-tested without Compose.
 */
internal fun shouldConfirmMarkAllAsRead(unreadCount: Int): Boolean =
    unreadCount > MARK_ALL_READ_CONFIRM_THRESHOLD

/**
 * Pure composition of the All-tab header subtitle: "N unread · M total".
 *
 * Extracted so the binding — [unreadCount] from the VM and, per #108, [totalCount]
 * from the aggregate `totalCount` flow rather than `articleItems.size` — can be
 * pinned by a JVM test. [MainTabShell] can't run under Robolectric (see
 * [MarkAllReadTest]), so this string is the only unit-testable surface of that
 * wiring; a rebind back to the page-window size would show up as a failing
 * assertion here.
 */
internal fun allTabSubtitle(unreadCount: Int, totalCount: Int): String =
    "$unreadCount unread · $totalCount total"

/**
 * Pure composition of the Feeds-tab header subtitle: "{N} subscriptions ·
 * {M} categories" (#124, VISUAL_SPEC.md §Mobile (Android) · Feeds). Extracted
 * for unit testing, mirroring [allTabSubtitle].
 */
internal fun feedsTabSubtitle(feedCount: Int, categoryCount: Int): String {
    val feedsWord = if (feedCount == 1) "subscription" else "subscriptions"
    val categoriesWord = if (categoryCount == 1) "category" else "categories"
    return "$feedCount $feedsWord · $categoryCount $categoriesWord"
}

// ---------------------------------------------------------------------------
// TabScreenHeader — shared top bar for all tab screens
// ---------------------------------------------------------------------------

@Composable
fun TabScreenHeader(
    title: String,
    subtitle: String,
    actions: @Composable RowScope.() -> Unit = {},
    trailingContent: @Composable ColumnScope.() -> Unit = {},
) {
    val colors = LocalFeedColors.current
    val typography = LocalFeedTypography.current
    val borderColor = colors.border

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bg)
            .padding(start = 22.dp, end = 22.dp, top = 14.dp)
            .testTag("tab_screen_header")
            .drawBehind {
                drawLine(
                    color = borderColor,
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = typography.listSectionTitle.copy(
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = (-0.02).sp,
                    lineHeight = (30 * 1.05).sp,
                    color = colors.ink,
                ),
                modifier = Modifier.weight(1f),
            )
            actions()
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = typography.listExcerpt.copy(color = colors.ink3, fontSize = 12.sp),
        )
        trailingContent()
    }
}

// ---------------------------------------------------------------------------
// MainTabShell
// ---------------------------------------------------------------------------

@Composable
fun MainTabShell(
    viewModel: FeedViewModel,
    onViewRawResponse: ((feedId: Int) -> Unit)? = null,
) {
    val tabNavController = rememberNavController()
    val navBackStackEntry by tabNavController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: TabDestination.Unread.route

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val feeds by viewModel.feeds.collectAsStateWithLifecycle()
    // #124: the Feeds-tab subtitle also reports the category count ("{N} subscriptions · {M} categories").
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val categoryCount = categories.size
    val username by viewModel.username.collectAsStateWithLifecycle()
    val unreadCount by viewModel.unreadCount.collectAsStateWithLifecycle()
    // Open article = VM state, not a route: non-null means a reader is showing. Resolved by
    // id (not from the article list's page window) so it survives tab switches and folds.
    val selectedArticle by viewModel.selectedArticle.collectAsStateWithLifecycle()
    // The id, not selectedArticle?.id: it is the VM's own StateFlow (always current), so the
    // per-article saved state below never sees a transient null while the article re-resolves.
    val selectedArticleId by viewModel.selectedArticleId.collectAsStateWithLifecycle()
    // Fold-surviving UI state (NAV-5, #142): list positions, reader scroll, popover / sheet
    // flags, hidden list. Created here, above every layout-dependent branch, so a fold looks it
    // up at the same position and it is restored instead of reset. See [ShellState].
    val shell = rememberShellState(selectedArticleId)
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()

    // #108: the "N total" subtitle must reflect the FULL count matching the
    // current filter, not `articleItems.size` — that only counts the pages
    // loaded into the window so far (50, then 100, …). Source it from the VM's
    // aggregate `totalCount` flow, mirroring the web client's ArticleList header.
    val totalCount by viewModel.totalCount.collectAsStateWithLifecycle()

    // Hoisted state: the "Add feed" dialog can be opened from the app bar action. Saveable (via
    // [shell]) so a sheet that is open when the device folds is still open afterwards.
    var showAddFeedDialog by shell.showAddFeedDialog
    // #124: app-bar overflow → "+ New category…" sheet, same reset-on-consume
    // hoisting as showAddFeedDialog above.
    var showNewCategorySheet by shell.showNewCategorySheet

    // #134: Feeds-tab search is a full-screen mode. When active, the Feeds
    // topBar swaps its "Feeds" title header for FeedsSearchTopBar (back ‹ +
    // filter box); the ⌕ app-bar action enters it and the back chevron (or the
    // system back button) exits, clearing the query. State is hoisted here
    // because both the swapped header and the filtered list (in
    // SubscriptionsScreenContent) are siblings under this shell. rememberSaveable
    // so a config change (rotation, dark-mode toggle, resize) preserves both the
    // active state and any in-progress filter.
    var feedsSearchActive by rememberSaveable { mutableStateOf(false) }
    var feedsSearchQuery by rememberSaveable { mutableStateOf("") }
    val exitFeedsSearch: () -> Unit = {
        val (active, query) = exitFeedsSearchState()
        feedsSearchActive = active
        feedsSearchQuery = query
    }
    // System / predictive back exits search mode first (clearing the query)
    // rather than leaving the Feeds tab. Gated on the Feeds tab being the
    // current destination: feedsSearchActive survives tab switches, so without
    // this guard a back press on another tab (e.g. Unread, the start
    // destination with nothing to pop) would be silently consumed to clear
    // invisible search state, forcing the user to press back twice to leave.
    BackHandler(
        enabled = feedsSearchActive && currentRoute == TabDestination.Feeds.route,
        onBack = exitFeedsSearch,
    )

    // Ticket #9: "Mark all as read" — confirmation dialog gated by unreadCount
    // (see shouldConfirmMarkAllAsRead / MARK_ALL_READ_CONFIRM_THRESHOLD).
    var showMarkAllReadDialog by shell.showMarkAllReadDialog
    val onMarkAllAsReadRequested: () -> Unit = {
        if (shouldConfirmMarkAllAsRead(unreadCount)) {
            showMarkAllReadDialog = true
        } else {
            viewModel.markAllAsRead()
        }
    }

    // NAV-6: hide the list pane beside the reader (Expanded only). Part of [shell], so it survives
    // tab switches, folds and recreation; the shell ignores it in any layout / state where the
    // list can't be hidden. Deliberately not reset on logout: it is inert without a selection and
    // logout clears the selection.
    var listHidden by shell.listHidden

    AdaptiveShellContent(
        layout = LocalWindowLayout.current,
        currentRoute = currentRoute,
        selectedArticle = selectedArticle,
        onCloseArticle = { viewModel.closeArticle() },
        listHidden = listHidden,
        onListHiddenChange = { listHidden = it },
        reader = { article, variant, listToggle ->
            ReaderScreen(
                article = article,
                fontSize = prefs.fontSize,
                onFontSizeChange = { viewModel.updateFontSize(it) },
                onBack = { viewModel.closeArticle() },
                scrollState = shell.readerScrollState,
                fontPickerOpen = shell.fontPickerOpen,
                onMarkAsUnread = { viewModel.markAsUnread(article.id) },
                variant = variant,
                onToggleList = listToggle?.onToggle,
                listHidden = listToggle?.listHidden ?: false,
            )
        },
        onTabSelected = { route ->
            tabNavController.navigate(route) {
                popUpTo(tabNavController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        },
        topBar = {
            when (currentRoute) {
                TabDestination.Unread.route -> TabScreenHeader(
                    title = "Unread",
                    subtitle = "$unreadCount articles",
                    actions = {
                        MarkAllReadAction(onClick = onMarkAllAsReadRequested)
                    },
                ) {
                    if (uiState is UiState.Error) {
                        SyncErrorRow(
                            onRetry = { viewModel.syncFromServer() },
                        )
                    }
                }
                TabDestination.All.route -> TabScreenHeader(
                    title = "All",
                    subtitle = allTabSubtitle(unreadCount, totalCount),
                    actions = {
                        MarkAllReadAction(onClick = onMarkAllAsReadRequested)
                    },
                ) {
                    if (uiState is UiState.Error) {
                        SyncErrorRow(
                            onRetry = { viewModel.syncFromServer() },
                        )
                    }
                }
                TabDestination.Feeds.route -> if (feedsSearchActive) {
                    // #134: full-screen search mode replaces the whole "Feeds"
                    // header (reusing its real estate) with the search-bar row.
                    // The other app-bar actions (+, ⋯) are gone while it's open.
                    FeedsSearchTopBar(
                        query = feedsSearchQuery,
                        onQueryChange = { feedsSearchQuery = it },
                        onExit = exitFeedsSearch,
                    )
                } else TabScreenHeader(
                    title = "Feeds",
                    subtitle = feedsTabSubtitle(feeds.size, categoryCount),
                    actions = {
                        // BUG-31: IconButton's default 48dp touch target is taller than
                        // the title text, which pushed the "Feeds" title down within the
                        // vertically-centered header Row relative to the other tabs (none
                        // of which render an `actions` button). Constrain to 32dp — same
                        // convention as the feed-row overflow menu in SubscriptionsScreen —
                        // so the header Row's height (and thus the title's vertical
                        // position) matches Unread / All / Settings.
                        //
                        // #124/BUG-61/#134: app-bar action cluster — Search, Add feed,
                        // overflow ("+ New category…") — matching spec/VISUAL_SPEC.md's
                        // three-icon "App-bar actions" cluster (and spec/story-board/
                        // prototypes/subscriptions.jsx's `appBarActions`). #134: the ⌕ is
                        // now a plain action that enters the full-screen search mode above
                        // (no toggled-open styling); its active flag and query are hoisted
                        // to MainTabShell (feedsSearchActive) since the swapped header and
                        // the filtered list (SubscriptionsScreenContent) are siblings.
                        FeedsSearchToggleAction(onEnter = { feedsSearchActive = true })
                        Spacer(modifier = Modifier.width(6.dp))
                        IconButton(
                            onClick = { showAddFeedDialog = true },
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("add_feed_action"),
                        ) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = "Add feed",
                                tint = LocalFeedColors.current.ink,
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Box {
                            var showFeedsOverflowMenu by remember { mutableStateOf(false) }
                            IconButton(
                                onClick = { showFeedsOverflowMenu = true },
                                modifier = Modifier
                                    .size(32.dp)
                                    .testTag("feeds_overflow_action"),
                            ) {
                                Icon(
                                    Icons.Default.MoreVert,
                                    contentDescription = "Feeds options",
                                    tint = LocalFeedColors.current.ink,
                                )
                            }
                            androidx.compose.material3.DropdownMenu(
                                expanded = showFeedsOverflowMenu,
                                onDismissRequest = { showFeedsOverflowMenu = false },
                            ) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("+ New category…") },
                                    onClick = {
                                        showFeedsOverflowMenu = false
                                        showNewCategorySheet = true
                                    },
                                    modifier = Modifier.testTag("menu_new_category"),
                                )
                            }
                        }
                    },
                )
                TabDestination.Settings.route -> TabScreenHeader(
                    title = "Settings",
                    subtitle = if (username.isNotBlank()) "Signed in as $username" else "Settings",
                )
            }
        },
    ) {
        NavHost(
            navController = tabNavController,
            startDestination = TabDestination.Unread.route,
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
        ) {
            composable(TabDestination.Unread.route) {
                eu.monniot.feed.ui.feed.FeedScreen(
                    viewModel = viewModel,
                    onRefresh = { viewModel.syncFromServer() },
                    onFirstRunPasteUrl = { tabNavController.navigate(TabDestination.Feeds.route) },
                    onFirstRunImportOpml = { tabNavController.navigate(TabDestination.Settings.route) },
                    onBrowseAll = { tabNavController.navigate(TabDestination.All.route) },
                    initialFilter = eu.monniot.feed.ui.feed.ArticleFilter.Unread,
                    listState = shell.unreadListState,
                )
            }
            composable(TabDestination.All.route) {
                eu.monniot.feed.ui.feed.FeedScreen(
                    viewModel = viewModel,
                    onRefresh = { viewModel.syncFromServer() },
                    onFirstRunPasteUrl = { tabNavController.navigate(TabDestination.Feeds.route) },
                    onFirstRunImportOpml = { tabNavController.navigate(TabDestination.Settings.route) },
                    initialFilter = eu.monniot.feed.ui.feed.ArticleFilter.All,
                    listState = shell.allListState,
                )
            }
            composable(TabDestination.Feeds.route) {
                eu.monniot.feed.ui.subs.SubscriptionsScreen(
                    viewModel = viewModel,
                    showAddFeedDialog = showAddFeedDialog,
                    onAddFeedDialogShown = { showAddFeedDialog = false },
                    showNewCategorySheet = showNewCategorySheet,
                    onNewCategorySheetShown = { showNewCategorySheet = false },
                    searchQuery = feedsSearchQuery,
                    onViewRaw = onViewRawResponse,
                )
            }
            composable(TabDestination.Settings.route) {
                eu.monniot.feed.ui.settings.SettingsScreen(
                    viewModel = viewModel,
                    onLogout = { viewModel.logout() },
                )
            }
        }
    }

    // Ticket #9: confirmation dialog for "Mark all as read" above the
    // MARK_ALL_READ_CONFIRM_THRESHOLD.
    if (showMarkAllReadDialog) {
        // This sheet sits outside AdaptiveShellContent's content subtree, so it would see a 0dp
        // start inset; re-provide the rail width so it centres on the content area like every
        // other sheet (#143).
        CompositionLocalProvider(
            LocalContentStartInset provides if (LocalWindowLayout.current != WindowLayout.Compact) NavRailWidth else 0.dp,
        ) {
            MarkAllReadConfirmDialog(
                unreadCount = unreadCount,
                onConfirm = {
                    viewModel.markAllAsRead()
                    showMarkAllReadDialog = false
                },
                onDismiss = { showMarkAllReadDialog = false },
            )
        }
    }
}

/**
 * #134: the Feeds search-mode **exit transition** — leave search mode and
 * clear the query — returned as `(active, query)` so `MainTabShell` and the
 * `SubscriptionsScreenTest` harnesses drive the *same* production logic rather
 * than each hand-duplicating `false to ""`. This is the seam that
 * `toggleFeedsSearch` provided before #134 removed it: if the "exit clears the
 * query" invariant ever changes, it changes here, and the search tests (which
 * call this) catch a regression instead of silently passing against a copy.
 */
internal fun exitFeedsSearchState(): Pair<Boolean, String> = false to ""

/**
 * #134: the Feeds tab's "Search" app-bar icon button — the first of the
 * three 32×32 icon buttons in the app-bar action cluster (Search, Add,
 * Overflow), per spec/VISUAL_SPEC.md §Mobile (Android) · Feeds and
 * spec/story-board/prototypes/subscriptions.jsx's `appBarActions`/`appBarBtn`.
 * Matches the Add/Overflow buttons' 32dp shape.
 *
 * It is a **plain action, not a toggle**: tapping it enters the full-screen
 * search mode (which swaps this whole header for [FeedsSearchTopBar]), so it
 * carries no toggled-open `accentSoft` styling — leaving search mode is the
 * back chevron's job, not a second tap here. (This replaced BUG-61's inline
 * filter field, which the ⌕ toggled open in place above the list; see #134.)
 *
 * Accessibility tradeoff: `size(32.dp)` fixes the incoming constraints, so
 * M3's `minimumInteractiveComponentSize` inside `IconButton` can't grow the
 * tap area to the 48dp minimum — this whole cluster (Search/Add/Overflow) is
 * a deliberate 32×32 per the spec, and letting search alone keep the 48dp
 * target would reintroduce exactly the BUG-31 header-height misalignment the
 * 32dp constraint was added to fix (a 48dp target is taller than the title
 * text and pushes the "Feeds" title down relative to the other tabs). So the
 * sub-48dp target here is intentional, not an oversight.
 *
 * Internal (not private) so [eu.monniot.feed.ui.subs.SubscriptionsScreenTest]
 * can render it directly alongside `SubscriptionsScreenContent` to exercise
 * search end-to-end — MainTabShell itself has no test coverage (it requires a
 * FeedViewModel + NavController to render; see the BUG-31 note on
 * `titleTopPosition_...` in TabScreenHeaderTest.kt).
 */
@Composable
internal fun FeedsSearchToggleAction(onEnter: () -> Unit) {
    val colors = LocalFeedColors.current
    IconButton(
        onClick = onEnter,
        modifier = Modifier
            .size(32.dp)
            .testTag("search_toggle"),
    ) {
        Icon(
            Icons.Default.Search,
            contentDescription = "Search feeds",
            tint = colors.ink,
        )
    }
}

/**
 * #134: the full-screen **search-mode** top bar for the Feeds tab. Tapping the
 * app-bar `⌕` ([FeedsSearchToggleAction]) swaps the entire "Feeds" title header
 * for this row — of the same height, reusing the header's real estate rather
 * than adding a field below it (the fix for #134's fixed-real-estate inline
 * field). Layout per spec/VISUAL_SPEC.md §Mobile (Android) · Feeds "Search
 * mode" and spec/story-board/prototypes/subscriptions.jsx's `searchMode` bar:
 *
 * - a **back** chevron `‹` (`accent`, unstyled, 40dp tap target, "Back") that
 *   [onExit]s search mode — the caller clears the query on exit;
 * - the canonical **filter box** (1px `borderStrong`, 4px radius, `panel`): a
 *   `⌕` glyph, the input (placeholder "Search feeds…"), and a trailing **clear**
 *   `✕` ("Clear search") that appears only once the query is non-empty and
 *   empties the field without leaving search mode.
 *
 * The input auto-focuses on entry (via [FocusRequester]) so the keyboard opens
 * in one tap, preserving the one-tap-keyboard behavior from #116/#117.
 *
 * Internal so [eu.monniot.feed.ui.subs.SubscriptionsScreenTest] can render it
 * alongside `SubscriptionsScreenContent` to exercise search end-to-end without
 * a FeedViewModel/NavController (same rationale as [FeedsSearchToggleAction]).
 */
@Composable
internal fun FeedsSearchTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onExit: () -> Unit,
) {
    val colors = LocalFeedColors.current
    val typography = LocalFeedTypography.current
    // The row's bottom rule uses the regular `border` (matching TabScreenHeader,
    // which this row replaces at the same height); the inner filter box uses the
    // stronger `borderStrong` outline (VISUAL_SPEC §Mobile (Android) · Feeds).
    val border = colors.border
    val borderStrong = colors.borderStrong
    val focusRequester = remember { FocusRequester() }

    // Auto-focus the field the moment search mode is entered (this composable
    // is created on entry and destroyed on exit), so the ⌕ tap opens the
    // keyboard in one step (#116/#117).
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("feeds_search_bar")
            .background(colors.bg)
            // Bottom rule before the padding so `size` spans the full padded box:
            // the line lands flush at the bar's true bottom edge (full width),
            // matching TabScreenHeader's flush rule and the spec's CSS bottom
            // border-below-padding — not 16dp above it as it would if drawn on
            // the padding-inset content box.
            .drawBehind {
                drawLine(
                    color = border,
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .padding(start = 12.dp, end = 16.dp, top = 14.dp, bottom = 16.dp)
            .windowInsetsPadding(WindowInsets.statusBars)
            // Spec (VISUAL_SPEC §Search mode) pins the content box to a 54dp
            // floor so the swapped bar can't render shorter than the "Feeds"
            // title header it replaces — which would make the category list jump
            // up on entry. The filter box's natural content already clears 54dp,
            // so this is a defensive floor (see FeedsSearchTopBarHeightTest,
            // which pins bar height ≥ header height). Innermost (after all
            // padding) so it constrains the content box, not the outer frame.
            .heightIn(min = 54.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Back chevron `‹` — matches the app's back-affordance convention
        // (see RawResponseInspectorScreen's "‹ {feedName}") and the spec's
        // 22px accent glyph / 40dp tap target. Exits search mode (the caller
        // clears the query on exit).
        Box(
            modifier = Modifier
                .size(40.dp)
                .clickable(onClick = onExit)
                .semantics { contentDescription = "Back" }
                .testTag("search_back"),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "‹",
                style = typography.navItem.copy(color = colors.accent, fontSize = 22.sp),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Row(
            modifier = Modifier
                .weight(1f)
                .background(colors.panel, shape = RoundedCornerShape(4.dp))
                .drawBehind {
                    val stroke = 1.dp.toPx()
                    drawRect(
                        color = borderStrong,
                        topLeft = Offset(0f, 0f),
                        size = this.size,
                        style = Stroke(stroke),
                    )
                }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "⌕",
                style = typography.settingsLabel.copy(color = colors.ink3, fontSize = 14.sp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        "Search feeds…",
                        style = typography.settingsLabel.copy(color = colors.ink3, fontSize = 13.sp),
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = typography.settingsLabel.copy(color = colors.ink, fontSize = 13.sp),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .testTag("search_field"),
                )
            }
            if (query.isNotEmpty()) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    "✕",
                    style = typography.settingsLabel.copy(color = colors.ink3, fontSize = 13.sp),
                    modifier = Modifier
                        .clickable { onQueryChange("") }
                        .semantics { contentDescription = "Clear search" }
                        .testTag("search_clear"),
                )
            }
        }
    }
}

/**
 * Top-bar action for "Mark all as read" (ticket #9), shown on the Unread and
 * All tab headers. Sized to match the "Feeds" tab's "Add feed" action (32dp)
 * so the header row height stays consistent across tabs.
 */
@Composable
private fun MarkAllReadAction(onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(32.dp)
            .testTag("mark_all_read_action"),
    ) {
        Icon(
            Icons.Default.DoneAll,
            contentDescription = "Mark all as read",
            tint = LocalFeedColors.current.ink,
        )
    }
}

/**
 * Confirmation dialog shown when "Mark all as read" is tapped while
 * [unreadCount] exceeds [MARK_ALL_READ_CONFIRM_THRESHOLD] — guards against an
 * accidental tap wiping out a large unread queue (ticket #9).
 *
 * Internal (like [shouldConfirmMarkAllAsRead]) so tests can render it directly
 * instead of maintaining a hand-copied stand-in.
 */
@Composable
internal fun MarkAllReadConfirmDialog(
    unreadCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalFeedColors.current
    FeedBottomSheet(
        title = "Mark All as Read",
        onDismiss = onDismiss,
        primaryLabel = "Mark all read",
        onPrimaryClick = onConfirm,
        testTagSuffix = "_mark_all_read",
        primaryTestTag = "mark_all_read_confirm",
        secondaryTestTag = "mark_all_read_cancel",
    ) {
        Text(
            text = "Mark all $unreadCount unread articles as read? This cannot be undone.",
            fontFamily = SourceSerif4,
            fontStyle = FontStyle.Italic,
            fontSize = 14.sp,
            lineHeight = (14 * 1.5).sp,
            color = colors.ink2,
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, bottom = 6.dp),
        )
    }
}

@Composable
internal fun SyncErrorRow(onRetry: () -> Unit) {
    val colors = LocalFeedColors.current
    val typography = LocalFeedTypography.current
    Spacer(modifier = Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "Last sync failed · ",
            style = typography.listExcerpt.copy(
                color = MaterialTheme.colorScheme.error,
                fontSize = 12.sp,
            ),
        )
        Text(
            text = "Retry",
            style = typography.listExcerpt.copy(
                color = colors.accent,
                fontSize = 12.sp,
            ),
            modifier = Modifier.clickable(onClick = onRetry),
        )
    }
}

// ---------------------------------------------------------------------------
// AdaptiveShellContent — stateless, previewable, Robolectric-renderable
// ---------------------------------------------------------------------------

/**
 * The shell's layout, free of ViewModel and NavController so Robolectric can render it
 * with fixtures (same pattern as `FeedScreenContent` / `SubscriptionsScreenContent`).
 * [MainTabShell] is the VM-wired entry point.
 *
 * "[selectedArticle] != null" is the single signal that a reader is showing; each
 * [layout] decides how to draw it, so a fold renders the same state differently instead
 * of translating a back stack:
 *
 * - [WindowLayout.Compact]: bottom [FeedTabBar]; the reader is drawn full-screen over the
 *   shell, tab bar hidden.
 * - [WindowLayout.Medium]: the [FeedNavRail] replaces the tab bar (#139) and never hides;
 *   Feeds / Settings are held to a 640dp [CenteredColumnPane]. On Unread / All the reader
 *   replaces the list inside the pane ([ReaderVariant.PaneWithBack], rail stays); `‹`, system
 *   back and a rail tap close it (NAV-4).
 * - [WindowLayout.Expanded]: same rail. On Unread / All the pane is split (#140): the list
 *   (header + rows, 360dp, 1px right border) beside the reader pane
 *   ([ReaderVariant.SideBySide], or the READ-6 empty state while nothing is selected). The
 *   selection survives tab switches (the reader pane only draws on Unread / All) and system
 *   back never clears it (with the list hidden, NAV-6, it brings the list back instead). A big mid-pane state shown by the list (first run, inbox zero)
 *   replaces both panes instead (see [ReportBigMidPaneState]).
 *
 * The tab content ([content], the inner tab `NavHost`) is composed at the same position in
 * every layout and whether or not a reader is showing, so list scroll positions and tab back
 * stacks survive opening and closing an article (and, later, a fold). Only the chrome around
 * it (tab bar, rail) and modifiers on its ancestors (the Expanded list pane's 360dp width)
 * change; the reader pane is a *sibling* of that chain, never a parent.
 *
 * @param currentRoute route of the selected tab ([TabDestination.route]).
 * @param selectedArticle the open article, or null when no reader is showing.
 * @param onTabSelected a tab-bar / rail item was tapped.
 * @param onCloseArticle clear the selection (system back / rail tap while a reader covers the
 *   pane).
 * @param topBar the per-tab header (in the Expanded split it sits above the list only).
 * @param reader draws the reader for the given article in the given [ReaderVariant] (plus the
 *   hide-list toggle, non-null only for the Expanded side-by-side reader); must fill its
 *   constraints.
 * @param listHidden NAV-6: the user asked to hide the list beside the reader. Only effective in
 *   [WindowLayout.Expanded] on Unread / All with an article open; ignored (not cleared) otherwise.
 *   While effective the list is still composed, so its scroll position is kept.
 * @param onListHiddenChange `⇤` / `⇥` / system back changed [listHidden].
 * @param content the inner tab host.
 */
@Composable
internal fun AdaptiveShellContent(
    layout: WindowLayout,
    currentRoute: String,
    selectedArticle: ArticleItem?,
    onTabSelected: (String) -> Unit,
    onCloseArticle: () -> Unit,
    topBar: @Composable () -> Unit = {},
    reader: @Composable (ArticleItem, ReaderVariant, ReaderListToggle?) -> Unit,
    listHidden: Boolean = false,
    onListHiddenChange: (Boolean) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val colors = LocalFeedColors.current
    val shellSnackbarHost = remember { SnackbarHostState() }
    // Medium / Expanded swap the bottom tab bar for the left rail (it never hides).
    val railMode = layout != WindowLayout.Compact
    // Feeds / Settings never split: one centred reading-width column beside the rail.
    val centredTab = currentRoute == TabDestination.Feeds.route ||
        currentRoute == TabDestination.Settings.route
    val onListTab = !centredTab

    // The list pane reports a big mid-pane state (first run, inbox zero) here; in Expanded it
    // spans the whole area right of the rail instead of the 360dp list. Saveable so a fold /
    // recreation doesn't flash the split before the pane reports again.
    var listShowsBigState by rememberSaveable { mutableStateOf(false) }

    // Expanded Unread / All: list pane + reader pane side by side.
    val splitPanes = layout == WindowLayout.Expanded && onListTab && !listShowsBigState
    // Compact / Medium: the reader takes the place of the list (Compact: the whole screen,
    // Medium: the pane right of the rail). Medium only on Unread / All: a selection kept from
    // an Expanded layout stays dormant under Feeds / Settings until the user is back on a list.
    val readerCoversShell = when (layout) {
        WindowLayout.Compact -> selectedArticle != null
        WindowLayout.Medium -> selectedArticle != null && onListTab
        WindowLayout.Expanded -> false
    }

    // NAV-6: the list is hidden only while the split is drawn AND something is open. The raw
    // [listHidden] flag is deliberately not cleared by anything else (tab switch, fold, losing the
    // selection): it is simply ignored outside this condition and applies again when it holds.
    val listIsHidden = splitPanes && selectedArticle != null && listHidden

    // Back closes a covering reader first. The reader registers the same handler for itself
    // (so it also works standalone); this one keeps the shell correct for any `reader` slot.
    // Expanded has none: back keeps its normal meaning and never clears the selection.
    BackHandler(enabled = readerCoversShell, onBack = onCloseArticle)
    // Expanded with the list hidden: back brings the list back (and does nothing else).
    BackHandler(enabled = listIsHidden) { onListHiddenChange(false) }

    // The composition parent chain from here to `content()` is identical in every layout
    // (Row > Box > CenteredColumnPane > Scaffold > Box): only the chrome beside it (rail /
    // tab bar) and modifiers change, so state keyed by composition position (the inner
    // NavHost's saved state after a fold) is restored, not reset.
    Row(modifier = Modifier.fillMaxSize()) {
        if (railMode) {
            FeedNavRail(
                currentRoute = currentRoute,
                onNavigate = { route ->
                    // Medium (NAV-4): a rail tap while a reader is open closes it. Expanded
                    // keeps the selection across tabs (NAV-3): coming back to Unread / All
                    // shows the same article.
                    if (layout == WindowLayout.Medium && selectedArticle != null) onCloseArticle()
                    onTabSelected(route)
                },
            )
        }
        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
            CompositionLocalProvider(
                LocalContentStartInset provides if (railMode) NavRailWidth else 0.dp,
                // Leaves (the connected article list) read the layout to decide on the open-row
                // highlight and scroll padding; a forced `layout` here must reach them too.
                LocalWindowLayout provides layout,
                LocalReportBigMidPaneState provides { listShowsBigState = it },
                // Rail mode: one snackbar host centred on this content area (#143); screens
                // post to it. Compact keeps the in-screen hosts above the tab bar.
                LocalShellSnackbarHostState provides if (railMode) shellSnackbarHost else null,
            ) {
                CenteredColumnPane(
                    enabled = railMode && centredTab,
                    // Expanded split: the header + list (this subtree, including `content()`)
                    // is held to 360dp by a modifier, not by moving it to another parent.
                    // Hidden (NAV-6): still composed and measured at 360dp (so its scroll position
                    // and the NavHost survive) but takes no space and is not placed.
                    modifier = when {
                        !splitPanes -> Modifier
                        listIsHidden -> Modifier.composedButNotPlaced(ListPaneWidth)
                        else -> Modifier.width(ListPaneWidth)
                    },
                ) {
                    Scaffold(
                        topBar = topBar,
                        bottomBar = {
                            // Compact only; hidden while the reader covers the shell (the
                            // reader owns the whole screen). Rail mode has no bottom bar.
                            if (!railMode && !readerCoversShell) {
                                FeedTabBar(
                                    currentRoute = currentRoute,
                                    onNavigate = onTabSelected,
                                )
                            }
                        },
                        contentWindowInsets = WindowInsets(0),
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                                // Compact: the tab bar (inside innerPadding) already clears
                                // the navigation bar. In rail mode nothing else does, so the
                                // scroll areas (Unread / All / Feeds / Settings) get the
                                // bottom inset here; applied only in rail mode so it is never
                                // counted twice.
                                .then(
                                    if (railMode) {
                                        Modifier.windowInsetsPadding(
                                            WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),
                                        )
                                    } else Modifier,
                                ),
                        ) {
                            content()
                        }
                    }
                }

                if (splitPanes) {
                    // The reader pane is a sibling of the list pane, never its parent, so
                    // `content()` keeps its composition position. Nothing selected: READ-6.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = if (listIsHidden) 0.dp else ListPaneWidth)
                            .background(colors.bg)
                            .testTag(READER_PANE_TAG),
                    ) {
                        if (selectedArticle != null) {
                            // Keyed by id so opening another article starts it at the top
                            // instead of inheriting the previous one's scroll position.
                            key(selectedArticle.id) {
                                reader(
                                    selectedArticle,
                                    ReaderVariant.SideBySide,
                                    ReaderListToggle(
                                        listHidden = listIsHidden,
                                        onToggle = { onListHiddenChange(!listIsHidden) },
                                    ),
                                )
                            }
                        } else {
                            ReaderEmptyPane()
                        }
                    }
                    // 1px border between the panes (the list pane's right border); no list, no border.
                    if (!listIsHidden) {
                        Box(
                            modifier = Modifier
                                .offset(x = ListPaneWidth - 1.dp)
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(colors.border)
                                .testTag(LIST_PANE_DIVIDER_TAG),
                        )
                    }
                } else if (readerCoversShell && selectedArticle != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(colors.bg)
                            // Swallow touches so non-interactive reader areas don't fall through
                            // to the list composed underneath.
                            .pointerInput(Unit) {}
                            .testTag(READER_OVERLAY_TAG),
                    ) {
                        key(selectedArticle.id) {
                            reader(
                                selectedArticle,
                                if (layout == WindowLayout.Compact) ReaderVariant.Push
                                else ReaderVariant.PaneWithBack,
                                null,
                            )
                        }
                    }
                }

                // 560dp max, centred on the content area, 16dp above the bottom inset (#143).
                // Spans the whole area right of the rail (list + reader panes), so it is a
                // sibling of the 360dp list pane, drawn last to sit over both panes and over the
                // Compact / Medium reader overlay.
                if (railMode) {
                    FeedSnackbarHost(
                        hostState = shellSnackbarHost,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                            .padding(16.dp)
                            .widthIn(max = OverlayMaxWidth)
                            .fillMaxWidth()
                            .testTag(SHELL_SNACKBAR_HOST_TAG),
                        snackbarModifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** Test tag on the bottom tab bar. */
internal const val TAB_BAR_TAG = "shell_tab_bar"

/** Test tag on the container that draws the reader over the shell. */
internal const val READER_OVERLAY_TAG = "shell_reader_overlay"

// ---------------------------------------------------------------------------
// FeedTabBar — extracted so it can be previewed without a NavController
// ---------------------------------------------------------------------------

@Composable
internal fun FeedTabBar(
    currentRoute: String,
    onNavigate: (String) -> Unit,
) {
    val colors = LocalFeedColors.current
    val borderColor = colors.border
    val barBackground = colors.panel.copy(alpha = 0.94f)

    NavigationBar(
        containerColor = barBackground,
        tonalElevation = 0.dp,
        modifier = Modifier
            .testTag(TAB_BAR_TAG)
            .drawBehind {
                drawLine(
                    color = borderColor,
                    start = Offset(0f, 0f),
                    end = Offset(size.width, 0f),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        tabDestinations.forEach { destination ->
            NavDestinationItem(
                destination = destination,
                selected = currentRoute == destination.route,
                onClick = { onNavigate(destination.route) },
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Preview data
// ---------------------------------------------------------------------------

private val shellPreviewArticles = (1..15).map { i ->
    val feeds = listOf(
        Triple("Field Notes", 22, "M. Quinn"),
        Triple("The Loop", 215, "Daily Brief"),
        Triple("Cold Take", 0, "A. Mendez"),
        Triple("Pixel Envy", 145, "Nick Heer"),
        Triple("Daring Fireball", 35, "John Gruber"),
    )
    val (feedTitle, hue, author) = feeds[i % feeds.size]
    ArticleItem(
        id = "preview-$i",
        title = when (i) {
            1 -> "On the slow disappearance of the affordance"
            2 -> "The week in displacement: agents, browsers, and the slow death of the tab"
            3 -> "Against the algorithm of taste"
            4 -> "Why every new app looks the same"
            5 -> "The unreasonable effectiveness of plain text"
            6 -> "A brief history of the scroll bar"
            7 -> "Designing for the last mile of attention"
            8 -> "What RSS taught us about autonomy"
            9 -> "Typography on small screens: a field guide"
            10 -> "The feed is dead, long live the feed"
            11 -> "Dark patterns in notification design"
            12 -> "How I stopped worrying and learned to love the monorepo"
            13 -> "Latency is a feature"
            14 -> "The case for fewer tabs"
            15 -> "On digital gardening and information foraging"
            else -> "Article $i"
        },
        description = "",
        pubDate = "${i}h ago",
        source = feedTitle.lowercase().replace(" ", ""),
        url = "https://example.com/$i",
        feedTitle = feedTitle,
        feedId = (i % feeds.size) + 1,
        feedHue = hue,
        isRead = i % 4 == 0,
        author = author,
        minutesToRead = 3 + (i % 12),
        excerpt = "Preview excerpt for article $i. This gives a sense of the article content.",
    )
}

// ---------------------------------------------------------------------------
// Previews — full shell
// ---------------------------------------------------------------------------

@Preview(showBackground = true, showSystemUi = true, group = "Shell", name = "Shell – Unread tab")
@Composable
private fun ShellUnreadPreview() {
    val unread = shellPreviewArticles.count { !it.isRead }
    val total = shellPreviewArticles.size
    FeedTheme {
        AdaptiveShellContent(
            layout = WindowLayout.Compact,
            selectedArticle = null,
            onCloseArticle = {},
            reader = { _, _, _ -> },
            currentRoute = TabDestination.Unread.route,
            onTabSelected = {},
            topBar = {
                TabScreenHeader(
                    title = "Unread",
                    subtitle = "$unread articles",
                )
            },
        ) {
            FeedScreenContent(
                articleItems = shellPreviewArticles,
                feedCount = 5,
                feedsLoaded = true,
                isRefreshing = false,
                density = Density.Regular,
                initialFilter = ArticleFilter.Unread,
                onArticleClick = { _, _ -> },
                onRefresh = {},
            )
        }
    }
}

@Preview(showBackground = true, showSystemUi = true, group = "Shell", name = "Shell – All tab")
@Composable
private fun ShellAllArticlesPreview() {
    val unread = shellPreviewArticles.count { !it.isRead }
    val total = shellPreviewArticles.size
    FeedTheme {
        AdaptiveShellContent(
            layout = WindowLayout.Compact,
            selectedArticle = null,
            onCloseArticle = {},
            reader = { _, _, _ -> },
            currentRoute = TabDestination.All.route,
            onTabSelected = {},
            topBar = {
                TabScreenHeader(
                    title = "All",
                    subtitle = "$unread unread · $total total",
                )
            },
        ) {
            FeedScreenContent(
                articleItems = shellPreviewArticles,
                feedCount = 5,
                feedsLoaded = true,
                isRefreshing = false,
                density = Density.Regular,
                initialFilter = ArticleFilter.All,
                onArticleClick = { _, _ -> },
                onRefresh = {},
            )
        }
    }
}

@Preview(showBackground = true, showSystemUi = true, group = "Shell", name = "Shell – Feeds tab")
@Composable
private fun ShellFeedsPreview() {
    val previewFeeds = listOf(
        FeedUiItem(id = 1, displayTitle = "Field Notes", rawCustomTitle = null, url = "fieldnotes.observer/feed", unreadCount = 4, isPaused = false, errorCount = 0, fetchIntervalMinutes = 30, categoryId = 1),
        FeedUiItem(id = 2, displayTitle = "The Garden", rawCustomTitle = null, url = "okafor.garden/index.xml", unreadCount = 1, isPaused = false, errorCount = 0, fetchIntervalMinutes = 30, categoryId = 1),
        FeedUiItem(id = 3, displayTitle = "The Loop", rawCustomTitle = null, url = "theloop.cc/rss", unreadCount = 7, isPaused = false, errorCount = 0, fetchIntervalMinutes = 60, categoryId = 2),
        FeedUiItem(id = 4, displayTitle = "Frequencies", rawCustomTitle = "Freq.", url = "frequencies.fm/rss", unreadCount = 5, isPaused = true, errorCount = 0, fetchIntervalMinutes = 60, categoryId = null),
    )
    val previewCategories = listOf(
        Category(id = 1, name = "Craft", position = 0),
        Category(id = 2, name = "Tech", position = 1),
    )
    FeedTheme {
        AdaptiveShellContent(
            layout = WindowLayout.Compact,
            selectedArticle = null,
            onCloseArticle = {},
            reader = { _, _, _ -> },
            currentRoute = TabDestination.Feeds.route,
            onTabSelected = {},
            topBar = {
                TabScreenHeader(title = "Feeds", subtitle = "4 subscriptions")
            },
        ) {
            SubscriptionsScreenContent(
                feeds = previewFeeds,
                categories = previewCategories,
                isLoading = false,
                errorMessage = null,
                addFeedError = null,
                addFeedLoading = false,
                onAddFeed = { _, _ -> },
                onRename = { _, _ -> },
                onSetCategory = { _, _ -> },
                onSetFeedInterval = { _, _ -> },
                onTogglePaused = { _, _ -> },
                onDelete = {},
                onErrorDismiss = {},
                onAddFeedErrorDismiss = {},
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Previews — tab bar only
// ---------------------------------------------------------------------------

@Preview(showBackground = true, group = "Tap Bar", name = "Tab bar – Unread selected")
@Composable
private fun TabBarUnreadPreview() {
    FeedTheme {
        FeedTabBar(currentRoute = TabDestination.Unread.route, onNavigate = {})
    }
}

@Preview(showBackground = true, group = "Tap Bar", name = "Tab bar – All selected")
@Composable
private fun TabBarAllPreview() {
    FeedTheme {
        FeedTabBar(currentRoute = TabDestination.All.route, onNavigate = {})
    }
}

@Preview(showBackground = true, group = "Tap Bar", name = "Tab bar – Feeds selected")
@Composable
private fun TabBarFeedsPreview() {
    FeedTheme {
        FeedTabBar(currentRoute = TabDestination.Feeds.route, onNavigate = {})
    }
}

@Preview(showBackground = true, group = "Tap Bar", name = "Tab bar – Settings selected")
@Composable
private fun TabBarSettingsPreview() {
    FeedTheme {
        FeedTabBar(currentRoute = TabDestination.Settings.route, onNavigate = {})
    }
}
