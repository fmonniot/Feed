**Date:** 2026-11-30 19:33 PST
**Updated:** 2026-11-30 21:11 PST

**Status:** phases 1–8 (#137–#144) landed as one stacked series, PRs #327–#333 plus the docs PR (#144). The conventions the work established (per-layout testing, fold-safe state) are in [CONTRIBUTING.md](../../CONTRIBUTING.md); the deviations found along the way were written back into VISUAL_SPEC.md / FEATURES.md or listed as open visual deviations in the #144 PR.

# Galaxy Z Fold 8 — adaptive layout implementation plan

Implements the Android side of branch `docs/fold8-storyboard-spec` (commits `03309c58`, `c638691a`): the cover/inner-screen rules in [VISUAL_SPEC.md](../VISUAL_SPEC.md) §Mobile layout (Android · Galaxy Z Fold 8) and §Mobile (Android) · Inner screen, and the behaviour in [FEATURES.md](../FEATURES.md) NAV-2…NAV-6, FEED-9, READ-6. Geometry source: [fold8-display-reference.md](fold8-display-reference.md). Visual reference: the **Fold 8 · Inner screen** sections of [story-board/index.html](../story-board/index.html) (`prototypes/fold-inner.jsx`).

Web is untouched. Server is untouched.

## What the spec asks for (summary)

| Width | Layout | Nav | Unread / All | Feeds / Settings |
|---|---|---|---|---|
| < 600dp (cover, 475) | **Compact** | Bottom tab bar (today's) | Reader pushes over the list, tab bar hidden | Full width (today's) |
| 600–839dp (inner portrait, 704) | **Medium** | 76dp rail | One pane; reader pushes *inside* the pane, rail stays; rail tap closes reader | 640dp centred column, no side hairlines |
| ≥ 840dp (inner landscape, 933) | **Expanded** | 76dp rail | List 360dp + reader pane; selected row highlighted; `⇤`/`⇥` hides/shows list (NAV-6) | 640dp centred column with side hairlines |

Plus: sheets and snackbars capped at 560dp and centred in the content area right of the rail (scrim covers the rail); login 440dp column centred both ways, top-aligned and scrolling with the keyboard up; edge-to-edge insets (`top-inset + 14` headers, bottom inset on scroll areas); fold/unfold/rotate preserves tab, selected article, list + reader scroll, list-hidden state, font size, open sheet (NAV-5).

## Where the code is today

- No window-size awareness anywhere in `app/src/main` (confirmed in the display reference).
- [MainActivity.kt](../../app/src/main/java/eu/monniot/feed/MainActivity.kt): outer `NavHost` with `login`, `main` (the tab shell), `reader/{articleId}` (pushed over the shell) and `parse-error/{feedId}`. The reader looks its article up in `viewModel.articleItems` (the *current page window of the current filter*). No `android:configChanges` in the manifest, so every fold/rotate is an Activity recreation.
- [MainTabShell.kt](../../app/src/main/java/eu/monniot/feed/ui/shell/MainTabShell.kt): `Scaffold(topBar = per-tab header, bottomBar = FeedTabBar)` around an inner tab `NavHost`. Tapping a row calls `markAsRead` + `outerNavController.navigate("reader/$id")`. The shell itself has no Robolectric coverage (needs a real `FeedViewModel`).
- **Selection/FEED-9 already half exists.** Shared `FeedViewModel.selectedArticleId` + `ArticleFilter.UnreadOnly(keepArticleId)` keep the open article in Unread (web uses it); Android `FeedScreen` already calls `selectArticle(id)` on tap and filters with `selectedArticleId`, and the reader's back clears it. So "selected ⇔ a reader is showing" is already the invariant on Compact.
- [ArticleRow.kt](../../app/src/main/java/eu/monniot/feed/ui/feed/ArticleRow.kt) `isSelected` means **multi-select** (ticket #9), not "open in reader". The list-detail highlight is new.
- `FeedScreenContent` creates its `LazyListState` deep inside a branch (FeedScreen.kt:346); the reader uses a local `rememberScrollState()` and a local `remember(fontSize)` font-size cycle (not persisted, not saveable).
- `TabScreenHeader` and `FeedsSearchTopBar` pad with `WindowInsets.systemBars`, which also adds the 15dp **bottom** inset (and any side insets) to a top header; the spec wants status-bar top only.
- `FeedBottomSheet` is a full-screen `Dialog` with a bottom-aligned full-width `Column`; snackbars are `SnackbarHost`s inside `FeedScreen` and `SubscriptionsScreen`.
- `LoginScreen` is a full-width scrolling `Column` with `systemBarsPadding()`; no width cap, no IME handling.

## Key design decisions

1. **One layout enum, derived from window width, provided as a CompositionLocal.** `enum class WindowLayout { Compact, Medium, Expanded }` + pure `windowLayoutFor(widthDp: Int)` (600 / 840 breakpoints). Provided at the top of `setContent` from `currentWindowAdaptiveInfo().windowSizeClass` (add `androidx.compose.material3.adaptive:adaptive`) or from `LocalWindowInfo.current.containerSize` — either is fine; the pure function is what's tested. A `LocalWindowLayout` lets Robolectric tests force a layout without qualifiers, and lets leaf components (sheet, snackbar, login) read it without prop drilling. Also expose `LocalContentStartInset` (76dp under the rail, 0 otherwise) so sheets/snackbars can centre on the content area.

2. **Hand-roll the rail and list-detail; don't use `NavigationSuiteScaffold` / `ListDetailPaneScaffold`.** The rail's exact chrome (76dp, wordmark on the title baseline, vertically centred destinations, pill styling identical to the tab bar), the fixed 360dp list, the hide-list toggle and the "no animation" rule are all cheaper to write as a `Row` than to bend the Material scaffolds to. The adaptive library is used only for the size class.

3. **The open article is VM state, not a nav route.** Replace the outer `reader/{articleId}` route with "`selectedArticleId != null` ⇒ a reader is showing", rendered by whichever layout is active:
   - Compact: full-screen reader drawn over the shell (tab bar hidden); back clears selection.
   - Medium: reader replaces the list inside the pane; `‹` / back / rail tap clears selection.
   - Expanded: reader pane shows it; selection survives tab switches; opening another article replaces it (and lets the previous one drop out of Unread — already how `keepArticleId` works).

   This is what makes NAV-5 fall out naturally: the same VM value is rendered differently after a fold, instead of trying to translate a back stack between layouts. The VM survives recreation (`by viewModels`). `parse-error/{feedId}` stays an outer route.

4. **Look the reader's article up by id, not in the current page window.** In Expanded the article stays open while the user moves between Unread and All (single shared selection, as in the story board's `openId`), and after a fold the window may not contain it yet. Add `selectedArticle: StateFlow<ArticleItem?>` to the shared VM, backed by a new `ArticleStore.observeArticle(id: Int): Flow<Article?>`. The store has no by-id read today ([ArticleStore.kt](../../shared/src/commonMain/kotlin/eu/monniot/feed/shared/sync/ArticleStore.kt)), so this adds a Room impl ([RoomArticleStore.kt](../../app/src/main/java/eu/monniot/feed/store/RoomArticleStore.kt) + a DAO query) and a web impl ([IndexedDbArticleStore.kt](../../web/src/jsMain/kotlin/eu/monniot/feed/web/data/IndexedDbArticleStore.kt)), plus any test fakes implementing the interface.

5. **Hoist anything that must survive a fold to a composition position that doesn't depend on the layout.** Activity recreation restores `rememberSaveable` by composition position, so state created inside a layout-specific branch is lost when the branch changes. Hoist to the top of the shell (above the `when (layout)`):
   - per-tab `LazyListState`s for Unread and All (`rememberSaveable(saver = LazyListState.Saver)`), passed into `FeedScreenContent`;
   - the reader `ScrollState`, keyed by article id (`rememberSaveable(selectedId)`);
   - `listHidden: Boolean` (`rememberSaveable`);
   - the inner tab `NavHost`/`NavController` (already hoisted) — keep the `NavHost` at the same parent chain in every layout, toggling only the chrome around it.
   Open sheets are currently `remember`-based booleans in the shell; promote the ones that must survive (NAV-5 says "any open sheet") to `rememberSaveable`.

6. **Split a stateless, testable shell.** `MainTabShell` stays the VM-wired entry point; the layout lives in a stateless `AdaptiveShellContent(layout, currentTab, selectedArticle, listHidden, callbacks, slots…)` that Robolectric can render with fixtures (same pattern as `FeedScreenContent` / `SubscriptionsScreenContent`). This removes the "MainTabShell has no coverage" gap for everything new.

## Phases

Each phase is independently shippable, ends with named tests, and is one PR. Filed as tickets in [TICKETS.md](../../TICKETS.md) and tracked in [NEXT.md](../../NEXT.md) Tier 2 · *Galaxy Z Fold 8 adaptive layout*:

| Phase | Ticket |
|---|---|
| 1 — Foundations | #137 |
| 2 — Reader as VM state | #138 |
| 3 — Rail + centred column | #139 |
| 4 — List-detail | #140 |
| 5 — Hide list | #141 |
| 6 — Fold continuity + font-size picker | #142 |
| 7 — Sheets, snackbars, big states, login | #143 (only needs #139) |
| 8 — Docs | #144 |

### Phase 1 — Foundations: layout class + inset fixes (Compact visible changes only)

- Add `WindowLayout`, `windowLayoutFor`, `LocalWindowLayout`, `LocalContentStartInset` (new `ui/shell/WindowLayout.kt`) and provide them in `MainActivity`.
- `TabScreenHeader`, `FeedsSearchTopBar`: `WindowInsets.systemBars` → `WindowInsets.statusBars` (keeps `top-inset + 14`, drops the stray 15dp bottom). Check `RawResponseInspectorScreen` and `ReaderTopBar` already use `statusBars`.
- Tab bar: bottom padding = navigation-bar inset (already true via `windowInsetsPadding(navigationBars)`); confirm nothing still hard-codes 30dp.
- Scroll areas (article list, Feeds, Settings): bottom content padding = bottom inset + existing clearance.

Tests:
- New `WindowLayoutTest`: boundaries 599/600/839/840 and the Fold sizes 475 → Compact, 704 → Medium, 933 → Expanded.
- Extend `TabScreenHeaderTest`: header height no longer includes a bottom system-bar inset (Robolectric with a non-zero fake inset via `WindowInsets` override, or assert the modifier chain uses top-only insets through a measured height comparison).
- Manual: on the cover, header top gap = status bar + 14dp, last list row clears the tab bar.

### Phase 2 — Reader as VM state (no visual change on Compact)

- Shared VM: `openArticle(id)` (= `selectArticle(id)` + `markAsRead(id)`), `closeArticle()` (= `selectArticle(null)`), `selectedArticle: StateFlow<ArticleItem?>` (decision 4).
- `MainActivity`: delete the `reader/{articleId}` route. `MainTabShell` renders `ReaderScreen` full-screen over the shell when `layout == Compact && selectedArticle != null`, hides the tab bar, and wires `BackHandler` → `closeArticle()`.
- Keep the existing pop-before-clear subtlety moot: no route to pop any more.

Tests:
- Shared (`:shared:allTests`): `openArticle` marks read and selects; `closeArticle` clears and lets the article drop out of `UnreadOnly`; `selectedArticle` resolves an article that is *not* in the current page window / filter.
- Store tests for `observeArticle`: `RoomArticleStoreTest` (present, missing, emits on read-state change) and the web store's equivalent under `:web:jsTest`.
- Robolectric `AdaptiveShellCompactTest` (on `AdaptiveShellContent`): with a selection the reader is shown and the tab bar is gone; back clears selection and the list returns (READ-1b/READ-1c regression).
- Existing `ReaderScreenTest`, `FeedScreenTest` still pass.

### Phase 3 — Navigation rail + centred Feeds/Settings column (Medium & Expanded)

- `FeedNavRail` (new, next to `FeedTabBar`): 76dp, `panel`, 1px right border, top padding `top-inset + 14`, bottom `bottom-inset + 14`; "Feed." wordmark (serif 15/500, −0.01em, accent dot — reuse/scale `FeedWordmark`) placed on the page title's baseline (13dp below the top padding); four destinations vertically centred, same glyphs/colours/pill/weights as the tab bar (landed as a shared `NavDestinationItem`; the review-polish PR then gave the rail its own compact `RailDestinationItem` at the story board's sizing: 18dp glyph, 10sp label, ~57dp per item). The rail never hides.
- Shell chooses `bottomBar = FeedTabBar` (Compact) or `Row { FeedNavRail; content }` (Medium/Expanded), with the `NavHost` at the same parent chain (decision 5). Set `LocalContentStartInset = 76.dp` under the rail.
- Feeds and Settings: wrap header + body in a `widthIn(max = 640.dp)` column centred in the space right of the rail; draw 1px left/right hairlines **only when** the available width > 640dp (Expanded), none in Medium.

Tests:
- Robolectric `AdaptiveShellRailTest` (forced `LocalWindowLayout`): Medium/Expanded show the rail and no tab bar, Compact the reverse (NAV-2/NAV-3 chrome); active destination styling matches the tab bar's; tapping each destination switches content.
- Robolectric with `@Config(qualifiers = "w933dp-h704dp-land")` and `"w704dp-h933dp-port"`: Feeds column width = 640dp and centred; hairlines present at 933, absent at 704.
- Visual: compare against story-board artboards (see Verification).

### Phase 4 — Unread / All in Medium and Expanded (list-detail, FEED-9, READ-6)

- `ArticleRow`: new `isOpen: Boolean` (distinct from multi-select `isSelected`): `panel` background + 2px accent left bar; `✓` and unread dot hidden (follows from it being read).
- `ReaderScreen` gains a `variant`:
  - `Push` (Compact; today's): `‹ {feed}` back, 24/24/80 body padding, bottom border.
  - `PaneWithBack` (Medium): same top bar, body 32/32/56, text column `widthIn(max = 600.dp)` centred.
  - `SideBySide` (Expanded): no back; `⇤`/`⇥` reader-shape button + feed name in sans 14 `ink2` plain text; **no** top-bar bottom border; body 32/32/56 with the 600dp cap.
  Fix the top-bar glyph drift while here (`← ` → `‹ `, per spec).
- Expanded: `Row { list pane 360dp with 1px right border; reader pane fill }`. Reader pane empty state when nothing is selected: em-dash + "Select an article to begin reading." (READ-6; reuse the web copy). Nothing auto-selected. List scroll bottom padding `bottom-inset + 24` (no tab bar).
- Medium: one pane; list or `PaneWithBack` reader.
- Tab switching: Expanded keeps the selection; Medium closes the reader (clears selection) on a rail tap; mark-read via `✓` never selects.
- System back in Expanded with the list shown and an article open: **normal back behaviour** (whatever back does on that tab without a selection — leave the tab / the app). Back does not clear the selection. The only extra back handler in Expanded is NAV-6's "show the hidden list".
- Multi-select (ticket #9) in list-detail: long-press mode still works in the list pane; `isSelected` (checkbox) wins over `isOpen` styling when both apply.

Tests (Robolectric on `AdaptiveShellContent` + `FeedScreenContent`, mirroring `scripts/shots/fold-interaction.mjs` checks):
- Expanded: READ-6 empty state on arrival; tapping a row shows it in the reader while the list stays; the row is highlighted with no `✓`; opening a second article drops the first from Unread and decrements the count (FEED-9); rail round-trip to Feeds keeps the selection (NAV-3).
- Medium: tap → reader with `‹ {feed}`, list gone, no hide-list button; `‹` returns to the list without the opened article; rail tap with a reader open lands on the destination with selection cleared (NAV-4).
- `ArticleRowTest`: `isOpen` renders the accent bar/panel background and hides `✓`.
- `ReaderScreenTest`: per variant, presence of back vs hide-list button and the 600dp cap (measure the text column in a 857dp-wide host).

### Phase 5 — Hide list (NAV-6)

- `listHidden` hoisted saveable (decision 5); effective only when `layout == Expanded && selectedArticle != null` (`showList = !(expanded && selected && listHidden)`).
- `⇤` sets it, `⇥` clears it; `BackHandler(enabled = expanded && selected && listHidden)` clears it. Reader fills everything right of the rail with the 600dp column centred. No animation, no swipe.
- The flag is **not** cleared on fold: on Compact/Medium it's ignored; back in Expanded it applies again.

Tests: Robolectric `HideListTest` — hide → list gone, reader stays; rail round-trip keeps it hidden and the button reads "Show list"; `⇥` restores the list with the same first-visible item and X still highlighted; system back also restores; no `⇤` when nothing is selected.

### Phase 6 — Fold continuity (NAV-5)

- Finish the hoisting in decision 5: list states and reader scroll state above the layout switch; `FeedScreenContent` takes `listState` as a parameter (default `rememberLazyListState()` keeps previews/tests working).
- **Font size — fix READ-3 properly.** Today `ReaderScreen`'s `Aa` cycles 14 → 18 → 22 in a local `remember(fontSize)`: never persisted, lost on a fold. Replace it with the spec's font-size popover (VISUAL_SPEC §Mobile (Android) · Reader: anchored `top: top-inset + 42`, right 16; otherwise the desktop picker's options and styling, 14–24 in fixed steps) bound to `prefs.fontSize`; selecting a value calls the existing `FeedViewModel.updateFontSize(value)` (persists via `UserPrefs.setFontSize` and republishes `prefs`), and the reader body re-renders from `prefs.fontSize`. No local font-size state remains in the reader, so NAV-5 is satisfied by the prefs flow. In the Expanded side-by-side reader the popover anchors to the reader pane's top-right, not the window's. The popover's open state is `rememberSaveable`.
- Promote the shell's sheet booleans (`showAddFeedDialog`, `showNewCategorySheet`, mark-all confirm) to `rememberSaveable`; sheets that hold a selected feed need their key saved too.

Tests:
- `ReaderScreenTest`: `Aa` opens the picker showing the current `fontSize` as active; choosing a value invokes the update callback with it and the body text size follows the new prefs value (READ-3, READ-4); the old cycle behaviour is gone.
- Shared `:shared:allTests`: `updateFontSize` persists and emits on `prefs` (add if not already covered), including clamping outside 14..24.
- `StateRestorationTester` around `AdaptiveShellContent` with a mutable `layout`: emulate save → switch layout → restore for each row of the VISUAL_SPEC *Fold continuity* table (cover-reader → landscape: X selected and highlighted; → portrait: reader in pane; landscape-selected → cover: reader pushed, back returns to list; landscape hidden-list → cover → landscape: still hidden). Assert list first-visible index and reader scroll value survive.
- One end-to-end Robolectric `ActivityScenario` test that changes qualifiers (`RuntimeEnvironment.setQualifiers("w933dp-h704dp-land")` then `"w475dp-h751dp-port"`) and `recreate()`s, to prove the real recreation path — keep it to one scenario; it needs a VM with a fake repository, so reuse the integration fixtures if wiring a real VM is simpler.
- Manual on the device: fold/unfold/rotate with a reader open mid-scroll.

### Phase 7 — Sheets, snackbars, big states, login on the inner screen

- `FeedBottomSheet`: when layout ≠ Compact, the sheet column is `widthIn(max = 560.dp)`, centred in the content area (`padding(start = LocalContentStartInset)` on the alignment box); the scrim stays full-window (it already is — the Dialog is full-screen).
- Snackbars (`FeedScreen`, `SubscriptionsScreen` hosts, `FeedSnackbar`): Medium/Expanded → `widthIn(max = 560.dp)` centred in the content area, 16dp above the bottom inset; Compact unchanged (16dp above the tab bar). In Expanded the list's snackbar host should sit at the shell level (centred on the content area, not the 360dp list pane) — move the host up or provide it via a CompositionLocal.
- Big mid-pane states: replace the list **and** reader panes in Expanded (rail stays); same 320dp text column, vertically centred. **Moved to Phase 4 (#140)**: the panes they replace only exist there.
- `LoginScreen`: non-Compact → `widthIn(max = 440.dp)` column centred horizontally and vertically on `panel`. With the IME visible (both panels): stop centring, top-align, `imePadding()`, and bring the focused field + Sign in into view (`BringIntoViewRequester` on focus).

Tests:
- `FeedBottomSheet`: Robolectric at `w933dp` — sheet width 560dp, horizontal centre = 76 + (933 − 76)/2; at `w475dp` full width.
- `FeedSnackbarTest`: same width/centre assertions at Expanded.
- `LoginScreenTest`: at `w933dp-h704dp-land` the form is 440dp wide and vertically centred; with a forced IME inset the Sign in button's bottom is above the IME top.
- `BigMidPaneStateTest`: Expanded renders one state spanning list + reader area (with #140).

### Phase 8 — Docs and backlog

- Update [CONTRIBUTING.md](../../CONTRIBUTING.md) pitfalls: how to test per layout (forced `LocalWindowLayout` vs. Robolectric qualifiers), and that fold-surviving state must be hoisted above the layout switch.
- Close the tickets filed per phase; record any deviations back into VISUAL_SPEC/FEATURES (behaviour wins).

## Verification

- Per phase: the named tests, then `./gradlew :app:testDebugUnitTest` (0 failures; 2 known `@Ignore`), `:shared:allTests` for phases touching the shared VM/store, and `:web:jsTest` for Phase 2 (the `ArticleStore` interface gains `observeArticle`).
- Visual loop (per memory: screenshot vs. reference before "done"): capture the story-board references with `scripts/shots/ref-shots.mjs` (now includes `paper-inner-landscape`, `paper-inner-portrait`, `login-inner`) and compare against device screenshots on the Fold 8 — `adb exec-out screencap -d <physical id> -p` with the cover/inner IDs in [fold8-display-reference.md](fold8-display-reference.md). Point the debug build at a reachable server (the default `10.0.2.2` only works from the emulator).
- An Android emulator profile at 475×751 / 933×704 @ 420dpi is a usable fallback for screenshots when the phone isn't attached.

## Out of scope (spec says not designed)

Half-folded (flex) posture, split-screen / multi-window sizes other than the three widths, the edge-panel handle, animations of any kind, swipe gestures for hiding the list, a two-pane Feeds screen.

## Decisions (2026-11-30, with the maintainer)

1. **Back in Expanded with the list shown and an article open** → normal back behaviour; back does not clear the selection (Phase 4).
2. **Font size** → fix READ-3 in Phase 6: replace the local `Aa` cycle with the popover picker bound to `UserPrefs.fontSize` via `updateFontSize`.
3. **`selectedArticle` lookup** → add `ArticleStore.observeArticle(id)` with Room and IndexedDB implementations (decision 4, Phase 2).

## Still to verify during implementation

- **Selection on logout** — `selectedArticleId` and `listHidden` must be cleared on logout (probably covered by the existing logout wipe of VM state; add a shared test if not).
- When Phase 6 adds a FEATURES.md-level behaviour change for the picker on Android (READ-3 is already `both`), update any Android-specific note in FEATURES.md that still describes the cycle.
