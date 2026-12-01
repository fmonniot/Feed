package eu.monniot.feed

import eu.monniot.feed.shared.ArticleItem
import eu.monniot.feed.shared.UiState
import android.os.Bundle
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import eu.monniot.feed.ui.login.LoginScreen
import eu.monniot.feed.ui.inspector.RawResponseInspectorScreen
import eu.monniot.feed.ui.reader.ReaderScreen
import eu.monniot.feed.ui.shell.MainTabShell
import eu.monniot.feed.ui.shell.ProvideWindowLayout
import eu.monniot.feed.ui.theme.FeedTheme
import eu.monniot.feed.ui.theme.LocalFeedColors
import eu.monniot.feed.ui.theme.LocalFeedTypography
import java.text.SimpleDateFormat
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val viewModel: FeedViewModel by viewModels {
        val app = application as FeedApplication
        FeedViewModel.Factory(
            app.repository,
            app.authApi,
            app.sessionManager,
            app.clearCookies,
            app.serverUrlStore,
            app.userPrefs,
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Auto-poll lifecycle (#38): pause polling when the Activity is stopped
        // (backgrounded), resume + immediate re-read when it starts. The shared VM
        // can't observe Android lifecycle directly, so bridge it here.
        lifecycle.addObserver(LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onForeground()
                Lifecycle.Event.ON_STOP -> viewModel.onBackground()
                else -> {}
            }
        })
        setContent {
            FeedTheme {
                ProvideWindowLayout {
                    val navController = rememberNavController()
                    val isLoggedIn by viewModel.isLoggedIn.collectAsStateWithLifecycle()
                    val sessionExpiredUsername by viewModel.sessionExpiredUsername.collectAsStateWithLifecycle()
                    val prefillUsername by viewModel.prefillUsername.collectAsStateWithLifecycle()
                    val currentRoute by navController.currentBackStackEntryAsState()

                    // When isLoggedIn drops to false (startup-401 probe or explicit logout),
                    // navigate to login and clear the logged-in back stack so Back exits the app.
                    LaunchedEffect(isLoggedIn) {
                        if (!isLoggedIn && navController.currentDestination?.route != "login") {
                            navController.navigate("login") {
                                popUpTo("main") { inclusive = true }
                            }
                        }
                    }

                    if (sessionExpiredUsername != null && currentRoute?.destination?.route != "login") {
                        SessionExpiredDialog(
                            username = sessionExpiredUsername!!,
                            onSignInAgain = { viewModel.acknowledgeSessionExpired(forgetDevice = false) },
                            onForgetDevice = { viewModel.acknowledgeSessionExpired(forgetDevice = true) },
                        )
                    }

                    NavHost(
                        navController = navController,
                        startDestination = if (isLoggedIn) "main" else "login",
                        enterTransition = { EnterTransition.None },
                        exitTransition = { ExitTransition.None },
                        popEnterTransition = { EnterTransition.None },
                        popExitTransition = { ExitTransition.None },
                    ) {
                        composable("login") {
                            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                            val loginError by viewModel.loginError.collectAsStateWithLifecycle()
                            val serverUrl by viewModel.serverUrl.collectAsStateWithLifecycle()
                            val serverUrlError by viewModel.serverUrlError.collectAsStateWithLifecycle()
                            LoginScreen(
                                initialUsername = prefillUsername ?: "",
                                isLoading = uiState is UiState.Loading,
                                errorMessage = loginError,
                                serverUrl = serverUrl,
                                serverUrlError = serverUrlError,
                                onLoginClick = { user, pass -> viewModel.login(user, pass) },
                                onErrorDismiss = { viewModel.clearLoginError() },
                                onServerUrlChange = { viewModel.setServerUrl(it) },
                                onServerUrlErrorDismiss = { viewModel.clearServerUrlError() },
                            )
                        }
                        // "main" hosts the tabbed shell (Today / Feeds / Settings).
                        // "login" stays outside — the tab bar is only visible inside
                        // this destination.
                        composable("main") {
                            MainTabShell(
                                outerNavController = navController,
                                viewModel = viewModel,
                                onViewRawResponse = { feedId ->
                                    viewModel.loadParseError(feedId)
                                    navController.navigate("parse-error/$feedId")
                                },
                            )
                        }
                        // Article reader — pushed on top of the shell so the tab bar hides.
                        // Uses articleId to look up the full ArticleItem from ViewModel state.
                        composable(
                            "reader/{articleId}",
                            arguments = listOf(
                                navArgument("articleId") { type = NavType.StringType }
                            )
                        ) { backStackEntry ->
                            val articleId = backStackEntry.arguments?.getString("articleId") ?: ""
                            val articleItems by viewModel.articleItems.collectAsStateWithLifecycle()
                            val prefs by viewModel.prefs.collectAsStateWithLifecycle()
                            val article = articleItems?.firstOrNull { it.id == articleId }
                            if (article != null) {
                                ReaderScreen(
                                    article = article,
                                    fontSize = prefs.fontSize,
                                    onBack = {
                                        // Pop first, then clear the selection. Clearing
                                        // recomputes the UnreadOnly filter and drops the
                                        // just-read article from articleItems, which would
                                        // null out this route's `article` lookup; popping
                                        // first keeps the reader on screen if a pop/exit
                                        // transition is ever added to this route.
                                        navController.popBackStack()
                                        viewModel.selectArticle(null)
                                    },
                                    onMarkAsUnread = { viewModel.markAsUnread(articleId) },
                                )
                            }
                        }
                        // ERR-8 raw-response inspector — pushed on top of the shell so the tab bar hides.
                        composable(
                            "parse-error/{feedId}",
                            arguments = listOf(
                                navArgument("feedId") { type = NavType.IntType }
                            )
                        ) { backStackEntry ->
                            val feedId = backStackEntry.arguments?.getInt("feedId") ?: return@composable
                            val feeds by viewModel.feeds.collectAsStateWithLifecycle()
                            val parseError by viewModel.parseError.collectAsStateWithLifecycle()
                            val feed = feeds.firstOrNull { it.id == feedId }
                            RawResponseInspectorScreen(
                                feedName = feed?.displayTitle ?: "Feed",
                                feedUrl = feed?.url ?: "",
                                parseError = parseError,
                                onBack = { navController.popBackStack() },
                                onRetry = { viewModel.syncFromServer() },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SessionExpiredDialog(
    username: String,
    onSignInAgain: () -> Unit,
    onForgetDevice: () -> Unit,
) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            tonalElevation = 8.dp,
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = "SESSION EXPIRED",
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalFeedColors.current.danger,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "You've been signed out.",
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Your session was invalidated — this can happen when the server is restarted. Your cached articles are still available.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = "Signed in as $username",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))
                Button(onClick = onSignInAgain, modifier = Modifier.fillMaxWidth()) {
                    Text("Sign in again")
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(onClick = onForgetDevice, modifier = Modifier.fillMaxWidth()) {
                    Text("Forget this device")
                }
            }
        }
    }
}

// ServerConfigScreen removed as part of BUG-24: the server URL control now
// lives in LoginScreen, where it logically belongs (part of auth flow, not
// post-login settings).

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RssList(
    items: List<ArticleItem>,
    isRefreshing: Boolean,
    modifier: Modifier = Modifier,
    onItemClick: (ArticleItem) -> Unit,
    onMarkAsRead: (ArticleItem) -> Unit,
    onRefresh: () -> Unit
) {
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(items, key = { it.id }) { item ->
                RssItemRow(
                    item = item,
                    onClick = { onItemClick(item) },
                    onMarkAsRead = { onMarkAsRead(item) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RssItemRow(item: ArticleItem, onClick: () -> Unit, onMarkAsRead: () -> Unit) {
    val dismissState = rememberSwipeToDismissBoxState()

    // Fire the mark-as-read side effect once the row settles into the dismissed
    // (end-to-start) state. The old confirmValueChange callback is deprecated;
    // the start-to-end direction is already vetoed by enableDismissFromStartToEnd
    // below, so it no longer needs to be rejected here.
    LaunchedEffect(dismissState) {
        snapshotFlow { dismissState.currentValue }
            .collect { value ->
                if (value == SwipeToDismissBoxValue.EndToStart) {
                    onMarkAsRead()
                }
            }
    }

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = true,
        backgroundContent = {
            val color by animateColorAsState(
                when (dismissState.targetValue) {
                    SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.background
                }, label = "SwipeBackground"
            )

            Box(
                Modifier
                    .fillMaxSize()
                    .background(color)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = "Mark as read",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
        ) {
            Column(
                modifier = Modifier.padding(16.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = item.description,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = getRelativeTime(item.pubDate),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    Text(
                        text = "\u2022",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    Text(
                        text = item.feedTitle.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

fun getRelativeTime(dateString: String): String {
    return try {
        val format = SimpleDateFormat("EEE, d MMM yyyy", Locale.ENGLISH)
        val date = format.parse(dateString)
        if (date != null) {
             DateUtils.getRelativeTimeSpanString(
                 date.time,
                 System.currentTimeMillis(),
                 DateUtils.MINUTE_IN_MILLIS
             ).toString()
        } else {
            dateString
        }
    } catch (e: Exception) {
        dateString
    }
}

// HomeScreenPreview removed in Phase 10 (HomeScreen deleted).
// SettingsScreenPreview removed in Phase 10 (old SettingsScreen deleted — new one in ui/settings/).

// ServerConfigScreenPreview removed (BUG-24).

// ArticleScreenPreview removed in Phase 9 (WebView-based reader replaced by ReaderScreen).
