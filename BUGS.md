# Bug backlog

Findings from ongoing bug review (server, shared, app, web) plus bugs filed as they're
found. Each bug is self-contained — symptom, root cause, fix direction, and the
validation required to call it done.

Bugs are listed **in ID order** below (oldest filed first, newest last). This file
carries no priority or session order — that lives entirely in [NEXT.md](NEXT.md).

## How to use this file

1. Pick a bug from [NEXT.md](NEXT.md) — that's where priority and session order live,
   not here.
2. Set its status to `IN PROGRESS (<branch name>)` before starting, `FIXED` when done.
3. **Every fix needs a test** (see CLAUDE.md's "Testing requirement"). Each bug below
   names the test suite to extend. Run the relevant suite(s) via
   `./scripts/test-run.sh [server|android|shared|web]` and confirm the expected
   counts in CLAUDE.md still pass (plus your new tests).
4. Verify the root cause before fixing — line numbers may have drifted since filing.
   If investigation shows a finding is wrong, mark it `INVALID` with a one-line
   explanation instead of fixing it.
5. Keep fixes minimal and scoped to the bug. If you spot adjacent problems, file them
   as new bugs (next available ID) rather than expanding the diff.

---

### BUG-1: XSS bypass in web HTML sanitizer (`javascript:` check defeated by whitespace)

- **Status:** FIXED
- **Module:** `web/`
- **Files:** `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/feed/HtmlSanitizer.kt`
  (lines ~106 and ~115, the `startsWith("javascript:")` checks);
  injection site `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/feed/ReaderPane.kt:234`
  (`unsafe { +sanitized }` into `innerHTML`).
- **Symptom:** A malicious or compromised feed can execute script in the web client.
  Article body HTML is sanitized then injected via `innerHTML`. The `javascript:`
  scheme check is a plain lowercase `startsWith` on the raw attribute value.
- **Root cause:** Browsers strip leading whitespace and embedded tab/newline/control
  characters when parsing URLs, so `href=" javascript:alert(1)"` or
  `href="jav<TAB>ascript:alert(1)"` (literal tab in the value) pass the prefix check
  but execute as `javascript:` URLs.
- **Fix direction:** Replace the denylist with a scheme **allowlist**: parse the URL
  value after removing ASCII control chars and trimming; allow only `http:`,
  `https:`, protocol-relative, and relative URLs for `<a href>`; `http:`/`https:`
  (and optionally `data:image/`) for `<img src>`. Consider rewriting the sanitizer
  on top of `DOMParser` (walk a real DOM tree, rebuild allowed nodes) instead of
  regex over strings — regex sanitizers are structurally prone to bypasses.
- **Validation:** Extend the web Karma suite (`./gradlew :web:jsTest`) — there are
  existing sanitizer tests to add cases to: leading-space scheme, embedded tab/newline
  in scheme, mixed case, `data:text/html`, plus regression cases for currently-allowed
  markup. 257 tests passed before this change.

---

### BUG-2: Per-feed `fetch_interval_minutes` is never honored for healthy feeds

- **Status:** FIXED
- **Module:** `server/`
- **Files:** `server/src/scheduler.rs:24-45` (`should_skip_feed`),
  `server/src/scheduler_tests.rs` (tests codify the current wrong behavior).
- **Symptom:** Every non-paused feed with `error_count == 0` is fetched on every
  30-minute scheduler tick, regardless of its configured interval. A feed set to
  6 hours fetches every 30 min; one set to 5 min fetches only every 30 min. The API
  validates/stores the value and both UIs expose it, so it looks functional but isn't.
- **Root cause:** `should_skip_feed` returns `false` immediately when
  `error_count == 0`; the interval is only used as the backoff base after errors.
- **Fix direction:** When `error_count == 0` and `last_fetched` is `Some`, skip if
  `now - last_fetched < fetch_interval_minutes * 60`. Keep the existing backoff
  branch for `error_count > 0`. Intervals below the 30-min tick can't be fully
  honored — document that floor (or leave as-is; the 5-min API minimum then just
  means "every tick").
- **Validation:** Update/extend `server/src/scheduler_tests.rs`: healthy feed inside
  its interval → skipped; outside → fetched; `last_fetched = None` → fetched.
  `cd server && cargo test`.

---

### BUG-3: `getParseError` 404 handling is dead code → stale parse-error shown for wrong feed

- **Status:** FIXED
- **Module:** `shared/`
- **Files:** `shared/src/commonMain/kotlin/eu/monniot/feed/shared/api/FeedApi.kt:89-93`;
  `shared/src/commonMain/kotlin/eu/monniot/feed/shared/FeedViewModel.kt:406-418`
  (`loadParseError`). Context: `expectSuccess = true` in both
  `HttpClientFactory.android.kt:30` and `HttpClientFactory.js.kt:17`.
- **Symptom:** Open the parse-error inspector for feed A, then for feed B which has
  no parse error: B shows A's raw body and error details.
- **Root cause:** With `expectSuccess = true`, Ktor throws `ClientRequestException`
  on the 404 before `FeedApi.getParseError`'s `response.status == NotFound` check
  runs — the `null` return path is unreachable. `FeedViewModel.loadParseError`
  catches the exception, only logs it, and never resets `_parseError`, so the
  previous feed's value persists.
- **Fix:** `FeedApi.getParseError` now catches `ClientRequestException` and returns
  null on 404, re-throwing on other statuses. `FeedViewModel.loadParseError` clears
  `_parseError` before the fetch so failures also leave null, not stale state.
- **Tests:** `FeedViewModelParseErrorTest` (5 tests) and `FeedApiParseErrorTest`
  (2 tests) in `shared/src/commonTest/`. 169 passed, 0 failed.

---

### BUG-4: `/v1/logs` returns wrong/old lines when the active log file is short

- **Status:** FIXED
- **Module:** `server/`
- **Files:** `server/src/api/handlers.rs` (`get_logs_handler`).
- **Symptom:** Right after log rotation (current file has fewer lines than
  requested), the endpoint drops the newest entries entirely and returns the tail
  of an older file instead.
- **Root cause:** Files are iterated newest-first and lines appended in that order,
  so `all_lines` = newest file's lines followed by older files' lines. The final
  `.rev().take(n).rev()` takes the tail of the vector — the *oldest* content.
- **Fix:** Collect per-file line vectors newest-first, then reverse to
  oldest-to-newest order before flattening and taking the last N lines.
  Preserves the per-file 1 MB tail cap.
- **Validated by:** previously `test_get_logs_handler_tail` in `server/src/main.rs`.
- **Note:** Now moot — the `/v1/logs` endpoint, the file appender, and that test were
  removed under ticket #74 (observability moved to journald-native stdout logging).
  The buggy code path no longer exists.

---

### BUG-5: Client `Feed.title` non-nullable vs server `Option<String>` → feed list can permanently fail to load

- **Status:** FIXED
- **Module:** `shared/` (model) + `server/` (optional hardening)
- **Files:** `shared/src/commonMain/kotlin/eu/monniot/feed/shared/api/Models.kt:34`
  (`val title: String`); server side `server/src/db.rs:19` (`title: Option<String>`),
  null-title creation paths: `server/src/api/handlers.rs` `add_feed_handler`
  (failure between `get_or_create_feed` and `update_feed_metadata`) and OPML import
  (`let _ = update_feed_metadata(...)` ~line 827).
- **Symptom:** If any feed row has `NULL` title, the server serializes
  `"title": null` and `getFeeds()` deserialization throws on both clients — every
  feed-list load fails ("Could not load feeds") with no recovery short of editing
  the DB.
- **Root cause:** Nullability mismatch between Rust model and Kotlin model.
- **Fix direction:** Make `title: String?` in the Kotlin `Feed` model and update the
  display fallback (`custom_title ?: title ?: url`) in `FeedViewModel.loadFeeds` and
  the web/app repositories. Optionally also harden the server (coalesce to URL or
  "Untitled Feed" at the API boundary).
- **Validation:** Shared test deserializing a feeds payload containing
  `"title": null` (`./gradlew :shared:allTests`). Check `FeedUiItem.displayTitle`
  fallback in `FeedViewModel` tests. Android JVM integration tests
  (`./gradlew :app:testDebugUnitTest`) must still pass (177 before).

---

### BUG-6: Article retention deletes unread articles and never deletes undated ones

- **Status:** FIXED
- **Module:** `server/`
- **Files:** `server/src/db.rs` (`delete_old_articles`);
  `server/src/scheduler.rs` (hardcoded `RETENTION_DAYS: i64 = 90`).
- **Fix:** Changed deletion query to `COALESCE(published, fetched_at) < cutoff AND is_read = 1`.
  This (a) ages undated articles by `fetched_at` so they no longer accumulate forever,
  and (b) exempts unread articles from deletion — the safer default for a single-user
  reader where an unread article is content the user hasn't seen yet. The client-side
  "Keep articles" preference remains a separate gap (see BUG-12).
- **Tests:** Four new tests in `server/src/db_tests.rs` covering: read old article
  deleted, unread old article exempt, undated-but-old article deleted when read,
  recent articles kept regardless of read status.

---

### BUG-7: Android: transient network failure at startup forces login screen; session state not persisted

- **Status:** FIXED
- **Module:** `app/` + `shared/`
- **Files:** `app/src/main/java/eu/monniot/feed/FeedApplication.kt:49-63`
  (`probeSession`, and `SessionManager()` constructed without `settings` at line 37);
  related: `shared/.../FeedViewModel.kt:211` (`onApiError` nulls the modal username
  when blank).
- **Symptom:** Starting the app offline (or with the server briefly down) shows the
  login screen even though a valid session cookie and cached articles exist —
  contradicting the offline-cache design. Secondary: because the username is never
  persisted on Android, a mid-session 401 after process restart sets
  `_sessionExpiredUsername` to null → no SESSION EXPIRED modal, no inline error;
  refresh silently does nothing.
- **Root cause:** `probeSession()` maps *any* exception (including connectivity
  errors) to logged-out, and Android's `SessionManager` has no `Settings` backing so
  `isLoggedIn`/`username` reset on every process start.
- **Fix direction:** Pass the existing `SharedPreferencesSettings` into
  `SessionManager(...)` (as web's `Main.kt` does). In `probeSession`, only treat an
  actual 401 (`ClientRequestException` with status 401) as logged-out; on
  connectivity errors keep the persisted state.
- **Validation:** Android JVM tests (`./gradlew :app:testDebugUnitTest`): probe
  throwing a non-HTTP exception keeps persisted logged-in state; 401 clears it;
  session/username survive a simulated restart (new `SessionManager` over the same
  settings). 177 passing before.

---

### BUG-8: Android filter chips "Today" and "Long reads" can never match

- **Status:** FIXED
- **Resolution:** Resolved by removing the filter chips entirely in ticket #65
  (`ticket/65-remove-filter-chips`). The broken `ArticleFilter.matches` predicate
  and all chip-based UI were deleted; the broken code path no longer exists.
- **Module:** `app/` (+ `shared/` model field)
- **Symptom:** On Android, the "Today" chip always showed an empty list and
  "Long reads" was always empty / "Short reads" matched everything.
- **Root cause:** `Today` parsed `article.pubDate` with `toLongOrNull()`, but
  `pubDate` is a formatted string — never an epoch. `LongReads`/`ShortReads`
  used `minutesToRead`, which the Android repository never computed.

---

### BUG-9: ParseFailed response doesn't reset the consecutive-410 counter

- **Status:** FIXED
- **Module:** `server/`
- **Files:** `server/src/fetcher.rs:192-242` (`ParseFailed` branch of `process_feed`);
  contract documented at `server/src/db.rs:924` (`reset_feed_410_count`: "called on
  any non-410 response").
- **Symptom:** A feed marked dead (≥14 consecutive 410s) that starts responding 200
  with malformed content keeps `feed_status = "dead"` instead of `"parse_error"`.
- **Root cause:** Only the `Parsed` and `NotModified` branches call
  `reset_feed_410_count`; `ParseFailed` (a non-410 response) does not.
- **Fix direction:** Call `db.reset_feed_410_count(feed.id)` in the `ParseFailed`
  branch.
- **Validation:** New test in `server/src/fetcher_tests.rs` (use
  `MockFeedServer`/`TestDatabase` from `test_utils.rs`): seed
  `consecutive_410_count >= 14`, serve a 200 with garbage body, assert counter reset
  and status `parse_error`. `cd server && cargo test`.

---

### BUG-10: `get_or_create_feed` swallows real DB errors

- **Status:** FIXED
- **Module:** `server/`
- **Files:** `server/src/db.rs:716-726`.
- **Symptom:** Any error from the SELECT (pool timeout, I/O) is treated as
  "not found" and triggers an INSERT; real failures surface as confusing UNIQUE
  violations or duplicate-insert attempts.
- **Root cause:** `Err(_) => self.add_feed(url).await` matches all errors.
- **Fix direction:** Match `sqlx::Error::RowNotFound` specifically (or use
  `fetch_optional`); propagate other errors.
- **Validation:** `server/src/db_tests.rs`: existing-URL returns existing id; new
  URL inserts. `cd server && cargo test`.

---

### BUG-11: Web: `hashchange` listener leak on every FeedScreen mount

- **Status:** FIXED
- **Module:** `web/`
- **Files:** `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/feed/FeedScreen.kt:235`
  (`onRouteChange { ... }` inside `renderFeedScreen`);
  `web/src/jsMain/kotlin/eu/monniot/feed/web/Router.kt:73-76` (`onRouteChange` has
  no removal mechanism).
- **Symptom:** Navigating Feed → Settings → Feed repeatedly accumulates `window`
  hashchange listeners holding stale closures/detached DOM. Mostly invisible
  (stale handlers no-op on null querySelector) but a leak and a latent
  double-handling bug.
- **Root cause:** `window.addEventListener` per mount, never removed; the
  `feedScreenScope` cancellation pattern covers coroutines but not this listener.
- **Fix direction:** Make `onRouteChange` return an unsubscribe function; store it
  alongside `feedScreenScope` and invoke it on remount. Or route the inspector
  updates through the existing single listener in `Main.kt`.
- **Validation:** Web Karma test (`./gradlew :web:jsTest`) asserting unsubscribe
  stops callbacks; manual check that the parse-error inspector still opens/closes
  via hash navigation.

---

### BUG-12: "Refresh interval" and "Keep articles" preferences are decorative

- **Status:** FIXED — both knobs are now wired end-to-end by the fetch-and-retention
  work ([spec/plans/fetch-and-retention-policy.md](spec/plans/fetch-and-retention-policy.md),
  PRs #44–#51). "Keep articles" persists via `PUT /v1/settings/retention` and drives the
  3 AM sweep (#37); "Refresh interval" drives a client-side auto-poll timer (#38); and the
  primary refresh gesture now reaches upstream via `POST /v1/feeds/refresh`.
- **Module:** `app/` + `web/` (+ `server/` if wiring retention)
- **Files:** `shared/src/commonMain/kotlin/eu/monniot/feed/shared/data/UserPrefs.kt`
  (`RefreshInterval`, `KeepArticles`); settings UIs in
  `app/.../ui/settings/SettingsScreen.kt` and `web/.../ui/SettingsScreen.kt`;
  no consumer anywhere. On Android nothing triggers `refresh()` automatically at
  all (pull-to-refresh only); server retention is hardcoded 90 days
  (`server/src/scheduler.rs:141`).
- **Symptom:** Users set 15m/1h/6h refresh and 30d/90d/1y/forever retention; nothing
  changes behavior.
- **Fix direction:** Decide per setting: implement (Android WorkManager periodic
  sync + web `setInterval`-style timer honoring `RefreshInterval`; a server config
  or API for retention honoring `KeepArticles`) or remove the controls until built.
  Implementing refresh-interval is a reasonable single session; retention wiring
  touches server config and may deserve its own plan in `spec/plans/`.
- **Validation:** Depends on choice; at minimum a ViewModel/scheduler test proving
  the selected interval drives refresh scheduling, suites per module touched.

---

### BUG-13: First-run "no feeds" pane shows for users who have feeds

- **Status:** FIXED
- **Module:** `app/` + `web/`
- **Files:** `app/src/main/java/eu/monniot/feed/ui/feed/FeedScreen.kt:369`
  (`feedCount == 0` branch; `feeds` is only populated when the Subscriptions tab
  calls `loadFeeds()` — also means the parse-error snackbar on article tabs can't
  trigger before that);
  `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/feed/FeedScreen.kt:244-260`
  (overlay shown whenever `feeds.isEmpty()`, including before `loadFeeds()`
  returns → flash on every mount).
- **Root cause:** "Not loaded yet" is indistinguishable from "loaded and empty"
  (`emptyList()` initial state), and Android's article tabs never trigger
  `loadFeeds()`.
- **Fix direction:** Track feeds-loaded state (e.g. nullable list or a
  `feedsLoaded: Boolean` flow in the shared `FeedViewModel`); only show first-run
  when loaded-and-empty. Call `loadFeeds()` from the article screens (or once after
  login) on Android.
- **Validation:** Shared `FeedViewModel` test for the loaded/empty distinction
  (`./gradlew :shared:allTests`); Robolectric test that the first-run pane doesn't
  render before feeds load (`./gradlew :app:testDebugUnitTest`).

---

### BUG-14: Android cookie storage drops `Max-Age`; blocking I/O in init

- **Status:** FIXED
- **Module:** `shared/` (androidMain)
- **Files:** `shared/src/androidMain/kotlin/eu/monniot/feed/shared/api/DataStoreCookiesStorage.kt`
  (serialize/deserialize lines ~76-105 omit `maxAge`; `init` block lines ~27-32 uses
  `runBlocking` over DataStore).
- **Symptom:** The server's session cookie uses `Max-Age` only (no `Expires`), so
  persisted cookies never expire client-side; the client can't distinguish
  expired-from-invalid (server JWT validation masks this). Separately, the
  `runBlocking` DataStore read runs on whatever thread constructs the storage
  (app startup) — first-frame jank/ANR risk.
- **Fix:** `addCookie` now converts `maxAge` to an absolute `expires` timestamp
  (`GMTDate() + maxAge * 1000`) before persisting. The `runBlocking` init block
  was replaced with lazy suspend loading via `ensureLoaded()` called from `get()`
  and `addCookie()` under the existing mutex.
- **Validation:** 7 new Robolectric tests in `DataStoreCookiesStorageTest` cover
  Max-Age conversion, round-trip persistence, expired-cookie filtering, and lazy
  loading. `./gradlew :app:testDebugUnitTest`.

---

### BUG-15: OPML import quirks (dropped children, wrong "already exists", N² scans)

- **Status:** FIXED
- **Module:** `server/`
- **Files:** `server/src/api/handlers.rs` (`import_opml_handler`),
  `server/src/db.rs` (`get_or_create_feed`).
- **Symptom / root cause:** (a) An outline with both `xmlUrl` and children was treated
  as a feed and its children silently dropped. (b) "Already exists" was inferred from
  `title.is_some()`, so a feed from a previously-failed import reported
  `already_exists` instead of being repaired. (c) `get_all_feeds()` was re-fetched
  inside the per-feed loop — N² on large OPML files. Also `update_feed_metadata`
  errors were discarded (`let _ =`), which was one of the NULL-title sources feeding
  BUG-5.
- **Fix:** (a) `process_outlines` now processes an outline as a feed if it has
  `xmlUrl` AND recurses into its children independently, so children are never
  dropped. (b) `get_or_create_feed` returns `(feed_id, was_created)` and the handler
  uses `was_created` to determine imported-vs-already_exists instead of title
  sniffing. (c) The `get_all_feeds()` call was removed entirely — existence is
  determined by the `get_or_create_feed` result. (d) `update_feed_metadata` errors
  are logged via `tracing::warn!` instead of silently discarded.
- **Validation:** `test_opml_folder_with_xmlurl_children_not_dropped`,
  `test_opml_reimport_all_already_exists`, `test_opml_feedly_full_import_counts`,
  `test_opml_duplicate_url_in_same_import`, `test_opml_category_assignment`,
  `test_opml_malformed_returns_400`. `cd server && cargo test`.

---

### BUG-16: `ServerConfigScreen` shows "Saved" before any save

- **Status:** FIXED
- **Module:** `app/`
- **Files:** `app/src/main/java/eu/monniot/feed/MainActivity.kt:346-349`
  (`LaunchedEffect(currentUrl)` sets `savedNote` when `input == currentUrl`, which
  is true on first composition).
- **Fix direction:** Gate the note on an explicit "user pressed Save" flag rather
  than inferring from `input == currentUrl`; also handle the save-that-normalizes-
  to-same-URL case (currently shows no confirmation).
- **Validation:** Robolectric UI test: note absent on open, present after Save.
  `./gradlew :app:testDebugUnitTest`.

---

### BUG-17: `getRelativeTime` grammar and future timestamps

- **Status:** FIXED
- **Module:** `shared/`
- **Files:** `shared/src/commonMain/kotlin/eu/monniot/feed/shared/util/RelativeTime.kt`,
  `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/components/SidebarFooter.kt`.
- **Symptom:** "1 minutes ago" (no singular forms); future-dated articles (feeds
  sometimes post-date entries) display as "… ago" because of `abs()`. Also, the web
  sidebar footer shows "Synced just now ago" — `RelativeTime.format` returns `"just now"`
  and the caller appends `" ago"` unconditionally, producing a redundant suffix.
- **Fix:** `getRelativeTime` now returns self-contained strings ("1 minute ago",
  "5 minutes ago", "just now", "in 2 hours"). Removed `abs()` — future timestamps
  beyond ±60 s return "in N unit(s)"; small skew (≤60 s) returns "just now".
  `SidebarFooter.kt` updated to remove the redundant `" ago"` suffix.
- **Validation:** 29 new tests added to `RelativeTimeTest`; shared-js: 161 passed,
  0 failed. `./gradlew :shared:allTests`.

---

### BUG-18: Android login screen flashes briefly on every app launch

- **Status:** FIXED
- **Module:** `app/` + `shared/`
- **Files:** `app/src/main/java/eu/monniot/feed/MainActivity.kt` (initial navigation
  destination); `shared/.../SessionManager.kt` (no persisted `isLoggedIn` on Android).
- **Symptom:** Even with a valid session cookie and cached articles, the login screen
  appears for a moment on every cold start before the article list loads. Visually
  jarring.
- **Root cause:** Android's `SessionManager` is constructed without `Settings` backing
  (see BUG-7), so `isLoggedIn` starts `false` on every process start. Navigation
  defaults to `LoginScreen` until `probeSession` resolves. Fixing BUG-7 (persisting
  session state) should eliminate the flash as a side-effect.
- **Fix direction:** Fix BUG-7 first — persisting `isLoggedIn` means the correct screen
  is known immediately. If a flash persists after BUG-7, hold on a loading/splash state
  until initial auth state resolves rather than defaulting to login.
- **Validation:** Robolectric test: `MainActivity` with a pre-populated `SessionManager`
  navigates directly to `FeedScreen` on launch, not `LoginScreen`. Pairs naturally with
  BUG-7's session-persistence tests. `./gradlew :app:testDebugUnitTest`.

---

### BUG-19: Android Settings → Import OPML → Choose does nothing

- **Status:** FIXED
- **Module:** `app/`
- **Files:** `app/src/main/java/eu/monniot/feed/ui/settings/SettingsScreen.kt`
  (Import OPML row button handler).
- **Symptom:** Tapping the file chooser in Settings → Import OPML opens no file
  picker. Nothing happens.
- **Root cause:** `onClick = { /* OPML import — future */ }` — no launcher registered,
  no `launch()` called.
- **Fix:** Registered `rememberLauncherForActivityResult(GetContent())` in `SettingsScreen`.
  On URI result, reads the file via `ContentResolver`, calls `viewModel.importOpml(text)`.
  Added `onChooseOpml` callback to the stateless `SettingsScreenContent` composable and
  exposed `opmlImportStatus` hint on the row. Delegated `importOpml`/`opmlImportStatus`/
  `clearOpmlImportStatus` from `FeedViewModel` to the shared `FeedViewModel`.
- **Validation:** 3 new Robolectric tests in `SettingsScreenTest`: click triggers callback,
  status hint displayed, default hint shown when null. `./gradlew :app:testDebugUnitTest`.

---

### BUG-20: Android article list briefly flashes "no articles" on every app launch

- **Status:** FIXED
- **Module:** `app/` + `shared/`
- **Files:** `app/src/main/java/eu/monniot/feed/ui/feed/FeedScreen.kt` (empty-state
  branch rendered when article list is empty); `shared/.../FeedViewModel.kt`
  (initial `articles` state is `emptyList()`).
- **Symptom:** On cold start, after navigating past login, the article list screen
  briefly shows the "no articles" empty state before the cached articles appear.
  Visually jarring, especially since the articles are already in the local Room DB.
- **Root cause:** `FeedViewModel.articles` starts as `emptyList()`, so the UI
  renders the empty-state screen immediately. The Room query hasn't returned yet, even
  though articles are available locally. "Not loaded yet" is indistinguishable from
  "loaded and empty" — the same structural problem as BUG-13 (now fixed for feeds).
- **Fix:** Changed `FeedViewModel.articleItems` from `StateFlow<List<ArticleItem>>`
  to `StateFlow<List<ArticleItem>?>` with `null` initial value ("not loaded yet")
  instead of `emptyList()`. Updated `FeedScreenContent` to accept an `articlesLoaded`
  flag and suppress the empty-state pane while articles are still loading. Updated all
  web consumers to handle nullable `articleItems` with safe calls.
- **Validation:** 3 new shared KMP tests in `FeedViewModelArticlesLoadedTest`
  (`./gradlew :shared:allTests`; 187 passed). 2 new Robolectric tests in
  `FeedScreenTest` (`./gradlew :app:testDebugUnitTest`; 240 non-integration passed).

---

### BUG-21: Code blocks not rendering nicely in reader ("Mixed-Reality Tour Guide" article)

- **Status:** FIXED
- **Module:** `web/` + `app/`
- **Files:** `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/feed/HtmlSanitizer.kt`,
  `web/src/jsMain/resources/css/tokens.css`,
  `app/src/main/java/eu/monniot/feed/ui/reader/ReaderScreen.kt`.
- **Symptom:** The article "Building a Mixed-Reality Tour Guide with Android XR, the Geospatial API, and Gemini"
  (and potentially others with embedded code blocks) displays code blocks with poor formatting in the web reader.
  Android reader also affected — code rendered as plain inline text.
- **Root cause (dual):**
  1. **Web HTML sanitizer** (`HtmlSanitizer.kt`): `ALLOWED_TAGS` did not include `pre`, `code`, `samp`, or `kbd`.
     These tags were stripped by `stripUnknownTags`, so code block structure was lost (text content preserved as inline).
  2. **Web CSS** (`tokens.css`): No CSS rules existed for `pre` or `code` elements — even if the tags survived, they
     would render without monospace font, whitespace preservation, or visual distinction.
  3. **Android HTML converter** (`ReaderScreen.kt`): `htmlToAnnotatedString` had no `when` branch for `pre`, `code`,
     `samp`, or `kbd` — they fell through to the generic `else` branch, losing monospace styling.
- **Fix:**
  1. Added `pre`, `code`, `samp`, `kbd` to `ALLOWED_TAGS` in `HtmlSanitizer.kt`.
  2. Added `--feed-font-mono` CSS custom property and code block CSS rules scoped to `[data-reader-body]` in `tokens.css`:
     monospace font, `white-space: pre`, `overflow-x: auto`, background/border/padding for `<pre>`, inline pill styling
     for `<code>` not inside `<pre>`, subtle raised look for `<kbd>`.
  3. Added `pre`, `code`/`samp`/`kbd` handling in `htmlToAnnotatedString`: `pre` blocks preserve whitespace and apply
     monospace 14sp style; inline `code`/`samp`/`kbd` tags apply monospace 14sp style.
- **Validation:** 5 new web sanitizer tests (`preTagIsPreserved`, `codeTagIsPreserved`, `preCodeBlockIsPreservedIntact`,
  `sampAndKbdTagsArePreserved`, `inlineCodeInsideParagraphIsPreserved`) in `ReaderPaneSanitizerTest.kt`.
  3 new Android converter tests (`htmlConverterPreservesPreCodeBlock`, `htmlConverterPreservesInlineCode`,
  `htmlConverterPreservesKbdTag`) in `ReaderScreenTest.kt`. CSS styling is manual-verification only.
  `./gradlew :web:jsTest` — 354 passed, 0 failed. `:app:testDebugUnitTest` — ReaderScreenTest 14 passed, 0 failed.

---

### BUG-22: Article count mismatch between subscriptions feed cell and article list

- **Status:** FIXED
- **Module:** `shared/` + `app/` + `web/`
- **Symptom:** The subscriptions screen shows a feed with 23 new articles, but when tapping into that
  feed's article list, only 2 articles appear. The displayed count and actual retrievable articles disagree.
- **Root cause:** Both clients (Android and web) fetched a global top-50 article list via
  `GET /v1/articles` (no feed filter), then filtered client-side by `feedId`. When a specific feed
  had more unread articles than appeared in the global page, the article list showed fewer items
  than the subscriptions badge counted. The server already had `GET /v1/feeds/{feedId}/articles`
  but the clients never used it.
- **Fix:** Added `getFeedArticles(feedId)` to `FeedApi`, `refreshForFeed(feedId)` to the
  `FeedRepository` interface (implemented in both Android and Web repos), and wired
  `FeedViewModel.selectFeed()` to call `refreshForFeed` so selecting a feed loads that feed's
  articles from the server instead of filtering a stale global list.

---

### BUG-23: Android shows repetitive "couldn't be parsed" error messages

- **Status:** FIXED
- **Module:** `app/`
- **Symptom:** The Android app displays many transient error messages (snackbars or toasts) saying "a feed couldn't be parsed" or similar. With multiple feeds in error state, the user sees a repeated barrage of these notifications, which is distracting and does not provide actionable context.
- **Root cause:** The app surfaced parse errors (and other feed status errors) via snackbars or inline notifications, rather than deferring to the persistent sidebar/feed-list status indicator. Each sync cycle that encountered a parse-error feed triggered a new notification, even if the error was pre-existing and hadn't changed.
- **Fix:** The per-feed parse-error snackbar was removed in ticket #86 (PR #62). The FeedScreen's snackbar now only fires for infrastructure errors (offline, rate-limit, server-unreachable). Feed-level errors (parse_error, dead, http_4xx, etc.) are shown exclusively via persistent badges and accordions on the Feeds/Subscriptions tab. Critical errors (session expiration) still surface via modal dialogs. Auto-poll (`pollReadOnce`) was already intentionally quiet — it does not flip `uiState` on background failures.
- **Validation:** `FeedScreenNoErrorSurfacesTest` (7 tests): `noParseErrorSnackbar_withArticles`, `noParseErrorSnackbar_emptyList`, `noSnackbar_afterSyncWithParseErrorFeeds`, `noSnackbar_duringRefreshWithParseErrorFeeds`, `subscriptions_showsErrorBadgeForParseErrorFeed`, `subscriptions_showsSummaryForMultipleBrokenFeeds_noSnackbar`. `./gradlew :app:testDebugUnitTest`.

---

### BUG-24: Server URL control should move to login page; unavailable when logged in

- **Status:** FIXED
- **Module:** `app/` + `web/`
- **Files:** `app/src/main/java/eu/monniot/feed/ui/login/LoginScreen.kt` (server URL section);
  `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/LoginScreen.kt` (server URL section).
- **Symptom:** The server URL control appeared in Settings on both platforms, where it was only meaningful when the user was not connected to a server.
- **Root cause:** The server URL input was placed in the general settings panel rather than colocated with authentication.
- **Fix:** Moved the server URL input to the login screen on both platforms as a collapsible section. Removed the standalone `ServerConfigScreen` route on Android and the "Server URL" row from Settings. The URL is pre-filled with the current value and editable before login. On Android, Logout in Settings already navigates to the login screen where the URL can be changed.
- **Validation:** Android Robolectric tests: `serverUrlToggleExistsOnLoginScreen`, `expandingServerUrlToggleRevealsUrlInput`, `serverUrlInputShowsCurrentUrl`, `applyButtonFiresServerUrlChangeCallback`, `serverUrlErrorIsDisplayedWhenProvided`, `serverUrlRowIsAbsentFromSettings`. Web Karma tests: `LoginServerUrlTest` (4 tests). `./gradlew :app:testDebugUnitTest` and `./gradlew :web:jsTest`.

---

### BUG-25: Android renders no serif font — serif/sans split absent (P2)

_Below: code-side findings from the 2026-06-21 story-board accuracy audit
([spec/plans/storyboard-accuracy-audit-2026-06-21.md](spec/plans/storyboard-accuracy-audit-2026-06-21.md)).
The spec-document follow-ups from that audit stay in the plan file._

- **Status:** FIXED
- **Module:** `app/`
- **Files:** `app/src/main/java/eu/monniot/feed/ui/theme/Type.kt` (`SourceSerif4Fonts`,
  `IbmPlexSansFonts`, `SourceSerif4`, `IbmPlexSans`), `app/src/main/res/font/` (bundled
  TTFs).
- **Symptom:** Every piece of Android text rendered in the system sans-serif fallback —
  login H1, list/screen headers, article-row titles, reader H1 and body, subscription
  avatar letters. The serif/sans (content vs. chrome) distinction that VISUAL_SPEC calls
  "the central typographic move" was entirely absent. Confirmed in
  `build/.shots/android/{login,unread,reader,feeds}.png` (all sans).
- **Root cause:** Source Serif 4 and IBM Plex Sans were loaded via **downloadable Google
  Fonts** (`GoogleFont.Provider` against `com.google.android.gms`). When Play-Services
  font delivery is unavailable / not-yet-fetched, the family resolves to the platform
  default sans. VISUAL_SPEC §Typography explicitly requires **bundling** the fonts rather
  than relying on Google.
- **Fix:** Bundled Source Serif 4 (400/500/600 + italic) and IBM Plex Sans (400/500/600)
  as seven `res/font` TTF resources, removed the `androidx.compose.ui.text.google.fonts`
  dependency and `font_certs.xml`, and pointed `SourceSerif4`/`IbmPlexSans` at the bundled
  `R.font.*` resources via a public `List<Font>` (`SourceSerif4Fonts`/`IbmPlexSansFonts`)
  so tests can inspect the font set without relying on `FontFamily` internals.
- **Validation:** Robolectric tests in `FeedThemeTest.kt` assert every entry in
  `SourceSerif4Fonts`/`IbmPlexSansFonts` is a `ResourceFont` with the expected weights,
  styles, and `R.font.*` resource IDs, and that `FeedTypographyDefaults.articleH1.fontFamily`
  resolves to the bundled family. `./gradlew :app:testDebugUnitTest`.

---

### BUG-26: Android Server-URL editor uses Material components + full-pill button (P3)

- **Status:** FIXED
- **Module:** `app/`
- **Files:** `app/src/main/java/eu/monniot/feed/MainActivity.kt` (`ServerConfigScreen`).
- **Symptom:** The Server-URL editor used a Material outlined `TextField` and a
  fully-rounded (999px) pill **Save** button. VISUAL_SPEC's no-Material rule (§Palette)
  forbids Material components, and §Radii (L169) reserves the full pill for the tab-bar
  glyph only — everything else is 4px.
- **Root cause:** Screen built with stock Material3 components instead of the Paper
  primitives used elsewhere.
- **Fix:** Rebuilt with Paper primitives: `BasicTextField` with `panel` background, 1px
  `border`, 4px radius, and `ink`/`ink3` text colors; primary button with `ink` background,
  `onAccent` text, 4px radius (matching LoginScreen). Replaced Material `Scaffold`/
  `TopAppBar` with a plain Paper-styled header row. All color references now use
  `LocalFeedColors` instead of `MaterialTheme.colorScheme`.
- **Validation:** Two new Robolectric tests (`inputFieldUsesPaperBasicTextField`,
  `placeholderShownWhenInputIsEmpty`) plus 5 pre-existing BUG-16 tests all pass.
  `./gradlew :app:testDebugUnitTest`.

---

### BUG-27: Copy & visual-label drift across Android + web (P3)

- **Status:** FIXED
- **Module:** `app/` + `web/`
- **Files:** `app/.../ui/settings/SettingsScreen.kt` (row labels, subtitle, Logout colour);
  `app/.../ui/feed/FeedScreen.kt` + list header ("All Articles" title/tab; Unread
  subtitle); `app/.../ui/login/LoginScreen.kt` (subtitle copy, "SHOW" casing);
  `app/.../ui/subs/SubscriptionsScreen.kt` (search placeholder);
  `web/.../ui/subs/SubscriptionsScreen.kt:357,379` (placeholder + count).
- **Symptom:** A cluster of small copy/label/colour divergences from the still-valid
  VISUAL_SPEC contract (behaviour unaffected):
  - Android Settings labels "Font size" / "Density" / "About Feed" vs spec
    "Reader font size" / "Article-list density" / "About"; subtitle "Personal · this
    device" vs "Signed in as {username}".
  - Android "All Articles" (tab + header) vs spec "All".
  - Android Unread subtitle uses the All-format "N unread · N total" instead of "N articles".
  - Android login subtitle uses the web two-sentence copy vs the one-sentence Android copy.
  - Android Logout label not tinted `accent` (destructive treatment missing).
  - Android "SHOW" all-caps vs "Show".
  - Android Feeds search placeholder "Search subscriptions…" vs spec "Search or paste a
    URL…"; web placeholder "Search subscriptions or paste a URL…" vs "Search
    subscriptions…" — the two placeholders are effectively swapped/merged.
  - Web subscriptions count "N feeds" vs spec "N of M".
- **Root cause:** Incremental copy edits never reconciled against VISUAL_SPEC §Copy /
  the per-screen tables.
- **Fix direction:** One alignment pass. For each line, match the spec string. If a
  shipped string is genuinely preferred over the spec, leave it and record it in the
  audit plan's spec-side list instead (so the doc moves, not the code) — but pick one
  source of truth per line.
- **Validation:** Per-platform UI tests asserting the corrected strings (Robolectric for
  app, Karma for web). `./gradlew :app:testDebugUnitTest :web:jsTest`.

---

### BUG-28: Web sidebar feeds not nested under their folder headers (P3)

- **Status:** FIXED
- **Module:** `web/`
- **Files:** `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/feed/Sidebar.kt:275-297`
  (`updateFeedList`).
- **Symptom:** When the server returns categories, the sidebar renders **all category
  headers in one block and then all feeds flat below**, instead of grouping each folder's
  feeds under its own header (VISUAL_SPEC §Web·Sidebar L321: "Per folder: header … Per
  feed row…"). Not visible in current shots — the seed feeds are uncategorised, so no
  headers render.
- **Root cause:** `updateFeedList` loops `categories` (emitting headers) and then loops
  the full `feeds` list separately; feeds are never partitioned by their category id.
- **Fix direction:** Group feeds by category id and render header → that folder's feeds →
  next header. Decide placement of uncategorised feeds (no header / "UNKNOWN" / top).
- **Validation:** Re-shoot the sidebar with categorised feeds to confirm the defect
  visually first. Web Karma test asserting feeds render under their matching category
  header. `./gradlew :web:jsTest`.

---

### BUG-29: Web UI shows server URL chooser (regression from BUG-24; CORS blocks it)

- **Status:** FIXED
- **Module:** `web/`
- **Files:** `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/LoginScreen.kt` (server URL section)
- **Symptom:** The web login screen displays a server URL input/chooser, which cannot work due to CORS restrictions. The web client must use the DNS origin it is served from and cannot be configured to connect to a different server at runtime.
- **Root cause:** During BUG-24 implementation (moving server URL control from Settings to login page), the web UI was incorrectly given the same server chooser as the Android client. Android needs this (standalone app); web cannot use it (browser same-origin policy).
- **Fix:** Removed the entire server URL chooser UI (toggle, input, apply button, error display) and its wiring code from the web login screen. The web client already derives its server URL from `window.location.origin` in `Main.kt`. The Android login screen is unchanged.
- **Validation:** 7 new web Karma tests in `LoginServerUrlIntegrationTest` confirm no server URL elements render and that the login form (username, password, sign-in button) still renders correctly. Deleted the obsolete `LoginServerUrlTest` (4 tests) that exercised the now-removed toggle. `./gradlew :web:jsTest` passes with 0 failures.

---

### BUG-30: Android: feeds not fetched automatically after first login

- **Status:** FIXED
- **Module:** `shared/`
- **Files:** `shared/src/commonMain/kotlin/eu/monniot/feed/shared/FeedViewModel.kt` (login flow)
- **Symptom:** On first login to the Android app, the user is taken to the feed list screen but sees no feeds (empty state). No automatic fetch is triggered. The user must manually pull-to-refresh to load feeds. Creates the impression the app is broken.
- **Root cause:** `FeedViewModel.login()` called `restartPoll()` after a successful login, but `restartPoll()` starts a delayed loop (`delay(minutes)` before the first `pollReadOnce()`). Unlike `setActive(true)` (which does an immediate `pollReadOnce()` before starting the loop), `login()` never triggered an immediate article refresh. The `FeedScreen`'s `LaunchedEffect` calls `loadFeeds()` (subscription metadata), but no one called `refresh()` to load the actual articles.
- **Fix:** Added a `refresh()` call in `FeedViewModel.login()` immediately after `restartPoll()`. This triggers an upstream pull followed by a re-read, so articles appear right after login — the same behavior as pull-to-refresh.
- **Validation:** Two new KMP tests in `FeedViewModelLoginRefreshTest`: `loginTriggersImmediateRefresh` (verifies `refreshUpstream` and `refresh` are called after login) and `loginRefreshSetsLastSyncTime` (verifies `lastSyncTime` is set). Both pass on JS browser target.

---

### BUG-31: Android: Feeds header misaligned vertically with other headers

- **Status:** FIXED
- **Module:** `android/`
- **Files:** `app/src/main/java/eu/monniot/feed/ui/shell/MainTabShell.kt` (`TabScreenHeader` invocation
  for the Feeds tab's `actions` slot).
- **Symptom:** The "Feeds" header at the top of the subscriptions pane rendered at a different
  vertical position than the "Unread" / "All" / "Settings" headers elsewhere in the UI, causing
  visual misalignment that was distracting to the user.
- **Root cause:** All four tabs already share one `TabScreenHeader` composable (defined in
  `MainTabShell.kt`), so the header markup itself was identical across tabs. The divergence was in
  how the Feeds tab populated `TabScreenHeader`'s `actions` slot: it passed a plain Material3
  `IconButton` with no size constraint. `IconButton` claims a default 48dp touch target, taller than
  the 30sp title text. Because the header's title `Row` uses `verticalAlignment =
  Alignment.CenterVertically`, the unconstrained 48dp action inflated that Row's height on the Feeds
  tab only — the title text was then centered within the taller Row, shifting it down relative to
  Unread/All/Settings, none of which render an `actions` button.
- **Fix:** Constrained the Feeds header's `+ Add feed` `IconButton` to `Modifier.size(32.dp)`,
  matching the existing convention already used for the per-feed overflow-menu `IconButton` in
  `SubscriptionsScreen.kt`'s `FeedRow`. This keeps the header Row's height — and therefore the
  title's vertical position — identical across all four tabs.
- **Validation:** Added `titleTopPosition_unaffectedByConstrainedActionsButton` and
  `titleTopPosition_shiftsWithUnconstrainedActionsButton` to `TabScreenHeaderTest.kt`. Both render
  two `TabScreenHeader`s in one composition and compare the title's offset from its own header's top
  using `getUnclippedBoundsInRoot()`. The first asserts the offset is identical (within 0.01dp)
  between a header with no actions and one with the 32dp-constrained action button (the shipped
  fix); the second documents the bug by asserting an *unconstrained* `IconButton` does shift the
  title down. `./gradlew :app:testDebugUnitTest` — 335 passed, 0 failed, 2 skipped.
  Review note: these two tests reconstruct the `IconButton` inline against a bare `TabScreenHeader`
  rather than rendering the real Feeds-tab header through `MainTabShell`, so they wouldn't catch a
  future regression where someone drops `.size(32.dp)` directly from `MainTabShell.kt`'s call site.
  `MainTabShell` has no existing test harness (it requires a live `FeedViewModel` + `NavController`),
  so rendering the real call site isn't currently feasible without standing up that infrastructure —
  added a comment in `TabScreenHeaderTest.kt` pointing future editors at the duplicated literal
  instead, per the reviewer's own non-blocking fallback suggestion.

---

### BUG-32: Android reader can't open the original article URL externally (READ-5 gap) (P3)

- **Status:** FIXED
- **Module:** `android/`
- **Files:** `app/src/main/java/eu/monniot/feed/ui/reader/ReaderScreen.kt`
  (`ReaderTopBar` action row; footer URL `Text`); `app/src/test/java/eu/monniot/feed/ui/reader/ReaderScreenTest.kt`.
- **Symptom:** On Android there was **no way to open an article's original page in an
  external browser**. The reader top bar showed only `↩` / `Aa` / `⎙`, and the footer
  URL at the bottom of the reader was a plain, non-clickable `Text` — tapping it did
  nothing. FEATURES.md **READ-5** (Platforms: `both`) requires that tapping `↗ Open` (or
  the URL in the reader footer) opens the article URL in an external browser intent, and
  that "the footer URL itself is a clickable anchor." Web satisfied this
  (`window.open(article.url, …)` + a real `<a>` footer link); Android did not.
- **Root cause:** The Android reader was never given an external-open affordance. There
  was no `↗ Open` button in `ReaderTopBar`, and the footer-URL `Text` had no `clickable`
  modifier / URI-opening wiring.
- **Fix:** Added an `onOpenExternally: (String) -> Unit` callback to `ReaderScreen`,
  defaulting to `LocalUriHandler.current.openUri(...)` (fires an `ACTION_VIEW` intent
  under the hood) so callers can override it for testing without launching a real
  intent. Added a `↗ Open` button to `ReaderTopBar`'s action row (alongside `↩` / `Aa` /
  `⎙`) wired to `onOpenExternally(article.url)`. Made the footer-URL `Text` clickable
  with the same callback and styled it with an underline to read as a link, matching the
  web `<a>` footer anchor. The `⎙` Share stub was left untouched (owned by ticket #90).
  The footer-URL `Text`'s clickable was initially given no surrounding padding, leaving
  a tap target the size of the rendered 11sp glyph bounds; added `.padding(horizontal =
  10.dp, vertical = 6.dp)` after `clickable` (so the padding is inside the click area),
  matching `TopBarButton`'s existing 10/6dp convention.
- **Validation:** New Robolectric tests in `ReaderScreenTest`: `openButtonIsPresent`
  (asserts the `↗ Open` button renders), `tappingOpenButtonFiresOnOpenExternallyWithArticleUrl`
  and `tappingFooterUrlFiresOnOpenExternallyWithArticleUrl` (both inject a fake
  `onOpenExternally` lambda and assert it's invoked with `article.url` on click).
  `./gradlew :app:testDebugUnitTest -PskipServerBuild`: 336 passed, 0 failed, 2 skipped
  (up from a 333/0/2 baseline — 3 new tests, no regressions).

---

### BUG-33: Concurrent `SyncEngine.sync()` runs can corrupt the cursor (no serialization) (P2)

**Date:** 2026-06-28. Findings from a full review of the local-mirror article sync work
(tickets #97–#105, see [spec/plans/local-mirror-sync-95.md](spec/plans/local-mirror-sync-95.md)).
The feature landed and its own test matrix (T1–T15) is largely green; these are follow-ups
the review surfaced. None block the feature shipping; BUG-33/34/35 are the substantive ones.

- **Status:** FIXED
- **Module:** `shared/`
- **Files:** `shared/src/commonMain/kotlin/eu/monniot/feed/shared/sync/SyncEngine.kt:38-67`
  (the `sync()` loop); callers in
  `shared/src/commonMain/kotlin/eu/monniot/feed/shared/FeedViewModel.kt:336` (`refresh()`),
  `:384` (`pollReadOnce()`), `:495` (post-login).
- **Symptom:** Two sync loops can run at once and double-apply pages / persist a stale
  cursor. `SyncEngine.sync()` has **no concurrency guard** — it reads `store.cursor()`,
  loops issuing `api.sync(since=cursor)`, and writes `store.setCursor()` with nothing
  serializing two interleaved invocations.
- **Root cause:** `FeedViewModel.refresh()` guards itself with `_isRefreshing`
  (FeedViewModel.kt:315) before calling `repository.refresh()` → `syncEngine.sync()`, but
  `pollReadOnce()` (the auto-poll loop, fired repeatedly from `:411`) and the post-login
  path (`:495`) call `repository.refresh()` **without** that guard. So a background poll
  tick can overlap a manual pull-to-refresh, running two `sync()` loops against one store.
  The plan's concurrency note (§3.3) only reasons about server-side SQLite write
  serialization, not two client loops sharing a cursor.
- **Fix direction:** Serialize inside `SyncEngine` — wrap the loop body in a
  `kotlinx.coroutines.sync.Mutex` (`mutex.withLock { … }`) so overlapping calls run
  sequentially (the second resumes from the now-advanced persisted cursor). Alternatively
  document that all callers must funnel through a single guarded entry point and route
  `pollReadOnce`/post-login through the `_isRefreshing` gate.
- **Validation:** New `SyncEngineTest` case: launch two `engine.sync()` coroutines against
  one `FakeArticleStore` whose `sync` API suspends on a gate; assert each page is applied
  exactly once and the final persisted cursor is correct. `./gradlew :shared:allTests`.

---

### BUG-34: Unread badge exceeds the visible list above 50 unread (fixed window vs. global count) (P2)

- **Status:** FIXED
- **Module:** `shared/` (affects both Android and web UIs)
- **Files:** `shared/src/commonMain/kotlin/eu/monniot/feed/shared/FeedViewModel.kt:119`
  (`DEFAULT_PAGE_SIZE = 50`), `:133` (`observePage(filter, 0 until DEFAULT_PAGE_SIZE)`);
  `app/src/test/java/eu/monniot/feed/integration/SyncWiringIntegrationTest.kt:85,113,127`
  (queries a wider `0..99` window than the app uses).
- **Symptom:** The plan's "badge == list **by construction**" (§4.4) does not hold in the
  shipping UI once a tab has more than 50 unread articles. The UI observes a single **fixed**
  50-row window (`observePage(filter, 0 until 50)`), but `observeUnreadCount` is a global
  `COUNT(*)`. With 55 unread the badge shows 55 while the list shows 50 — badge ≠ list.
- **Root cause:** §4.0 calls for a `PagingSource`-backed windowed read that can scroll to
  reach all rows; the implementation is a fixed first-page window of 50 with no paging
  growth. The badge legitimately counts a superset the list truncates. The #103 acceptance
  test masks this by observing a wider `0..99` window than production (`0 until 50`) ever
  uses, so it asserts 55 == 55 and passes against a window the app never opens.
- **Fix direction:** Either (a) make the list a true growing/scroll-paged observation
  (Android `PagingSource`/`Paging 3`, web range-query that extends the window on scroll) so
  the list can reach every unread row and badge == list is restored; or (b) accept the
  capped window as the launch design, update §4.0/§4.4 and the interface KDoc to stop
  claiming "by construction" equality, and add a test at the **production** window size
  (`0 until 50`) asserting the intended relationship (badge ≥ list, `list == min(unread, 50)`).
  Related: per-feed `observePageByFeed` returns all read-states while `observeUnreadCountByFeed`
  counts unread — pin that intended split with a test that seeds a *read* article in the feed.
- **Validation:** Shared test at the real window size asserting the chosen contract; if (a),
  an integration test seeding >50 unread and scrolling to confirm the list reaches all rows.
  `./gradlew :shared:allTests :app:testDebugUnitTest`.

---

### BUG-35: `markRead` / `deleteByFeedId` store methods are unvalidated on both real backends (P2)

- **Status:** FIXED
- **Module:** `app/` + `web/`
- **Files:** `app/src/main/java/eu/monniot/feed/store/ArticleStoreDao.kt:26-30`
  (`markRead`, `deleteByFeedId`) — no case in `RoomArticleStoreTest.kt`;
  `web/src/jsMain/kotlin/eu/monniot/feed/web/data/IndexedDbArticleStore.kt:162-195`
  (`markRead` does `awaitRequest(store.get(id))` then a second `store.put` on the same
  transaction; `deleteByFeedId` cursor-deletes per row) — no case in
  `IndexedDbArticleStoreTest.kt`.
- **Symptom:** The two store methods that drive the **optimistic local read-toggle**
  (`SharedFeedRepository.markAsRead/markAsUnread` → `store.markRead`) and the **local
  feed-delete cascade** (`deleteFeed` → `store.deleteByFeedId`) — the paths that make the
  badge update instantly — have no direct test against either real backend. Per CLAUDE.md's
  testing requirement they are currently unvalidated DB code.
- **Root cause:** Coverage gap. Extra risk on web: IndexedDB auto-commits a transaction when
  it has no pending requests and control returns to the event loop, so `markRead`'s
  suspend-then-write (`get`, await, `put`) is exactly the pattern that can hit a closed
  transaction (`TransactionInactiveError`) if the coroutine resume isn't synchronous —
  untested. The "article not found" branch (IndexedDbArticleStore.kt:166-169) also silently
  no-ops after the server `PUT` already happened (relies on next sync to self-heal — fine by
  §4.3 LWW, but undocumented/untested).
- **Fix direction:** Add `markRead` / `deleteByFeedId` tests to both backend suites:
  `RoomArticleStoreTest` (`markRead_togglesReadStateAndBadge`, `deleteByFeedId_removesOnlyThatFeed`)
  and `IndexedDbArticleStoreTest` (same two). If the web `markRead` transaction hazard
  materializes, read in a `readonly` tx (or before opening the write tx), then `put` in a
  fresh tx that issues no request before any await. While here, add a >900-id `deleteByIds`
  case to pin the Room 900-chunk boundary (RoomArticleStore.kt chunking).
- **Validation:** `./gradlew :app:testDebugUnitTest` and `./gradlew :web:jsTest` — the new
  cases pass; the web case proves no `TransactionInactiveError` on the get-then-put path.
- **Resolution:** Added 3 new tests to `RoomArticleStoreTest` and 4 new tests to
  `IndexedDbArticleStoreTest`. The web `markRead` transaction hazard did not materialize —
  `awaitRequest`'s `cont.resume()` in the `onsuccess` handler dispatches the continuation
  inline, so the `store.put` fires in the same event-loop tick before auto-commit can occur.

---

### BUG-36: Android article-list `ORDER BY` defeats the `(published, seq)` index (P3)

- **Status:** FIXED
- **Module:** `app/`
- **Files:** `app/src/main/java/eu/monniot/feed/store/ArticleStoreDao.kt:42-75`
  (`observePageAll` / `observePageUnread` / `observePageByFeed`).
- **Symptom:** Each emission does a full scan + temp B-tree sort instead of an index walk.
  The `ORDER BY CASE WHEN published IS NULL THEN 1 ELSE 0 END, published DESC, seq DESC`
  leads with a **computed expression**, so SQLite cannot use `index_sync_articles_published_seq`
  (added in commit fa36355) to satisfy the sort — the index is effectively dead for the
  All/UnreadOnly ordering paths. At the design's stated ~20k-row scale this is a real
  per-emission cost, and emissions fire on every sync write.
- **Root cause:** NULLs-last is expressed with a `CASE` leading column rather than a stored
  sort key or index that matches the order.
- **Fix direction:** Make the order index-satisfiable — e.g. store `COALESCE(published, 0)`
  as a materialized sort column indexed with `seq`, or accept NULLs-first from the index and
  fix ordering in the mapper, or an expression index matching the `CASE`. Keep the
  `published DESC, seq DESC` user-visible order (E10).
- **Validation:** A query-plan test asserting `EXPLAIN QUERY PLAN` for `observePageAll` uses
  `index_sync_articles_published_seq` (no `USE TEMP B-TREE`). `./gradlew :app:testDebugUnitTest`.

---

### BUG-37: Article id width is inconsistent across the sync contract (`Int` vs `Long`) (P3)

- **Status:** OPEN
- **Module:** `shared/` + clients
- **Files:** `shared/src/commonMain/kotlin/eu/monniot/feed/shared/api/Models.kt:95-96`
  (`Article.id: Int`, `feed_id: Int`); `shared/.../sync/ArticleStore.kt:37,61`
  (`markRead(id: Int)` / `deleteByFeedId(feedId: Int)` vs `deleteByIds(List<Long>)`,
  `setCursor(Long)`); server `server/src/api/types.rs:473-474` serializes `id`/`feed_id` as `i64`.
- **Symptom:** `deleted_ids` was widened to `List<Long>` (commit bd65cf8) to match the
  server's `Vec<i64>`, but the article rows those tombstones reference still decode `id` into
  Kotlin `Int`. So tombstone ids are `Long` while article ids are `Int`, forcing `id.toInt()`
  bridging throughout, and an article rowid > `Int.MAX_VALUE` would throw at JSON decode.
- **Root cause:** Pre-existing `Article.id: Int` narrowing inherited by the sync work; the
  `deleted_ids` widening only half-completed the migration to a single id width.
- **Fix direction:** Widen `Article.id`/`feed_id` to `Long` and align the `ArticleStore`
  surface (`markRead`/`deleteByFeedId`) to `Long`, removing the `toInt()` bridges and the
  Room/IndexedDB key conversions. Larger change (touches both store backends' keys); scope as
  one follow-up. At ~20k live rowids it does not bite today.
- **Validation:** A `SyncResponseTest` decoding an article with `"id": 3000000000` succeeds;
  store round-trip tests with a >2^31 id. `./gradlew :shared:allTests` + both client suites.

---

### BUG-38: `GET /v1/sync` is undocumented and removed endpoints remain in the API docs (DOC)

- **Status:** FIXED
- **Module:** `server/` (docs)
- **Files:** `spec/API_DOCUMENTATION.md:565` (`GET /feeds/{feed_id}/articles`), `:612`
  (`GET /articles`), `:712` (`GET /articles/unread-count`) — all three removed routes still
  fully documented; no `/v1/sync` section exists anywhere.
- **Symptom:** The canonical REST reference (named in CLAUDE.md) is stale after the §3.5
  surface change: three deleted endpoints are still documented, and the new `GET /v1/sync`
  (its `since`/`limit` params, the Delta vs `{ "full_resync": true }` response shapes, the
  `has_more`/backfill loop, the 500 default / 2000 clamp) is entirely absent.
- **Root cause:** Docs not updated alongside #98.
- **Fix direction:** Remove the three `####` sections for the deleted routes; add a
  `#### GET /sync` section documenting both response variants, the pagination contract, and
  the `since=0` backfill loop.
- **Validation:** Doc-only (CLAUDE.md exception). Cross-check the rendered section against the
  actual handler in `server/src/api/handlers.rs`.

---

### BUG-39: T13 write-amplification "benchmark" is a local wall-clock smoke test, not a CI measure (P3)

- **Status:** FIXED
- **Module:** `server/`
- **Files:** `server/src/db_tests.rs` (`test_sync_bulk_insert_smoke`: 1000 inserts,
  `assert!(elapsed.as_secs() < 30)`).
- **Symptom:** §3.2 / T13 ask for an insert-path **write-amplification** measurement run on
  CI, not locally (the seq trigger turns each insert into insert + counter-bump + write-back
  `UPDATE`). The present test is a 30-second wall-clock bound on a shared local box: it
  neither measures amplification (writes/insert) nor runs as a tracked CI metric — it only
  catches a catastrophic O(n²) regression. This conflicts with the project's "measure perf on
  CI, not local" rule.
- **Root cause:** Stand-in test labeled as satisfying T13.
- **Fix direction:** Either rename to `*_smoke` and downgrade the T13 claim, or add a CI job
  recording insert throughput / writes-per-insert as a tracked number.
- **Validation:** The renamed/added test runs in CI; if a tracked metric, it records a baseline.

---

### BUG-40: `SyncArticle` duplicates `Article` — a future column silently drops from `/v1/sync` (P3)

- **Status:** FIXED
- **Module:** `server/`
- **Files:** `server/src/api/types.rs` (`SyncArticle` struct + `From<Article>`, ~50 lines);
  `server/src/db.rs` (`Article.seq` is `#[serde(skip_serializing)]`).
- **Symptom:** A parallel ~12-field `SyncArticle` exists solely to re-expose `seq` (which
  `Article` hides from serialization). Every future article column must be added in both
  places or it silently disappears from the `/v1/sync` payload — a dead-code-prone trap.
- **Root cause:** `seq` was hidden on `Article` (so other responses don't leak it) and a
  whole duplicate type was introduced to re-add it for sync.
- **Fix:** Removed `#[serde(skip_serializing)]` from `Article.seq`. The search endpoint
  (`SearchResult`) also serializes `Article` via `#[serde(flatten)]`, so `seq` now appears
  in search results too — acceptable for a single-user app. Deleted `SyncArticle` struct
  and its `From<Article>` impl. `SyncResponse::Delta` now uses `Article` directly. Future
  columns only need to be added to `Article`.
- **Validation:** Existing `test_sync_response_includes_seq` still asserts `seq` present;
  `test_search_result_includes_seq` pins that `seq` appears in search results. All server
  tests pass.

---

### BUG-41: Android `SyncWiringIntegrationTest` never exercises the tombstone (`deleted_ids`) path (P3)

- **Status:** FIXED
- **Module:** `app/`
- **Files:** `app/src/test/java/eu/monniot/feed/integration/SyncWiringIntegrationTest.kt:134-162`.
- **Symptom:** The #103 acceptance "a server-side delete disappears locally after a sync" is
  meant to validate the **tombstone apply path** (`deleteByIds` from a `/v1/sync` response).
  As written the test deletes a whole **feed**, which is applied locally by
  `SharedFeedRepository.deleteFeed` → `store.deleteByFeedId` *before* the follow-up
  `refresh()` — so the rows are already gone and the test would pass even if tombstone
  handling via the sync response were completely broken.
- **Root cause:** The chosen delete (feed cascade, locally driven) bypasses the
  `deleted_ids`-through-`SyncEngine` path the test intends to cover. (The path is covered in
  shared `SyncEngineTest`, but not end-to-end against the real server here.)
- **Fix:** Rewrote the test to call `feedApi.deleteFeed()` (server-only delete) instead of
  `repository.deleteFeed()` (which also clears local data). The test now verifies articles
  still exist locally after the server delete, then confirms they disappear after
  `repository.refresh()` — exercising the full tombstone chain: server cascade delete →
  `articles_seq_ad` trigger → `deleted_articles` table → `/v1/sync` `deleted_ids` →
  `SyncEngine` → `store.deleteByIds`.
- **Validation:** `./gradlew :app:testDebugUnitTest` with the amended integration test green.

---

### BUG-42: Web IndexedDB store lacks quota / version-change handling; abort errors lose detail (P3)

- **Status:** FIXED
- **Module:** `web/`
- **Files:** `web/src/jsMain/kotlin/eu/monniot/feed/web/data/IndexedDbArticleStore.kt:112-120`
  (upsert), `:412-444` (`withTransaction`), `openDatabase` (~`:68-96`).
- **Symptom:** A 20k-row `since=0` backfill that hits the browser storage quota surfaces as a
  generic `RuntimeException("Transaction aborted")` with no detail and no recovery. The
  `withTransaction` `onerror`/`onabort` path drops the underlying `tx.error` (unlike
  `awaitRequest`/cursor paths which interpolate `req.error`), and the `IDBDatabase` has no
  `onversionchange`/`onclose` handler, so a second tab triggering an upgrade blocks silently.
- **Root cause:** Hardening not yet done (acceptable at launch — ~20k small rows is within
  typical quota), but there is no explicit handling or test.
- **Fix direction:** Surface `tx.error` in the `withTransaction` abort/error messages; add an
  `onversionchange` handler that closes the connection; detect `QuotaExceededError` and report
  it distinctly (so a future GC/backoff can react). Track as hardening, not a launch blocker.
- **Resolution:** `withTransaction`'s `onerror` fires while the request's `error` event is
  still bubbling — `tx.error` isn't populated yet at that point, so the fix stashes the
  failing request's `error` (from the event target) as a fallback and lets `onabort` (where
  `tx.error` is reliably set by then) build the final message, e.g.
  `"Transaction aborted: ConstraintError: ..."`. A `QuotaExceededError` on that same path is
  now wrapped in a dedicated `IndexedDbQuotaExceededException` so callers can branch on it
  distinctly from other failures. The abort classification is extracted into an internal
  `abortExceptionFor(error)` helper so it can be unit-tested directly. `open()` attaches
  `onversionchange` on the opened `IDBDatabase` (closes the connection so a second tab's
  upgrade isn't blocked); because a self-initiated `close()` gives no signal — the spec fires
  the `close` event only on *abnormal* closure — the handler also `console.warn`s and sets an
  internal `versionChangeClosed` flag, and `withTransaction` checks that flag up front to fail
  fast with a diagnosable "reload the page" `IllegalStateException` instead of an opaque
  `InvalidStateError` on the dead connection. `onclose` still logs via `console.warn` for
  genuine abnormal closure. Added `error` to the `IDBTransaction` external declaration and
  `onversionchange`/`onclose` to `IDBDatabase` in `IndexedDb.kt`.
- **Validation:** `./gradlew :web:jsTest` — 546 passed, 0 failed, 0 skipped. New tests in
  `IndexedDbArticleStoreTest.kt`: `withTransactionAbort_surfacesUnderlyingErrorDetail` (forces
  a `ConstraintError` abort via a duplicate-key `add()` and asserts the message carries the
  error detail); `withTransactionAbort_constraintErrorIsNotReportedAsQuotaExceeded`;
  `abortExceptionFor_quotaErrorMapsToQuotaException` / `_otherErrorMapsToGenericException` /
  `_nullErrorMapsToGenericException` (drive the extracted classifier directly with fake
  DOMExceptions — the positive quota-branch pin real quota exhaustion can't provide); and
  `versionChange_closesConnectionAndFlagsStore`, which drives the version-change path from
  Karma with no second tab needed — opening a second same-page connection at `version + 1`
  fires `versionchange` on the first connection, and the test asserts the store flags itself
  closed and the next operation throws the diagnosable "reload" error.

---

### BUG-43: Web "All articles" counter shows active filter count instead of total

- **Status:** FIXED
- **Module:** `web/` (fix threaded through `shared/` and `app/` for interface consistency)
- **Files:**
  - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/sync/ArticleStore.kt` — new `observeTotalCount()` on the `ArticleStore` contract.
  - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/FeedRepository.kt` — new `observeTotalCount()` on the `FeedRepository` contract.
  - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/SharedFeedRepository.kt` — delegates to `store.observeTotalCount()`.
  - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/FeedViewModel.kt` — new `globalUnreadCount`/`globalTotalCount` `StateFlow`s, both filter-independent (queried with `ArticleFilter.All` / unfiltered, never `_currentFilter`).
  - `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/feed/Sidebar.kt` — `updateSidebarNav` now reads `globalUnreadCount`/`globalTotalCount` instead of the scoped `unreadCount`/`articleItems.size`; subscriptions updated to collect the new flows.
  - `app/src/main/java/eu/monniot/feed/store/RoomArticleStore.kt` + `ArticleStoreDao.kt` — `observeTotalCount()` via `SELECT COUNT(*) FROM sync_articles`.
  - `web/src/jsMain/kotlin/eu/monniot/feed/web/data/IndexedDbArticleStore.kt` — `observeTotalCount()` via IndexedDB's native `store.count()`.
  - Test doubles updated to implement the new interface method: `shared/src/commonTest/kotlin/eu/monniot/feed/shared/test/Fakes.kt`, `SharedFeedRepositoryTest.kt`, `FeedViewModelErrorLoggingTest.kt`, `sync/SyncEngineTest.kt`, `web/src/jsTest/kotlin/eu/monniot/feed/web/ui/LoginServerUrlIntegrationTest.kt`.
- **Symptom:** When switching between "All articles" and "Unread" panels on the web, the article counter displayed next to "All articles" displays the active filter's count (e.g., unread count) instead of always displaying the total article count. additional: the unread counter is also changing when selecting a specific feed (where it shows this specific feed all/unread instead of all of them)
- **Root cause:** `Sidebar.kt`'s `updateSidebarNav` computed both sidebar nav counters from state that tracks the active view: `totalCount = articleItems.size` (the windowed, filter-scoped list bound to `FeedViewModel._currentFilter`) and `unreadCount = viewModel.unreadCount.value` (also derived from `_currentFilter` via `observeUnreadCount(filter)`). Both `_currentFilter` and `articleItems` change on every `selectFeed()` call and on every Unread/All-articles switch (`computeFilter()`), so the sidebar's "always-on" nav entries inherited the currently-viewed scope instead of showing stable, all-feeds totals. No global (filter-independent) count existed anywhere in the stack — `ArticleStore`/`FeedRepository` only exposed a windowed `observePage` and a filter-parameterized `observeUnreadCount`.
- **Fix:** Added a new filter-independent count path end to end: `ArticleStore.observeTotalCount()` (unfiltered `COUNT(*)`, implemented via Room `SELECT COUNT(*) FROM sync_articles` on Android and IndexedDB's native `store.count()` on web) → `FeedRepository.observeTotalCount()` → `FeedViewModel.globalTotalCount`. Paired it with `FeedViewModel.globalUnreadCount`, which reuses the existing `repository.observeUnreadCount(ArticleFilter.All)` but — critically — is *not* re-derived from `_currentFilter`, so it stays fixed at the all-feeds unread count regardless of the active view or selected feed. `Sidebar.updateSidebarNav` now reads `globalTotalCount`/`globalUnreadCount` for the "All articles"/"Unread" nav rows instead of the scoped `articleItems`/`unreadCount` (which remain correct as-is for the per-view article-list header in `ArticleList.kt`, which is intentionally scoped).
- **Validation:** New web Karma test `SidebarGlobalCounterTest.allArticlesCounterStaysGlobalAcrossFilterAndFeedSwitches` renders the real sidebar against a `FeedViewModel` backed by a 3-article/2-feed fixture (2 unread, 1 read) and asserts both nav counters stay at "3"/"2" across `selectFeed(null, showAll=false)` → `selectFeed(null, showAll=true)` → `selectFeed(1)` → `selectFeed(2)`. `./gradlew :web:jsTest -PskipServerBuild` — 467 tests green (baseline 466 + 1 new). Also added a `shared`-level regression `FeedViewModelGlobalCountsTest.globalTotalCountStaysStableAcrossFilterAndFeedSwitches` covering the same scenario at the view-model layer; `./gradlew :shared:allTests` — 302 tests green.

---

### BUG-44: Android: Phoronix articles not showing in unread panel despite appearing in web UI

- **Status:** FIXED
- **Module:** `web/` (the Android symptom as filed was a non-issue; investigation surfaced a real web-client bug)
- **Files:** `web/src/jsMain/kotlin/eu/monniot/feed/web/data/IndexedDbArticleStore.kt` (`withTransaction`)
- **Symptom (as filed):** On Android, Phoronix articles appeared absent from the unread panel while the web UI supposedly showed them. **Non-issue:** pulling the Android Room DB via `adb` and diffing against `server/test.db` showed the data matched exactly, and a live screenshot confirmed the article rendered in the Android Unread tab (it was ~26th of 36 items, several screens down). No Android bug.
- **Real bug found:** cross-checking against the web client (treated as "ground truth") revealed the web UI was stale and its sidebar footer was stuck on "Syncing…" permanently, across full page reloads.
- **Root cause:** `IndexedDbArticleStore.withTransaction` registered `tx.oncomplete` **after** running the transaction `block`. An IndexedDB transaction auto-commits as soon as it goes idle and control returns to the event loop — which happens *during* an `await` inside the block. The single-`get` readonly `cursor()` read committed and fired `oncomplete` before the handler was attached, so that coroutine suspended forever. Because `cursor()` is the first step of `SyncEngine.sync()` and the auto-poll grabbed the sync mutex first, the hung read held the mutex and every subsequent sync/refresh blocked on it — `isRefreshing` never cleared. Confirmed at runtime with `TRACE` instrumentation in the browser (`tx[meta/readonly]#2 block done` printed, `#3 oncomplete fired` never did).
- **Fix:** Attach `oncomplete`/`onerror`/`onabort` **before** running `block` (via a `CompletableDeferred` awaited afterward), so the handler is present before any `await` can let the transaction commit.
- **Validation:** New web Karma regression test `IndexedDbArticleStoreTest.withTransactionObservesCompletionWhenTxCommitsMidBlock` — runs on the real dispatcher (not `runTest`'s virtual scheduler, which linearizes dispatches and hides the race) and forces the failing interleaving with a real macrotask gap; verified it times out on the old ordering and passes with the fix. `./gradlew :web:jsTest` (466 tests green). Also confirmed live in the browser: the refresh chain now runs to completion and the footer clears.

---

### BUG-45: Web article-list header "N total" caps at the loaded page window, not the true count

- **Status:** FIXED
- **Module:** `web/` (fix threaded through `shared/` and `app/` for interface consistency, mirroring BUG-43)
- **Files:**
  - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/sync/ArticleStore.kt` — new `observeCount(filter)` on the `ArticleStore` contract (filter-scoped, unlike the unfiltered `observeTotalCount()`).
  - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/FeedRepository.kt` — new `observeCount(filter)` on the `FeedRepository` contract.
  - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/SharedFeedRepository.kt` — delegates to `store.observeCount(filter)`.
  - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/FeedViewModel.kt` — new `totalCount` `StateFlow`, tracking `_currentFilter` like `unreadCount` (scoped to the active view, unlike the filter-independent `globalTotalCount`).
  - `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/feed/ArticleList.kt` — `updateArticleListHeader` now reads `totalCount` instead of `articleItems.value.size`; subscribed to `totalCount` for re-render on change.
  - `app/src/main/java/eu/monniot/feed/store/RoomArticleStore.kt` + `ArticleStoreDao.kt` — `observeCount(filter)` dispatches to `observeTotalCount()`/`observeUnreadCountAll()`/new `observeCountByFeed(feedId)` depending on filter.
  - `web/src/jsMain/kotlin/eu/monniot/feed/web/data/IndexedDbArticleStore.kt` — `observeCount(filter)` dispatches to `queryTotalCount()`/`queryUnreadCount(filter)`/new `queryCountByFeed(feedId)` (native index `count(range)`, no cursor walk).
  - Test doubles updated: `shared/src/commonTest/kotlin/eu/monniot/feed/shared/test/Fakes.kt`, `SharedFeedRepositoryTest.kt`, `FeedViewModelErrorLoggingTest.kt`, `sync/SyncEngineTest.kt` (both fakes), `web/src/jsTest/kotlin/eu/monniot/feed/web/ui/LoginServerUrlIntegrationTest.kt`, `web/src/jsTest/kotlin/eu/monniot/feed/web/ui/feed/SidebarGlobalCounterTest.kt`.
- **Symptom:** The article-list pane's "N unread · N total" subtitle showed a total capped at the loaded page window (`FeedViewModel.DEFAULT_PAGE_SIZE` = 50) instead of every article matching the active view — e.g. a feed with 200 articles and only one page loaded showed "33 unread · 50 total" instead of the true total.
- **Root cause:** `ArticleList.kt`'s `updateArticleListHeader` computed `totalCount = items.size` from `viewModel.articleItems.value`, which BUG-43's own fix explicitly left scoped to the windowed `observePage(filter, 0 until pageCount * DEFAULT_PAGE_SIZE)` (correct for the header's per-view *unread* count via the separate `unreadCount` flow, but never given an equivalent uncapped *total* count). No filter-scoped, window-independent total existed anywhere in the stack — only the unfiltered `observeTotalCount()` (BUG-43, wrong scope for this header) and the windowed `observePage` (wrong cap).
- **Fix:** Added a filter-scoped, uncapped count path parallel to `unreadCount`: `ArticleStore.observeCount(filter)` → `FeedRepository.observeCount(filter)` → `FeedViewModel.totalCount` (tracks `_currentFilter` via `flatMapLatest`, same pattern as `unreadCount`). `ArticleList.updateArticleListHeader` now reads `totalCount` instead of `articleItems.value.size`.
- **Validation:** New `shared` regression `FeedViewModelTotalCountTest` (5 tests) — `totalCount_exceedsWindow_whenMoreThanPageSizeArticlesExist` and `totalCount_perFeed_exceedsWindow_whenFeedHasMoreThanPageSizeArticles` seed 120 articles and assert `totalCount == 120` while `articleItems.size == 50`; `./gradlew :shared:allTests` — 307 tests green (baseline 302 + 5 new). New web Karma tests in `IndexedDbArticleStoreTest` (5 tests, including `observeCountByFeedExceedsObservePageWindow` pinning the same 120-vs-50 relationship against the real IndexedDB path) — `./gradlew :web:jsTest -PskipServerBuild` — 475 tests green (baseline 470 + 5 new). New Android tests in `RoomArticleStoreTest` (4 tests, including the equivalent 120-vs-50 regression against Room) — `./gradlew :app:testDebugUnitTest -PskipServerBuild` — 356 tests green, 2 skipped as expected (baseline 352 + 4 new).

---

### BUG-46: Web article list "Load more" button appears non-functional / undiscoverable

- **Status:** FIXED
- **Module:** `web/`
- **Files:** `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/feed/ArticleList.kt` (added a permanent subscription to `viewModel.hasMore`).
- **Symptom:** User reports it "doesn't seem possible to load more than one page" of articles on the web article list — they cannot browse past the initial ~50-article window.
- **Root cause:** Confirmed as a real regression (possibility (a) of the three considered), not a stale report or a styling/discoverability issue. `FeedViewModel.hasMore` is a `StateFlow` built with `SharingStarted.WhileSubscribed(5000)` — its upstream `combine(articleItems, _pageCount)` only runs while something actively collects it. `ArticleList.kt`'s `updateArticleListRows` read `viewModel.hasMore.value` directly but nothing in `web/` ever called `.collect` on `hasMore` (unlike the Android client's `FeedScreen.kt`, which subscribes via `collectAsStateWithLifecycle()`). With zero subscribers, `.value` stayed pinned at the seeded default `false`, so the "Load more" button never rendered — the `hasMore`/`_pageCount` computation itself (including the reset at `FeedViewModel.kt` ~line 903) was correct all along, as confirmed by the existing `FeedViewModelPaginationTest` suite passing throughout. This exact `WhileSubscribed` hazard was already documented in a shared-module test comment (`FeedViewModelUnreadViewTest.kt:186`) but the lesson wasn't carried over to the web production code.
- **Fix:** Added a `GlobalScope.launch { viewModel.hasMore.collect { updateArticleListRows(viewModel) } }` subscription in `renderArticleList`, mirroring the pattern already used for every other `FeedViewModel` flow in that file. This keeps `hasMore`'s upstream flow alive for the lifetime of the article list and re-renders rows (showing/hiding the button) whenever it changes.
- **Validation:** New web Karma test `ArticleListLoadMoreTest` (2 tests) drives the real `renderArticleList` entrypoint against a fake repository: `loadMoreButtonAppearsAndAppendsArticlesBeyondFirstPage` seeds 65 articles, asserts the button is present and `hasMore` is true after the initial render, clicks the button, and asserts all 65 articles render and the button disappears; `loadMoreButtonAbsentWhenAllArticlesFitOnOnePage` seeds 10 articles and asserts no button renders. Verified the first test fails with the fix reverted (`AssertionError: Load more button must render...`) and passes with it applied — confirming both the repro and the fix. `./gradlew :web:jsTest -PskipServerBuild` — 477 tests green, 0 failed (475 baseline + 2 new). `./gradlew :shared:allTests -PskipServerBuild` — 307 tests green, 0 failed, unchanged (no `shared/` edits were needed).

---

### BUG-47: `renderArticleList`/`renderSidebar`/`renderReaderPane` leak `GlobalScope` collectors on every Feed-screen remount (P3)

- **Status:** FIXED
- **Module:** `web/`
- **Files:** `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/feed/ArticleList.kt`,
  `Sidebar.kt`, `ReaderPane.kt`; `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/feed/FeedScreen.kt`
  (the `feedScreenScope` pattern these mirror).
- **Symptom:** Each of the three sub-components launched its `GlobalScope.launch { ... }`
  collectors (8 in `ArticleList.kt` alone as of BUG-46's fix) once per mount, and none were
  ever cancelled. Every Feed-screen remount leaked another full set, each re-rendering its
  target DOM node on every upstream emission — a slow, unbounded resource leak on repeated
  in-app navigation.
- **Root cause:** `FeedScreen.kt` itself already fixed this exact accumulation class (BUG-11)
  by scoping its own collectors to a `feedScreenScope` that is cancelled at the top of every
  `renderFeedScreen` call, but the fix was never propagated into the three sub-components it
  mounts.
- **Fix:** Each of `ArticleList.kt`, `Sidebar.kt`, and `ReaderPane.kt` now has its own
  module-level mount-scoped `CoroutineScope` (`articleListScope`, `sidebarScope`,
  `readerPaneScope`, mirroring `feedScreenScope`), cancelled and replaced at the top of
  `renderArticleList`/`renderSidebar`/`renderReaderPane`, with collectors launched on it
  instead of `GlobalScope`.
- **Validation:** New Karma tests in
  `web/src/jsTest/kotlin/eu/monniot/feed/web/ui/feed/MountScopeCancellationTest.kt` mount each
  component twice and assert the first mount's scope is cancelled and replaced by a distinct,
  active scope. `./gradlew :web:jsTest` — 0 failures.

---

### BUG-48: `FeedViewModel.loadMore()` silently no-ops if nothing is collecting `hasMore` (P3)

- **Status:** FIXED
- **Module:** `shared/`
- **Files:** `shared/src/commonMain/kotlin/eu/monniot/feed/shared/FeedViewModel.kt:576-579`
  (`loadMore()`), `:189-197` (`hasMore` declaration).
- **Symptom:** `loadMore()` guards with `if (!hasMore.value) return`. `hasMore` is a
  `WhileSubscribed(5000)` `StateFlow`, so its upstream `combine()` only runs while at least
  one collector is active; with none, `.value` stays pinned at the seeded `false` and
  `loadMore()` silently does nothing, no matter how many articles remain. Pre BUG-46-fix, web
  had exactly this: both the button never rendered *and* a direct `loadMore()` call would have
  no-oped. Android is currently safe only because `collectAsStateWithLifecycle` happens to
  keep a collector alive whenever the screen exposing the button is composed.
- **Root cause:** The "someone must be actively collecting `hasMore` for `loadMore()` to work"
  contract is implicit and unenforced by the shared API — it lives in caller discipline, not
  in the type or the function itself.
- **Fix direction:** Either (a) compute the guard from a source that doesn't depend on
  subscriber presence (e.g. read the underlying `articleItems`/`_pageCount` combine result
  directly rather than through the cold-when-unsubscribed `hasMore` StateFlow), or (b) document
  the contract prominently on `loadMore()`'s kdoc and assert/log when it's called with no
  active `hasMore` collector, so a future caller trips a clear signal instead of a silent no-op.
- **Validation:** `./gradlew :shared:allTests` — a test in `FeedViewModelPaginationTest.kt`
  that calls `loadMore()` **without** first collecting `hasMore` and asserts it still advances
  the window (for fix direction a) or asserts a documented/observable failure mode instead of
  silent success (for fix direction b).
- **Resolution:** Used fix direction (a). `loadMore()` (`FeedViewModel.kt`) no longer reads
  `hasMore.value`. It now takes one fresh, one-shot read straight from
  `repository.observePage(filter, 0 until windowSize).first()` — bypassing the
  subscriber-gated `articleItems`/`hasMore` `StateFlow`s entirely — and increments `_pageCount`
  only if that fresh read shows the window is still full (and nothing else changed the filter
  or page count while the read was in flight). This works because the underlying per-platform
  stores (Room's `Flow` on Android, the equivalent on JS) are genuinely cold flows that produce
  a value on first collection regardless of other subscribers, unlike the `WhileSubscribed(5000)`
  `StateFlow`s built on top of them. Added
  `loadMore_advances_window_without_any_active_collector` to `FeedViewModelPaginationTest.kt`,
  which calls `loadMore()` with nothing collecting `hasMore` or `articleItems` and asserts the
  window still expands to all matching articles. `./gradlew :shared:allTests -PskipServerBuild`
  — 396 passed, 0 failed, 0 skipped (baseline 395 + 1 new test).

---

### BUG-49: Web server-unreachable overlay reads `viewModel.serverUrl.value` with no active collector (P3)

- **Status:** FIXED
- **Resolution:** `renderFeedScreen`'s ERR-5 `combine(...)` now folds in `viewModel.serverUrl`
  alongside `serverUnreachable`/`isOffline`, so the overlay's render path holds an active
  collector on `serverUrl` for as long as the screen is mounted, instead of reading `.value`
  once at render time. `bigMidPaneServerUnreachable` is now called with the value delivered by
  `combine`'s `collect` block rather than `viewModel.serverUrl.value`. Verified by
  `ServerUnreachableOverlayUrlTest.overlayReflectsServerUrlChangeWhileAlreadyShowing`
  (`web/src/jsTest/kotlin/eu/monniot/feed/web/ui/feed/ServerUnreachableOverlayUrlTest.kt`), which
  drives `consecutiveFailures` past the ERR-5 threshold, asserts the overlay shows the seeded
  URL, then changes it via `ServerUrlStore.setUrl(...)` while the overlay is still showing and
  asserts the already-rendered overlay picks up the new URL without a remount.
  `./gradlew :web:jsTest`: 541 passed, 0 failed, 0 skipped (baseline 540 + 1 new test).
- **Module:** `web/`
- **Files:** `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/feed/FeedScreen.kt:194`.
- **Symptom:** The ERR-5 server-unreachable overlay reads `viewModel.serverUrl.value` when
  rendering, but nothing in `web/` ever collects `viewModel.serverUrl`. Currently latent, not
  active: `serverUrl` seeds from `serverUrlStore.current()` at ViewModel construction and web
  has no server-URL-editing call site today, so the pinned `.value` happens to always be
  correct. This is the same `WhileSubscribed`-without-a-collector hazard as BUG-46, just not
  yet triggered because nothing changes the value on web.
- **Root cause:** Same class as BUG-46/BUG-48 — a `WhileSubscribed(5000)` `StateFlow` read via
  `.value` outside any active collector. Android already exposes URL editing
  (`MainActivity.kt`); if web ever gains the same, this overlay will silently display a stale
  URL with no test catching it.
- **Fix direction:** Collect `viewModel.serverUrl` into the overlay's render path (same pattern
  as the other flows in `FeedScreen.kt`/`ArticleList.kt`), so it stays current independent of
  whether web ever adds URL editing.
- **Validation:** `./gradlew :web:jsTest` — a test that changes the server URL via
  `ServerUrlStore` while the server-unreachable overlay is showing and asserts the rendered
  overlay reflects the new URL.

---

### BUG-50: Android: images in article body are never rendered

- **Status:** FIXED
- **Module:** `android/`
- **Files:** `app/src/main/java/eu/monniot/feed/ui/reader/ReaderScreen.kt` (new `ContentSegment` sealed class + `htmlToContentSegments`; `htmlToAnnotatedString` now delegates to it), `app/build.gradle.kts` + `gradle/libs.versions.toml` (added `coil-compose` / `coil-network-okhttp`).
- **Symptom:** Article bodies that contain `<img>` tags show no image at all on Android — the reader only ever renders text pulled out of the HTML. Web renders `<img>` tags normally since it uses real DOM/HTML rendering.
- **Root cause:** `htmlToAnnotatedString` converted article HTML into a plain `AnnotatedString` via a Jsoup `appendNode` walk that had explicit branches for `p`, `br`, `h2`, links, etc., but no branch for `img` — the element (and any inline images) was silently dropped since `AnnotatedString` has no plain text representation for an image, and no case fell through to append one.
- **Fix:** Implemented the segmented approach (option b from the original fix direction). Added `ContentSegment` (`Text(AnnotatedString)` / `Image(src, alt)`) and a new pure function `htmlToContentSegments` that walks the same Jsoup tree but, on hitting an `<img>` (including nested inside `<p>`), flushes any accumulated text into a `Text` segment, emits an `Image` segment carrying `src`/`alt`, and resumes text accumulation — preserving original document order. `img` elements with a blank/missing `src` are dropped (no empty image segment). `htmlToAnnotatedString` is kept as a thin wrapper (`htmlToContentSegments(...).filterIsInstance<Text>()` equivalent) for any caller that only needs flat text; it still drops `<img>` text representation since there's nothing sensible to inline. `ReaderScreen` now renders `bodySegments.forEach { ... }`, emitting a `Text` composable per text segment and Coil's `AsyncImage` (`fillMaxWidth()`, `ContentScale.FillWidth`) per image segment, instead of one giant `Text(bodyAnnotated)`. Added `coil-compose` + `coil-network-okhttp` (3.3.0) to the version catalog and `app/build.gradle.kts` — no existing Coil dependency was present. `INTERNET` permission was already declared in the manifest.
- **Validation:** New tests in `ReaderScreenTest`: `htmlConverterProducesImageSegmentBetweenTextSegments` (an `<img>` between two paragraphs yields exactly 3 segments — text/image/text — in order, with the image segment's `src`/`alt` matching the source HTML), `htmlConverterDropsImageWithoutSrc` (a src-less `<img>` produces no image segment), `htmlConverterHandlesConsecutiveImages` (two adjacent `<img>` tags each produce their own segment, in order), and `htmlToAnnotatedStringDropsImageTagButKeepsSurroundingText` (the legacy flat-text API still drops the image but keeps surrounding text, regression-proofing the wrapper). All are pure-function tests against `htmlToContentSegments`/`htmlToAnnotatedString`, not rendered-Coil-node assertions, per the plan's guidance to avoid Robolectric image-loading flakiness. `./gradlew :app:testDebugUnitTest -PskipServerBuild` — 415 tests completed, 1 failed, 2 skipped; the 1 failure (`FeedApiTest > add feed with invalid URL returns error`) is a pre-existing real-network timeout unrelated to this change — confirmed by reverting to `main` in the same sandbox and reproducing the identical failure with no ReaderScreen changes present. `ReaderScreenTest` itself: 28/28 passed, 0 failures (24 pre-existing + 4 new).

---

### BUG-51: Android reader doesn't resolve relative `<img>` src URLs

- **Status:** FIXED
- **Module:** `app/`
- **Files:** `app/src/main/java/eu/monniot/feed/ui/reader/ReaderScreen.kt` (`htmlToContentSegments`, the `"img"` branch)
- **Symptom:** Article bodies whose images use relative `src` values (e.g. `/images/x.jpg` or `photo.jpg`) show no image — Coil gets a non-absolute URL it can't fetch.
- **Root cause:** `htmlToContentSegments` passes `node.attr("src")` straight through to the `ContentSegment.Image`; it never resolves the value against the article's URL. Jsoup only computes absolute URLs (`absUrl`) when the document was parsed with a base URI, which it isn't here.
- **Fix direction:** Thread the article URL into `htmlToContentSegments` (and its `htmlToAnnotatedString` wrapper) as the Jsoup base URI (`Jsoup.parse(html, baseUri)`), then read `node.absUrl("src")` with a fallback to `attr("src")` when it's already absolute or no base is available.
- **Resolution:** Added a `baseUri: String = ""` parameter to `htmlToContentSegments` (threaded through `htmlToAnnotatedString`), parsed with `Jsoup.parse(html, baseUri)`, and switched the `"img"` branch to `node.absUrl("src")`. A blank raw `src` is short-circuited before `absUrl` (jsoup resolves an empty `src` to the base URI itself — the article's own page — so without the short-circuit a broken image would be emitted for common lazy-loading markup like `<img src="" data-src="…">`); the blank value is kept so `emitImage`'s `isNotBlank()` guard drops it. When `absUrl` returns blank for a non-blank `src` (no base URI, or a non-hierarchical/unresolvable value) it falls back to the raw `node.attr("src")`. Already-absolute values need no fallback — `absUrl` echoes them back directly. `ReaderScreen` passes `article.url` as the base URI.
- **Validation:** Extended `ReaderScreenTest` with five new cases: root-relative src resolution, document-relative src resolution, already-absolute src preservation, the no-base-URI fallback, and the blank-src-with-base-URI regression guard. `./gradlew :app:testDebugUnitTest -PskipServerBuild`.
- **Origin:** Minor point flagged in the PR #167 review for BUG-50.

---

### BUG-52: Web reader scroll position not reset when switching articles

- **Status:** FIXED
- **Module:** `web/`
- **Files:** `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/feed/ReaderPane.kt` (`renderReaderPane`).
- **Symptom:** When navigating from one article to the next in the web reader, the scroll position persists from the previous article. The new article is displayed starting from the middle of its content rather than from the top, forcing the user to manually scroll up to read from the beginning — awkward UX.
- **Root cause:** `renderReaderPane` mounts a single scroll container (`#reader-pane-content`, `overflow-y: auto; height: 100%`) once, and every subsequent render only replaces that element's *children* via `replace()` (`Render.kt`'s `replace()` sets `innerHTML = ""` then re-appends — it never touches the element itself). Since the scrollable element is never replaced, its `scrollTop` survives every re-render, including the one triggered by selecting a different article.
- **Fix:** `renderReaderPane` now tracks the last-rendered article id in a local closure variable. Its `update()` helper (called from the `selectedArticleId`/`articleItems`/`prefs` collectors) resets `#reader-pane-content`'s `scrollTop` to `0.0` only when the selected article id actually changed since the previous call — so switching articles resets scroll, but unrelated re-renders (e.g. cycling font size via the "Aa" button, which also goes through `updateReaderPane`) leave the scroll position untouched.
- **Validation:** New Karma tests in `web/src/jsTest/kotlin/eu/monniot/feed/web/ui/feed/ReaderPaneScrollResetTest.kt`: `switchingArticleResetsScrollToTop` (scrolls the reader pane, selects a different article, asserts `scrollTop == 0`) and `changingFontSizeDoesNotResetScrollForSameArticle` (scrolls, changes font size on the same article, asserts `scrollTop` is unchanged). `./gradlew :web:jsTest` — 0 failures.

---

### BUG-53: Android release mode: sync always fails and offline banner never clears

- **Status:** RESOLVED (2026-07-09) — no longer reproduces; sync succeeds and the offline banner clears in release builds. Closed by the reporter as not an issue anymore.
- **Resolution note — closed without a root cause.** No fix was made and no root cause was ever confirmed; the symptom simply stopped reproducing. The described signature (release-only sync failure while debug works) is the classic fingerprint of R8/ProGuard stripping kotlinx.serialization metadata or a networking class, which is build-config-dependent and can silently regress on a future release build. Nothing currently pins a release-config sync path (no keep-rule verification or release-build test), so **if this recurs, reopen BUG-53 rather than filing it as a new bug** — and treat "does a keep rule / release-config sync test exist?" as the first investigation step.
- **Module:** `app/` + `shared/`
- **Files:** TBD — investigate sync error handling in release builds; check banner state management
- **Symptom:** In Android release builds, sync operations consistently fail and the "offline" banner remains permanently displayed, even after network connectivity is restored or manual refresh attempts. The app appears non-functional for syncing. Release/Debug is most likely a red-herring, but the user noticed the issue in release mode.
- **Root cause:** TBD — investigate whether this is a release-build-specific issue (ProGuard/R8 obfuscation affecting error handling, TLS/certificate validation, or JAR signing), or a state-management bug in `FeedViewModel` / `FeedRepository` where the offline state is not properly cleared after sync completes.
- **Fix direction:** TBD — reproduction steps and root-cause analysis required. Possible investigation areas: (a) R8 ProGuard rules stripping needed exception classes or HTTP-client methods; (b) TLS/certificate pinning or validation differences in release vs. debug builds; (c) offline flag in `FeedViewModel._isOffline` not being reset on successful sync; (d) exception handling that catches errors but never clears the offline state; (e) network-stack configuration differences between debug and release builds.
- **Validation:** Build and run the Android release APK (or `./gradlew :app:assembleRelease`). Verify sync succeeds and the offline banner clears on successful sync and on network reconnection. Write an integration test in `RoomArticleStoreTest` or `SyncWiringIntegrationTest` that covers offline-state clearing. Run `./gradlew :app:testDebugUnitTest` to ensure related tests pass.

---

### BUG-54: Web article doesn't render correctly (feed.ashelia.xyz article #346/feed/2)

- **Status:** OPEN
- **Module:** `web/`
- **Files:** TBD — investigate the rendering path
- **Symptom:** Article at https://feed.ashelia.xyz/#article/346/feed/2 does not render correctly in the web reader. Exact symptom (blank content, mangled HTML, missing/broken images, layout broken, scrolling issues, etc.) TBD.
- **Root cause:** TBD — investigate. Possibilities: server returning malformed/truncated HTML body, web HTML sanitizer stripping critical content/structure, article rendering code not handling a specific HTML structure, or client-side display issue.
- **Fix direction:** (1) Contact the developer who reported this: request the article data from the server (what does `GET /v1/articles/346` return for the `html_content` field? Is it truncated or malformed? Does it contain unusual markup?). Reproduce the rendering issue locally. (2) Load the article in the web reader with browser dev tools open and trace the sanitizer/render path to identify where content is lost or display breaks. (3) Isolate the problematic HTML structure and add a test case that reproduces the broken rendering. (4) Fix the root cause and verify the test passes.
- **Validation:** A new web Karma test case (`ReaderPaneSanitizerTest` or `ReaderPaneRenderTest`) that reproduces the broken rendering with the identified HTML structure, then passes after the fix. `./gradlew :web:jsTest`.

---

### BUG-55: `markAllJob` only tracks read batches, not the reverse (unread/undo) direction

- **Status:** FIXED
- **Module:** `shared/`
- **Files:** `shared/src/commonMain/kotlin/eu/monniot/feed/shared/FeedViewModel.kt` (`markAllJob` — assigned by `markAllAsRead`, `markFeedAsRead`, `markArticlesAsRead`; joined by `markArticlesAsUnread`/undo paths)
- **Symptom:** `markAllJob` is only ever assigned by the *read*-direction batch entry points and joined by the *unread*-direction undo path. The reverse case — an unread/undo batch in flight while a new read batch starts — has no equivalent tracking, so a read fired while an undo is still running can interleave with it instead of waiting, potentially landing writes out of order for the same article ids.
- **Root cause:** The asymmetry predates ticket #9 — the original `markAllAsRead(articleIds)` was already an untracked `coroutineScope.launch` in the reverse direction, so this is a pre-existing gap in the undo-coordination design, not a regression introduced by #9's batch-read plumbing.
- **Resolution:** Chose the single-shared-job approach (option b) over a mirrored second `markAllUnreadJob`. All six mark-all/mark-batch entry points (`markAllAsRead(articleIds)`, `markAllAsUnread(articleIds)`, `markAllAsRead()`, `markFeedAsRead`, `markArticlesAsRead`, `markArticlesAsUnread`) now go through a new private `launchMarkAllBatch(action)` helper that captures the current `markAllJob` synchronously, launches a coroutine that joins that captured previous job before running `action`, and reassigns `markAllJob` to the new job. Because the capture happens synchronously at call time (not inside the launched coroutine body), two calls fired back-to-back from either direction chain correctly regardless of order, and both directions now wait symmetrically for whichever batch (read or unread) is in flight — with materially less code duplication than a mirrored second job. This deliberately serializes *every* batch behind every prior one, regardless of direction or id overlap (two disjoint read batches that used to run concurrently now chain) — the conservative choice for the undo races, acceptable because the repository paths are optimistic/offline-capable.
- **Validation:** `./gradlew :shared:allTests -PskipServerBuild`: 397 passed, 0 failed, 0 skipped. `markArticlesAsRead_joinsInFlightUnreadBatch` in `FeedViewModelBatchReadTest.kt` fires an undo batch (unread) then a read batch before the first completes and asserts completion order `[unread, read]`. The `OrderingRepository` fake now takes per-direction delays so this test is a genuine pin: the unread batch fired first is the *slow* one (`unreadDelayMs = 100`, `readDelayMs = 50`), so on the pre-fix code the read batch joins nothing and — being faster — records first, yielding `[read, unread]` and failing; the fix's join forces `[unread, read]`. (The earlier fake left `markArticlesAsUnread` un-delayed, so the unread batch always completed before the read task ran and the assertion held even without the fix — the reviewer correctly flagged that it didn't reproduce.) Also added `markArticlesAsRead_serializesBehindPriorReadBatch`, which pins the now-deliberate serialization of disjoint same-direction batches (a slow first read batch must complete before a fast second read batch fired right after) — verified it fails without the join and passes with it.

---

### BUG-56: Subscription management: can't change feed URL

- **Status:** FIXED
- **Module:** `app/` + `web/` (the server endpoint and shared API/ViewModel layer were already correct)
- **Files:**
  - `app/src/main/java/eu/monniot/feed/ui/subs/SubscriptionsScreen.kt` — added a "Change URL" `DropdownMenuItem` to the shared `FeedOverflowMenu` (available for both healthy and broken feed rows), a new `feedForUrlChange` dialog-state var, and a new `ChangeUrlDialog` composable that calls `onUpdateFeedUrl` (→ `FeedViewModel.updateFeedUrl`).
  - `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/subs/SubscriptionsScreen.kt` — added a `"change-url"` entry to `overflowMenuBlock`/`overflowMenuItem`, and a `"change-url"` case in `handleOverflowAction` (made `internal` for testability) that reuses the existing `showFixUrlDialog` + `viewModel.updateFeedUrl`.
  - Tests: `app/src/test/java/eu/monniot/feed/ui/subs/SubscriptionsScreenTest.kt` (4 new tests + 1 assertion added to an existing test), `web/src/jsTest/kotlin/eu/monniot/feed/web/ui/subs/SubsChangeUrlActionTest.kt` (new file, 3 tests).
- **Symptom:** Users could not modify a feed's URL via the subscription management UI unless the feed was already broken/erroring. If a feed's URL changed but the feed hadn't yet started failing (or the user just wanted to proactively fix a typo'd URL), there was no control to do so.
- **Root cause:** The server endpoint (`PUT /v1/feeds/{feedId}` with a `url` field) and the shared client plumbing (`FeedApi.updateFeed`, `FeedRepository.updateFeedUrl`, `FeedViewModel.updateFeedUrl`) were all already implemented and tested (added for #84/#85/#91, the broken-feed "Fix URL" accordion). However, the *only* UI entry point to that code path was the inline URL editor inside the broken-feed error accordion (`FeedErrorAccordion` on Android, the accordion's `FixUrl` action on web) — gated on `deriveFeedErrorDetail(feed) != null`. The per-feed overflow (⋯) menu, which is reachable for every feed regardless of health, never had a "Change URL" item on either client, so a healthy feed's source URL was simply unreachable from the UI. Nothing was ever "removed" in a regression sense — the control had never existed for the non-broken case.
- **Fix:** Added a "Change URL" overflow-menu action on both clients that opens a URL-editing UI (an `AlertDialog` on Android, the existing `showFixUrlDialog` on web) and calls the already-working `updateFeedUrl` plumbing, independent of the feed's error state.
- **Validation:** Android — `SubscriptionsScreenTest` verifies the menu item is present, the dialog opens pre-filled with the current URL, saving calls `onUpdateFeedUrl` with the new URL and closes the dialog, and a server-side rejection shows an inline error and keeps the dialog open. Web — `SubsChangeUrlActionTest` drives `handleOverflowAction("change-url", ...)` against a live `FeedViewModel` + fake repository, asserting the dialog pre-fill, that `repository.updateFeedUrl` is called with the new URL on save, and that a failure shows an inline error without closing the dialog. `./gradlew :app:testDebugUnitTest` → 471 passed, 0 failed, 2 skipped (baseline 467/0/2). `./gradlew :web:jsTest` → 545 passed, 0 failed, 0 skipped (baseline 542/0/0).

---

### BUG-57: Unread articles incorrectly marked as unread during sync (up to 2000 articles)

- **Status:** FIXED
- **Module:** `server/`
- **Files:** `server/src/db.rs` (`compact_old_articles`, formerly `delete_old_articles`), `server/src/scheduler.rs` (3 AM sweep), `server/src/fetcher.rs` + `add_article` (`INSERT OR IGNORE` re-insert path)
- **Symptom:** Articles that were previously marked as read were routinely re-marked as unread, in batches of up to ~2000. Confirmed against the production DB: 20+ archive-heavy feeds (mangafox.me et al. list their full chapter history in the XML) carried unread articles published >90 days ago but fetched within the last week.
- **Root cause:** The nightly 3 AM retention sweep hard-`DELETE`d read articles older than the retention window. `add_article` relies on `UNIQUE(feed_id, guid)` + `INSERT OR IGNORE` to recognize known articles, so once the row was gone, the next fetch of any feed whose XML still listed the entry re-inserted it as a brand-new **unread** article (`is_read` defaults to 0, fresh `seq` → pushed to all clients via delta-sync). The `deleted_articles` tombstone table only stores numeric ids for delta-sync and was never consulted on insert. Full analysis: `spec/plans/bug-57-investigation.md`.
- **Fix:** The sweep now **compacts instead of deletes**: `content = NULL`, row kept, so the guid guard blocks re-inserts permanently while the storage the retention setting is about is still reclaimed. Honors the user's "keep articles" setting (`retention_days` KV: 30/90/365 days or "forever") through the existing settings fallback chain. `purge_read_only = false` (hard age cap) now marks old unread articles read then compacts them. Compaction deliberately does not bump `seq`, so the nightly sweep causes no delta-sync churn.
- **Validation:** `cd server && cargo test` — regression test `test_bug57_retention_sweep_does_not_resurrect_read_article` (compact → refetch same guid → insert ignored, stays read), plus `test_compact_old_articles_*` covering read/unread exemption, undated articles, idempotency, hard-cap mode, and seq stability. 302 tests, 0 failures.

---

### BUG-58: Article list not sorted by publish time

- **Status:** FIXED
- **Module:** `web/` + `android/`
- **Files:** N/A — investigate article sorting in web UI (`web/src/jsMain/kotlin/eu/monniot/feed/web/ui/feed/ArticleList.kt` or similar) and Android UI (`app/src/main/java/eu/monniot/feed/ui/feed/FeedScreen.kt` or similar); also check if sorting should happen server-side (`shared/` data model or `server/` API response order)
- **Symptom:** On the web client (and possibly Android, unverified), articles in the list are not sorted by time. Most recent articles should appear at the top and oldest articles at the bottom, but the current order does not follow publish time.
- **Root cause:** Improperly filed, no bugs exist — could be caused by (a) the server returning articles in the wrong order, (b) the client not sorting articles after receiving them, or (c) the data model not including reliable sort keys (publish time missing or unreliable). Requires investigation to determine where the sort should happen.
- **Fix:** There was no bug and was a user incorrectly understanding the actual behavior

---

### BUG-59: Bottom sheets don't extend behind the system gesture navigation bar

- **Status:** NEEDS DEVICE VERIFICATION
- **Module:** `app/`
- **Files:** `app/src/main/java/eu/monniot/feed/ui/subs/FeedBottomSheet.kt` (shared shell for every #124 bottom-sheet flow — `FeedBottomSheet` composable, sheet `Column` at line ~102-115)
- **Symptom:** Every bottom sheet (Add feed, Move to category…, Rename feed, Fetch interval, New category, Rename category, Delete category) visually stops short of the bottom of the screen, leaving a gap above the system gesture navigation bar instead of the sheet's background extending behind it. Purely a rendering issue — the sheet's tap targets (Cancel/primary buttons) are already positioned correctly and remain reachable.
- **Root cause:** `FeedBottomSheet` is a hand-rolled full-screen `Dialog` (chosen over Material3's `ModalBottomSheet` for exact VISUAL_SPEC chrome control, per the doc comment at line 55-62). It applies a fixed `bottom = 30.dp` content padding (line 114) and never consumes `WindowInsets.navigationBars`, so the sheet's background `Column` isn't drawn edge-to-edge behind the system nav bar the way Material3's own bottom sheet would handle for free. Separately, a `Dialog` creates its own window with its own decor; with `DialogProperties.decorFitsSystemWindows` left at its default (`true`), that window's decor fits system windows and `WindowInsets.navigationBars` reads 0 *inside the dialog*, regardless of what the host Activity does — `enableEdgeToEdge()` in `MainActivity` and `MainTabShell` reading real insets both concern the Activity's window, not this Dialog's.
- **Fix:** Split the sheet's single `Column` into two: an outer, unpadded `Column` that carries the `background`/`border`/rounded-corner shape and is sized by its children (no longer clipped short by a fixed bottom padding), and an inner `Column` that keeps the exact original `10dp`/`30dp` top/bottom padding around the grab handle, title, content, and button row — so none of those elements move from their previously-correct on-screen position. A new trailing `Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))` is appended as a sibling *after* the inner padded `Column`, inside the outer one. Because the outer `Column`'s background/border paint using its own final measured size (inner padded column + trailing spacer), the sheet's background now extends exactly as far as the live system nav-bar inset, filling the area that used to show the scrim through a gap. Also set `DialogProperties(decorFitsSystemWindows = false)` on the sheet's `Dialog` — without it, `WindowInsets.navigationBars` reads 0 inside the dialog's window and the new spacer is a no-op regardless of the Activity's edge-to-edge setup.
- **Validation:** Manual verification for the visual/inset behavior (layout against the real system nav bar isn't practical to unit-test with Robolectric, and Robolectric reports `WindowInsets.navigationBars` as 0 regardless of `decorFitsSystemWindows`, so the JVM suite can't distinguish a working fix from a no-op one here). The trailing spacer is sized from the live `WindowInsets.navigationBars` inset, so it should self-adjust for both 3-button nav (which still reports its full ~48dp inset under SDK 35+ edge-to-edge enforcement, not a "small/zero" one) and gesture nav, and it's appended *after* the untouched, already-padded content, so button tap targets keep their exact prior position — but this has **not yet been confirmed on a gesture-nav device or emulator**; no `adb`/emulator was available in this environment to capture a before/after screenshot. Regression coverage: `./gradlew :app:testDebugUnitTest` run in full after the change (see PR for pass count), including the existing `SubscriptionsScreenTest.kt` tests that render `FeedBottomSheet` transitively through every concrete sheet (`addFeedDialog_*`, `fetchIntervalDialog_*`, `renameFeedSheet_*`, `newCategorySheet_*`/`renameCategorySheet_*`/`deleteCategorySheet_*`, `moveToCategorySheet_*`), plus `fetchIntervalDialog_showsPresetsWithCurrentSelected` and `moveToCategorySheet_manyCategories_allOptionsExistAndPrimaryButtonWorks`, which specifically assert on the `sheet_content$testTagSuffix` node preserved by this change. **Before marking FIXED:** verify on a gesture-nav device/emulator that the sheet background now reaches the bottom of the screen.

---

### BUG-60: "Change Feed URL" popup uses a centered AlertDialog instead of the bottom-sheet pattern

- **Status:** FIXED
- **Module:** `app/` + spec files
- **Files:**
  - `app/src/main/java/eu/monniot/feed/ui/subs/FeedDialogs.kt` — `ChangeUrlDialog` rebuilt on the shared `FeedBottomSheet` shell (same pattern as `RenameFeedSheet`), keeping the `change_url_input`/`change_url_error`/`change_url_save` test tags and the existing pre-fill/validation/inline-error behavior. `DeleteConfirmDialog` (Unsubscribe) is now the only inline `AlertDialog` left in this file.
  - `app/src/test/java/eu/monniot/feed/ui/subs/SubscriptionsScreenTest.kt` — extended the BUG-56 Change-URL coverage to assert the bottom-sheet shell's own tags (`sheet_change_url`, `sheet_cancel_change_url`) instead of `AlertDialog` semantics, and added a new cancel-flow test.
  - `spec/VISUAL_SPEC.md` §Bottom sheets — added Change URL to the sheet-flow list and the per-feed overflow-menu item list, plus a bullet describing its pre-fill/inline-error behavior.
  - `spec/story-board/prototypes/subscriptions.jsx` — added a `Change URL…` `mitem` to `feedMenuEl` (next to `Rename…`), a `changeUrl` action in `useSubActions`, and a `sheet.type === 'changeUrl'` case rendering an `SubMSheet` with a pre-filled URL input, matching the `renameFeed` sheet's shape.
- **Symptom:** Every other per-feed/category edit surface (Move to category…, Rename feed, Fetch interval, New/Rename category, Delete category) opens as a bottom sheet via the shared `FeedBottomSheet` shell (#124), but "Change URL" — reachable from the same per-feed overflow (⋯) menu — pops up as a centered Material3 `AlertDialog`, which is visually and interactionally inconsistent with the rest of the overflow menu.
- **Root cause:** `ChangeUrlDialog` was added in BUG-56 (before the #124 bottom-sheet redesign existed) as a quick `AlertDialog`-based fix, and was never migrated when #124 converted the other overflow actions to bottom sheets. `spec/VISUAL_SPEC.md` §Bottom sheets didn't list Change URL, and `spec/story-board/prototypes/subscriptions.jsx`'s per-feed overflow menu had no "Change URL" entry at all — BUG-56 was implemented straight in the Android app and never made it back into either spec artifact.
- **Fix:** Rebuilt `ChangeUrlDialog` on the `FeedBottomSheet` shell — same title/content/button-row chrome as every other sheet flow, with `testTagSuffix = "_change_url"` and an explicit `primaryTestTag = "change_url_save"` to preserve the pre-existing test tag. The inline error text keeps its `ToneErrFg`/12sp styling below the URL field. Updated both spec artifacts (`VISUAL_SPEC.md`, `subscriptions.jsx`) so the design reference and the implementation agree.
- **Validation:** `app/src/test/java/eu/monniot/feed/ui/subs/SubscriptionsScreenTest.kt` — extended the 3 existing BUG-56 Change-URL tests to assert `sheet_change_url`/`sheet_cancel_change_url` presence instead of AlertDialog text/dismiss semantics, and added `changeUrl_cancelDismissesSheetWithoutSaving`. `./gradlew :app:testDebugUnitTest` → 499 passed, 0 failed, 2 skipped (baseline 498/0/2). The story-board change has no automated test (manually-viewed design mockup, `spec/story-board/run.sh` serves it locally); verified it parses/transforms cleanly via `@babel/preset-react` and matches the `renameFeed` sheet's structure exactly.

---

### BUG-61: Feeds screen "Search" affordance sits in the list body instead of the app-bar action cluster

- **Status:** FIXED — moved the Search toggle out of `SubscriptionsScreenContent`'s scrollable content into the Feeds-tab app-bar action cluster in `MainTabShell` as a new `internal` `FeedsSearchToggleAction` (32dp icon, `accentSoft`/`accent` toggled-open state), rendered before Add/Overflow to match the spec's three-icon cluster and subscriptions.jsx's `appBarActions`. `searchExpanded`/`searchQuery` are hoisted to `MainTabShell` (`rememberSaveable`) and passed down; `search_toggle`/`search_field` test tags kept stable. Tests: `TabScreenHeaderTest.feedsActionsCluster_rendersSearchAddAndOverflowTogether` + `feedsSearchToggleAction_clickInvokesOnToggle` pin the header cluster; the `SubscriptionsScreenTest` search tests were updated to drive the hoisted toggle and still assert reveal/filter. Left #134 (scroll-collapse) untouched.
- **Module:** `app/`
- **Files:** `app/src/main/java/eu/monniot/feed/ui/shell/MainTabShell.kt` (app-bar action cluster for the Feeds tab — Add (`add_feed_action`) + Overflow (`feeds_overflow_action`), line ~282-338, `TabScreenHeader`'s `actions` slot); `app/src/main/java/eu/monniot/feed/ui/subs/SubscriptionsScreen.kt` (Search toggle `IconButton` in its own standalone `Row` inside the scrollable content, line ~305-330, `testTag("search_toggle")`)
- **Symptom:** The Search icon that toggles the inline filter field is rendered as its own right-aligned row inside the Feeds screen's scrollable content, above the category groups — not alongside Add (`+`) and Overflow (`⋯`) in the top app bar.
- **Root cause:** `spec/VISUAL_SPEC.md` §Mobile (Android) · Feeds (line 509-513) specifies three 32×32 icon buttons — **Search**, **Add**, **Overflow** — as a single right-aligned "app-bar action cluster" in the screen header. This was a deliberate call made during #124 (see the comment at `MainTabShell.kt:294-296`: "app-bar action cluster — Add feed + overflow… Search stays as the dedicated in-content icon it already was from #116/#117"), not an oversight — but it leaves Search structurally and visually inconsistent with the spec's three-icon cluster and with user expectation of where a screen-level search action lives.
- **Fix direction:** Move the Search `IconButton` (and its `search_expanded`/`search_toggle` state, currently local to `SubscriptionsScreenContent`) up into `MainTabShell`'s Feeds-tab `TabScreenHeader` `actions` slot, matching the existing Add/Overflow 32dp icon-button shape and the toggled-open `accentSoft`/`accent` state called out in spec. The expanded/collapsed state and query need to be lifted or passed down so the inline filter field below the header can still react to it. Keep the `search_toggle` and `search_field` test tags stable. The design reference already gets this right — `spec/story-board/prototypes/subscriptions.jsx`'s `appBarActions` (line 809-822) renders Search, Add, and Overflow as one `appBarBtn`-styled row via `SubMHeader`'s `right` prop — so no story-board or `VISUAL_SPEC.md` changes are needed here; use that JSX block as the literal reference for the button grouping/order/spacing when moving the Kotlin implementation to match. Do confirm side-by-side against it once done, since it's the closest thing to a live spec for this screen.
- **Validation:** Extend `app/src/test/java/eu/monniot/feed/ui/shell/TabScreenHeaderTest.kt` (or `SubscriptionsScreenTest.kt`, whichever ends up owning the state) to assert Search renders in the app-bar header alongside `add_feed_action`/`feeds_overflow_action` rather than in the content column, and that toggling it still reveals/filters the list. `./gradlew :app:testDebugUnitTest`, 0 failures.

---

### BUG-62: Article rows show "Unknown" as the feed name in offline mode

- **Status:** FIXED
- **Module:** `shared/` + `app/`
- **Files:**
  - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/SharedFeedRepository.kt` — the old private `feedsCache` `MutableStateFlow`, and `observePage`'s `combine` over it
  - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/sync/FeedStore.kt` (new) — `FeedStore` interface + the narrow `FeedMeta` projection it observes
  - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/sync/InMemoryFeedStore.kt` (new) — non-persistent default for web/tests
  - `app/src/main/java/eu/monniot/feed/store/{FeedDao,FeedEntity,RoomFeedStore}.kt` (new) — Room-backed Android implementation
  - `app/src/main/java/eu/monniot/feed/FeedRepository.kt` — `MIGRATION_9_10` creating the `feeds` table
  - `app/src/main/java/eu/monniot/feed/ui/feed/ArticleRow.kt` — the `article.feedTitle ?: "Unknown"` fallback that surfaced the bug
- **Symptom:** Starting the Android app offline (or with the server unreachable) shows
  every article row's feed name as "Unknown", even though the articles themselves come
  from the Room mirror and render fine. Reported with a screenshot from a real device.
- **Root cause:** Article rows are Room-persisted, but feed *names* were not. `feedTitle`
  was resolved in `Article.toArticleItem(feedsById)` from `SharedFeedRepository`'s private
  `feedsCache` — an in-memory `MutableStateFlow` populated *only* by a successful
  `getFeeds()` or `refreshFeedsCache()` network call. A cold start while offline left it
  empty, so `feedsById[feed_id]` returned null, `feedTitle` was null, and `ArticleRow`'s
  `?: "Unknown"` fallback fired for every row. The cache died with the process, so this
  reproduced on every offline launch regardless of how long the app had been used online.
- **Fix:** Introduced a `FeedStore` abstraction in `shared/`, mirroring the existing
  `ArticleStore` pattern: `InMemoryFeedStore` is the constructor default (web and the
  shared tests keep exactly the prior behavior), and Android wires in a Room-backed
  `RoomFeedStore` persisting `id`/`url`/`title`/`custom_title` in a new `feeds` table
  (migration 9→10). `observePage` combines the article stream with `feedStore.observeAll()`
  instead of the in-memory cache, so names resolve from disk and survive process death.
  `observeAll()` returns `Map<Int, FeedMeta>` rather than `Map<Int, Feed>` — the store
  persists only the four display fields, and the narrow type keeps a future consumer from
  reading a fabricated `is_paused`/`fetch_interval_minutes`/`error_count`/`last_fetched`/
  `category_id` as if it were real. `replaceAll` is clear-then-insert inside one
  transaction rather than upsert-then-prune: a `DELETE ... WHERE id NOT IN (:ids)` prune
  binds one SQL variable per id and Room does not chunk `IN (:list)`, so a 1000+ feed OPML
  import would have thrown "too many SQL variables" past `SQLITE_MAX_VARIABLE_NUMBER`.
- **Validation:** `./gradlew :shared:allTests` — `SharedFeedRepositoryTest.observePageResolvesFeedTitleFromPrePopulatedFeedStore_withoutAnySuccessfulNetworkCall`
  pins the user-visible invariant with an all-500 API (titles resolve from a pre-populated
  store with no successful network call ever), plus `FeedMetaTest` covering the projection
  and the `custom_title → title → url` display precedence. `./gradlew :app:testDebugUnitTest`
  — `RoomFeedStoreTest` (8 tests: replaceAll insert/drop/clear, both rename directions, the
  33000-feed variable-limit case, `deleteById`, and feed names surviving a fresh Room
  connection to the same on-disk DB) and `RoomMigrationTest.migrate9To10_createsFeedsTable`
  against the exported v10 schema. `./gradlew :web:jsTest` and `cd server && cargo test`
  confirm no regression in the untouched modules.

---

### BUG-63: Web client shows "Unknown" as the feed name for every article when offline

- **Status:** FIXED — part 1 (article feed names) landed on `bug/63-web-indexeddb-feedstore`
  (PR #251); part 2 (offline sidebar) below.
- **Module:** `web/` + `shared/` + `app/` (the widened projection's Room 10→11 migration)
- **Files:**
  - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/sync/FeedStore.kt` — widened
    `FeedMeta` projection
  - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/sync/CategoryStore.kt`,
    `InMemoryCategoryStore.kt` (new) — the category-list analog of `FeedStore`
  - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/FeedRepository.kt` —
    `observeCachedFeeds`/`observeCachedCategories` (default-implemented, so existing
    `FeedRepository` fakes didn't need touching)
  - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/SharedFeedRepository.kt` — wires
    `categoryStore` (default `InMemoryCategoryStore`), persists categories in `getCategories()`
  - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/FeedViewModel.kt` — `FeedUiItem.stale`,
    the init-time one-shot cache seed for `_feeds`/`_categories`
  - `web/src/jsMain/kotlin/eu/monniot/feed/web/data/IndexedDbFeedStore.kt` (widened),
    `IndexedDbCategoryStore.kt` (new), `IndexedDb.kt` (new `categories` object store, DB_VERSION
    3→4), `Main.kt` (wiring)
  - `web/src/jsMain/kotlin/eu/monniot/feed/web/ui/feed/Sidebar.kt` — `feedRow` suppresses the
    error/health badge while `stale`
  - `app/src/main/java/eu/monniot/feed/store/FeedEntity.kt`, `RoomFeedStore.kt` (widened),
    `CategoryEntity.kt`, `CategoryDao.kt`, `RoomCategoryStore.kt` (new),
    `app/src/main/java/eu/monniot/feed/FeedRepository.kt` — `MIGRATION_10_11`,
    `FeedApplication.kt` (wiring)
- **Symptom:** The web-side counterpart of [BUG-62](#bug-62-article-rows-show-unknown-as-the-feed-name-in-offline-mode).
  Loading the web client offline (or with the server unreachable) renders the cached article
  list fine — the offline banner even says "You're offline. Showing N cached articles."
  (`ArticleList.kt:269`) — and after part 1 the feed names on article rows are correct. The
  remaining symptom: the sidebar feed/category list was still empty offline, since
  `FeedViewModel._feeds` was only ever populated by a successful `getFeeds()` network call
  (and `_categories` by `getCategories()`), so there was no way to navigate between feeds
  while offline — only the all-articles view worked.
- **Root cause (part 1, fixed):** BUG-62's fix introduced the `FeedStore` abstraction and
  wired a Room-backed implementation on Android only; web was explicitly left on the
  `InMemoryFeedStore` constructor default to preserve prior behavior, so feed metadata lived
  in a `MutableStateFlow` that started empty on every page load. Fixed by adding
  `IndexedDbFeedStore` and making `feedStore` a required `SharedFeedRepository` parameter.
- **Root cause (part 2):** `FeedMeta` (the persisted projection in `FeedStore`) persisted only
  `id`/`url`/`title`/`custom_title` — no honest value for `is_paused`/`error_count`/
  `fetch_interval_minutes`/`last_fetched`/`category_id`, which is exactly the set `FeedUiItem`
  needs for folder grouping and the health/paused affordances. So the sidebar couldn't be
  seeded from the store as-is, and there was no equivalent store for categories at all.
- **Fix (part 2):**
  - Widened `FeedMeta` to add `categoryId`/`isPaused`/`errorCount`/`serverFeedStatus`/
    `severity` — enough for folder grouping and a health indicator, while still deliberately
    omitting `fetch_interval_minutes`/`last_fetched`/`first_410_at`/the detailed error
    fields/`position` (no consumer can read those as live off a cache that can't honor them).
  - Added a `CategoryStore` abstraction (mirrors `FeedStore`: `InMemoryCategoryStore` default,
    `RoomCategoryStore` on Android, `IndexedDbCategoryStore` on web) so the category list
    persists too — `SharedFeedRepository.getCategories()` now mirrors it the same way
    `getFeeds()` already mirrored feeds into `FeedStore`.
  - `FeedRepository` gained `observeCachedFeeds()`/`observeCachedCategories()`, both
    **default-implemented** to an empty flow so the ~25 existing `FeedRepository` test doubles
    across the codebase didn't need updating — only `SharedFeedRepository` overrides them.
  - `FeedViewModel` seeds `_feeds`/`_categories` once at construction from these cache flows,
    guarded by `haveLiveFeeds`/`haveLiveCategories` (set only on a *successful* `loadFeeds()`/
    `loadCategories()`, checked synchronously right before every seed write) so a slower cache
    read can never clobber a live result that already landed — pinned by
    `FeedViewModelCacheSeedTest`'s delayed-cache race tests.
  - **Stale-state affordance (the "no invented state" property the narrow type was
    protecting):** cache-seeded rows carry a new `FeedUiItem.stale = true` flag. The web
    sidebar's `feedRow` suppresses the error/health badge whenever `stale` is true, regardless
    of the cached `errorCount`/`serverFeedStatus` — so a feed that was healthy (or dead) as of
    the last sync never displays that snapshot as if it were a live read. Unread counts are
    unaffected: `perFeedUnreadCounts` recomputes them live from the local article mirror for
    every feed id in `feeds` regardless of where the row came from, so they were never stale to
    begin with. The badge reappears automatically the moment a live `loadFeeds()` succeeds and
    replaces the row (`stale` defaults to `false` there).
  - Android's Feeds screen gets the same offline benefit for free, since the seeding lives in
    shared `FeedViewModel` rather than per-client — `RoomFeedStore`/`FeedEntity` gained the
    same columns via Room migration 10→11, and `RoomCategoryStore`/`CategoryEntity` are new.
  - `fetchIntervalMinutes` on a cache-seeded row is `0` (not persisted, so there's no real
    value to show) — a known, accepted gap for the fetch-interval edit dialog on a stale row;
    editing anything offline fails at the network call regardless, so this has no real-world
    edit-path impact.
- **Validation:** `./gradlew :shared:allTests` → **439 passed, 0 failed, 0 skipped** (baseline
  433/0/0) — `FeedMetaTest` (widened projection), `FeedViewModelCacheSeedTest` (6 new tests:
  cache-only seeding for feeds/categories, stale flag, empty-cache no-op, and the two
  live-vs-cache race tests), no regression in `SharedFeedRepositoryTest`.
  `./gradlew :web:jsTest` → **617 passed, 0 failed, 0 skipped** (baseline 614/0/0) —
  `SidebarOfflineTest` (new: all-failing-API + pre-populated-store sidebar rendering with
  correct category grouping, and the stale-badge-suppression affordance).
  `./gradlew :app:testDebugUnitTest` → **532 passed, 0 failed, 2 skipped** (baseline
  525/0/2, the 2 skipped are the permanently-`@Ignore`d PullToRefresh gesture tests) —
  `RoomFeedStoreTest` (new `replaceAll_persistsCategoryAndHealthFields`),
  `RoomMigrationTest.migrate10To11_widensFeedsTableAndCreatesCategoriesTable` against the
  exported v11 schema, and new `RoomCategoryStoreTest` (5 tests).
- **Related:** #136 (shared conformance suites for the `ArticleStore` / `FeedStore` contracts —
  the standing check meant to catch this class of divergence), BUG-62 (the Android fix this
  mirrors), BUG-64 (the `.gitignore` `data/` trap hit again while adding
  `IndexedDbCategoryStore.kt` — worked around with `git add -f`, `.gitignore` itself untouched
  per BUG-64's own scope).

---

### BUG-64: Unanchored `data/` rule in `.gitignore` silently ignores new source files

- **Status:** FIXED
- **Module:** `tooling` (repo-wide `.gitignore`)
- **Files:**
  - `.gitignore:36` — `data/`, commented "Temp directory used as a volume when testing the
    docker image"
  - Source directories caught by it (all four are real Kotlin packages named `data`):
    - `web/src/jsMain/kotlin/eu/monniot/feed/web/data/`
    - `web/src/jsTest/kotlin/eu/monniot/feed/web/data/`
    - `shared/src/commonMain/kotlin/eu/monniot/feed/shared/data/`
    - `shared/src/commonTest/kotlin/eu/monniot/feed/shared/data/`
- **Symptom:** A newly created source file in any of those four packages is invisible to
  `git add` and absent from `git status`, with no error — the commit simply doesn't contain
  it. Already tracked files in those directories are unaffected (git ignores only untracked
  paths), which is what makes this so quiet: the directories look perfectly normal until
  someone adds a *new* file. Hit for real during BUG-63 part 1 (PR #251), where
  `IndexedDbFeedStore.kt` and `IndexedDbFeedStoreTest.kt` had to be committed with
  `git add -f`; had the author not noticed, the PR would have shipped a build that doesn't
  compile for everyone else. Verify with
  `git check-ignore -v web/src/jsMain/kotlin/eu/monniot/feed/web/data/Foo.kt`.
- **Root cause:** A gitignore pattern with no leading slash and no interior slash matches at
  *every* directory level, not just the repo root. `data/` was written to ignore the
  `./data/` docker test volume, but it matches any directory named `data` anywhere in the
  tree — including the `data` package each client uses for its store/prefs layer.
- **Fix:** Anchored the rule to the repo root — `.gitignore:36` changed from `data/` to
  `/data/`, with a comment explaining why the leading slash matters. Audited the rest of
  `.gitignore` for the same shape (bare `name/` or `name`, no leading slash, no interior
  slash): `*.iml`, `.gradle`, `.cxx`, `.externalNativeBuild`, `.DS_Store`, and
  `keystore.properties` are all deliberately tree-wide (they match tooling artifacts or
  credentials files, not real source paths, and are meant to be caught at any depth) — none
  of them shadow a tracked source directory, so only line 36 needed anchoring.
- **Validation:** Added `scripts/gitignore-guard.sh`, which runs `git check-ignore` over a
  probe path in each of the four affected `data` packages (expecting no match) plus
  `data/whatever` (expecting a match, so an over-correction that breaks the original docker-
  volume intent would also be caught). Wired into a new `.github/workflows/gitignore-guard.yml`
  job that runs on PRs touching `.gitignore`, `shared/**`, `web/**`, or the script itself.
  Confirmed the script fails on the unfixed state (stashed the `.gitignore` fix, reran — all
  four probes reported "unexpectedly ignored", exit 1) and passes on the fixed state (exit
  0, all five checks green). Manually confirmed with `git check-ignore -v` on all four
  originally affected paths (no match after the fix) and `data/whatever` (matches `/data/`).

---

### BUG-65: Docker image ships the dependency-cache placeholder binary instead of the server

- **Status:** FIXED
- **Module:** `tooling` (`Dockerfile`, `.github/workflows/docker.yml`)
- **Files:**
  - `Dockerfile` — stage 2 (`rust-builder`): placeholder build, then `rm -f target/release/deps/server*`, then the real build
  - `.github/workflows/docker.yml` — built and pushed in a single step with no run of the resulting image
- **Symptom:** The published `ghcr.io/fmonniot/feed:0.11.6` image contains a 437 KB `/usr/local/bin/server` (0.11.5: 21 MB) that is the Dockerfile's own `fn main() {}` placeholder. The container starts, prints nothing, exits 0 immediately, and a `Restart=always` systemd quadlet loops until it hits the start limit (`start-limit-hit`). No log output at all — journald, VictoriaLogs and a foreground `docker run` all come up empty — which made it hard to diagnose.
- **Root cause:** The Dockerfile caches dependencies by building a placeholder `main.rs` first, then copying the real sources and building again. For that second build to recompile, cargo must see the sources as newer than the placeholder's artifacts; the `COPY`'d files keep their older checkout mtimes, so the Dockerfile forced it by deleting `target/release/deps/server*`. Cargo 1.100 (the `rust:1.99.1` → `1.100.0` bump, #314, is the only Dockerfile change in 0.11.6) no longer produces `target/release/deps` or `target/release/.fingerprint`, so that `rm` became a silent no-op. The second build then logs `Finished … in 0.17s` with no `Compiling server` line and the placeholder is copied into the runtime stage. Nothing else caught it: the build succeeds, CI only built the image on PRs and never ran it, and tag builds pushed it straight after building.
- **Fix:** Replaced the `rm` with `touch src/main.rs` before the real build, which works regardless of cargo's on-disk layout, and documented why in the Dockerfile. Added `scripts/docker-smoke-test.sh`, which runs the built image with `server/config.docker.example.toml`, polls `GET /v1/health`, checks `GET /v1/version` against the expected version, and checks that the SPA is served at `/`. `docker.yml` now builds with `load: true`, runs the smoke test, and only then pushes (tag builds), so a non-functional image can no longer be published.
- **Validation:** Reproduced on the unfixed Dockerfile (`docker build --target rust-builder`, cargo 1.100.0): `target/release/deps` and `.fingerprint` absent, second build `Finished … in 0.17s` with no `Compiling server`, binary 465 KB. With the fix the second build prints `Compiling server` and the full image's binary is 20.6 MB. `scripts/docker-smoke-test.sh` passes on the fixed image (health OK, version matches, SPA served) and fails on an image built around the placeholder binary (`container exited before becoming healthy`, exit 0, empty logs) and on a version mismatch.
- **Related:** The server ignores SIGTERM (graceful shutdown waits on `tokio::signal::ctrl_c()`, i.e. SIGINT only), so `podman stop` / `docker stop` always waits out the 10 s timeout and ends in SIGKILL (exit 137) — noticed in the same incident, not addressed here.

---

### BUG-66: Inner screen (rail mode): scroll areas stop above the gesture bar instead of scrolling behind it

- **Status:** OPEN
- **Module:** `app/` (android)
- **Files:**
  - `app/src/main/java/eu/monniot/feed/ui/shell/MainTabShell.kt:963` — `AdaptiveShellContent` pads the content Box around `content()` (the tab `NavHost`) with `windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))` when `railMode`
  - `app/src/main/java/eu/monniot/feed/ui/feed/FeedScreen.kt:163,426` — `listBottomPadding` (`ListBottomPadding` = 24dp off Compact, `ui/shell/ListDetail.kt:16`) is the list's only `contentPadding`
  - `app/src/main/java/eu/monniot/feed/ui/subs/SubscriptionsScreen.kt`, `app/src/main/java/eu/monniot/feed/ui/settings/SettingsScreen.kt` — their scroll containers
  - `app/src/test/java/eu/monniot/feed/ui/shell/AdaptiveShellRailTest.kt:276` — `railMode_contentAreaClearsTheNavigationBarInset` pins the current behaviour
- **Symptom:** On the Fold 8 inner screen (Medium / Expanded, navigation rail), the Unread / All list, Feeds and Settings are clipped at the top of the navigation / gesture-bar inset, so a blank strip runs across the bottom of the window under the gesture handle. Content should be edge-to-edge: rows scroll behind the transparent gesture bar and only the *end* of the list is padded so the last row clears it. Seen on device while reviewing the Fold 8 stack (PRs #327–#334). Compact (cover) is unaffected — the tab bar carries the inset there.
- **Root cause:** #139 cleared the navigation bar in rail mode by padding the whole content Box rather than the scroll areas' content, so the inset shrinks the viewport instead of extending the scrollable content.
- **Fix direction:** In rail mode, drop the Box-level `windowInsetsPadding` and add the navigation-bar bottom inset to each scroll area's content padding instead: `FeedScreenContent`'s `contentPadding(bottom = listBottomPadding + navBarBottom)` (keep the spec's `bottom-inset + 24`), and the equivalent bottom content padding / trailing spacer for Feeds and Settings (Settings/Feeds inside the 640dp `CenteredColumnPane`). Keep Compact unchanged so the inset is never counted twice. The Expanded reader pane already ends its scroll with a nav-bar spacer; leave it. The shell snackbar host keeps its own inset padding.
- **Validation:** `./gradlew :app:testDebugUnitTest`. Replace `AdaptiveShellRailTest.railMode_contentAreaClearsTheNavigationBarInset` with a rail-mode test using a fake 15dp nav-bar inset (`dispatchBottomInset` in the same file / `TabScreenHeaderTest`'s `ViewCompat.dispatchApplyWindowInsets` pattern): the list viewport extends to the window bottom, and scrolled to the end its last item ends at least inset + 24dp above the window bottom; same for the Feeds column. Keep `compact_contentEndsAtTheTabBar_theInsetIsNotCountedTwice` passing. Manual: on the inner screen, rows visibly scroll under the gesture handle.
