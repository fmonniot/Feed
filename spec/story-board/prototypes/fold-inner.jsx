// Fold inner screen — Android at Medium / Expanded window width.
//
// The Z Fold 8 inner panel is 933×704 dp landscape (Width Expanded) or 704×933 dp
// portrait (Width Medium) — see spec/plans/fold8-display-reference.md. The phone
// layout (bottom tab bar, single pane) is what the cover screen (475×751, Width
// Compact) runs. Past 600dp the app swaps in the layout below:
//
//   Compact   < 600dp   bottom tab bar · one pane · reader pushes over the list
//   Medium    600–839   nav rail (76) · one pane · reader pushes inside the pane
//   Expanded  ≥ 840     nav rail (76) · list (360) + reader (fills)  ← list-detail
//
// Feeds and Settings never split: they are one reading-width column (≤ 640dp,
// centred) next to the rail. Reuses every atom from editorial-mobile.jsx /
// subscriptions.jsx — only the shell is new.

const FOLD_RAIL_W = 76;          // navigation rail
const FOLD_LIST_W = 360;         // article list pane (Expanded)
const FOLD_COL_MAX = 640;        // Feeds / Settings column
const FOLD_EXPANDED_MIN = 840;   // window width at which list-detail kicks in
const FOLD_WORDMARK_NUDGE = 13;   // drops the 15px rail wordmark onto the 30px page title's baseline

const FOLD_TWEAK_DEFAULT = {
  density: 'regular', viewMode: 'list', fontSize: 18,
  refresh: '15m', retention: '90d', serverUrl: 'http://10.0.2.2:3000/',
};

const FOLD_TABS = [
  { id: 'unread',   label: 'Unread',   icon: '◉' },
  { id: 'all',      label: 'All',      icon: '☰' },
  { id: 'subs',     label: 'Feeds',    icon: '⌒' },
  { id: 'settings', label: 'Settings', icon: '◌' },
];

// ── Navigation rail ─────────────────────────────────────────────────
// Same destinations, glyphs and active treatment as the bottom tab bar, stacked
// vertically. `panel` fill, 1px right hairline — it is chrome, so it recedes.
function FoldRail({ tab, setTab, topInset, bottomInset }) {
  const ED_C = React.useContext(EdThemeContext);
  return (
    <div style={{
      flex: `0 0 ${FOLD_RAIL_W}px`, width: FOLD_RAIL_W, height: '100%', boxSizing: 'border-box',
      background: ED_C.panel, borderRight: `1px solid ${ED_C.border}`,
      paddingTop: topInset + 14, paddingBottom: bottomInset + 14, position: 'relative',
      display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', gap: 4,
      fontFamily: edUiFont,
    }}>
      {/* brand mark — the sidebar "Feed." wordmark, small, pinned to the top. Nudged
          down so it sits on the page title's baseline: "Feed." and "Unread" / "Feeds" /
          "Settings" read as one line across the rail edge. The destinations below are
          centred vertically (thumb reach with the unfolded phone held in two hands). */}
      <div style={{
        position: 'absolute', left: 0, right: 0, top: topInset + 14 + FOLD_WORDMARK_NUDGE,
        fontFamily: edSerifFont, fontSize: 15, fontWeight: 500, letterSpacing: '-.01em',
        color: ED_C.ink, display: 'flex', alignItems: 'baseline', justifyContent: 'center', gap: 1,
        lineHeight: 1,
      }}>
        Feed<span style={{ width: 2.5, height: 2.5, borderRadius: '50%', background: ED_C.accent, display: 'inline-block' }} />
      </div>
      {FOLD_TABS.map(it => {
        const active = tab === it.id;
        return (
          <button key={it.id} onClick={() => setTab && setTab(it.id)} style={{
            all: 'unset', cursor: 'pointer', width: '100%', padding: '8px 0',
            display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 3,
            color: active ? ED_C.accent : ED_C.ink3,
          }}>
            <span style={{
              fontSize: 18, fontFamily: edSerifFont, lineHeight: 1,
              padding: '4px 18px', borderRadius: 999,
              background: active ? ED_C.accentSoft : 'transparent',
            }}>{it.icon}</span>
            <span style={{ fontSize: 10, fontWeight: active ? 600 : 500 }}>{it.label}</span>
          </button>
        );
      })}
    </div>
  );
}

// ── Article list pane ───────────────────────────────────────────────
function FoldListPane({ title, subtitle, articles, tweak, unreadSet, markAsRead, selectedId, onOpen,
  topInset, bottomInset, width = null, loading = false }) {
  const ED_C = React.useContext(EdThemeContext);
  return (
    <div style={{
      flex: width ? `0 0 ${width}px` : 1, width: width || undefined, minWidth: 0, height: '100%',
      display: 'flex', flexDirection: 'column', background: ED_C.bg,
      borderRight: width ? `1px solid ${ED_C.border}` : 'none', boxSizing: 'border-box',
    }}>
      <EdMHeader title={title} subtitle={subtitle} topInset={topInset} />
      <div style={{ flex: 1, overflow: 'auto', paddingBottom: bottomInset + 24 }}>
        <EdMPullToRefresh loading={loading} />
        {articles.length === 0 ? (
          <div style={{ padding: '64px 22px', textAlign: 'center', fontFamily: edSerifFont,
            fontStyle: 'italic', fontSize: 16, color: ED_C.ink3 }}>Nothing here yet.</div>
        ) : articles.map(a => (
          <EdMArticleCard key={a.id} a={a} onOpen={onOpen} density={tweak.density} viewMode={tweak.viewMode}
            isUnread={unreadSet.has(a.id)} onMarkRead={markAsRead} selected={a.id === selectedId} />
        ))}
      </div>
    </div>
  );
}

// Expanded, nothing selected — same copy as the web reader pane (READ-6).
function FoldReaderEmpty() {
  const ED_C = React.useContext(EdThemeContext);
  return (
    <div style={{
      flex: 1, minWidth: 0, height: '100%', background: ED_C.bg,
      display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', gap: 10,
    }}>
      <div style={{ fontFamily: edSerifFont, fontSize: 32, color: ED_C.ink2, lineHeight: 1 }}>—</div>
      <div style={{ fontFamily: edSerifFont, fontStyle: 'italic', fontSize: 16, color: ED_C.ink3 }}>
        Select an article to begin reading.
      </div>
    </div>
  );
}

// Feeds / Settings: one centred reading-width column beside the rail. The side
// hairlines only appear when the pane is wider than the column (Expanded): with no
// gutter (Medium, 628dp pane) the left one would double the rail's border and the
// right one would sit on the screen edge.
function FoldColumn({ children, paneWidth }) {
  const ED_C = React.useContext(EdThemeContext);
  const gutters = paneWidth > FOLD_COL_MAX;
  const edge = gutters ? `1px solid ${ED_C.border}` : 'none';
  return (
    <div style={{ flex: 1, minWidth: 0, height: '100%', display: 'flex', justifyContent: 'center', background: ED_C.bg }}>
      <div style={{
        width: '100%', maxWidth: FOLD_COL_MAX, height: '100%', boxSizing: 'border-box',
        borderLeft: edge, borderRight: edge,
        display: 'flex', flexDirection: 'column',
      }}>{children}</div>
    </div>
  );
}

// Snackbar on wide windows: 560dp cap, centred in the content area, 16dp above
// the bottom inset (there is no tab bar to clear).
function FoldSnackbar({ text, action, bottomInset }) {
  const ED_C = React.useContext(EdThemeContext);
  return (
    <div style={{
      position: 'absolute', left: FOLD_RAIL_W, right: 0, bottom: bottomInset + 16, zIndex: 30,
      display: 'flex', justifyContent: 'center', padding: '0 16px', pointerEvents: 'none',
    }}>
      <div style={{
        width: '100%', maxWidth: 560, boxSizing: 'border-box',
        background: ED_C.ink, color: ED_C.panel, borderRadius: 4, padding: '14px 16px',
        fontFamily: edUiFont, fontSize: 13.5, lineHeight: 1.4,
        display: 'flex', alignItems: 'center', gap: 12,
      }}>
        <span style={{ flex: 1 }}>{text}</span>
        {action ? (
          <span style={{ color: ED_C.accent, fontWeight: 500, fontSize: 13, textTransform: 'uppercase',
            letterSpacing: '.04em', flex: '0 0 auto' }}>{action}</span>
        ) : null}
      </div>
    </div>
  );
}

// ── The inner-screen shell ──────────────────────────────────────────
// Static artboards seed it through `initial*` / `snackbar` / `bigState` props;
// the live prototype drives it with its own state.
function FoldInnerPrototype({
  tweak: tweakProp, setTweak: setTweakProp, fontSize, theme = 'paper',
  initialTab = 'unread', initialOpenId = null, initialListHidden = false, listSubtitle = null,
  snackbar = null, bigState = null, subsSheet = null, subsSheetTmp = '', syncing = false,
}) {
  const ED_C = ED_PALETTES[theme] || ED_PALETTES.paper;
  const fold = useFold();
  const expanded = fold.width >= FOLD_EXPANDED_MIN;

  const [localTweak, setLocalTweak] = React.useState(FOLD_TWEAK_DEFAULT);
  const tweak = tweakProp || localTweak;
  const setTweak = setTweakProp || ((k, v) => setLocalTweak(p => ({ ...p, [k]: v })));
  const size = fontSize || Math.max(15, tweak.fontSize - 1);

  const [tab, setTab] = React.useState(initialTab);
  const [openId, setOpenId] = React.useState(initialOpenId);
  // Expanded only: the reader can take the whole content area (⇤ / ⇥). Kept across
  // tab switches; ignored on Medium, where the reader already has the pane to itself.
  const [listHidden, setListHidden] = React.useState(initialListHidden);
  const [loggedIn, setLoggedIn] = React.useState(true);
  const [feeds, setFeeds] = React.useState(FEEDS);
  const [categories, setCategories] = React.useState(() => makeInitialCategories(FEEDS));
  // Opening an article marks it read (FEED-9); the article seeded open is already read.
  const [unreadSet, setUnreadSet] = React.useState(() => new Set(ARTICLES.filter(a => a.unread && a.id !== initialOpenId).map(a => a.id)));
  const markAsRead = (id) => setUnreadSet(prev => { const n = new Set(prev); n.delete(id); return n; });
  const markAsUnread = (id) => setUnreadSet(prev => new Set([...prev, id]));

  if (!loggedIn) return <FoldLogin />;

  const isList = tab === 'unread' || tab === 'all';
  // Expanded keeps the open article in the Unread list (no dot, no ✓) until another
  // one is opened — the web rule (FEED-9). Medium / cover drop it on return.
  const articles = tab === 'all' ? ARTICLES
    : ARTICLES.filter(a => unreadSet.has(a.id) || (expanded && a.id === openId));
  const title = tab === 'all' ? 'All' : 'Unread';
  const subtitle = listSubtitle || (tab === 'all'
    ? `${unreadSet.size} unread · ${ARTICLES.length} total`
    : `${unreadSet.size} articles`);
  const article = ARTICLES.find(a => a.id === openId);
  const openArticle = (id) => { setOpenId(id); markAsRead(id); };
  const goTab = (t) => { setTab(t); if (!expanded) setOpenId(null); };
  const showList = !(expanded && article && listHidden);

  const reader = article ? (
    <div style={{ flex: 1, minWidth: 0, height: '100%', position: 'relative' }}>
      <EdMReaderScreen article={article} fontSize={size} variant="pane"
        onBack={expanded ? null : () => setOpenId(null)} topInset={fold.top}
        onToggleList={expanded ? () => setListHidden(h => !h) : null} listHidden={!showList}
        isUnread={unreadSet.has(article.id)} onMarkUnread={() => markAsUnread(article.id)} />
    </div>
  ) : <FoldReaderEmpty />;

  let content;
  if (bigState) {
    content = bigState;
  } else if (isList) {
    const list = (w) => (
      <FoldListPane title={title} subtitle={subtitle} articles={articles} tweak={tweak}
        unreadSet={unreadSet} markAsRead={markAsRead} selectedId={expanded ? openId : null}
        onOpen={openArticle} topInset={fold.top} bottomInset={fold.bottom} width={w} loading={syncing} />
    );
    content = expanded
      ? <React.Fragment>{showList ? list(FOLD_LIST_W) : null}{reader}</React.Fragment>
      : (article ? reader : list(null));
  } else if (tab === 'subs') {
    content = (
      <FoldColumn paneWidth={fold.width - FOLD_RAIL_W}>
        <SubsMobile feeds={feeds} setFeeds={setFeeds} categories={categories} setCategories={setCategories}
          topInset={fold.top} initialSheet={subsSheet} initialTmp={subsSheetTmp} />
      </FoldColumn>
    );
  } else {
    content = (
      <FoldColumn paneWidth={fold.width - FOLD_RAIL_W}>
        <EdMSettingsScreen topInset={fold.top} tweak={tweak} setTweak={setTweak} onLogout={() => setLoggedIn(false)} />
      </FoldColumn>
    );
  }

  return (
    <EdThemeContext.Provider value={ED_C}>
      <div style={{ position: 'absolute', inset: 0, display: 'flex', background: ED_C.bg, overflow: 'hidden',
        '--fold-content-left': `${FOLD_RAIL_W}px` }}>
        <FoldRail tab={tab} setTab={goTab} topInset={fold.top} bottomInset={fold.bottom} />
        <div style={{ flex: 1, minWidth: 0, height: '100%', display: 'flex' }}>{content}</div>
        {snackbar ? <FoldSnackbar text={snackbar.text} action={snackbar.action} bottomInset={fold.bottom} /> : null}
      </div>
    </EdThemeContext.Provider>
  );
}

// ── Login, inner screen ─────────────────────────────────────────────
// Same screen as the phone login, held to a 440dp column and vertically centred
// instead of stretching to the panel width (the cover layout would otherwise
// render an ~890dp-wide form here). With the keyboard up the column top-aligns
// and scrolls inside the space left above it, so the fields and Sign in stay
// visible. FOLD_IME_INNER is a stand-in: the inner IME height was not measured.
const FOLD_IME_INNER = 300;
function FoldLogin({ authError = false, keyboard = false }) {
  const T = ED_PALETTES.paper;
  // Keyboard up: the scroll area runs from under the status bar to the top of the
  // IME and is scrolled to its end, so the focused password field and Sign in sit
  // just above the keyboard (Compose: imePadding + verticalScroll + bring-into-view).
  const scroller = React.useRef(null);
  React.useEffect(() => { if (keyboard && scroller.current) scroller.current.scrollTop = scroller.current.scrollHeight; }, [keyboard]);
  return (
    <div style={{ position: 'absolute', inset: 0, background: T.panel }}>
      <div ref={scroller} style={{ position: 'absolute', left: 0, right: 0,
        top: keyboard ? FOLD_TOP_INNER : 0, bottom: keyboard ? FOLD_IME_INNER : 0,
        display: 'flex', justifyContent: 'center', alignItems: 'flex-start', overflow: keyboard ? 'auto' : 'hidden' }}>
        <div style={{ width: '100%', maxWidth: 440, height: keyboard ? 'auto' : '100%', paddingBottom: keyboard ? 16 : 0 }}>
          <LoginMobile theme="paper" topInset={keyboard ? 0 : FOLD_TOP_INNER} authError={authError} centered={!keyboard} />
        </div>
      </div>
      {keyboard ? (
        <div style={{ position: 'absolute', left: 0, right: 0, bottom: 0, height: FOLD_IME_INNER, overflow: 'hidden' }}>
          <AndroidKeyboard />
        </div>
      ) : null}
    </div>
  );
}

// ── Static artboard wrappers ────────────────────────────────────────
const FoldInnerUnread      = () => <FoldInnerPrototype initialOpenId="a02" />;
const FoldInnerNoSelection = () => <FoldInnerPrototype />;
const FoldInnerListHidden  = () => <FoldInnerPrototype initialOpenId="a02" initialListHidden />;
const FoldInnerFeeds       = () => <FoldInnerPrototype initialTab="subs" />;
const FoldInnerSettings    = () => <FoldInnerPrototype initialTab="settings" />;
const FoldInnerMoveSheet   = () => (
  <FoldInnerPrototype initialTab="subs"
    subsSheet={{ type: 'move', feed: FEEDS.find(f => f.id === 'garden') }} subsSheetTmp="Craft" />
);
const FoldInnerOffline = () => (
  <FoldInnerPrototype initialOpenId="a02" listSubtitle="24 articles · cached"
    snackbar={{ text: "You're offline. Showing cached articles.", action: 'Retry' }} />
);
const FoldInnerServerDown = () => (
  <FoldInnerPrototype listSubtitle="Last sync failed"
    bigState={
      <EdgeMBigState bottomPad={40}
        eyebrow="ERR · CONN_REFUSED" title="Couldn't reach the server."
        body="Your cached articles are still here to read. We'll keep trying in the background."
        primary="Retry now" secondary="Server settings" />
    } />
);

// ── Pattern keys (notes artboards) ──────────────────────────────────
function FoldKeyCard({ eyebrow, title, children }) {
  const C = ED_PALETTES.paper;
  return (
    <div style={{
      width: '100%', height: '100%', background: C.panel, padding: '30px 34px', boxSizing: 'border-box',
      fontFamily: edSerifFont, color: C.ink, display: 'flex', flexDirection: 'column', gap: 14,
      overflow: 'auto', border: `1px solid ${C.border}`,
    }}>
      <div style={{ fontSize: 11, letterSpacing: '.12em', textTransform: 'uppercase', color: C.ink3, fontFamily: edUiFont }}>{eyebrow}</div>
      <h2 style={{ fontSize: 22, fontWeight: 500, letterSpacing: '-.015em', margin: 0, lineHeight: 1.2 }}>{title}</h2>
      {children}
    </div>
  );
}

function FoldKeyTable({ rows, head }) {
  const C = ED_PALETTES.paper;
  const cell = { padding: '9px 10px 9px 0', verticalAlign: 'top', borderTop: `1px solid ${C.border}` };
  return (
    <table style={{ width: '100%', borderCollapse: 'collapse', fontFamily: edUiFont, fontSize: 12.5, color: '#3a4150', lineHeight: 1.45 }}>
      <thead>
        <tr>{head.map(h => (
          <th key={h} style={{ textAlign: 'left', fontWeight: 500, fontSize: 10, letterSpacing: '.1em',
            textTransform: 'uppercase', color: C.ink3, padding: '0 10px 6px 0' }}>{h}</th>
        ))}</tr>
      </thead>
      <tbody>
        {rows.map((r, i) => (
          <tr key={i}>{r.map((c, j) => (
            <td key={j} style={{ ...cell, fontFamily: j === 0 ? 'ui-monospace, monospace' : edUiFont,
              fontSize: j === 0 ? 11 : 12.5, color: j === 0 ? C.ink3 : '#3a4150' }}>{c}</td>
          ))}</tr>
        ))}
      </tbody>
    </table>
  );
}

function FoldSizeClassKey() {
  return (
    <FoldKeyCard eyebrow="Z Fold 8 · window size classes" title="Layout follows the window width, not the device.">
      <FoldKeyTable head={['Width', 'Where', 'Navigation', 'Content']} rows={[
        ['< 600dp · Compact', 'Cover 475×751', 'Bottom tab bar', 'One pane. Reader pushes over the list and hides the bar.'],
        ['600–839dp · Medium', 'Inner portrait 704×933', 'Nav rail, 76dp', 'One pane beside the rail. Reader pushes inside the pane; the rail stays.'],
        ['≥ 840dp · Expanded', 'Inner landscape 933×704', 'Nav rail, 76dp', 'Article list 360dp + reader fills the rest; ⇤ hides the list so the reader takes the whole area (text capped at 600dp).'],
      ]} />
      <FoldKeyTable head={['Surface', 'Medium / Expanded behaviour']} rows={[
        ['Feeds, Settings', 'One column ≤ 640dp, centred beside the rail. Never split.'],
        ['Bottom sheets', '≤ 560dp wide, centred in the content area; the scrim covers the whole window, rail included.'],
        ['Snackbar', '≤ 560dp, centred in the content area, 16dp above the bottom inset.'],
        ['Big state', 'Replaces list + reader; rail stays.'],
        ['Login', '440dp column, centred both ways; top-aligned and scrollable while the keyboard is up.'],
      ]} />
      <div style={{ fontFamily: edUiFont, fontSize: 12, color: '#4a5160', lineHeight: 1.5 }}>
        Insets (gesture navigation): status bar 42dp cover / 40dp inner, bottom 15dp on both. Only the cover has a
        cutout (punch-hole, inside the status bar). Half-folded / flex posture is not designed.
      </div>
    </FoldKeyCard>
  );
}

function FoldContinuityKey() {
  return (
    <FoldKeyCard eyebrow="Z Fold 8 · fold / unfold" title="Folding never loses your place.">
      <FoldKeyTable head={['From', 'To', 'Result']} rows={[
        ['Cover · reader open on X', 'Inner landscape', 'List + reader, X selected and its row highlighted.'],
        ['Cover · reader open on X', 'Inner portrait', 'Reader X pushed inside the pane, ‹ feed back to list.'],
        ['Cover · list', 'Inner landscape', 'List + empty reader ("Select an article to begin reading.").'],
        ['Inner landscape · X open, list hidden', 'Cover / inner portrait', 'Reader X pushed (‹ feed back to list). Unfolding or rotating back restores the hidden list.'],
        ['Inner landscape · X selected', 'Cover', 'List with reader X pushed on top; back returns to the list.'],
        ['Inner landscape · nothing selected', 'Cover', 'List.'],
        ['Inner portrait ↔ landscape', '—', 'Same article, same tab; only the pane arrangement changes.'],
      ]} />
      <div style={{ fontFamily: edUiFont, fontSize: 12, color: '#4a5160', lineHeight: 1.5 }}>
        Preserved across every fold, unfold and rotation: active tab, selected article, list scroll position, reader
        scroll position, list hidden / shown, font size, density, and any open sheet.
      </div>
    </FoldKeyCard>
  );
}

Object.assign(window, {
  FoldInnerPrototype, FoldLogin, FoldRail,
  FoldInnerUnread, FoldInnerNoSelection, FoldInnerListHidden, FoldInnerFeeds, FoldInnerSettings,
  FoldInnerMoveSheet, FoldInnerOffline, FoldInnerServerDown,
  FoldSizeClassKey, FoldContinuityKey,
  FOLD_RAIL_W, FOLD_LIST_W, FOLD_COL_MAX, FOLD_EXPANDED_MIN,
});
