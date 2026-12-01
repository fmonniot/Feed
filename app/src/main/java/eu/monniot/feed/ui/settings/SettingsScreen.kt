package eu.monniot.feed.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.monniot.feed.BuildConfig
import eu.monniot.feed.FeedViewModel
import androidx.compose.ui.tooling.preview.Preview
import eu.monniot.feed.shared.api.OpmlFeedResult
import eu.monniot.feed.shared.api.ServerUrlStore
import eu.monniot.feed.shared.data.Density
import eu.monniot.feed.shared.data.KeepArticles
import eu.monniot.feed.shared.data.RefreshInterval
import eu.monniot.feed.shared.data.UserPrefs
import eu.monniot.feed.ui.subs.FeedBottomSheet
import eu.monniot.feed.ui.shell.railBottomInset
import eu.monniot.feed.ui.theme.FeedTheme
import eu.monniot.feed.ui.theme.LocalFeedColors
import eu.monniot.feed.ui.theme.LocalFeedTypography

// ---------------------------------------------------------------------------
// SettingsScreen — wired to ViewModel
// ---------------------------------------------------------------------------

@Composable
fun SettingsScreen(
    viewModel: FeedViewModel,
    onLogout: () -> Unit,
) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val serverVersion by viewModel.serverVersion.collectAsStateWithLifecycle()
    val serverUrl by viewModel.serverUrl.collectAsStateWithLifecycle()
    val opmlImportStatus by viewModel.opmlImportStatus.collectAsStateWithLifecycle()
    val opmlImportFailures by viewModel.opmlImportFailures.collectAsStateWithLifecycle()
    val isFetchingFromSources by viewModel.isFetchingFromSources.collectAsStateWithLifecycle()
    val fetchFromSourcesResult by viewModel.fetchFromSourcesResult.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.loadServerVersion()
        viewModel.loadRetention()
    }

    // Clear stale import/fetch state when the user navigates away from the Settings
    // screen, so a message from a previous visit doesn't linger indefinitely on the
    // next one (the "Force fetch from sources" row has no dismiss affordance of its
    // own — see clearFetchFromSourcesResult()'s doc).
    DisposableEffect(Unit) {
        onDispose {
            viewModel.clearOpmlImportStatus()
            viewModel.clearOpmlImportFailures()
            viewModel.clearFetchFromSourcesResult()
        }
    }

    val context = LocalContext.current
    val opmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) viewModel.importOpmlFromUri(context.contentResolver, uri)
    }

    SettingsScreenContent(
        prefs = prefs,
        serverVersion = serverVersion,
        // The store seeds urlFlow with the emulator dev default until the login
        // flow calls setUrl. Treat that sentinel as "not configured" so the About
        // row omits the Server line instead of showing the dev default as if the
        // user had chosen it.
        serverUrl = serverUrl.takeUnless { it == ServerUrlStore.DEFAULT },
        opmlImportStatus = opmlImportStatus,
        opmlImportFailures = opmlImportFailures,
        isFetchingFromSources = isFetchingFromSources,
        fetchFromSourcesResult = fetchFromSourcesResult,
        onUpdateFontSize = { viewModel.updateFontSize(it) },
        onUpdateDensity = { viewModel.updateDensity(it) },
        onUpdateRefreshInterval = { viewModel.updateRefreshInterval(it) },
        onUpdateKeepArticles = { viewModel.updateKeepArticles(it) },
        // "text/xml" restricts the picker to XML/OPML files; if a user's exported OPML
        // has no MIME registration, they can always switch to "All files" in the picker.
        onChooseOpml = { opmlLauncher.launch("text/xml") },
        onDismissOpmlResult = {
            viewModel.clearOpmlImportStatus()
            viewModel.clearOpmlImportFailures()
        },
        // #129: explicit warning-styled action — bypasses the schedule and pulls
        // every non-paused source right now (rate-limited server-side to once/min).
        onForceFetchFromSources = { viewModel.fetchFromSources() },
        onLogout = onLogout,
    )
}

// ---------------------------------------------------------------------------
// Version hint helper (internal for testability)
// ---------------------------------------------------------------------------

internal fun buildVersionHint(serverVersion: String?, clientVersion: String = BuildConfig.VERSION_NAME): String =
    if (serverVersion != null) "Client v$clientVersion · Server v$serverVersion"
    else "Client v$clientVersion · Server unreachable"

// ---------------------------------------------------------------------------
// About hint helper — combines version info with the configured server URL
// (read-only; changing servers still only happens from the login flow).
// ---------------------------------------------------------------------------

internal fun buildAboutHint(
    serverVersion: String?,
    serverUrl: String?,
    clientVersion: String = BuildConfig.VERSION_NAME,
): String {
    val versionHint = buildVersionHint(serverVersion, clientVersion)
    return if (serverUrl.isNullOrBlank()) versionHint else "$versionHint\nServer: $serverUrl"
}

// ---------------------------------------------------------------------------
// SettingsScreenContent — stateless, used by tests
// ---------------------------------------------------------------------------

@Composable
fun SettingsScreenContent(
    prefs: UserPrefs.Snapshot,
    serverVersion: String? = null,
    serverUrl: String? = null,
    opmlImportStatus: String? = null,
    opmlImportFailures: List<OpmlFeedResult> = emptyList(),
    /** #129: progress flag for the "Force fetch from sources" action below. */
    isFetchingFromSources: Boolean = false,
    /** #129: result/status message from the last "Force fetch from sources" attempt. */
    fetchFromSourcesResult: String? = null,
    onUpdateFontSize: (Int) -> Unit = {},
    onUpdateDensity: (Density) -> Unit = {},
    onUpdateRefreshInterval: (RefreshInterval) -> Unit = {},
    onUpdateKeepArticles: (KeepArticles) -> Unit = {},
    onChooseOpml: () -> Unit = {},
    onDismissOpmlResult: () -> Unit = {},
    onForceFetchFromSources: () -> Unit = {},
    onLogout: () -> Unit = {},
) {
    val colors = LocalFeedColors.current

    // #135 (previously an AlertDialog): acknowledgement-only sheet, so there's
    // no primary/danger action — just a single "OK" rendered via the shared
    // shell's secondary-button slot (primaryLabel omitted).
    if (opmlImportFailures.isNotEmpty()) {
        val summary = opmlImportStatus ?: "Import complete."
        FeedBottomSheet(
            title = "Import complete",
            onDismiss = onDismissOpmlResult,
            secondaryLabel = "OK",
            testTagSuffix = "_opml_result",
            secondaryTestTag = "opml_result_ok",
        ) {
            Text(summary, modifier = Modifier.padding(start = 22.dp, end = 22.dp))
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Failed feeds:",
                style = LocalFeedTypography.current.listSectionTitle.copy(fontSize = 12.sp),
                modifier = Modifier.padding(start = 22.dp, end = 22.dp),
            )
            Spacer(modifier = Modifier.height(4.dp))
            // Plain Column (not LazyColumn): this sits in FeedBottomSheet's
            // content slot, which is itself wrapped in verticalScroll (see
            // FeedBottomSheet.kt) — a LazyColumn measured with the resulting
            // infinite max-height constraint throws at runtime. The failure
            // list is bounded by OPML size, and the shell already caps the
            // sheet at 85% screen height and scrolls the content slot, so no
            // inner scroll/height cap is needed here.
            Column(modifier = Modifier.fillMaxWidth()) {
                opmlImportFailures.forEach { feed ->
                    Column(modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp)) {
                        Text(
                            text = feed.title?.ifBlank { feed.url } ?: feed.url,
                            style = LocalFeedTypography.current.listTitle.copy(fontSize = 13.sp),
                        )
                        val feedError = feed.error
                        if (!feedError.isNullOrBlank()) {
                            Text(
                                text = feedError,
                                style = LocalFeedTypography.current.listExcerpt.copy(
                                    fontSize = 11.sp,
                                    color = colors.ink3,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg),
    ) {
        // ---- Settings list ----
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp + railBottomInset()), // BUG-66
        ) {
            // === Reading section ===
            item { SectionHeader(label = "Reading") }
            item {
                SettingsSegmentedRow(
                    label = "Reader font size",
                    hint = "Applies to article body — live.",
                    options = listOf(
                        14 to "14", 16 to "16", 18 to "18",
                        20 to "20", 22 to "22", 24 to "24",
                    ),
                    selected = prefs.fontSize,
                    onSelect = onUpdateFontSize,
                    segControlTag = "font_size_seg",
                    testTag = "row_font_size",
                )
            }
            item {
                SettingsSegmentedRow(
                    label = "Article-list density",
                    hint = "Compact hides excerpts. Comfy shows thumbnails.",
                    options = listOf(
                        Density.Compact to "Compact",
                        Density.Regular to "Regular",
                        Density.Comfy to "Comfy",
                    ),
                    selected = prefs.density,
                    onSelect = onUpdateDensity,
                    segControlTag = "density_seg",
                    testTag = "row_density",
                )
            }

            // === Sync section ===
            item { SectionHeader(label = "Sync") }
            item {
                SettingsSegmentedRow(
                    label = "Refresh interval",
                    hint = "Client-side auto-poll cadence.",
                    options = listOf(
                        RefreshInterval.Min15 to "15m",
                        RefreshInterval.Hour1 to "1h",
                        RefreshInterval.Hour6 to "6h",
                        RefreshInterval.Manual to "Manual",
                    ),
                    selected = prefs.refreshInterval,
                    onSelect = onUpdateRefreshInterval,
                    segControlTag = "refresh_seg",
                    testTag = "row_refresh_interval",
                )
            }
            item {
                SettingsSegmentedRow(
                    label = "Keep articles",
                    hint = "Retention window for the server sweep.",
                    options = listOf(
                        KeepArticles.Days30 to "30d",
                        KeepArticles.Days90 to "90d",
                        KeepArticles.Year1 to "1y",
                        KeepArticles.Forever to "∞",
                    ),
                    selected = prefs.keepArticles,
                    onSelect = onUpdateKeepArticles,
                    segControlTag = "keep_articles_seg",
                    testTag = "row_keep_articles",
                )
            }
            // === Advanced section ===
            // #129: explicit, warning-styled escape hatch for the upstream fan-out
            // that reflexive pull-to-refresh no longer triggers. Rate-limited
            // server-side (60s global window), so no confirmation dialog — the
            // limiter itself is the guardrail against accidental repeated taps.
            item { SectionHeader(label = "Advanced") }
            item {
                SettingsRow(
                    label = "Force fetch from sources",
                    value = if (isFetchingFromSources) "Fetching…" else "",
                    hint = fetchFromSourcesResult
                        ?: "Bypasses the schedule and pulls every source right now. Limited to once per minute.",
                    testTag = "row_force_fetch_from_sources",
                    showChevron = false,
                    labelColor = colors.danger,
                    onClick = onForceFetchFromSources,
                )
            }

            // === Account section ===
            item { SectionHeader(label = "Account") }
            item {
                SettingsRow(
                    label = "Import OPML",
                    value = "Choose…",
                    hint = if (opmlImportFailures.isNotEmpty()) null
                        else opmlImportStatus ?: "Upload a backup or another reader's export.",
                    testTag = "row_import_opml",
                    onClick = onChooseOpml,
                )
            }
            item {
                SettingsRow(
                    label = "About",
                    value = "›",
                    hint = buildAboutHint(serverVersion, serverUrl),
                    testTag = "row_about",
                    showChevron = false,
                    onClick = { /* About — future */ },
                )
            }
            item {
                SettingsRow(
                    label = "Logout",
                    value = "›",
                    testTag = "row_logout",
                    showChevron = false,
                    labelColor = colors.danger,
                    onClick = onLogout,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Internal composables
// ---------------------------------------------------------------------------

@Composable
private fun SectionHeader(label: String) {
    val colors = LocalFeedColors.current
    val typography = LocalFeedTypography.current

    Text(
        text = label.uppercase(),
        style = typography.folderLabel.copy(
            color = colors.ink3,
            letterSpacing = 0.1.sp,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 6.dp),
    )
}

@Composable
private fun SettingsRow(
    label: String,
    value: String,
    hint: String? = null,
    testTag: String,
    onClick: () -> Unit,
    showChevron: Boolean = true,
    labelColor: androidx.compose.ui.graphics.Color? = null,
) {
    val colors = LocalFeedColors.current
    val typography = LocalFeedTypography.current
    val borderColor = colors.border
    val effectiveLabelColor = labelColor ?: colors.ink

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bg)
            .clickable(onClick = onClick)
            .drawBehind {
                drawLine(
                    color = borderColor,
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .padding(horizontal = 22.dp, vertical = 14.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = typography.settingsLabel.copy(color = effectiveLabelColor),
            )
            if (hint != null) {
                Text(
                    text = hint,
                    style = typography.settingsHint.copy(fontSize = 12.sp, color = colors.ink3),
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (value.isNotEmpty()) {
                Text(
                    text = value,
                    style = typography.settingsHint.copy(
                        fontSize = 13.sp,
                        color = labelColor ?: colors.ink3,
                    ),
                )
            }
            if (showChevron) {
                Text(
                    text = " ›",
                    style = typography.settingsHint.copy(fontSize = 16.sp, color = colors.muted),
                )
            }
        }
    }
}

@Composable
private fun <T> SettingsSegmentedRow(
    label: String,
    hint: String? = null,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    segControlTag: String,
    testTag: String,
) {
    val colors = LocalFeedColors.current
    val typography = LocalFeedTypography.current
    val borderColor = colors.border

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bg)
            .drawBehind {
                drawLine(
                    color = borderColor,
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .padding(horizontal = 22.dp, vertical = 12.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = typography.settingsLabel.copy(color = colors.ink),
            )
            if (hint != null) {
                Text(
                    text = hint,
                    style = typography.settingsHint.copy(fontSize = 12.sp, color = colors.ink3),
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        SettingsSegmentedControl(
            options = options,
            selected = selected,
            onSelect = onSelect,
            controlTag = segControlTag,
        )
    }
}

@Composable
private fun <T> SettingsSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    controlTag: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFeedColors.current
    val typography = LocalFeedTypography.current
    val shape = RoundedCornerShape(4.dp)

    Row(
        modifier = modifier
            .border(1.dp, colors.border, shape)
            .clip(shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { (value, label) ->
            val active = value == selected
            Box(
                modifier = Modifier
                    .background(if (active) colors.ink else Color.Transparent)
                    .clickable(enabled = !active) { onSelect(value) }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("${controlTag}_${label}"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = typography.settingsHint.copy(
                        fontSize = 11.5.sp,
                        color = if (active) colors.panel else colors.ink2,
                        fontFeatureSettings = "\"tnum\"",
                    ),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Display name extensions (kept for potential future use)
// ---------------------------------------------------------------------------

private val RefreshInterval.displayName: String
    get() = when (this) {
        RefreshInterval.Min15 -> "15m"
        RefreshInterval.Hour1 -> "1h"
        RefreshInterval.Hour6 -> "6h"
        RefreshInterval.Manual -> "Manual"
    }

private val KeepArticles.displayName: String
    get() = when (this) {
        KeepArticles.Days30 -> "30 days"
        KeepArticles.Days90 -> "90 days"
        KeepArticles.Year1 -> "1 year"
        KeepArticles.Forever -> "Forever"
    }

@Preview(showBackground = true, name = "Settings – defaults")
@Composable
private fun SettingsScreenPreview() {
    FeedTheme {
        SettingsScreenContent(prefs = UserPrefs.Snapshot())
    }
}

@Preview(showBackground = true, name = "Settings – custom values")
@Composable
private fun SettingsScreenCustomPreview() {
    FeedTheme {
        SettingsScreenContent(
            prefs = UserPrefs.Snapshot(
                fontSize = 22,
                density = Density.Compact,
                refreshInterval = RefreshInterval.Hour6,
                keepArticles = KeepArticles.Year1,
            ),
        )
    }
}
