package eu.monniot.feed.ui.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.monniot.feed.FeedViewModel
import eu.monniot.feed.shared.ArticleItem
import eu.monniot.feed.shared.data.Density
import eu.monniot.feed.ui.shell.ListBottomPadding
import eu.monniot.feed.ui.shell.LocalWindowLayout
import eu.monniot.feed.ui.shell.ReportBigMidPaneState
import eu.monniot.feed.ui.shell.railBottomInset
import eu.monniot.feed.ui.shell.WindowLayout
import eu.monniot.feed.ui.theme.BigMidPaneCaughtUp
import eu.monniot.feed.ui.theme.BigMidPaneFirstRun
import eu.monniot.feed.ui.shell.LocalShellSnackbarHostState
import eu.monniot.feed.ui.theme.FeedSnackbarHost
import eu.monniot.feed.ui.theme.FeedSnackbarVisuals
import eu.monniot.feed.ui.theme.FeedTextButton
import eu.monniot.feed.ui.theme.FeedTheme
import eu.monniot.feed.ui.theme.FeedTone
import eu.monniot.feed.ui.theme.LocalFeedColors
import eu.monniot.feed.ui.theme.LocalFeedTypography

// ---------------------------------------------------------------------------
// Infinite scroll tuning (#113)
// ---------------------------------------------------------------------------

/**
 * How many items from the end of the loaded window the last *visible* item
 * must be within before [FeedScreenContent] fires `onLoadMore` automatically.
 * A small positive margin means the next page starts loading slightly before
 * the user hits the literal bottom, so the fetch has a head start on the
 * scroll.
 */
private const val LOAD_MORE_THRESHOLD_ITEMS = 5

// ---------------------------------------------------------------------------
// Tab filter model
// ---------------------------------------------------------------------------

/**
 * Tab-level filter for the article list.
 *
 * [All]    — show every article (used by the "All" tab)
 * [Unread] — show only unread articles (used by the "Unread" tab)
 *
 * The broken "Today", "Long reads", and "Short reads" filter chips were removed
 * in ticket #65. Their underlying data was never correctly populated (BUG-8),
 * and they added cognitive noise without delivering value.
 */
enum class ArticleFilter {
    All, Unread;
}

// ---------------------------------------------------------------------------
// FeedScreen — connected to ViewModel
// ---------------------------------------------------------------------------

/**
 * Article list screen — large title, subtitle, and a lazy list of [ArticleRow]s,
 * wired to [FeedViewModel]. Used for both the "Unread" and "All" tabs.
 */
@Composable
fun FeedScreen(
    viewModel: FeedViewModel,
    onRefresh: () -> Unit,
    /**
     * Notification that a row was tapped, fired after the VM opened it. Opening is VM
     * state ([FeedViewModel.openArticle]: select + mark read) and the shell renders the
     * reader from `selectedArticle`, so callers need not navigate from here.
     */
    onArticleClick: (articleId: String, title: String) -> Unit = { _, _ -> },
    onFirstRunPasteUrl: (() -> Unit)? = null,
    onFirstRunImportOpml: (() -> Unit)? = null,
    onBrowseAll: (() -> Unit)? = null,
    initialFilter: ArticleFilter = ArticleFilter.All,
    /**
     * This tab's list position, hoisted by the shell ([eu.monniot.feed.ui.shell.ShellState]) so a
     * fold / rotation keeps it (NAV-5); the default is a screen-local saveable one.
     */
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
) {
    val articleItemsOrNull by viewModel.articleItems.collectAsStateWithLifecycle()
    val articleItems = articleItemsOrNull ?: emptyList()
    val articlesLoaded = articleItemsOrNull != null
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val isOffline by viewModel.isOffline.collectAsStateWithLifecycle()
    val serverUnreachable by viewModel.serverUnreachable.collectAsStateWithLifecycle()
    val rateLimitDuration by viewModel.rateLimitDuration.collectAsStateWithLifecycle()
    val feeds by viewModel.feeds.collectAsStateWithLifecycle()
    val feedsLoaded by viewModel.feedsLoaded.collectAsStateWithLifecycle()
    val hasMore by viewModel.hasMore.collectAsStateWithLifecycle()
    val selectedArticleId by viewModel.selectedArticleId.collectAsStateWithLifecycle()
    // Fold 8: Medium and Expanded have no tab bar below the list (pad its end instead), and only
    // Expanded shows the reader beside the list, so only there is the open row highlighted.
    val layout = LocalWindowLayout.current

    LaunchedEffect(Unit) {
        viewModel.loadFeeds()
    }

    // Keep the ViewModel's store-level filter (ArticleFilter.All / UnreadOnly) in
    // sync with which tab is showing — see FeedViewModelUnreadViewTest for why the
    // Unread tab can't just window ArticleFilter.All and filter client-side (the
    // newest page can be entirely read while older unread articles exist).
    LaunchedEffect(initialFilter) {
        viewModel.selectFeed(feedId = null, showAll = initialFilter == ArticleFilter.All)
    }

    FeedScreenContent(
        articleItems = articleItems,
        articlesLoaded = articlesLoaded,
        feedCount = feeds.size,
        feedsLoaded = feedsLoaded,
        isRefreshing = isRefreshing,
        isOffline = isOffline,
        serverUnreachable = serverUnreachable,
        rateLimitDuration = rateLimitDuration,
        density = prefs.density,
        initialFilter = initialFilter,
        hasMore = hasMore,
        selectedArticleId = selectedArticleId,
        highlightOpenArticle = layout == WindowLayout.Expanded,
        listBottomPadding = if (layout == WindowLayout.Compact) 0.dp else ListBottomPadding,
        onArticleClick = { articleId, title ->
            viewModel.openArticle(articleId)
            onArticleClick(articleId, title)
        },
        onRefresh = onRefresh,
        onLoadMore = { viewModel.loadMore() },
        onMarkAsRead = { id -> viewModel.markAsRead(id) },
        onFirstRunPasteUrl = onFirstRunPasteUrl,
        onFirstRunImportOpml = onFirstRunImportOpml,
        onBrowseAll = onBrowseAll,
        // Ticket #9: multi-select batch mark-as-read.
        onMarkArticlesAsRead = { ids -> viewModel.markArticlesAsRead(ids) },
        listState = listState,
        modifier = modifier,
    )
}

// ---------------------------------------------------------------------------
// FeedScreenContent — pure/stateless, used by tests
// ---------------------------------------------------------------------------

/**
 * Stateless version of [FeedScreen].
 *
 * Takes [articleItems] directly — no ViewModel dependency — making it
 * straightforward to unit-test under Robolectric without a live repository.
 */
@Composable
fun FeedScreenContent(
    articleItems: List<ArticleItem>,
    articlesLoaded: Boolean = true,
    feedCount: Int = -1,
    feedsLoaded: Boolean = false,
    isRefreshing: Boolean,
    isOffline: Boolean = false,
    serverUnreachable: Boolean = false,
    rateLimitDuration: String? = null,
    density: Density,
    initialFilter: ArticleFilter = ArticleFilter.All,
    hasMore: Boolean = false,
    /**
     * The article most recently opened from this list. Kept visible in the
     * Unread filter even after it's marked read, so the row doesn't vanish
     * out from under the user mid-read — see FeedViewModelUnreadViewTest.
     */
    selectedArticleId: String? = null,
    /**
     * Fold 8 list-detail (#140): mark the row of [selectedArticleId] as the one open in the reader
     * pane beside the list ([ArticleRow]'s `isOpen`). Only meaningful on Expanded; on Compact and
     * Medium the list is not visible while a reader is open.
     */
    highlightOpenArticle: Boolean = false,
    /**
     * Extra scroll padding after the last row (no tab bar below it on Medium / Expanded). The
     * list adds the navigation-bar inset ([railBottomInset]) on top of it, so the end of the
     * list clears the gesture bar by `inset + this` while the rows scroll behind the bar (BUG-66).
     */
    listBottomPadding: Dp = 0.dp,
    onArticleClick: (url: String, title: String) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: (() -> Unit)? = null,
    onMarkAsRead: ((String) -> Unit)? = null,
    onFirstRunPasteUrl: (() -> Unit)? = null,
    onFirstRunImportOpml: (() -> Unit)? = null,
    onBrowseAll: (() -> Unit)? = null,
    /**
     * Ticket #9: batch-marks the given article ids as read (multi-select).
     * When null, long-press selection mode is disabled entirely (e.g. previews
     * that don't wire it up).
     */
    onMarkArticlesAsRead: ((List<String>) -> Unit)? = null,
    /**
     * The list's scroll position. Hoisted so it outlives this composable's list branch (which
     * leaves composition while the list is empty) and the layout switch of a fold (NAV-5, #142);
     * the default keeps previews and standalone tests working.
     */
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
) {
    val colors = LocalFeedColors.current
    val typography = LocalFeedTypography.current

    val filteredItems = remember(articleItems, initialFilter, selectedArticleId) {
        when (initialFilter) {
            ArticleFilter.Unread -> articleItems.filter { !it.isRead || it.id == selectedArticleId }
            ArticleFilter.All -> articleItems
        }
    }

    // ---- Ticket #9: selection mode state ----
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }

    // If the underlying list changes (refresh, filter switch) and drops
    // selected ids, prune them so the count in the action bar stays accurate.
    LaunchedEffect(articleItems) {
        val validIds = articleItems.map { it.id }.toSet()
        val pruned = selectedIds.intersect(validIds)
        if (pruned != selectedIds) selectedIds = pruned
        if (pruned.isEmpty()) selectionMode = false
    }

    fun exitSelectionMode() {
        selectionMode = false
        selectedIds = emptySet()
    }

    fun toggleSelected(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
        if (selectedIds.isEmpty()) selectionMode = false
    }

    // Medium / Expanded: the shell owns one host centred on the content area (#143); this
    // screen posts to it and skips its own. Compact / standalone: its own host, as before.
    val shellSnackbarHost = LocalShellSnackbarHostState.current
    val snackbarHostState = shellSnackbarHost ?: remember { SnackbarHostState() }
    val isPaused = rateLimitDuration != null
    LaunchedEffect(snackbarHostState, isOffline, isPaused, serverUnreachable) {
        when {
            isOffline -> snackbarHostState.showSnackbar(
                FeedSnackbarVisuals(
                    tone = FeedTone.Info,
                    message = "Offline — cache only",
                    duration = SnackbarDuration.Indefinite,
                )
            )
            isPaused -> snackbarHostState.showSnackbar(
                FeedSnackbarVisuals(
                    tone = FeedTone.Warn,
                    message = "Auto-sync paused — rate limited for $rateLimitDuration",
                    duration = SnackbarDuration.Indefinite,
                )
            )
            serverUnreachable -> {
                val result = snackbarHostState.showSnackbar(
                    FeedSnackbarVisuals(
                        tone = FeedTone.Err,
                        message = "Couldn't reach the server",
                        actionLabel = "Retry",
                        duration = SnackbarDuration.Indefinite,
                    )
                )
                if (result == SnackbarResult.ActionPerformed) onRefresh()
            }
            else -> snackbarHostState.currentSnackbarData?.dismiss()
        }
    }

    // The two full-pane states below (first run, inbox zero) are the big mid-pane states; on the
    // Expanded inner screen they must span the list AND reader area, so tell the shell.
    val showsFirstRunState = articlesLoaded && filteredItems.isEmpty() &&
        feedsLoaded && feedCount == 0 && onFirstRunPasteUrl != null && onFirstRunImportOpml != null
    val showsCaughtUpState = articlesLoaded && filteredItems.isEmpty() && !showsFirstRunState &&
        initialFilter == ArticleFilter.Unread && feedCount > 0 && onBrowseAll != null
    ReportBigMidPaneState(active = showsFirstRunState || showsCaughtUpState)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg),
    ) {
        androidx.compose.foundation.layout.Column(modifier = Modifier.fillMaxSize()) {
            if (selectionMode && onMarkArticlesAsRead != null) {
                SelectionActionBar(
                    selectedCount = selectedIds.size,
                    onMarkAsRead = {
                        onMarkArticlesAsRead(selectedIds.toList())
                        exitSelectionMode()
                    },
                    onCancel = { exitSelectionMode() },
                )
            }
            Box(modifier = Modifier.weight(1f)) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            if (filteredItems.isEmpty()) {
                // BUG-20: only show empty-state panes once articles have loaded.
                // While articlesLoaded is false the initial DB query is still in
                // flight — showing an empty state here would flash before cached
                // articles arrive.
                if (articlesLoaded) {
                    // Not a scroll area: keep the empty / big mid-pane states clear of the
                    // gesture bar themselves (BUG-66; 0dp on Compact).
                    Box(modifier = Modifier.fillMaxSize().padding(bottom = railBottomInset())) {
                        if (feedsLoaded && feedCount == 0 && onFirstRunPasteUrl != null && onFirstRunImportOpml != null) {
                            BigMidPaneFirstRun(
                                onPasteUrl = onFirstRunPasteUrl,
                                onImportOpml = onFirstRunImportOpml,
                            )
                        } else if (initialFilter == ArticleFilter.Unread && feedCount > 0 && onBrowseAll != null) {
                            BigMidPaneCaughtUp(
                                feedCount = feedCount,
                                onBrowseAll = onBrowseAll,
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState()),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "Nothing here yet.",
                                    style = typography.articleDek.copy(
                                        color = colors.ink3,
                                        fontSize = 16.sp,
                                        fontStyle = FontStyle.Italic,
                                    ),
                                )
                            }
                        }
                    }
                }
            } else {
                // #113: automatic infinite scroll, replacing the #108 "Load more"
                // TextButton. Fires onLoadMore once the last *visible* item comes
                // within LOAD_MORE_THRESHOLD_ITEMS of the end of the loaded window,
                // instead of requiring a manual tap.
                //
                // isLoadingMore is a local fetch-in-flight guard: hasMore only flips
                // to false once the ViewModel's window/query round-trip completes, so
                // without this guard every recomposition while a page fetch is still
                // in flight (and the scroll position is still near the end) would
                // re-fire onLoadMore.
                //
                // Both this reset and the scroll effect below key on the *raw*
                // articleItems.size, not filteredItems.size: on the Unread tab a
                // page can land containing only read articles, growing the raw
                // window without adding a single filtered row. Keying on the
                // filtered size would leave isLoadingMore stuck true in that case
                // (hasMore also stays true — no key changes) and infinite scroll
                // would be dead for the rest of the session.
                var isLoadingMore by remember { mutableStateOf(false) }
                LaunchedEffect(hasMore, articleItems.size) {
                    isLoadingMore = false
                }
                if (hasMore && onLoadMore != null) {
                    LaunchedEffect(listState, articleItems.size, hasMore) {
                        snapshotFlow {
                            val layoutInfo = listState.layoutInfo
                            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                            // `lastVisibleIndex >= 0` keeps the pre-layout sentinel
                            // (-1, nothing measured yet) from satisfying the
                            // predicate when the filtered list is shorter than the
                            // threshold. Once the list *is* laid out, a short list
                            // (fewer rows than fill the viewport) does auto-load
                            // the next page without a scroll gesture — intended:
                            // a non-overflowing list can never produce a scroll
                            // signal, so auto-fill is the only way its loading
                            // indicator ever resolves. Pinned by
                            // FeedScreenInfiniteScrollTest.
                            // shortListWithMorePagesAutoLoadsToFillViewport.
                            lastVisibleIndex >= 0 &&
                                lastVisibleIndex >= filteredItems.size - 1 - LOAD_MORE_THRESHOLD_ITEMS
                        }.collect { nearEnd ->
                            if (nearEnd && !isLoadingMore) {
                                isLoadingMore = true
                                onLoadMore()
                            }
                        }
                    }
                }

                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = listBottomPadding + railBottomInset()),
                    modifier = Modifier
                        .fillMaxSize()
                        .lazyColumnScrollbar(listState),
                ) {
                    items(filteredItems, key = { it.id }) { article ->
                        ArticleRow(
                            article = article,
                            density = density,
                            onClick = { onArticleClick(article.id, article.title) },
                            onMarkAsRead = onMarkAsRead?.let { { it(article.id) } },
                            selectionMode = selectionMode,
                            isSelected = article.id in selectedIds,
                            isOpen = highlightOpenArticle && article.id == selectedArticleId,
                            onLongClick = onMarkArticlesAsRead?.let {
                                {
                                    selectionMode = true
                                    toggleSelected(article.id)
                                }
                            },
                            onToggleSelect = { toggleSelected(article.id) },
                        )
                    }
                    // onLoadMore != null mirrors the old #108 button's condition:
                    // with no loader wired (previews, tests, callers that don't
                    // paginate) a spinner would otherwise sit there forever with
                    // nothing able to resolve it.
                    if (hasMore && onLoadMore != null) {
                        item(key = "__load_more__") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp)
                                    .testTag("load_more_indicator"),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                }
            }
        }
            }
        }

        if (shellSnackbarHost == null) {
            FeedSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// SelectionActionBar — shown while multi-select mode is active (ticket #9)
// ---------------------------------------------------------------------------

/**
 * Action bar shown above the article list while selection mode is active.
 * Shows the current selection count and "Mark as read" / "Cancel" actions.
 */
@Composable
private fun SelectionActionBar(
    selectedCount: Int,
    onMarkAsRead: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = LocalFeedColors.current
    val typography = LocalFeedTypography.current
    val borderColor = colors.border

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.panel)
            .drawBehind {
                drawLine(
                    color = borderColor,
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("selection_action_bar"),
    ) {
        Text(
            text = "$selectedCount selected",
            style = typography.listExcerpt.copy(
                color = colors.ink,
                fontWeight = FontWeight.Medium,
            ),
            modifier = Modifier.testTag("selection_count_text"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FeedTextButton(
                onClick = onCancel,
                label = "Cancel",
                modifier = Modifier.testTag("selection_cancel_button"),
            )
            FeedTextButton(
                onClick = onMarkAsRead,
                label = "Mark as read",
                enabled = selectedCount > 0,
                modifier = Modifier.testTag("selection_mark_read_button"),
            )
        }
    }
}

private val previewArticles = (1..15).map { i ->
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

@Preview(showBackground = true, name = "FeedScreen – with articles")
@Composable
private fun FeedScreenPreview() {
    FeedTheme {
        FeedScreenContent(
            articleItems = previewArticles,
            isRefreshing = false,
            density = Density.Regular,
            initialFilter = ArticleFilter.All,
            onArticleClick = { _, _ -> },
            onRefresh = {},
        )
    }
}

@Preview(showBackground = true, name = "FeedScreen – empty")
@Composable
private fun FeedScreenEmptyPreview() {
    FeedTheme {
        FeedScreenContent(
            articleItems = emptyList(),
            isRefreshing = false,
            density = Density.Regular,
            onArticleClick = { _, _ -> },
            onRefresh = {},
        )
    }
}

@Preview(showBackground = true, name = "FeedScreen – compact density")
@Composable
private fun FeedScreenCompactPreview() {
    FeedTheme {
        FeedScreenContent(
            articleItems = previewArticles,
            isRefreshing = false,
            density = Density.Compact,
            onArticleClick = { _, _ -> },
            onRefresh = {},
        )
    }
}
