# Article rendering — inventory of problematic cases

**Date:** 2026-12-02 15:50 PST
**Status:** first pass (Claude), ready for the owner's own additions.

Purpose: a reference list of real-world article shapes that the Android reader and the web reader handle badly (or that we have not verified), taken from the production database. This is an *inventory*, not a plan: nothing here has been fixed, and the "Suggested direction" lines are only hints for whoever picks a case up.

## How this was built

- **Data:** `prod.db` snapshot downloaded 2026-12-02: 7,291 articles from 127 feeds; 7,170 have non-empty `content`.
- **Renderers examined:**
  - Android: `htmlToContentSegments` in [ReaderScreen.kt](../app/src/main/java/eu/monniot/feed/ui/reader/ReaderScreen.kt) (Jsoup → `AnnotatedString`/image segments, small hand-written allowlist).
  - Web: `sanitizeHtml` in [HtmlSanitizer.kt](../web/src/jsMain/kotlin/eu/monniot/feed/web/ui/feed/HtmlSanitizer.kt) (regex allowlist, result injected as raw HTML) + `[data-reader-body]` rules in `tokens.css`.
  - List/metadata: `excerpt()` / `minutesToRead()` in [Excerpt.kt](../shared/src/commonMain/kotlin/eu/monniot/feed/shared/util/Excerpt.kt), title/date mapping in `FeedRepository.kt`.
- **Confidence markers** used on every case:
  - ✅ **Verified** — I ran the real Android `htmlToContentSegments` on a minimal snippet (throwaway JVM test, since deleted) and saw the output.
  - 📖 **Code-read** — derived from reading the code; not executed. Web-side claims are all of this kind (the sanitizer was not run).
  - 🔍 **Needs eyes** — depends on layout/device behaviour (what it actually *looks* like); needs a screenshot or device check.
- **Counts** are "articles / feeds" in this snapshot and come from regex scans of the stored HTML, so treat them as ±a few percent. Article IDs are `articles.id` in `prod.db`.
- Perf measurements (case AR-33) must be taken on CI, not on the shared local box.

## Implementation progress tracker

**Started:** 2026-12-02 15:59 PST. **Branch:** `docs/article-rendering-cases` (all work stays on this branch).

**Protocol (read this first if resuming after an interruption):**
- One category at a time, strictly sequential: A → B → C → D. One subagent per category does the work; when it finishes, a code review runs on the category's commits and review fixes land as extra commits (`fix(reader): … (review of category X)`).
- One commit per AR item, message prefix `fix(reader): AR-NN …`. The commit that implements an AR item also flips its status below (same commit), so `git log` and this table never disagree.
- Every commit needs a named, re-runnable test (see CLAUDE.md "Testing requirement"). Visual-only parts are flagged as manual verification.
- Status values: `todo` · `in progress` · `done <short-sha>` · `deferred (reason)` · `wont-fix (reason)`.
- Category status: `todo` · `in progress` · `implemented` · `reviewed`.

**Deferred by decision (owner, 2026-12-02):** AR-18, AR-20, AR-26, AR-27 and the "Related, but not rendering" notes are not worked on; AR-33 needs CI measurements, so it is deferred to a CI session. AR-31 is folded into AR-21.

| Category | Items | Status |
|---|---|---|
| A. Block structure | AR-01 … AR-07 | reviewed |
| B. Inline formatting and links | AR-08 … AR-11, AR-14 | reviewed |
| C. Images and media | AR-12, 13, 15, 16, 17, 19 | reviewed |
| D. Content, metadata, list-level | AR-21 … AR-25, 28 … 32 | in progress |

| ID | Status | Notes |
|---|---|---|
| AR-01 | done 14481ca9 | Android: lazy block separation in `htmlToContentSegments` (`ensureBreak`/`pendingNl`; `div`/`center`/`dt`/`dd`/`summary`/`address` = line break, `section`/`article`/`header`/`footer`/`nav`/`aside`/`main`/`figure`/`figcaption`/`details`/`dl` = paragraph gap; consecutive breaks collapse; blank source-formatting text nodes at block boundaries dropped; text segments no longer end in trailing newlines). Web: `rewriteTags` keeps those containers as attribute-less elements (still flattened to lines inside `<pre>`), margin rule for section-likes in tokens.css. Tests: `ReaderBlockStructureTest.ar01_*` (Android), `ReaderPaneBlockStructureTest.ar01_*` (web). Manual check needed: spacing look on web. |
| AR-02 | done 1f7d5719 | Android: `h1` (1.35em, semi-bold) and `h4`-`h6` (semi-bold at body size) now route through a shared `heading()` helper with paragraph breaks both sides; `h2`/`h3` keep fixed sp (AR-29, category D). Web: `h1`-`h6` allowed, heading scale (em-based) in tokens.css. Tests: `ReaderBlockStructureTest.ar02_*`, `ReaderPaneBlockStructureTest.ar02_*`. Manual check needed: heading sizes/margins on web. |
| AR-03 | done f7d2ff52 | Android: `<ol>` numbers (honours `start`, `reversed`, `li value`), bullets vary by depth, nested lists indent per level with a hanging indent via `ParagraphStyle(textIndent)` frames (em units, follow the font-size pref), `<li><p>` no longer triples newlines. New model: paragraph-style ranges carry no newline of their own (Compose breaks the line at the boundary; a newline beside it adds a blank line), so a list-item boundary is implicit in `AnnotatedString.text`. `type=a/A/i/I` markers not implemented on Android (3 prod articles); web passes `type` through. Web: `ol` keeps `start`/`reversed`/`type`, `li` keeps `value` (validated); li spacing CSS. Tests: `ReaderBlockStructureTest.ar03_*`, `ReaderBlockLayoutTest.ar03_*` (real Compose layout: line counts), `ReaderPaneBlockStructureTest.ar03_*`. Manual verification needed: hanging-indent look / marker alignment on device (Robolectric has no font metrics). |
| AR-04 | done 6ccbaa84 | Android: new `ContentSegment.Table` (+ `TableCell`) rendered by `ReaderTable` (bordered grid, header cells semi-bold on panel, column widths equal-share with a 96dp minimum and horizontal scroll, text scaled from the body font size); cells are flattened to text via a recursive `htmlToContentSegments` (links/bold kept), `colspan` honoured, rows padded to a grid, `<caption>` read as a paragraph above. Layout tables (images or nested tables inside, or a single column) are *not* turned into a grid: they are flowed one cell per line so nothing is dropped. Tables with a `rowspan` > 1 are flowed (one cell per line) instead of a misaligned grid. Not handled: per-cell colours (Dan Luu `<font bgcolor>`), cell alignment, images inside data-table cells. Web: table tags allowed with only validated `colspan`/`rowspan`; each table wrapped in `div[data-table-scroll]` (overflow-x: auto); table CSS in tokens.css. Tests: `ReaderBlockStructureTest.ar04_*`, `ReaderBlockRenderTest.ar04_everyCellOfTheGridIsRendered` (cells rendered), `ReaderPaneBlockStructureTest.ar04_*`. Known limitation: a data table inside a `<blockquote>`/`<li>` is full width (the grid segment has no indent); the list marker is dropped rather than stranded. Manual verification needed: grid look and horizontal scroll on device, table look on web. |
| AR-05 | done 853077eb | Android: `<hr>` -> new `ContentSegment.Divider` drawn with `HorizontalDivider`; `<dt>`/`<summary>` bold on their own line, `<dd>`/`<figcaption>`/`<center>` separated (via AR-01 blocks); `<details>` is shown expanded (no disclosure toggle on Android); `<center>` is not actually centred and `<dd>` is not indented (no paragraph-align frames for them); `<font>`, custom tags (`read-more`, `data-lsp`, `name`) stay transparent. `<noscript>` fallback text deliberately stays rendered on both clients (we never run scripts); pinned by tests. Web: `hr`, `figure`/`figcaption`, `dl`/`dt`/`dd`, `details` (keeps `open`) / `summary` kept as elements (native disclosure), `center` -> `div style=text-align:center`, `font` stripped; CSS in tokens.css. Tests: `ReaderBlockStructureTest.ar05_*`, `ReaderBlockRenderTest.ar05_*` (divider rendered), `ReaderPaneBlockStructureTest.ar05_*`. Manual verification needed: rule/caption look on both clients. |
| AR-06 | done 1c23d10a | Android: `<xmp>` content (raw `DataNode` in jsoup) now rendered as a monospace code block; nbsp-indented `<div>` code gets one line per div (AR-01) with the indent preserved; `<pre>` with block children does not double the breaks. Web: `<xmp>` converted to an HTML-escaped `<pre>` before any tag handling (literal `<`/`>`/script stay text); div code lines via AR-01. Not done: no background/border/horizontal scroll for `<pre>` on Android (the AnnotatedString model has no container; wide-`<pre>` scrolling belongs to AR-32, category D), Gist script embeds (AR-18, deferred). Tests: `ReaderBlockStructureTest.ar06_*`, `ReaderPaneBlockStructureTest.ar06_*`. Manual verification needed: how long `<pre>` lines wrap on Android. |
| AR-07 | done 44958a48 | Android: `<blockquote>` is italic and indented one step (1.25em) per nesting level through paragraph-style frames (applies to wrapped lines too; lists inside a quote are indented past it); the tripled trailing newlines are gone. Nested quotes are distinguishable by indent. Web: left bar + indent + ink2 colour for `blockquote` in tokens.css (nesting stacks bars). Tests: `ReaderBlockStructureTest.ar07_*`, `ReaderBlockLayoutTest.ar07_*` (line counts via real Compose layout), `ReaderPaneBlockStructureTest.ar07_*`. Manual verification needed: no quote *bar* on Android (not expressible in an AnnotatedString; indent + italic only), indent look on both clients. |
| AR-08 | done 7a404df7 | Android: `u`/`ins` underline, `del`/`strike`/`s` line-through, `sup`/`sub` (baseline shift, 0.75em), `small` (0.85em), `mark` (translucent amber background), `cite`/`dfn`/`var` italic, `q` wrapped in typographic quotes; sizes are `em`, so they follow the font-size preference. Decorations are tracked (`underlineDepth`/`strikeDepth`), so a link inside `<del>` and a `<del>` inside a link both keep underline and line-through. A footnote marker (`sup` containing a link) gets a thin space (U+2009) before it so it is not glued to the word; a plain exponent (`10<sup>2</sup>`) gets none. `abbr` is plain text on Android (no tooltip). Web: `b i u ins del strike s sup sub small mark abbr cite q` kept as attribute-less elements (`abbr` keeps a control-char-stripped, escaped `title` of at most 200 chars); sup/sub/small/abbr CSS in tokens.css. Tests: `ReaderInlineFormattingTest.ar08_*` (Android), `ReaderPaneInlineFormattingTest.ar08_*` (web). Manual verification needed: how the raised/lowered text, the gap before footnote markers and the `mark` colour look on device and in the browser. |
| AR-09 | done 462df506 | Web: `id`/`<a name>` are kept only when an in-page `href="#x"` points at them, re-emitted as `id="article-anchor-x"` (prefix so an article's `id="reader-body"` can never shadow the app's own ids; charset `[A-Za-z0-9_.:-]`, max 200); a dropped tag that is a target (`<span id=fn1>`) leaves an empty `<a id>` marker; `#x` links become `href="#article-anchor-x"` with no `target`/`rel`; links whose target does not exist (or `href="#"`) lose their `href` and read as plain text. `wireReaderBodyAnchors` (ReaderPane.kt, delegated click on `#reader-body`) cancels the click (the hash is the app's router) and `scrollIntoView()`s the target inside the reader pane. Android: `ContentSegment.Text` gains `anchors: Map<String, Int>` (id -> offset, only for ids that are linked to); anchors with no text yet move to the next text, an anchor between text and an image sits at the end of that text. `#x` links are links only when the target exists, else plain text. `ReaderScreen` provides a `LocalUriHandler` that scrolls `scrollState` to the target line (segment position + text layout line top) for `#` URIs and delegates everything else; the body is a `Column` with `verticalScroll`, not a LazyColumn, so this needed no model change. An id on an image or inside a table grid's cell is placed at the end of the text above it (nearest place a scroll can land; review fix). Web review fixes: a link's `href` is read with the exact-name attribute parser (`data-href` no longer counts); `<table id>`/`<center id>` and elements flattened inside `<pre>` keep an id or an anchor marker, so no live link lacks a target; ctrl/cmd/shift/alt-click and middle-click on an in-page link are cancelled (`ReaderPaneInlineFormattingTest.review_*`) - the browser's own "open link in new tab" menu entry cannot be intercepted and still opens the app URL; `animateScrollTo` is used. Tests: `ReaderInlineFormattingTest.ar09_*`, `ReaderAnchorScrollTest.ar09_tappingAFootnoteLinkScrollsToTheNote` (taps the real link in Compose layout), `ReaderPaneInlineFormattingTest.ar09_*` incl. `ar09_clickOnAFootnoteLinkScrollsTheReaderWithoutNavigating` (real browser click and scroll). Manual verification needed: scroll animation / landing position on device. |
| AR-10 | done e089137e | Web: `sanitizeHtml(html, baseUrl)` resolves relative `href`s (`/x`, `x`, `../x`, `?q`) with `new URL(href, baseUrl)`; absolute and protocol-relative URLs, `#` links (AR-09) and everything when the base is missing or not http(s) are left as written; the result is only used when it is itself http(s). `renderArticleView` passes `article.url`. Android: relative links go through jsoup `absUrl("href")` (same base as images); `#x`, scheme-carrying links (`https:`, `mailto:`, `tel:`) are kept as written; with no base they stay as written. Android link policy (review fix): the `href` is normalised once (control characters dropped, trimmed) and only `#anchor` (when it resolves), `http`, `https`, `mailto`, `tel`, scheme-less and protocol-relative hrefs are links; every other scheme (`javascript:`, `data:`, `file:`, `content:`, `intent:`, `android-app:`, `ftp:`, and `localhost:8080/x` / `posts:2024/x`, which a browser also reads as a scheme) is plain text, matching the web client (`ReaderInlineFormattingTest.review_*`). Table-cell links are resolved too. Tests: `ReaderInlineFormattingTest.ar10_*`, `ReaderPaneInlineFormattingTest.ar10_*` (incl. `ar10_theReaderResolvesLinksAgainstTheArticleUrl`); the existing security tests in `ReaderPaneSanitizerTest` pass unchanged. Not done: `<base href>` in the article body is ignored; `&amp;` in a web href is still double-escaped (pre-existing, unrelated). |
| AR-11 | done 737397a6 | Web: `mailto:` and `tel:` hrefs (any case, after the usual control-char/space normalisation, non-empty) are kept with `rel="noopener noreferrer"` and *no* `target` (they hand over to the mail client/dialer instead of opening a blank tab); they are never resolved against the article URL. Everything else non-web (`javascript:`, `data:`, `vbscript:`, `ftp:`, `file:`, `sms:`, …) is still dropped. Android already kept them (the system handles them) and still does under the scheme allowlist above; now pinned, including that the AR-10 base URL does not touch them. Tests: `ReaderPaneInlineFormattingTest.ar11_*`, `ReaderInlineFormattingTest.ar11_*`. Manual verification needed: that a real browser/device opens the mail client (not automatable here). |
| AR-14 | done 1df04348 | Elements with `hidden`, `aria-hidden="true"` (any case), or an inline `style` declaring `display:none` / `visibility:hidden|collapse` (whitespace, case, `!important` tolerated; declarations are parsed, so `font-family: display, none` is not matched) are dropped with their whole subtree, `<img>` included, on both clients. Android: removed from the jsoup DOM before anything else (so links to hidden ids are plain text and table cells are covered). Web: `stripHiddenElements` runs before the tag rewrite using a quote-aware attribute parser (`class="hidden"`, `data-hidden` do not count); the subtree ends at the matching closing tag, or, for unclosed optional-end tags (`<p hidden>`), where an enclosing element closes, so a hidden element cannot swallow the rest of the article; void and `/>`-closed elements drop only themselves. Review fixes (web): a hidden element with an omissible end tag (`p`, `li`, `dt`, `dd`, `tr`, `td`, `th`, `option`) also ends at the next sibling that would close it implicitly (`<ul><li hidden>x<li>y</ul>` keeps `y`; `<p hidden>` ends at the next block), a hidden tag that nothing closes drops only the text up to the next tag (never the rest of the article), and HTML comments are stripped before the hidden pass (`<!--[if mso]><span style="display:none">…<![endif]-->` no longer opens a subtree). Not handled: CSS-class hiding, `opacity:0`, `height:0`. Tests: `ReaderInlineFormattingTest.ar14_*` (Android), `ReaderPaneInlineFormattingTest.ar14_*` (web). |
| AR-12 | done e409c753 | Web: a relative `<img src>` (`/blog/images/x.png`, `images/x.webp`, `../x.png`) is resolved against the article URL with the same `resolveRelativeHref` as links (AR-10); absolute, protocol-relative and `data:image/` URLs are untouched, nothing is resolved when the base is missing or not http(s), and the scheme policy (`isAllowedSrc`) still runs first, so `javascript:` / `data:text/html` etc. stay dropped. Android already resolved with jsoup `absUrl`; now pinned. Tests: `ReaderPaneMediaTest.ar12_*` (web, incl. `ar12_theReaderResolvesImagesAgainstTheArticleUrl` through `renderArticleView`), `ReaderMediaTest.ar12_*` (Android); existing `ReaderPaneSanitizerTest` img security tests pass unchanged. Not done: `srcset` (every prod srcset image also has a `src`). |
| AR-13 | done e34c7e15 | Shared helpers in `shared/.../util/ArticleImages.kt` (`isTrackingImage`, `declaredIconSize`, `inlineImageSize`, `decodeHtmlEntities`), used by both clients. Tracking pixel = declared `width` or `height` <= 2 (`1`, `2px`, `0`) or a known stat endpoint (medium.com/_/stat, pixel.wp.com, stats.wp.com, FeedBurner `~r/.../~4/`, google-analytics.com, doubleclick.net, facebook.com/tr): dropped entirely on both clients (the web never requests it). Icon = declared size with every declared side <= 64 px: Android `ContentSegment.Image(width, height)` rendered by `ReaderImage` at that dp size at the start of the line (no more `FillWidth` stretching); an undeclared image that *loads* at <= 64 px natural size is shown at its natural size too (Coil `onSuccess`), a bigger one still fills the column. Web: `sanitizeImg` rebuilds `<img>` from parsed attributes; an icon gets an inline `width`/`height` px style (validated digits, so no injection) next to `max-width:100%`, other images keep `max-width:100%;height:auto` (no CSS ever stretched them). Side fixes in the same code: the web reads `src`/`alt` with the exact-name attribute parser (a `data-src` no longer wins), decodes entities in `src`/`alt` before the scheme check (`?a=1&amp;b=2` no longer becomes `&amp;amp;`; `&#106;avascript:` is now rejected), a dropped link-target image leaves its anchor. Tests: `ArticleImagesTest.ar13_*` (shared), `ReaderMediaTest.ar13_*` and `ReaderMediaRenderTest.ar13_anIconIsNotStretchedToTheColumnWidth` (Android, real Compose layout with the declared size), `ReaderPaneMediaTest.ar13_*` (web). Manual verification needed: that the natural-size fallback and the icon look right on device (Robolectric cannot load a real image). Review fix: an image without a declared size is rendered with `SubcomposeAsyncImage`, nothing is laid out until it has loaded, and then its size comes from the painter (pixels converted to dp with the screen density, `pixelsToDp`, classified as an icon at <= 64 dp) in the same composition, so there is no wide-then-small jump (`ArticleImagesTest.review_*`, `ReaderMediaRenderTest.review_*` with decoded data-URI PNGs); declared sizes (CSS px) still map 1:1 to dp as in a browser. Manual verification needed for the look: that no visible jump remains and that small thumbnails (e.g. 150 px at 2.6x = 57 dp) read well as icons. |
| AR-15 | done 1694933a | `<img title>` is shown as a caption under the image on both clients, via the shared `imageCaption(title, alt)`: entities decoded, control characters/whitespace runs collapsed to single spaces, capped at 1000 characters with an ellipsis (never splitting a surrogate pair), null when empty/blank or equal to the `alt` (case/whitespace-insensitive). Android: `ContentSegment.Image.caption`, `ReaderImage` draws it under the image in sans 0.8x the body size, `ink3` (follows the font-size preference). Web: `sanitizeImg` emits `<span data-image-caption>` (plain text, escaped as text content; the `title` attribute itself is not kept) right after the `<img>`, `display:block` + figcaption-like look in tokens.css. A dropped tracking pixel has no caption. Tests: `ArticleImagesTest.ar15_*` (shared), `ReaderMediaTest.ar15_*`, `ReaderMediaRenderTest.ar15_*` (caption node sits under the image) (Android), `ReaderPaneMediaTest.ar15_*` (web, incl. markup in the title staying text). Manual verification needed: caption look on both clients. Review fix: Android no longer decodes the (already jsoup-decoded) title twice (`decodeEntities` parameter, `review_aTitleIsDecodedOnceOnAndroid`). A `title` containing `>` was truncated on the web until AR-30 (fixed there: `ReaderPaneTagScanTest.ar30_theImageCaptionKeepsTheTextAfterAGreaterThan`). |
| AR-16 | done 6e142dc1 | Android: `coil-svg` and `coil-gif` added to the version catalog on the existing `coil` version (3.6.3) and to `app`; `FeedApplication` is now a `SingletonImageLoader.Factory` whose `buildImageLoader` registers `SvgDecoder.Factory` and `AnimatedImageDecoder.Factory` (platform `ImageDecoder`: animated GIF and animated WebP; API 28+, minSdk is 36) on top of the defaults (network fetching still comes from `coil-network-okhttp`). Web: `data:image/svg+xml` in an `<img src>` is **re-allowed** (V8 blog 11767) but only in the narrow form of `isSafeSvgDataUri`: base64 (optionally `;charset=utf-8`), at most 1,000,000 characters, payload strictly base64 characters, the decoded document must contain `<svg` and none of `<script`, `<foreignObject`, `<iframe`, `<object`, `<embed`, an `on*=` attribute, `javascript:` or `data:text/html`. Reasoning: a browser renders an SVG loaded through `<img>` in secure static mode (no scripts, no event handlers, no external loads), so this is safe in current engines; the decoded check is defense-in-depth for older ones. Raw or percent-encoded payloads stay blocked because they put `<`/`>`/quotes in the attribute value, which this regex sanitizer cannot reason about (AR-30); `<a href="data:…">` is still rejected. The existing `dataSvgImgSrcIsStripped` test (percent-encoded `<script>` payload) passes unchanged; only its comment was updated. Skipped: `data-src` lazy-load fallback (none in prod), `srcset` (every prod srcset image has a `src`). Tests: `ImageLoaderTest.ar16_*` (Android: the loader registers both decoders - the pin - plus an SVG smoke decode; Robolectric's fake `BitmapFactory` decodes anything, so it cannot prove real decoding), `ReaderPaneMediaTest.ar16_*` (web: clean SVG kept in several spellings, 6 hostile SVGs dropped, non-base64/oversized/other-type forms dropped, links and CSS still reject `data:`). Manual verification needed: an SVG file and an animated GIF actually render and animate on a device (e.g. brandur 1177, Android Developers' Blog), and a base64 SVG shows in the browser (V8 11767). |
| AR-17 | done a658ac6f | Dropped embeds are now a tappable row on both clients; nothing is ever embedded. Shared `embedLink(src, title, kind, poster)` (`ArticleEmbeds.kt`) decides the row: YouTube / youtube-nocookie / youtu.be `/embed/<id>`, `/v/<id>`, `watch?v=` -> `https://www.youtube.com/watch?v=<id>` with thumbnail `i.ytimg.com/vi/<id>/hqdefault.jpg` and `▶ Watch on YouTube` (`/embed/videoseries?list=` -> the playlist page); `player.vimeo.com/video/<n>` -> `vimeo.com/<n>`, `▶ Watch on Vimeo`; Art19 / Transistor / Simplecast / Apple Podcasts / Spotify / SoundCloud -> `▶ Listen on <name>`; `<video>` -> `▶ Play video` (first `<source src>` or `src`, `poster` as thumbnail, fallback sentence not shown); anything else http(s), including `<object data>` and relative sources resolved against the article URL, -> `Open embed` + host. The iframe `title` is the row title (entities decoded, capped at 200). Decisions: an iframe with `srcdoc` (Dan Luu's widgets), `about:blank`, `javascript:`/`data:`/non-http(s) sources, hidden iframes, 0x0 / <=2 px iframes and tracker iframes (Google Tag Manager `ns.html`, facebook `/tr`) get **no** row and no text (no generic 'interactive content' row: that notice belongs to the deferred AR-18); an `<object>` without an http(s) `data` URL keeps its fallback content; a `<video>` with no URL is dropped with its fallback text. Android: new `ContentSegment.Embed` rendered by `ReaderEmbed` (panel card, optional 16:9 Coil thumbnail with a play glyph, title, accent label, host; one button that calls the body's `LocalUriHandler`, so it opens in the browser/app); iframes inside `<pre>` are skipped and tables holding an embed are flowed, not gridded, so the row survives. Web: `replaceEmbeds` runs before the script/style strip (so an `<iframe srcdoc="<script>…">` goes whole, with a quote-aware tag-end scan), leaves a placeholder that, after `rewriteTags`, becomes `<a data-embed href target=_blank rel=noopener noreferrer>` (thumbnail `<img data-embed-thumb>`, title/label/host `<span>`s, all escaped); the article cannot forge `data-embed` (attributes are rebuilt from an allowlist) or collide with the placeholder (the marker is chosen not to occur in the document); no `<iframe>`/`<video>`/`<source>` is ever emitted. Tests: `ArticleEmbedsTest.ar17_*` (shared), `ReaderMediaTest.ar17_*` + `ReaderMediaRenderTest.ar17_*` (Android: segment order, resolution, dropped cases, tap opens the URL through a fake `UriHandler`, row shown in `ReaderScreen`), `ReaderPaneMediaTest.ar17_*` (web, incl. injection via title/forged rows). Manual verification needed: card/row look and thumbnail loading on device and in the browser; real YouTube/Vimeo links opening. Review fixes: (web, security) embeds are only recognised outside tags with a quote-aware scan, and the placeholder substitution only touches text between tags (one inside a tag is deleted), so `<img alt="<iframe …>">` can no longer splice a row into an attribute (`ReaderPaneMediaTest.review_anIframeInside*`); a row inside an article `<a>` closes and reopens (id dropped) the outer anchor instead of nesting anchors (`review_anEmbedInsideALinkDoesNotNestAnchors`); URLs with `@` or `\` in the authority get no row (`ArticleEmbedsTest.review_*`; on Android jsoup `absUrl` already drops userinfo, so the row honestly shows the real host); Android decodes titles once. |
| AR-18 | deferred (cannot be rendered; owner decision) | |
| AR-19 | done 605fed1e | `<annotation>` and `<annotation-xml>` (the TeX source in KaTeX's MathML) are dropped with their content on both clients, so a formula is no longer duplicated (`n2n^2` -> `n2`); KaTeX's `aria-hidden` HTML copy was already dropped by AR-14, so the MathML text is what is shown. The visible MathML is rendered as text with its structure kept: Android raises/lowers the second child of `msup`/`msub`/`msubsup` (baseline shift, 0.75em), writes `mfrac` as `a/b` and `msqrt` as a leading `√`, italicises single-letter `mi`, and gives `<math display="block">` its own paragraph; the web maps the same children to `<sup>`/`<sub>`, `/` and `√` through a small open-element stack in `rewriteTags` (`rewriteMathTag`) and **never emits a MathML element** (only the text and sup/sub), so the browser's MathML engine is not part of the allowlist. Web: `stripElementWithContent` (new: delimiter-aware, so `<annotation` does not match `<annotation-xml`; an unclosed one loses only its tag, never the rest of the article). Review fix: matrices (`mtable`/`mtr`/`mtd`) separate cells with a space and rows with a line break (`\n` on Android, `<br>` on the web; `review_aMatrixKeepsItsCellsAndRowsApart` on both). Not done: `mroot`, `munder`/`mover` (limits and accents read inline), no monospace styling. Tests: `ReaderMediaTest.ar19_*` (Android, incl. the James Sinclair KaTeX shape with the aria-hidden copy), `ReaderPaneMediaTest.ar19_*` (web, incl. hostile attributes / `<script>` inside `annotation-xml`). Manual verification needed: look of raised/lowered text in formulas on both clients. |
| AR-20 | deferred (fetcher investigation; owner decision) | |
| AR-21 | done e16b92f4 | Includes AR-31. Shared `plainTextBodyToHtml` / `isPlainTextBody` (`ArticleBody.kt`): a body with no markup (no `<` followed by a letter, `/`, `!` or `?`) becomes `<p>` per blank-line-separated block with `<br>` for single newlines (CRLF normalised, lines trimmed, `<`/`>` escaped, existing `&amp;` references left alone); a body with any markup is returned unchanged. The web reader runs it before `sanitizeHtml`. Android already rendered the newlines of a plain-text body (jsoup text node, `wholeText`), so it is unchanged and pinned (the HTML form renders identically). Decision: the teaser-only bodies (Phoronix 1,162 articles, Swizec 70, One Man Army `[&#8230;] Source`) are legitimate - the feed only provides a teaser; "Open original" is the content path and there is nothing to fix in the reader. Tests: `ArticleBodyTest.ar21_*` (shared), `ReaderPaneContentTest.ar21_*` (web, through `renderArticleView`), `ReaderContentTest.ar21_aPlainTextBodyKeepsItsNewlines` (Android). |
| AR-22 | done 23e82abf | Shared `cleanTitle(raw)` (`ArticleMeta.kt`), called by `Article.toArticleItem` (`SharedFeedRepository` is the only mapping on both clients: the Room store on Android and the IndexedDB store on the web only persist the raw title): null, empty or blank (spaces, tabs, newlines, NBSP, `&nbsp;`) -> `Untitled`; character references decoded exactly once (`&amp;lt;` -> `&lt;`); every run of whitespace / newline / tab / control character collapsed to one space. `decodeHtmlEntities` (shared, also used for image titles and AR-25) was extended: all HTML 4 Latin-1 names (`eacute`, `copy`, `middot`, `laquo`, ...), typographic and symbol names (`rsquo`, `ldquo`, `hellip`, `mdash`, `trade`, `euro`, `rarr`, ...), and `&#128;`-`&#159;` read as windows-1252 like a browser; unknown names stay as written. Template junk (`{{ post.title }}`) is kept as text (garbage in). Long titles: both list rows already clamp to 2 lines with an ellipsis (code-read: `ArticleRow` `maxLines = 2`/`TextOverflow.Ellipsis`, web `-webkit-line-clamp: 2`); the look is manual verification (High Scalability 11944, Dan Luu 14820). Tests: `ArticleMetaTest.ar22_*`, `SharedFeedRepositoryTest.ar22_repositoryCleansTitlesForEveryClient` (shared; run on JS and Android host). |
| AR-23 | done bdf883af | Shared `effectivePublished(published, fetchedAt, now)` (`ArticleMeta.kt`), used by `Article.toArticleItem` (so both clients; `nowSeconds` is a parameter for tests). A `published` is invalid when it is before 1990-01-01 (year 0001 / Go zero date, the 1970 epoch, 0, negatives) or later than now + 1 day (post-dating under a day is normal); the article is then dated with `fetched_at` (which the API already exposes as `Article.fetched_at`, so the server is untouched), subject to the same range check, and with no date at all the `pubDate` is empty rather than "56 years ago". Decision: only the *displayed* date is fixed. List order still follows the raw `published` (store / SQL `sort_published DESC`), so a future-dated article (Crystal 5110) still sorts to the top and 1970/0001 ones to the bottom; fixing that needs a server-side normalisation at ingest or a Room migration for `sort_published`, which is a separate change (the server would clobber the small `published` values its own fixtures use). Tests: `ArticleMetaTest.ar23_*` (shared; incl. the mapped `pubDate` for 0001, 1970, far-future, no date). |
| AR-24 | done 68782a4e | Shared `dropLeadingTitle(html, title)` / `articleBodyHtml(description, title)` (`ArticleBody.kt`), applied to the raw body string by both readers before their own conversion (web: before `sanitizeHtml`; Android: in `ReaderScreen`'s `bodySegments`, with the title in the `remember` key). Only the very first element is considered (`<h1>`, `<h2>`, `<h3>`, `<p>`, attributes allowed, leading whitespace/comments skipped); its text must equal the title after tag stripping, entity decoding, case, whitespace, non-breaking space and curly-quote / dash folding (`&#8217;` vs `'`, `—` vs `-`). Not dropped: a block with media inside (`<p><img>`), a block that is not first, a different or longer heading, and the body is left alone when removing the block would leave no text and no media (title-only body); the `Untitled` fallback title never matches. Tests: `ArticleBodyTest.ar24_*` (shared), `ReaderPaneContentTest.ar24_*` (web), `ReaderBlockRenderTest.ar24_aBodyHeadingThatRepeatsTheTitleIsNotShownTwice` (Android, `ReaderScreen` shows the title once). Not covered: a title wrapped in several nested wrappers (`<div><h1>`) is kept. |
| AR-25 | done 0d4a08ed | `stripHtml` (`Excerpt.kt`, shared, so list excerpts and the reading time on both clients) is now one linear scan instead of a tag regex: comments and the whole content of `<style>`, `<script>`, `<svg>`, `<title>` and `<noscript>` are dropped (an element nothing closes loses only its tag, not the rest of the body); tags are found with a quote-aware end (a `>` inside an attribute no longer leaks, cf. AR-30) and `a < b` stays text; every character reference is decoded **once** by the shared `decodeHtmlEntities` (named incl. `rsquo lsquo ldquo rdquo hellip mdash ndash apos nbsp copy` and the Latin-1 set, decimal `&#8217;`, hex `&#x2019;`, windows-1252 `&#146;`), non-breaking spaces collapse like spaces; `excerpt()` no longer cuts a surrogate pair at 180 chars. Decision for image-only bodies (xkcd, Design Milk): the excerpt is empty (fine, per the brief) and `minutesToRead` stays at its minimum of **1** (not 0, which would read oddly in the UI); CSS/JS no longer count towards it. `<noscript>` text is dropped from excerpts (AR-05 keeps it in the reader body on purpose). Tests: `ExcerptTest.ar25_*` (shared, incl. `<style>`-first body, `<script>` with `<` in code, svg `<title>`, entity set, unclosed tags, surrogate pair, 440-word body with CSS = 2 min); existing `ExcerptTest` cases unchanged. |
| AR-26 | deferred (upstream mojibake; owner decision) | |
| AR-27 | deferred (low priority; owner decision) | |
| AR-28 | done SHA_AR28 | Builds on the category A collapse of empty `<p></p>` / `<pre></pre>`. Android: a `<br>` is dropped where a paragraph gap is already owed or written (`pendingNl >= 2 || tailNl >= 2`) and at the start of a segment (so `<p>a</p><br><br><br><br><p>b</p>` is one gap, runs of `<br>` and `<p><br></p>` spacers cap at one paragraph gap, Blogger `<div><br></div>` runs collapse, a break after an image leaves no blank line); text made only of whitespace and non-breaking spaces at a block boundary is formatting and dropped (`<p>&nbsp;</p>`); code keeps every line break; a spacer paragraph holding an image is content. Web: in `rewriteTags` a run of more than 2 `<br>` (whitespace between them ignored, any text or tag ends the run) is cut to 2, never inside `<pre>`; after the rewrite blank paragraphs (`<p>` holding only whitespace, `&nbsp;`, `&#160;`, `&#xA0;`, U+00A0 and `<br>`) are removed (paragraphs already have a margin between them; a `<p id>` that an in-page link targets is not matched) and runs of `<div><br></div>` spacers become one. Tests: `ReaderContentTest.ar28_*` (Android), `ReaderPaneContentTest.ar28_*` (web); the category A `ReaderBlockStructureTest.review_*` collapse tests and the Blogger tests pass unchanged. Manual verification needed: spacing look on both clients. |
| AR-29 | todo | |
| AR-30 | done 59dc8375 | Web: tags are found with one quote-aware scanner, `scanTags` (replaces `TAG_PATTERN`): a `>` inside a quoted attribute value (`<data-lsp lsp="Array&lt;User>.forEach(…">`, `<abbr title="a > b">`, `<img title="a -> b">`) no longer ends the tag, so nothing leaks into the text; a quote only opens a value after `=` and a quote that never closes falls back to the first `>` (a stray quote cannot swallow the article); a tag the document ends inside of is dropped. Tag names end at whitespace, `/` or `>` (`<b-x>` is no longer `<b>`, `<scriptfoo>` is not `<script>`). `stripTagWithContent` / `stripElementWithContent` only match real tags outside other tags' attribute values (`<img alt="<script>">` no longer starts a strip) and a real closing tag (`</script >`). The attribute lookups for `ol reversed/start/type`, `details open`, `td colspan` use the exact-name parser instead of a regex over the raw attributes. Decision: an unclosed `<script>` still strips to the end of the document (browsers do the same; pinned by test). The AR-15 caption with `title="a -> b"` is now complete (`ar30_theImageCaptionKeepsTheTextAfterAGreaterThan`). Tests: `ReaderPaneTagScanTest.ar30_*` (16, web); `ReaderPaneSanitizerTest` and the other web reader tests pass unchanged. |
| AR-31 | done e16b92f4 | folded into AR-21 (same commit) |
| AR-32 | todo | |
| AR-33 | deferred (needs CI measurement) | |

**Review log** (one line per category review: date, findings count, fix commits):

- A: 2026-12-02, 6 findings (1 important, 5 nit), fixed in d634af3a, 5904c60b, 080dd464, 0672c34d, a6075137
- B: 2026-12-02, 10 findings (2 important, 7 nit, 1 pre-existing), fixed in ed2acdaf, d9577810, 70b9d14a, 2092960e, d8e642cd
- C: 2026-12-02, 7 findings (1 important, 5 nit, 1 pre-existing), fixed in a408cffa, a2e324ce, 4d77cc07, 56cbcf2a, 5dc68f4d, 0b996023 (the pre-existing one, the web tag regex ending at a `>` inside a quoted attribute, is AR-30 in category D and was left for it)

## Summary table

| ID | Case | Android | Web | Articles (feeds) |
|---|---|---|---|---|
| AR-01 | `<div>`/`<section>`/`<figure>` etc. have no block break | ✅ text runs together | 📖 collapses into text | 1,737 block-ish tags (`div` alone: 1,272) |
| AR-02 | `<h1>`, `<h4>`–`<h6>` | ✅ heading glued to next paragraph | 📖 shown as plain text | 342 |
| AR-03 | Lists: `<ol>`, nesting, `<li><p>` | ✅ numbers become bullets, nesting flat | ok (browser) | 475 `ol`, 90 nested, 210 `li>p` |
| AR-04 | Tables | ✅ cells concatenated | 📖 cells concatenated | 77 (24) |
| AR-05 | `<hr>`, `<dl>`, `<details>`, `<figcaption>`, `<center>` | ✅ lost/merged | 📖 stripped | 325 / 13 / 7 / 102 / 5 |
| AR-06 | Code blocks (`<pre>`, `<xmp>`, nbsp-indented `<div>` code) | ✅ `<xmp>` vanishes; 🔍 pre wrapping | 📖 `<xmp>` collapses | 423 pre; 4 xmp |
| AR-07 | Blockquotes | ✅ italic only, extra blank lines | ok (browser default) | 566 |
| AR-08 | Inline formatting dropped (`b i u del sup sub small mark abbr`) | ✅ u/del/sup/sub flat | 📖 `<b>`/`<i>` also dropped | web: 1,353 / android: 322 (`sup`) + others |
| AR-09 | Footnotes / in-page `#anchor` links | 🔍 unknown | 📖 opens new tab, target missing | 363 (19) + 120 anchors |
| AR-10 | Relative links | 📖 not resolved | 📖 not resolved | 254 (34) |
| AR-11 | `mailto:`/`tel:` links | ok | 📖 link dropped | 126 (17) |
| AR-12 | Relative image URLs | ok (resolved) | 📖 broken images | 562 imgs / 201 (15) |
| AR-13 | Tracking pixels & tiny icons | ✅ emitted as image 🔍 blown up | 📖 loaded (privacy) | 54 pixels, 23 icons |
| AR-14 | Hidden content (`display:none`) | ✅ shown | 📖 shown | 182 (11) |
| AR-15 | `<img title="…">` (xkcd punchline etc.) | ✅ dropped | 📖 dropped | 95 |
| AR-16 | SVG / animated-GIF / WebP images | 📖 no SVG/GIF decoder declared | 📖 `data:image/svg` blocked | 80 svg imgs / 137 gifs |
| AR-17 | Embedded video/iframes/podcast players | ✅ silently dropped | 📖 silently dropped | 137 iframes (112 YouTube/Vimeo), 17 `<video>` |
| AR-18 | Scripts / canvas / MathJax / gist embeds | ✅ dropped (leaves orphan text) | 📖 same | 134 (17) with `<script>` |
| AR-19 | MathML (KaTeX output) | ✅ duplicated "n2n^2" | 📖 likely same | 3 (+ MathJax sources) |
| AR-20 | Empty bodies | 🔍 blank pane | 🔍 blank pane | 1,310 (18%) |
| AR-21 | Teaser-only bodies / plain-text summaries | ok but thin | collapses newlines | Phoronix 1,162; Swizec 70 |
| AR-22 | Titles: empty, entities, template junk | 🔍 | 🔍 | 15 + 9 + 1 |
| AR-23 | Dates: year 0001, 1970, future | 🔍 | 🔍 | 15 + 21 + 1 |
| AR-24 | Title repeated as first heading in body | ✅ (structure) | ✅ (structure) | 163 (5) |
| AR-25 | Excerpt/reading-time: entities and CSS/JS leak | 📖 | 📖 | 1,317 entities; 18 start with `<style>/<script>` |
| AR-26 | Mojibake in upstream content | — | — | 6 (2) |
| AR-27 | Footer/share-button/ad boilerplate | — | — | ~164 |
| AR-28 | Empty `<p>`, runs of `<br>` | ✅ 4+ blank lines | ok | 137 / 86 |
| AR-29 | Fixed-`sp` heading/code sizes ignore font-size pref | 📖 | n/a | all with h2/h3/pre |
| AR-30 | Web sanitizer breaks on `>` inside attribute values | n/a | 📖 attribute text leaks | 6 (2) |
| AR-31 | Plain-text newlines (no tags) | ✅ preserved | 📖 collapsed | 10 (2) |
| AR-32 | Very long tokens / wide `<pre>` | 🔍 | 🔍 | 28 / 89 |
| AR-33 | Huge articles (>100 KB) | 🔍 | 🔍 | 135; 5 over 300 KB; max 2.7 MB |

---

## A. Block structure

### AR-01 — Block containers don't produce line breaks (Android) / don't produce structure (web)
- **What:** Android's `appendNode` only emits `\n\n` after `<p>`, `<h2>`, `<h3>`, `<pre>`, `<li>`/`<blockquote>`. Everything else (`div`, `section`, `figure`, `figcaption`, `center`, `aside`, `footer`, `dl/dt/dd`, `details/summary`, `table` cells…) falls into the generic "recurse into children" branch with no separator. Web's `stripUnknownTags` turns *closing* block tags in a small list into `\n` (which HTML then collapses to a space) and drops every other tag.
- **Verified (Android):** `<div>first</div><div>second</div>` → `firstsecond`; `intro text<div>block</div>tail` → `intro textblocktail`.
- **Prod prevalence:** 1,272 articles use `<div>`; 1,737 use at least one block-ish tag that Android doesn't separate. Worst shapes: Blogger posts (Android Developers' Blog: every paragraph is `<div>…</div><div><br/></div>`), Medium (`<figure>`), WordPress block themes, Substack.
- **Examples:** 4229–4251 (Android Developers' Blog), 1731–1733 (Netflix/Medium), 11549 (RiftCat, `<div><center>`), 12006 (Tu mourras moins bête).
- **Suggested direction:** treat `div`/`section`/`figure`/`aside`/`footer`/`header`/`details`/`dd`/`dt`/`tr` as block (ensure a paragraph break before and after, collapse consecutive breaks).

### AR-02 — Headings other than `<h2>`/`<h3>`
- **What:** `<h1>` and `<h4>`–`<h6>` are unknown tags on both clients. Android: text is appended with no break → heading glued onto the next paragraph. Web: tag stripped → plain-weight text.
- **Verified (Android):** `<h4>Heading</h4><p>Body text</p>` → `HeadingBody text`; same for `<h1>`.
- **Prod:** `<h1>` 228 articles (17 feeds; Marc Brooker uses `<h1>` for *every* article's first line, Metadata uses `<h1>` for talk titles), `<h4>`–`<h6>` 115 articles (22 feeds; Dan Luu 55, Netflix 21, Rust Blog project-goals posts).
- **Examples:** 836–839 (Metadata, h1), 1437 (Rust Blog, h4 inside long posts), 1731 (Netflix h4 as subsection titles).
- **Direction:** map h1→h2 style, h4–h6→h3 style (or a dedicated scale), always followed by a paragraph break.

### AR-03 — Lists
- **What (Android):** `<ol>` renders `• ` bullets, never numbers; nested lists are flat (no indent) and nested items get glued (`• a• b`); `<li><p>…</p></li>` produces three newlines between items. Web uses native `<ol>/<ul>` so ordering/nesting works.
- **Verified (Android):** `<ol><li>one</li><li>two</li></ol>` → `• one⏎• two`; `<ul><li>a<ul><li>b</li></ul></li></ul>` → `• a• b`; `<li><p>a</p></li><li><p>b</p></li>` → `• a⏎⏎⏎• b`.
- **Prod:** 475 articles with `<ol>`, 90 with nested lists, 210 with `<li><p>`, 3 with `start=`/`type=`/`reversed`.
- **Direction:** numbered lists need a counter per `<ol>` (honour `start`); indent by nesting depth; hanging indent needs a paragraph-level style (Compose `ParagraphStyle`), which the current single-`AnnotatedString`-per-segment model supports.

### AR-04 — Tables
- **What:** no table support on either client. Android: cells concatenate with no separator; web: tags stripped, cell text runs together.
- **Verified (Android):** `<table><tr><th>go</th><th>c++</th></tr><tr><td>1</td><td>2</td></tr></table>` → `goc++12`.
- **Prod:** 77 articles / 24 feeds (Dan Luu 22 — several are *colour-coded data tables* using `<font bgcolor>` cells, e.g. 14720, 14725; V8 9; Psychosomatic 9; Android Developers' Blog 4235/4237/4239; brandur 1177 with `align="right"` headers).
- **Direction:** at minimum emit cell separators and row breaks; ideally a real table (web: allow `table/thead/tbody/tr/th/td` with horizontal scroll wrapper; Android: a small grid composable segment type, like `ContentSegment.Image`).

### AR-05 — Other structural tags
| Tag | Prod | Android | Web |
|---|---|---|---|
| `<hr>` | 325 articles (33 feeds; Dan Luu 106, Netflix 41, 24 ways 24) | ✅ ignored (a paragraph gap only) | 📖 stripped |
| `<figure>/<figcaption>` | 268 / 102 | ✅ caption glued to next text (`Caption herenext`) | 📖 `figcaption` closing → `\n`, figure → ignored |
| `<dl><dt><dd>` | 13 | ✅ `TermDef` | 📖 stripped |
| `<details><summary>` | 7 (Dan Luu uses them for collapsible sections) | ✅ `ClickHidden stuffafter` — summary and body run together | 📖 stripped, always expanded |
| `<center>`, `<font>` | 16 (Dan Luu, RiftCat, V8) | ✅ `cfafter` (no break) | 📖 stripped |
| `<read-more>`, `<name content="IMG">`, `<data-lsp>` (custom/garbage tags) | 17 | ✅ harmless (children rendered) | 📖 harmless except `data-lsp` (AR-30) |
| `<noscript>` | 1 (Rust Blog 15586) | ✅ fallback text *is* rendered (`NOSCRIPT TEXT`) | 📖 likely same |

### AR-06 — Code
- **`<xmp>`** (ONGOING DEV: 13335, 13338, 13354, 13357): ✅ Android renders **nothing** (Jsoup keeps `<xmp>` as raw data, not a text node, so the whole snippet disappears). 📖 Web strips the tag and the code becomes a collapsed prose run.
- **Code indented with `&nbsp;` inside `<div>`/`<span>` instead of `<pre>`** (Android Developers' Blog 4244, 4251; Psychosomatic 11520): breaks lines are `<div>`s → combined with AR-01 the whole snippet becomes one long line.
- **`<pre>` with highlighted `<span>`s:** 139 articles. ✅ Android preserves the text (spans are walked), but 🔍 there is no background/border/horizontal scroll — long lines (89 articles with a line >120 cols) wrap in the middle of tokens. Web has a styled, scrollable `<pre>` (tokens.css:195).
- **`<pre>` containing `<div>`** (10 articles): handled by the Blogger fix on web (existing test), Android adds a newline per non-inline child — 🔍 check double breaks.
- **Gist embeds** (`<script src="gist.github.com/…">`, Psychosomatic 11513, 11514 and others): code is not in the feed at all; both clients drop the script silently → empty gap. See AR-18.

### AR-07 — Blockquotes
- ✅ Android: italic only, no quote bar/indent; `<blockquote><p>a</p><p>b</p></blockquote>` → `a⏎⏎b⏎⏎⏎` (three newlines after, because `<p>` adds two and `<blockquote>` adds another). Nested blockquotes (9 articles) are indistinguishable from top-level ones.
- 📖 Web: browser-default indent, fine.
- Prod: 566 articles (49 feeds), 489 with `<blockquote><p>`.

---

## B. Inline formatting and links

### AR-08 — Formatting that is silently dropped
- **Web allowlist is `strong`/`em` only**, so `<b>` and `<i>` lose their formatting (542 articles / 20+ feeds use them; Blogger-hosted and Metadata posts lean on them). Also stripped on web: `u`, `del`/`strike`/`s`, `sup`, `sub`, `small`, `mark`, `abbr`, `cite`, `q`, `kbd` is kept. 1,353 articles use at least one of the stripped tags.
- **Android** handles `b`/`i` but ✅ flattens `u`, `del`, `sub`, `sup`, `small`, `mark`: `<p>a <del>b</del> <u>c</u> H<sub>2</sub>O</p>` → `a b c H2O`. **Strikethrough matters semantically** (Metadata 836, 839: `<strike>AI</strike>, sorry Gary, Neurosymbolic AI` reads as nonsense without it).
- `<sup>`: 322 articles / 24 feeds (almost all footnote markers: Dan Luu 102, Marc Brooker 94). ✅ Android renders `text1.` — the footnote number is glued to the word.

### AR-09 — Footnotes and in-page anchors
- **Prod:** 363 articles / 19 feeds contain `href="#…"`; 120 contain `<a id=…>`/`<a name=…>` anchors (Marc Brooker 95, Juho Snellman 7, Dan Luu 7, jmoiron 871/6127).
- 📖 Web: `href="#fn"` is kept, `target="_blank"` forced, and element `id`s are stripped → clicking opens a new tab at `<app origin>/#fn` and the target doesn't exist. Footnote back-links likewise.
- 🔍 Android: `LinkAnnotation.Url("#1")` is handed to the system URL handler; behaviour is unverified (probably a no-op or an error toast).
- **Direction:** keep `id`s and handle `#` links as in-reader scrolls (web: `scrollIntoView`; Android: map anchor → segment/offset) or drop the link styling for unresolvable anchors.

### AR-10 — Relative links
- **Prod:** 254 articles / 34 feeds (William Durand 42, Let's Encrypt 36, Peakscale 29) with `href="/path"` or `href="path"`.
- 📖 Web: `isAllowedHref` allows relative URLs but the reader never resolves them against the article's URL, so they resolve against the *app's* origin. 📖 Android: `node.attr("href")` (not `absUrl`) is used, so it is passed through unresolved. (Images *are* resolved on Android — links are not.)
- Related upstream junk: Rust Blog 1437 has `href="ttps://github.com/…"` (typo in source) — nothing to do, but good to know when testing "bad link" handling.

### AR-11 — `mailto:`/`tel:`/other schemes
- 📖 Web: `isAllowedHref` allows only http(s), `//` and scheme-less → `mailto:` links lose their `href` and turn into plain text. 126 articles / 17 feeds (Let's Encrypt 51, The Third Bit 26, Crystal 15). Android keeps them.

### AR-14 — Hidden content is shown
- Inline `style="display:none"`/`hidden`/`aria-hidden` is not honoured: ✅ Android renders `<span style="display:none">SECRET</span>` as `SECRET` and renders `<img … style="display:none">` as a real image. 📖 Web strips `style` on everything except `<img>` (where it is replaced with `max-width:100%`), so hidden text and hidden images show there too.
- **Prod:** 182 articles with `display:none`/`visibility:hidden`; the clear cases are the **54 Android Developers' Blog articles that start with a hidden hero `<img>`** (4229, 4230, 4231, …) — an extra image rendered above the real content — and 13 `<span style="display: none;">` blocks (4242).

---

## C. Images and media

### AR-12 — Relative image URLs
- 562 `<img>`s / 201 articles / 15 feeds have relative `src` (Marc Brooker `/blog/images/…`, brandur `/assets/…`, Let's Encrypt `/images/blog/…`, William Durand, The Observation Deck `images/battletris-selfie.webp`).
- Android resolves them with the article URL as base. 📖 Web does not → broken images.

### AR-13 — Tracking pixels and tiny images
- **Pixels:** 54 articles / 4 feeds embed a 1×1 image (`medium.com/_/stat?event=post.clientViewed…` in every Netflix/Medium article). ✅ Android turns each into an image segment; since segments use `ContentScale.FillWidth`, a 1×1 image will be scaled to column width — 🔍 probably an empty square or a stripe of blank space. 📖 Web loads it too (invisible, but it's a privacy leak: the server learns you read the article).
- **Icons:** 23 images ≤32 px (AddToAny share icons in *Please Listen to Me*, 11063–11066 …). 🔍 Android scales them to full width.
- **Direction:** drop `width|height <= 2` images and known stat endpoints; do not upscale small images (use `ContentScale.Inside` / respect intrinsic size).

### AR-15 — `<img title="…">` is dropped
- 95 articles use long `title` attributes on images; xkcd (74 articles, e.g. 376, 377) puts the *punchline* there. Neither client surfaces it (Android reads only `alt`; web sanitizer rebuilds `<img>` with only `src`/`alt`/`style`). Direction: show the title as a caption under the image.

### AR-16 — Image formats
- 📖 Android: only `coil-compose` + `coil-network-okhttp` are declared (no `coil-svg`, no `coil-gif`). SVG files (80 imgs / 16 articles / 8 feeds: brandur 1177, Let's Encrypt 2396, …) and `data:image/svg+xml` (V8 blog 11767, 12 imgs) likely fail to render; animated GIFs (137 imgs / 68 articles / 20 feeds; Android Developers' Blog uses many) likely show only the first frame. 🔍 verify on device.
- 📖 Web: `data:image/svg…` is deliberately rejected (V8 11767 shows blank images); all other formats are native.
- WebP/AVIF (179 imgs / 44 articles): fine on modern browsers and API 28+; 🔍 AVIF decoding on older Android.
- `srcset`/`<picture>`: all 2,979 `srcset` images in prod also have a plain `src`, so nothing breaks, but both clients download the biggest default (e.g. Substack `w_1456`), which is wasteful on mobile. Lazy-load variants (`data-src`) were **not found** in this data set but would be dropped on both (✅ Android: `<img src="" data-src="…">` → nothing).

### AR-17 — Embedded media is silently dropped
- **iframes:** 137 articles / 33 feeds. Hosts: YouTube (126 + 34 nocookie), Dan Luu's own interactive widgets (25, several with `srcdoc`), Art19 and Transistor podcast players (11), Embedly (7), Vimeo, SpeakerDeck, SlideShare, Apple Podcasts, GitHub buttons. ✅ Android: `<p>before</p><iframe…></iframe><p>after</p>` → just `before`/`after`. No link, no placeholder, no thumbnail.
- **Video-only/embed-only posts:** 9 YouTube articles have <200 characters of text; 1746 and 5112 (Alexander Guz) and 4552 (Jessitron) have **zero** text, so the body is empty. 198 articles overall have <40 characters of text and an embed/image/video.
- **`<video>`:** 17 articles / 8 feeds (Anno Union 5139–5145, Dan Lew 4513, William Durand 11678). ✅ Android drops the player but renders the fallback sentence `Your browser doesn't support video`. Poster and `<source>` are ignored on both.
- **`<object>` PDFs/SVG** (Public Object 15455, Psychosomatic 11515): dropped.
- **Direction:** replace each dropped embed with a tappable "▶ Watch on YouTube" / "Open embed" row (title + thumbnail where derivable: `i.ytimg.com/vi/<id>/hqdefault.jpg`), instead of nothing.

### AR-18 — Scripts, canvas, MathJax
- `<script>` is removed (good) but the page often relies on it: 134 articles / 17 feeds. Marc Brooker (46) ships MathJax config scripts, so inline math appears as raw `\( … \)` / `$ … $` TeX; 6 of his posts embed `<canvas>` simulations with `<input type=range>` controls (1535, 14230, 14232, 14267, 14884) that render as nothing but leave captions like "What your server sees:" pointing at a missing graph. Jake Archibald (5115, 14859, 16859) has interactive demos with `<style>` + `<script>` + form controls. These are inherently non-renderable; the realistic goal is a visible "interactive content — open original" notice.

### AR-19 — MathML
- ✅ Android renders KaTeX output (`<math><semantics><mrow>…<annotation encoding="application/x-tex">n^2</annotation>`) as `n2n^2`: the visible MathML text *and* the TeX annotation are both emitted. James Sinclair 14591, 14604, 14606. 📖 Web strips tags and shows the same duplication.
- Direction: drop `<annotation>`, optionally prefer it over the MathML text, render as inline monospace/italic.

---

## D. Content, metadata and list-level issues

### AR-20 — Empty bodies (1,310 articles, 18%)
- 1,189 empty-string + 121 NULL content. Breakdown: ~1,000 manga chapter feeds (fanfox/mangafox/mangahere — title + link only, no description), but also **real blogs where full content is likely being missed by the fetcher**: Romain Guy (152 empty), Antonio Leiva (119 NULL), Tim Ruffles (29), HeydonWorks (2), Pedal Assist Coding, nathan leclaire.
- 🔍 What users see: Android falls back to `<p>${excerpt}</p>` which is also empty → blank pane; web renders nothing above the footer URL. A "No preview — Open original" state is missing.
- 🔍 Investigate separately whether `fetcher.rs` (which uses `entry.content.body` then `entry.summary`) is missing e.g. `content:encoded`/`media:description` for the blog feeds.

### AR-21 — Teaser-only / plain-text bodies
- **Phoronix:** 1,162 articles that are a single plain-text paragraph (avg 257 chars, always ends with `…`) — the feed only provides a teaser. Legitimate, but the reader shows a very thin page; the "Open original" affordance is the real content path.
- **Swizec Teller:** 70 articles end in a "Read more" link with a one-line teaser; 12026/12027 (One Man Army) end in `[&#8230;] Source`.
- **Plain-text with newlines** (Minko Gechev 16266, 16284, 16292, 16294 — 10 articles): ✅ Android preserves single newlines (renders as lines); 📖 web collapses them into one paragraph. Inconsistent between clients.

### AR-22 — Titles
- **Empty:** 14 empty-string + 1 NULL (Alexander Guz 12, Guillaume Bogard 3). `FeedRepository` maps only `null` → "Untitled" (`title ?: "Untitled"`), so the 14 empty strings render as a blank title. Alexander Guz's items are microblog notes where the body is the content.
- **HTML entities in titles:** 9 articles / 4 feeds contain `&amp;` etc. (Stark Raving Finkle 11087, 11426, 11444, 11454) which are shown literally as `Tools &amp; Benchmarking` (titles are rendered as text, not HTML).
- **Template junk:** mrale.ph 16659 `{{ post.title }}` with content `<a href="https://mrale.ph{{ post.url }}">read it here</a>` — upstream bug; relevant only as a "garbage in" test case.
- **Whitespace:** 7 titles contain double spaces/newlines/tabs (Phoronix 15175, 15581, 11225). Compose preserves double spaces; browsers collapse.
- **Long:** 3 titles >140 chars (High Scalability "Sponsored Post" lists 11944/11946; Dan Luu 14820) — check truncation/ellipsis in list rows.

### AR-23 — Dates
- **Year 0001** (`published = -62135596800`, Go/.NET zero date): 15 articles (Guillaume Bogard 13469–13471…, 11512 "About").
- **1970-01-01:** 21 articles (all Peace Maker chapters, 12949 …).
- **Future date:** 1 article (Crystal 5110, `2027-07-02`), which pins to the top of any date-sorted list for ~7 months.
- 🔍 Neither client's date formatting/"relative time" for these values was exercised. `articles.fetched_at` exists and is the natural fallback.

### AR-24 — Title repeated in the body
- 163 articles / 5 feeds start the body with the same text as the title as `<h1>`/`<h2>`/`<p>`: Marc Brooker 152 (e.g. 1535–1537), the morning paper 8, Rust Blog 13712, Let's Encrypt. The reader already prints the title, so it is shown twice. Direction: de-duplicate when the first block's text equals the title.

### AR-25 — Excerpts and reading time (`stripHtml`)
- `stripHtml` decodes only `&amp; &lt; &gt; &quot; &#39; &nbsp;`. **1,317 articles** contain other entities (`&rsquo;`, `&hellip;`, `&#8217;`, `&mdash;`, `&apos;` — Design Milk 244, Stark Raving Finkle 322, Let's Encrypt 91) that show up as raw `&rsquo;` in list excerpts. `&apos;` alone: 67 articles (ReLIFE 26, Dan Lew 11).
- It also strips tags only — it does not drop `<style>`/`<script>` bodies or `<svg>`/`<title>` text: 18 articles *start* with `<style>`/`<script>` (ONGOING DEV 12, V8 3, William Durand 11729), so their excerpt is CSS.
- `minutesToRead` counts those same CSS/JS words. Articles that are image-only (495 start with `<img>`: Design Milk 310, xkcd 74) get an empty excerpt and "1 min".
- 🔍 Only the shared KMP util produces excerpts (`FeedRepository.kt:50-51`), so a fix there covers both clients.

### AR-26 — Mojibake
- 6 articles / 2 feeds contain `â€™`, `Ã©` etc. in the body (Stark Raving Finkle 11363, 11366, 11402; Android Developers Backstage 13225). Double-decoded upstream. Probably unfixable server-side without a heuristic re-decode; included so it is not mistaken for a renderer bug.

### AR-27 — Boilerplate in bodies
- Feedburner/share-button footers: Android Developers Backstage 152, AddToAny `a2a_` buttons in *Please Listen to Me* (10; 11063…). Twitter share button markup in HeydonWorks 14498 (inside a CDATA remnant).
- **Direction (optional):** a small server- or client-side stripper for known footers; low priority.

### AR-28 — Empty paragraphs and `<br>` runs
- 137 articles contain ≥3 empty paragraphs (`<p></p>`, `<p>&nbsp;</p>`, `<p><br></p>`; Metadata 44, Android Developers' Blog 32). 86 articles contain runs of ≥3 `<br>` (À la fortune du mot 28, Tu mourras moins bête 21, Coeur de Sylva 15).
- ✅ Android: `<p>a</p><br><br><br><br><p>b</p>` → `a` + **six** blank lines + `b`; `<p>&nbsp;</p>` becomes a visible blank paragraph.
- Direction: collapse ≥2 consecutive blank lines to one paragraph gap.

### AR-29 — Android inline sizes ignore the reading font-size preference
- 📖 `h2`=18 sp, `h3`=16 sp, `pre/code/kbd`=14 sp are hard-coded in `htmlToContentSegments`, whereas the body size is user-set between 14 and 24 sp. At body sizes ≥ 18 sp a section heading is *smaller than the paragraph it introduces*, and code is smaller than body text. Direction: express sizes as multipliers of the current body size.

### AR-30 — Web sanitizer: `>` inside a quoted attribute
- 📖 The tag regex is `<([a-zA-Z][a-zA-Z0-9]*)([^>]*)>`, so a `>` inside an attribute value ends the tag early and the rest of the attribute leaks as visible body text. Prod: 405 tags / 6 articles / 2 feeds — Ben Lesh's TypeScript posts (14585–14589, `<data-lsp lsp="(method) Array&lt;User>.forEach(callbackfn: …">` — the tooltip signature appears in the text) and Dan Luu 6119 (`<abbr title="…">`).
- Also (📖 by reading): the whole sanitizer is regex-based and not an HTML parser — unbalanced `<script>` without a close tag strips the rest of the document (not present in this data: scripts/iframes/styles are balanced in all articles), `<scriptfoo>`-style prefixes match, etc. A fuzz/regression corpus drawn from `prod.db` would catch these.

### AR-31 — See AR-21 (plain-text newlines).

### AR-32 — Wide/long content
- **Very long unbroken tokens (>80 chars):** 28 articles (rulers of `------` in Coeur de Sylva 2622, `.addVertexData…` and jar names with `&nbsp;`). 🔍 Android wraps anywhere; the web reader body has no `overflow-wrap` rule, so a long token can overflow the column.
- **Wide `<pre>`:** 89 articles with a code line >120 chars. Web scrolls horizontally; 🔍 Android wraps (no scroll container).
- **Wide images:** `width="…"` attributes >800 px in 276 articles — the web sanitizer drops width/height and forces `max-width:100%`, Android fills the column; no problem expected, listed so layout tests include a very wide image and a very narrow one (Fold 8 cover display is ~475 dp wide).

### AR-33 — Huge articles
- 135 articles are >100 KB, 5 are >300 KB. Largest: 6119 Dan Luu (2.7 MB, many `<iframe srcdoc>` widgets), 16859 Jake Archibald "JPEG XL vs AVIF" (935 KB, interactive comparison), 11769 V8 Liftoff (825 KB, base64 SVG data URIs), 14757 Dan Luu "Fsyncgate" (568 KB).
- 🔍 Android builds a single `AnnotatedString` per text run and one `Text` composable for it (a 500 KB article is thousands of paragraphs in one `Text`); parsing happens inside `remember` during composition. 🔍 Web runs several regex passes plus `lowercase()` copies over the whole string on the main thread. **Both need to be measured on CI** (see feedback: local box is loaded) with these four IDs as fixtures.

---

## Checked and *not* found in this data set

So we know what is *not* a current problem (but would be handled badly if it appeared):
- `<audio>` elements: 0 (podcast players come in as iframes — AR-17). Enclosures/media attachments aren't stored at all (`articles` has no enclosure/thumbnail column), so podcast and YouTube-channel feeds can only ever show what is in `content`.
- Lazy-load images with `data-src` and empty `src`: 0.
- RTL text or `dir="rtl"`: 0. Heavy CJK content: 0 (manga feed titles are romanized).
- Unbalanced `<script>`/`<iframe>`/`<style>`: 0.
- `U+FFFD` replacement characters: 0.
- Double-escaped HTML as *prose* (`&lt;p&gt;` rendered as text): 1 (igvita 11580); the 56 other hits are legitimate code samples.
- `javascript:`/`data:text/html` URLs: not searched here (security tests already exist in `ReaderPaneSanitizerTest`).

## Related, but not rendering (noticed in passing)

- **Duplicate chapters:** 451 (feed, title) groups have >1 article (461 extra rows), e.g. fanfox "The New Gate Ch.127" exists as both `http://` and `https://` links (ids 17023, 17208) because the GUID follows the URL scheme. Looks like a dedup problem in `add_article`, not a reader problem.
- **Dead feeds named `[DELETE] …`** are still subscribed (feed 175).
- `prod.db-shm` / `prod.db-wal` appeared in the repo root when the DB was first opened with the `sqlite3` CLI. They are untracked SQLite sidecar files; keep `prod.db*` out of commits.

## How to extend this list

- Add a new `AR-NN` heading under the right section and a row in the summary table.
- Give: what's wrong, which client(s), prod count + 2–3 article IDs, confidence marker, optional direction.
- Query helper used for the counts: all scans were read-only regexes over `articles.content` joined to `feeds`; to re-run an ad-hoc check open the DB read-only (`sqlite3 'file:prod.db?mode=ro' …` or Python `sqlite3.connect('file:prod.db?mode=ro', uri=True)`), which avoids creating the `-wal`/`-shm` files.
