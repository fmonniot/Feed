package eu.monniot.feed.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import eu.monniot.feed.shared.ArticleItem
import eu.monniot.feed.shared.util.DeclaredSize
import eu.monniot.feed.shared.util.EmbedKind
import eu.monniot.feed.shared.util.EmbedLink
import eu.monniot.feed.shared.util.ICON_MAX_PX
import eu.monniot.feed.shared.util.articleBodyHtml
import eu.monniot.feed.shared.util.declaredIconSize
import eu.monniot.feed.shared.util.embedLink
import eu.monniot.feed.shared.util.imageCaption
import eu.monniot.feed.shared.util.pixelsToDp
import eu.monniot.feed.shared.util.inlineImageSize
import eu.monniot.feed.shared.util.isTrackingImage
import eu.monniot.feed.ui.theme.ButtonSize
import eu.monniot.feed.ui.theme.FeedTone
import eu.monniot.feed.ui.theme.FeedTheme
import eu.monniot.feed.ui.theme.IbmPlexSans
import eu.monniot.feed.ui.theme.InlineReaderNote
import eu.monniot.feed.ui.theme.LocalFeedColors
import eu.monniot.feed.ui.theme.LocalFeedTypography
import eu.monniot.feed.ui.theme.SourceSerif4
import eu.monniot.feed.ui.theme.tokens
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import org.jsoup.Jsoup
import org.jsoup.nodes.DataNode
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

// ---------------------------------------------------------------------------
// HTML → content segments converter (Jsoup-based)
// ---------------------------------------------------------------------------

/**
 * A chunk of article body content, in document order.
 *
 * [AnnotatedString] cannot embed images, so article HTML is split into an
 * ordered list of [Text] and [Image] segments (BUG-50) instead of a single
 * flat [AnnotatedString]. The reader renders each [Text] segment in a
 * [androidx.compose.material3.Text] and each [Image] segment via Coil's
 * `AsyncImage`, preserving both text selection/formatting and inline images.
 */
sealed class ContentSegment {
    /**
     * Styled text. [anchors] maps an in-page link target (`id` / `<a name>` that some `href="#…"`
     * points at) to its character offset in [annotatedString], so the reader can scroll to it (AR-09).
     * A [code] segment is one `<pre>` / `<xmp>` block: the reader shows it on a panel, never wraps its lines
     * and scrolls it sideways (AR-32).
     */
    data class Text(
        val annotatedString: AnnotatedString,
        val anchors: Map<String, Int> = emptyMap(),
        val code: Boolean = false,
    ) : ContentSegment()

    /**
     * An image. [width] / [height] are the declared size (dp) of an icon-sized image
     * (<= [ICON_MAX_PX] px, AR-13), which is shown at that size instead of the column width.
     * [caption] is the image's `title` attribute (xkcd's punchline), shown under it (AR-15).
     */
    data class Image(
        val src: String,
        val alt: String,
        val width: Int? = null,
        val height: Int? = null,
        val caption: String? = null,
    ) : ContentSegment()

    /**
     * A data table (AR-04). Rows are padded to [columns] grid columns, so the renderer can lay
     * cells out as a plain grid. Tables that cannot be shown as a grid (layout tables holding
     * images or other tables) are linearized into [Text] segments instead.
     */
    data class Table(val rows: List<List<TableCell>>, val columns: Int) : ContentSegment()

    /** A thematic break (`<hr>`), drawn as a horizontal rule (AR-05). */
    data object Divider : ContentSegment()

    /**
     * A tappable row standing in for an `<iframe>` / `<video>` / `<object>` embed, which the reader
     * never loads (AR-17). Tapping opens [url] (the watch page for YouTube / Vimeo, the embed's own
     * URL otherwise); [thumbnailUrl] is a still image when one can be derived.
     */
    data class Embed(
        val url: String,
        val title: String?,
        val label: String,
        val host: String,
        val thumbnailUrl: String?,
    ) : ContentSegment()
}

/** One `<th>`/`<td>` of a [ContentSegment.Table]; [colSpan] grid columns wide. */
data class TableCell(val text: AnnotatedString, val header: Boolean, val colSpan: Int = 1)

/** An open `<ul>`/`<ol>` while walking the DOM (AR-03). */
private class ListCtx(
    val ordered: Boolean,
    /** Number the next `<li>` gets (ordered lists only). */
    var counter: Int,
    val countDown: Boolean,
    /** Hanging indent in em: how far wrapped lines sit right of the marker's left edge. */
    val hangEm: Float,
    /** 1-based nesting depth of this list. */
    val depth: Int,
)

/** An open `<li>`: whether its marker has been written decides first-line vs continuation indent. */
private class ItemCtx(val list: ListCtx, var markerWritten: Boolean = false)

/** Paragraph (indent) frame open on the builder; `start` is measured on the current builder. */
private class ParaFrame(val firstEm: Float, val restEm: Float, val serial: Int, val start: Int)

/**
 * A span (style or link) currently open on the text builder while walking the
 * DOM. When an inline `<img>` forces a mid-walk flush, the accumulating
 * [AnnotatedString.Builder] is replaced; these frames let us close every open
 * span on the old builder and re-open them on the fresh one, so styling and
 * links carry across the image boundary instead of being silently lost (BUG-50
 * follow-up), and link offsets stay measured against the current builder rather
 * than a discarded one — which is what caused the reversed-range crash.
 */
private sealed class OpenSpan {
    data class Style(val style: SpanStyle) : OpenSpan()

    /** [start] is the offset — on the *current* builder — where this link began. */
    data class Link(
        val href: String,
        val annotation: LinkAnnotation.Url,
        var start: Int,
    ) : OpenSpan()
}

/**
 * Heading and code sizes, relative (`em`) to the reader's body font size so they follow the user's
 * font-size preference (AR-02, AR-29): a fixed `sp` size stopped being larger than the paragraph it
 * introduces once the user picked a big body size. `h4`-`h6` keep the body size.
 */
private val H1_FONT_SIZE = 1.35.em
private val H2_FONT_SIZE = 1.2.em
private val H3_FONT_SIZE = 1.1.em

/** `<pre>`, `<code>`, `<samp>`, `<kbd>`: monospace, a little smaller than the body text. */
private val CODE_FONT_SIZE = 0.9.em

/** `<sup>`/`<sub>` size relative to the surrounding text (AR-08). */
private val SCRIPT_FONT_SIZE = 0.75.em

/** `<small>` size relative to the surrounding text (AR-08). */
private val SMALL_FONT_SIZE = 0.85.em

/** `<mark>` background: translucent amber, readable on both light and dark reader themes (AR-08). */
private val MARK_BACKGROUND = Color(0x66FFD54F)

/** A thin gap kept between a word and a footnote marker (`word<sup><a>1</a></sup>`), so they don't read as one token (AR-08). */
private const val FOOTNOTE_GAP = "\u2009"

/** Left indent of a `<blockquote>`, per nesting level, in em (AR-07). */
private const val QUOTE_INDENT_EM = 1.25f

// List layout, in em so it follows the user's font-size preference (AR-03).
private const val LIST_BASE_INDENT_EM = 0.5f
private const val LIST_LEVEL_INDENT_EM = 1.5f
private const val LIST_BULLET_HANG_EM = 0.9f
private const val LIST_NUMBER_HANG_EM = 0.65f
private const val LIST_NUMBER_HANG_EM_PER_DIGIT = 0.5f
private val BULLETS = listOf("•", "◦", "▪")

/**
 * Block containers that start and end on their own line (like a browser's
 * `display: block` with no margin): `<div>first</div><div>second</div>` reads as
 * two lines, not `firstsecond` (AR-01).
 */
private val LINE_BLOCK_TAGS = setOf("div", "center", "dd", "address")

/**
 * Block containers that are separated from their neighbours by a paragraph gap
 * (a blank line), like sections of an article (AR-01).
 */
private val PARAGRAPH_BLOCK_TAGS = setOf(
    "section", "article", "header", "footer", "nav", "aside", "main",
    "figure", "figcaption", "details", "dl",
)

/**
 * True for an element the author hides: the `hidden` attribute, `aria-hidden="true"`, or an inline
 * `style` with `display:none` / `visibility:hidden` (whitespace, case and `!important` tolerated)
 * (AR-14). Class names such as `class="hidden"` are CSS hooks we cannot apply, so they do not count.
 */
private fun isHiddenElement(el: Element): Boolean {
    if (el.hasAttr("hidden")) return true
    if (el.attr("aria-hidden").trim().equals("true", ignoreCase = true)) return true
    return el.attr("style").split(';').any { declaration ->
        val colon = declaration.indexOf(':')
        if (colon < 0) return@any false
        val name = declaration.substring(0, colon).trim().lowercase()
        val value = declaration.substring(colon + 1).lowercase().replace("!important", "").trim()
        (name == "display" && value == "none") || (name == "visibility" && (value == "hidden" || value == "collapse"))
    }
}

private val URL_SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")

/** This text without the line breaks at its start and end (spans are clipped to what is left). */
private fun AnnotatedString.trimNewlines(): AnnotatedString {
    val start = text.length - text.trimStart('\n').length
    val end = text.trimEnd('\n').length
    return if (end <= start) AnnotatedString("") else subSequence(start, end)
}

/**
 * True when [node] sits in a block (not an inline `<span>`/`<b>`) whose children are all blank text,
 * non-breaking spaces or `<br>`: nothing but spacing.
 */
private fun isSpacerParent(node: Node): Boolean {
    val parent = node.parent() as? Element ?: return false
    if (parent.tag().isInline) return false
    return parent.childNodes().all { sibling ->
        (sibling is TextNode && isBlankOrNbsp(sibling.wholeText)) || (sibling is Element && sibling.tagName().equals("br", ignoreCase = true))
    }
}

/** True for text that is only whitespace and non-breaking spaces (`<p>&nbsp;</p>`). */
private fun isBlankOrNbsp(text: String): Boolean = text.all { it.isWhitespace() || it == '\u00A0' }

/** The only schemes a link may carry, as on the web client; anything else is shown as plain text. */
private val ALLOWED_LINK_SCHEMES = setOf("http", "https", "mailto", "tel")

/** An `href` the way browsers read it: control characters dropped, surrounding whitespace trimmed. */
private fun normalizeHref(raw: String): String = raw.filter { it.code > 0x1F && it.code != 0x7F }.trim()

/**
 * Where a link goes, or null when it must not be a link (it is then shown as plain text) (AR-09,
 * AR-10, AR-11). The `href` is normalised once and that value is used for every decision:
 * - `#fragment`: a link only when its target is in the article ([anchorTargets]);
 * - `http:`, `https:`, `mailto:`, `tel:`: as written;
 * - any other scheme (`javascript:`, `data:`, `file:`, `content:`, `intent:`, `ftp:`, and
 *   `localhost:8080/x`, which a browser would also read as a scheme): not a link;
 * - no scheme (`/path`, `path`, `../x`, `?q`, `//host/x`): resolved against the article's URL with
 *   jsoup's `absUrl`, and as written when there is no base to resolve against.
 */
private fun linkTarget(a: Element, anchorTargets: Set<String>): String? {
    val href = normalizeHref(a.attr("href"))
    if (href.isEmpty()) return null
    if (href.startsWith("#")) return href.takeIf { href.substring(1).trim() in anchorTargets }
    val scheme = URL_SCHEME.find(href)?.value?.dropLast(1)?.lowercase()
        ?: return a.absUrl("href").ifBlank { href }
    return href.takeIf { scheme in ALLOWED_LINK_SCHEMES }
}

/** Direct rows of a table (not those of tables nested in its cells). */
private fun directRows(table: Element): List<Element> =
    table.select("> tr, > thead > tr, > tbody > tr, > tfoot > tr")

private fun rowCells(row: Element): List<Element> =
    row.children().filter { it.tagName().lowercase() in setOf("td", "th") }

/**
 * A table we render as a grid: at least one row with two cells, no images or nested tables
 * (those are layout tables and read better as a flow), and no `rowspan` (a cell spanning rows
 * would shift every later cell of the rows it covers, so such tables are flowed instead).
 */
private fun isDataTable(table: Element): Boolean {
    val rows = directRows(table)
    if (rows.none { rowCells(it).size >= 2 }) return false
    val hasRowSpan = rows.any { row ->
        rowCells(row).any { (it.attr("rowspan").trim().toIntOrNull() ?: 1) > 1 }
    }
    if (hasRowSpan) return false
    return table.select("img, svg, table, iframe, video, object").none { it !== table }
}

/** Builds the [ContentSegment.Table] for [table]: cells flattened to text, rows padded to a grid. */
private fun tableToGrid(table: Element, accentColor: Color, baseUri: String, anchorTargets: Set<String>): ContentSegment.Table? {
    val rows = directRows(table).map { row ->
        rowCells(row).map { cell ->
            val text = convertHtml(cell.html(), accentColor, baseUri, anchorTargets)
                .filterIsInstance<ContentSegment.Text>()
                .let { segs ->
                    // One newline between a cell's text segments; a code block (`<pre>`, its own segment)
                    // is a paragraph of its own, so it does not run into the prose around it.
                    var previous: ContentSegment.Text? = null
                    segs.fold(AnnotatedString("")) { acc, seg ->
                        // (The cell's pretty-printed source leaves line breaks at the edges of segments around a `<pre>`.)
                        val text = if (seg.code || previous?.code == true) seg.annotatedString.trimNewlines() else seg.annotatedString
                        val gap = if (previous == null) "" else if (previous!!.code || seg.code) "\n\n" else "\n"
                        val accText = if (seg.code && acc.isNotEmpty()) acc.trimNewlines() else acc
                        previous = seg
                        if (acc.isEmpty() && gap.isEmpty()) text else accText + AnnotatedString(gap) + text
                    }
                }
            TableCell(
                text = text,
                header = cell.tagName().equals("th", ignoreCase = true),
                colSpan = cell.attr("colspan").trim().toIntOrNull()?.coerceIn(1, 20) ?: 1,
            )
        }
    }.filter { it.isNotEmpty() }
    if (rows.all { row -> row.all { it.text.isBlank() } }) return null
    val columns = rows.maxOf { row -> row.sumOf { it.colSpan } }
    val padded = rows.map { row ->
        val missing = columns - row.sumOf { it.colSpan }
        if (missing > 0) row + TableCell(AnnotatedString(""), header = false, colSpan = missing) else row
    }
    return ContentSegment.Table(rows = padded, columns = columns)
}

/**
 * Converts an HTML string to an ordered list of [ContentSegment]s.
 *
 * Allowlist: `<p>`, `<a href>`, `<strong>`/`<b>`, `<em>`/`<i>`, `<blockquote>`,
 *            `<ul>`/`<ol>`/`<li>`, `<h1>`–`<h6>`, `<br>`, `<img src>`,
 *            `<pre>`, `<code>`, `<samp>`, `<kbd>`, inline formatting (`<u>`, `<del>`/`<s>`,
 *            `<sup>`/`<sub>`, `<small>`, `<mark>`, `<q>`, `<cite>`).
 * Stripped:  `<script>`, `<iframe>`, `<style>`, inline event handlers, `javascript:` URLs,
 *            hidden elements (`hidden`, `aria-hidden`, `display:none`).
 *
 * Links use [LinkAnnotation.Url] (modern, non-deprecated API) so [Text] handles
 * clicks natively. A legacy "URL" string annotation is also added so that
 * unit tests can query hrefs via [AnnotatedString.getStringAnnotations].
 *
 * `<img>` elements — wherever they appear, including nested inside `<p>` — flush
 * any accumulated text into a [ContentSegment.Text] segment, emit a
 * [ContentSegment.Image] segment, and resume text accumulation afterwards. This
 * keeps images in their original document position relative to surrounding text.
 *
 * @param accentColor used for link span foreground color.
 * @param baseUri the article's URL, used to resolve relative `<img src>` values to
 *                absolute URLs (via Jsoup's `absUrl`). Pass an empty string when no
 *                article URL is available — already-absolute `src` values still work.
 */
fun htmlToContentSegments(
    html: String,
    accentColor: androidx.compose.ui.graphics.Color,
    baseUri: String = "",
): List<ContentSegment> = convertHtml(html, accentColor, baseUri, externalTargets = null)

/**
 * The `#fragment` values of `<a href="#…">` links in [doc] that point at an element of the
 * document (`id` or `<a name>`) — the only in-page links that can scroll anywhere (AR-09).
 */
private fun findAnchorTargets(doc: org.jsoup.nodes.Document): Set<String> {
    val linked = doc.select("a[href]").map { normalizeHref(it.attr("href")) }
        .filter { it.startsWith("#") }.map { it.substring(1).trim() }.filter { it.isNotEmpty() }.toSet()
    if (linked.isEmpty()) return emptySet()
    val existing = HashSet<String>()
    doc.select("[id]").forEach { existing += it.id().trim() }
    doc.select("a[name]").forEach { existing += it.attr("name").trim() }
    return linked intersect existing
}

/**
 * Implementation of [htmlToContentSegments]. [anchorTargets] is null for a whole document (found
 * from [html] itself) and the enclosing document's targets when converting a table cell, whose own
 * HTML lacks the elements its links point at.
 */
private fun convertHtml(
    html: String,
    accentColor: androidx.compose.ui.graphics.Color,
    baseUri: String,
    externalTargets: Set<String>?,
): List<ContentSegment> {
    val doc = Jsoup.parse(html, baseUri)
    // Hidden content (display:none, hidden, aria-hidden) is not shown, subtree included (AR-14).
    doc.body().select("*").filter { it !== doc.body() && isHiddenElement(it) }.forEach { it.remove() }
    // Strip disallowed elements entirely
    // MathML (KaTeX output) carries the TeX source in <annotation>: it is not content, and showing
    // it next to the rendered formula duplicated every formula ("n2n^2", AR-19).
    doc.select("annotation, annotation-xml").remove()
    // (<iframe>, <video> and <object> are not dropped silently: each becomes an Embed row below, AR-17.)
    doc.select("script, style").remove()
    // Remove javascript: hrefs (remaining <a> tags are safe)
    doc.select("a[href^=javascript:]").removeAttr("href")
    // Strip inline event handlers (onclick, onmouseover, etc.)
    doc.select("*").forEach { el ->
        el.attributes().toList()
            .filter { attr -> attr.key.startsWith("on") }
            .forEach { attr -> el.removeAttr(attr.key) }
    }

    val anchorTargets = externalTargets ?: findAnchorTargets(doc)

    val linkStyle = TextLinkStyles(
        style = SpanStyle(
            color = accentColor,
            textDecoration = TextDecoration.Underline,
        )
    )

    val segments = mutableListOf<ContentSegment>()
    var builder = AnnotatedString.Builder()

    // In-page link targets (AR-09): ids met while walking wait in [pendingAnchors] until the next
    // text is written, then get that text's offset. [anchors] belongs to the current builder.
    val pendingAnchors = mutableListOf<String>()
    var anchors = mutableMapOf<String, Int>()

    // Spans open on `builder` right now, outermost-first. Kept in sync with the
    // builder's own push/pop stack so a mid-walk flush can re-create them.
    val openSpans = ArrayDeque<OpenSpan>()

    // Block separation is *lazy*: a block boundary only records how many newlines
    // it wants before the next piece of content ([pendingNl]); they are written
    // when that content arrives, minus the newlines already at the end of the
    // text ([tailNl]). Consecutive boundaries therefore collapse
    // (`</p></div><div><p>` is one paragraph gap, not four newlines), and nothing
    // is written at the very start of a segment or after a flush.
    var pendingNl = 0
    var tailNl = 0

    // Paragraph-level styling (list hanging indents). Compose lays a ParagraphStyle
    // range out as its own paragraph: a line break is implicit at its boundaries and
    // a '\n' next to the boundary renders as an extra blank line. So the lazy break
    // logic below counts a boundary as one of the newlines it owes (see beforeContent).
    val listStack = ArrayDeque<ListCtx>()
    val itemStack = ArrayDeque<ItemCtx>()
    var quoteDepth = 0
    var paraSerial = 0
    var frame: ParaFrame? = null
    var lastStyled = false

    // Active text decorations (AR-08). A span's `textDecoration` replaces its parent's instead
    // of adding to it, so `<a><del>x</del></a>` needs an explicit underline + line-through.
    var underlineDepth = 0
    var strikeDepth = 0

    /** Last character written on the current builder (null at the start of a segment). */
    var lastChar: Char? = null

    /** The decoration for text inside the currently open `<u>`/`<del>`/links, or null for none. */
    fun activeDecoration(): TextDecoration? = when {
        underlineDepth > 0 && strikeDepth > 0 -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
        underlineDepth > 0 -> TextDecoration.Underline
        strikeDepth > 0 -> TextDecoration.LineThrough
        else -> null
    }

    /** True while a `<pre>` block is being written: [flushText] then emits it as a code segment (AR-32). */
    var nextFlushIsCode = false

    /** Open `<pre>` / `<code>` scopes: the code size is applied by the outermost one only. */
    var codeDepth = 0

    /** True right after a list marker: the item's first block must continue the marker's line. */
    var atItemStart = false

    /** Asks for at least [n] newlines between the previous and the next content. */
    fun ensureBreak(n: Int) {
        if (n > pendingNl) pendingNl = n
    }

    /** A block is starting: like [ensureBreak], except right after a list marker (`<li><p>a</p></li>`). */
    fun startBlock(n: Int) {
        if (!atItemStart) ensureBreak(n)
    }

    /** Indent (first line, other lines) in em for content written right now, or null for none. */
    fun currentIndentEm(): Pair<Float, Float>? {
        val quoteEm = quoteDepth * QUOTE_INDENT_EM
        val item = itemStack.lastOrNull()
            ?: return if (quoteDepth > 0) quoteEm to quoteEm else null
        val base = quoteEm + (item.list.depth - 1) * LIST_LEVEL_INDENT_EM + LIST_BASE_INDENT_EM
        val rest = base + item.list.hangEm
        return if (item.markerWritten) rest to rest else base to rest
    }

    fun closeFrame() {
        val f = frame ?: return
        frame = null
        if (builder.length > f.start) {
            builder.addStyle(
                ParagraphStyle(textIndent = TextIndent(firstLine = f.firstEm.em, restLine = f.restEm.em)),
                f.start,
                builder.length,
            )
        }
    }

    /**
     * Writes the block separation owed before the next content and (re)opens the
     * paragraph frame that content belongs to.
     */
    fun beforeContent() {
        val desired = currentIndentEm()
        val current = frame
        val sameFrame = current != null && desired != null && current.serial == paraSerial
        if (!sameFrame) closeFrame()
        if (builder.length > 0) {
            // A boundary between two paragraph ranges, or between a range and plain
            // text, already breaks the line by itself: it stands for one owed newline,
            // and between two ranges there is no way to ask for more.
            val boundary = !sameFrame && (lastStyled || desired != null)
            var need = pendingNl - tailNl - (if (boundary) 1 else 0)
            if (boundary && lastStyled && desired != null) need = 0
            if (need > 0) {
                builder.append("\n".repeat(need))
                tailNl += need
            }
        }
        pendingNl = 0
        if (!sameFrame && desired != null) {
            frame = ParaFrame(desired.first, desired.second, paraSerial, builder.length)
        }
        lastStyled = desired != null
    }

    /** Appends content text, first writing any block separation that is owed. */
    fun appendText(text: String, isMarker: Boolean = false) {
        if (text.isEmpty()) return
        beforeContent()
        atItemStart = isMarker
        for (id in pendingAnchors) anchors.putIfAbsent(id, builder.length)
        pendingAnchors.clear()
        builder.append(text)
        lastChar = text.last()
        val trailing = text.length - text.trimEnd('\n').length
        tailNl = if (trailing == text.length) tailNl + trailing else trailing
    }

    fun flushText() {
        // A list marker with nothing after it (`<li><table>…</table></li>`, `<li><img></li>`)
        // would become a stranded "• " segment; drop it.
        val markerOnly = atItemStart
        closeFrame()
        // Close every span still open on the current builder, recording a legacy
        // "URL" string annotation for the portion of each link accumulated so far
        // (start measured on *this* builder, so the range is never reversed).
        for (i in openSpans.indices.reversed()) {
            val span = openSpans[i]
            if (span is OpenSpan.Link) {
                builder.addStringAnnotation(
                    tag = "URL",
                    annotation = span.href,
                    start = span.start,
                    end = builder.length,
                )
            }
            builder.pop()
        }
        val raw = builder.toAnnotatedString()
        // A code block ends with its last line: no trailing blank lines under the panel.
        val built = if (nextFlushIsCode) raw.subSequence(0, raw.text.trimEnd('\n').length) else raw
        // Drop pure-whitespace segments (e.g. the newline text node between two
        // adjacent <img>s) so they don't render as a stray blank Text composable.
        if (built.isNotBlank() && !markerOnly) {
            // An anchor with no text after it in this segment sits at its end.
            for (id in pendingAnchors) anchors.putIfAbsent(id, built.length)
            pendingAnchors.clear()
            segments.add(ContentSegment.Text(built, anchors, code = nextFlushIsCode))
        } else {
            // The text was dropped: its anchors move on to whatever text comes next.
            pendingAnchors.addAll(0, anchors.keys)
        }
        anchors = mutableMapOf()
        // Re-open the same spans on a fresh builder so styling/links continue past
        // the flushed image, resetting link starts to the new builder's offsets.
        builder = AnnotatedString.Builder()
        pendingNl = 0
        tailNl = 0
        lastChar = null
        lastStyled = false
        atItemStart = false
        for (span in openSpans) {
            when (span) {
                is OpenSpan.Style -> builder.pushStyle(span.style)
                is OpenSpan.Link -> {
                    builder.pushLink(span.annotation)
                    span.start = builder.length
                }
            }
        }
    }

    fun emitImage(src: String, alt: String, width: Int? = null, height: Int? = null, caption: String? = null) {
        if (src.isNotBlank()) {
            flushText()
            segments.add(ContentSegment.Image(src = src, alt = alt, width = width, height = height, caption = caption))
        }
    }

    fun emitEmbed(link: EmbedLink) {
        flushText()
        segments.add(
            ContentSegment.Embed(
                url = link.url, title = link.title, label = link.label, host = link.host, thumbnailUrl = link.thumbnailUrl,
            )
        )
    }

    /** An attribute holding a URL, resolved against the article's URL (as written when there is no base). */
    fun urlAttr(el: Element, name: String): String {
        val raw = el.attr(name)
        return if (raw.isBlank()) "" else el.absUrl(name).ifBlank { raw }
    }

    // Style/link scopes that survive a mid-scope flush: the frame is tracked in
    // `openSpans` while the block runs, so `flushText` can carry it over.
    fun withStyleScope(style: SpanStyle, block: () -> Unit) {
        builder.pushStyle(style)
        openSpans.addLast(OpenSpan.Style(style))
        block()
        openSpans.removeLast()
        builder.pop()
    }

    /**
     * Monospace text at [CODE_FONT_SIZE]. The size is relative to the enclosing text, so it is applied once:
     * `<pre><code>` must not shrink twice.
     */
    fun withCodeScope(block: () -> Unit) {
        val style = if (codeDepth == 0) SpanStyle(fontFamily = FontFamily.Monospace, fontSize = CODE_FONT_SIZE)
        else SpanStyle(fontFamily = FontFamily.Monospace)
        codeDepth++
        withStyleScope(style, block)
        codeDepth--
    }

    /** A decorating scope (`<u>`, `<del>`): [style] gets the combined decoration of every open decorating scope. */
    fun withDecorationScope(strike: Boolean, style: SpanStyle, block: () -> Unit) {
        if (strike) strikeDepth++ else underlineDepth++
        withStyleScope(style.merge(SpanStyle(textDecoration = activeDecoration())), block)
        if (strike) strikeDepth-- else underlineDepth--
    }

    fun withLinkScope(href: String, block: () -> Unit) {
        // Links are underlined; inside a struck-through run they stay struck through as well.
        underlineDepth++
        val annotation = LinkAnnotation.Url(
            url = href,
            styles = TextLinkStyles(style = linkStyle.style?.merge(SpanStyle(textDecoration = activeDecoration()))),
        )
        builder.pushLink(annotation)
        openSpans.addLast(OpenSpan.Link(href = href, annotation = annotation, start = builder.length))
        block()
        underlineDepth--
        val frame = openSpans.removeLast() as OpenSpan.Link
        // Legacy "URL" annotation for the final segment's portion of the link so
        // unit tests can query the href without a composable context.
        builder.addStringAnnotation(
            tag = "URL",
            annotation = frame.href,
            start = frame.start,
            end = builder.length,
        )
        builder.pop()
    }

    /** A heading: its own paragraph, in [style]. */
    fun heading(style: SpanStyle, children: () -> Unit) {
        startBlock(2)
        withStyleScope(style, children)
        ensureBreak(2)
    }

    fun appendNode(node: Node) {
        if (node is Element && anchorTargets.isNotEmpty()) {
            val id = node.id().trim()
            if (id in anchorTargets) pendingAnchors += id
            if (node.tagName().equals("a", ignoreCase = true)) {
                val name = node.attr("name").trim()
                if (name != id && name in anchorTargets) pendingAnchors += name
            }
        }
        when {
            node is TextNode -> {
                // A whitespace-only node at a block boundary (the newline between
                // two <div>s, say) is source formatting, not content.
                // `<p>&nbsp;</p>` spacers are the same kind of formatting (AR-28).
                // Non-breaking spaces count as formatting only in a spacer (`<p>&nbsp;</p>`, `<p>&nbsp;<br></p>`):
                // elsewhere (`<br><span>&nbsp;&nbsp;</span>text`) they are deliberate indentation.
                val spacer = node.isBlank || (isBlankOrNbsp(node.wholeText) && isSpacerParent(node))
                if (spacer && (builder.length == 0 || pendingNl > 0 || tailNl > 0)) return
                appendText(node.wholeText)
            }
            node is Element -> when (val tag = node.tagName().lowercase()) {
                "img" -> {
                    // Short-circuit on a blank raw attribute before consulting
                    // absUrl: with a base URI set, jsoup resolves an empty (or
                    // whitespace-only) src to the base itself — the article's own
                    // page URL — which emitImage would then emit as a broken
                    // image (Coil fetches the HTML page and fails to decode).
                    // Common with lazy-loading markup (`<img src="" data-src="…">`).
                    // Keeping the blank value lets emitImage's isNotBlank() guard
                    // drop it, as it did before the base URI was introduced.
                    val rawSrc = node.attr("src")
                    val src = if (rawSrc.isBlank()) rawSrc else node.absUrl("src").ifBlank { rawSrc }
                    // Tracking pixels (1x1, or a known stat endpoint) are not images (AR-13).
                    if (!isTrackingImage(src, node.attr("width"), node.attr("height"))) {
                        val icon = declaredIconSize(node.attr("width"), node.attr("height"))
                        val caption = imageCaption(node.attr("title"), node.attr("alt"), decodeEntities = false)
                        emitImage(src = src, alt = node.attr("alt"), width = icon?.width, height = icon?.height, caption = caption)
                    }
                }
                // Embeds are never loaded: a row opens them outside the reader (AR-17). An iframe
                // with `srcdoc` (Dan Luu's widgets) has no URL to open and is dropped.
                "iframe" -> {
                    val src = urlAttr(node, "src")
                    if (!node.hasAttr("srcdoc") && !isTrackingImage(src, node.attr("width"), node.attr("height"))) {
                        embedLink(src, node.attr("title"), decodeEntities = false)?.let { emitEmbed(it) }
                    }
                }
                // The player is replaced by a row to the first source; its fallback text ("Your
                // browser doesn't support video") is not content.
                "video" -> {
                    val src = urlAttr(node, "src").ifBlank { node.selectFirst("source[src]")?.let { urlAttr(it, "src") }.orEmpty() }
                    embedLink(src, node.attr("title"), EmbedKind.VIDEO, urlAttr(node, "poster"), decodeEntities = false)?.let { emitEmbed(it) }
                }
                "object" -> {
                    val link = embedLink(urlAttr(node, "data"), node.attr("title"), EmbedKind.OBJECT, decodeEntities = false)
                    // No usable URL: the fallback content (a download link, say) is the content.
                    if (link != null) emitEmbed(link) else node.childNodes().forEach { appendNode(it) }
                }
                // MathML (AR-19): the visible formula as text. Exponents / indices are raised / lowered,
                // a fraction reads `a/b`, a variable is italic. Display math is its own paragraph.
                "math" -> {
                    val display = node.attr("display").equals("block", ignoreCase = true)
                    if (display) startBlock(2)
                    node.childNodes().forEach { appendNode(it) }
                    if (display) ensureBreak(2)
                }
                "msup", "msub", "msubsup" -> {
                    node.children().forEachIndexed { index, child ->
                        val raised = (tag == "msup" && index == 1) || (tag == "msubsup" && index == 2)
                        val lowered = (tag == "msub" && index == 1) || (tag == "msubsup" && index == 1)
                        if (raised || lowered) {
                            val shift = if (raised) BaselineShift.Superscript else BaselineShift.Subscript
                            withStyleScope(SpanStyle(baselineShift = shift, fontSize = SCRIPT_FONT_SIZE)) { appendNode(child) }
                        } else {
                            appendNode(child)
                        }
                    }
                }
                "mfrac" -> node.children().forEachIndexed { index, child ->
                    if (index == 1) appendText("/")
                    appendNode(child)
                }
                "msqrt" -> {
                    appendText("\u221A")
                    node.childNodes().forEach { appendNode(it) }
                }
                // A matrix: cells of a row are separated by a space, rows by a line break.
                "mtable" -> node.children().forEachIndexed { index, row ->
                    if (index > 0) appendText("\n")
                    appendNode(row)
                }
                "mtr" -> node.children().forEachIndexed { index, cell ->
                    if (index > 0) appendText(" ")
                    appendNode(cell)
                }
                "mi" -> {
                    // A single-letter identifier is a variable: italic, as in typeset maths.
                    if (node.text().trim().length == 1) {
                        withStyleScope(SpanStyle(fontStyle = FontStyle.Italic)) { node.childNodes().forEach { appendNode(it) } }
                    } else {
                        node.childNodes().forEach { appendNode(it) }
                    }
                }
                "p" -> {
                    startBlock(2)
                    node.childNodes().forEach { appendNode(it) }
                    ensureBreak(2)
                }
                "br" -> {
                    // Runs of <br> and `<p><br></p>` spacers make one paragraph gap, not a hole (AR-28): a
                    // break is dropped where a gap is already owed or written, and at the start of a
                    // segment (nothing to separate from).
                    if (builder.length > 0 && pendingNl < 2 && tailNl < 2) appendText("\n")
                }
                "hr" -> {
                    flushText()
                    segments.add(ContentSegment.Divider)
                }
                "dt", "summary" -> {
                    // Term / disclosure heading: its own line, emphasised.
                    startBlock(1)
                    withStyleScope(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        node.childNodes().forEach { appendNode(it) }
                    }
                    ensureBreak(1)
                }
                "h1" -> heading(SpanStyle(fontWeight = FontWeight.SemiBold, fontSize = H1_FONT_SIZE)) { node.childNodes().forEach { appendNode(it) } }
                "h2" -> heading(SpanStyle(fontWeight = FontWeight.SemiBold, fontSize = H2_FONT_SIZE)) { node.childNodes().forEach { appendNode(it) } }
                "h3" -> heading(SpanStyle(fontWeight = FontWeight.SemiBold, fontSize = H3_FONT_SIZE)) { node.childNodes().forEach { appendNode(it) } }
                // Minor headings (AR-02): semi-bold at body size, so they stay in step with the
                // user's font-size preference instead of shrinking below the text they introduce.
                "h4", "h5", "h6" -> heading(SpanStyle(fontWeight = FontWeight.SemiBold)) { node.childNodes().forEach { appendNode(it) } }
                "strong", "b" -> {
                    withStyleScope(SpanStyle(fontWeight = FontWeight.Bold)) {
                        node.childNodes().forEach { appendNode(it) }
                    }
                }
                "em", "i" -> {
                    withStyleScope(SpanStyle(fontStyle = FontStyle.Italic)) {
                        node.childNodes().forEach { appendNode(it) }
                    }
                }
                // Underline / strike-through (AR-08). `<strike>AI</strike>` must not read as plain text.
                "u", "ins" -> withDecorationScope(strike = false, SpanStyle()) {
                    node.childNodes().forEach { appendNode(it) }
                }
                "del", "strike", "s" -> withDecorationScope(strike = true, SpanStyle()) {
                    node.childNodes().forEach { appendNode(it) }
                }
                // Raised / lowered, smaller (relative to the text, so the font-size preference applies).
                "sup", "sub" -> {
                    // A footnote marker (`<sup><a href="#fn1">1</a></sup>`) gets a thin gap before it.
                    if (tag == "sup" && node.selectFirst("a[href]") != null) {
                        val prev = lastChar
                        if (prev != null && !prev.isWhitespace() && pendingNl == 0) appendText(FOOTNOTE_GAP)
                    }
                    val shift = if (tag == "sup") BaselineShift.Superscript else BaselineShift.Subscript
                    withStyleScope(SpanStyle(baselineShift = shift, fontSize = SCRIPT_FONT_SIZE)) {
                        node.childNodes().forEach { appendNode(it) }
                    }
                }
                "small" -> withStyleScope(SpanStyle(fontSize = SMALL_FONT_SIZE)) {
                    node.childNodes().forEach { appendNode(it) }
                }
                "mark" -> withStyleScope(SpanStyle(background = MARK_BACKGROUND)) {
                    node.childNodes().forEach { appendNode(it) }
                }
                "cite", "dfn", "var" -> withStyleScope(SpanStyle(fontStyle = FontStyle.Italic)) {
                    node.childNodes().forEach { appendNode(it) }
                }
                "q" -> {
                    appendText("\u201C")
                    node.childNodes().forEach { appendNode(it) }
                    appendText("\u201D")
                }
                "a" -> {
                    val href = linkTarget(node, anchorTargets)
                    if (href != null) {
                        // Modern link annotation — Text handles the click internally.
                        // The scope tracks the link so it survives a mid-scope image
                        // flush (a linked image `<a><img></a>` is a common RSS pattern).
                        withLinkScope(href) {
                            node.childNodes().forEach { appendNode(it) }
                        }
                    } else {
                        // No href — still render the text, just no link styling
                        node.childNodes().forEach { appendNode(it) }
                    }
                }
                // <xmp> is obsolete "preformatted, markup shown literally": jsoup keeps its
                // content as raw data rather than text nodes, so it needs the DataNode case below.
                "pre", "xmp" -> {
                    // A code block is its own segment (panel, no wrapping, horizontal scroll: AR-32). An
                    // empty one is only a paragraph gap, and must not split the text around it.
                    val hasCode = node.wholeText().isNotBlank() || node.data().isNotBlank()
                    if (hasCode) {
                        // A list marker right before the code keeps its own segment (a flush would
                        // drop a marker-only text), so `1. <pre>…</pre>` still shows its number.
                        atItemStart = false
                        flushText()
                        nextFlushIsCode = true
                    } else {
                        startBlock(2)
                    }
                    // A blank <pre> contributes nothing but the gap.
                    if (hasCode) withCodeScope {
                        // Preserve whitespace: use wholeText for text nodes inside <pre>
                        val inlineTags = setOf("code", "samp", "kbd", "span", "a", "strong", "em", "b", "i", "mark", "small", "sub", "sup")
                        fun appendPreNode(n: Node) {
                            when {
                                n is TextNode -> appendText(n.wholeText)
                                n is DataNode -> appendText(n.wholeData)
                                n is Element -> {
                                    val preTag = n.tagName().lowercase()
                                    if (preTag == "br") {
                                        appendText("\n")
                                    } else if (preTag == "iframe" || preTag == "video" || preTag == "object") {
                                        // An embed is not code (and an iframe's raw content is not text).
                                    } else {
                                        n.childNodes().forEach { appendPreNode(it) }
                                        if (preTag !in inlineTags) appendText("\n")
                                    }
                                }
                            }
                        }
                        node.childNodes().forEach { appendPreNode(it) }
                    }
                    if (hasCode) {
                        flushText()
                        nextFlushIsCode = false
                    }
                    ensureBreak(2)
                }
                "code", "samp", "kbd" -> {
                    withCodeScope {
                        node.childNodes().forEach { appendNode(it) }
                    }
                }
                "blockquote" -> {
                    // Italic and indented one step per nesting level (AR-07). Indentation is a
                    // paragraph style, so it covers every line of the quote, wrapped ones included.
                    startBlock(2)
                    paraSerial++
                    quoteDepth++
                    withStyleScope(SpanStyle(fontStyle = FontStyle.Italic)) {
                        node.childNodes().forEach { appendNode(it) }
                    }
                    quoteDepth--
                    paraSerial++
                    ensureBreak(2)
                }
                "table" -> {
                    val grid = if (isDataTable(node)) tableToGrid(node, accentColor, baseUri, anchorTargets) else null
                    if (grid != null) {
                        node.selectFirst("> caption")?.let { appendNode(it) }
                        // Targets inside the grid's cells are not walked as text: they point at the
                        // end of the text above the table (the nearest place a scroll can land).
                        if (anchorTargets.isNotEmpty()) {
                            node.select("[id], a[name]").forEach { el ->
                                listOf(el.id().trim(), el.attr("name").trim()).filter { it in anchorTargets }
                                    .forEach { if (it !in pendingAnchors) pendingAnchors += it }
                            }
                        }
                        flushText()
                        segments.add(grid)
                    } else {
                        // Layout table (or one holding images / tables): read it as a flow of
                        // rows, one cell per line, so nothing is lost.
                        startBlock(2)
                        node.childNodes().forEach { appendNode(it) }
                        ensureBreak(2)
                    }
                }
                "thead", "tbody", "tfoot", "colgroup" -> node.childNodes().forEach { appendNode(it) }
                "caption" -> {
                    startBlock(2)
                    node.childNodes().forEach { appendNode(it) }
                    ensureBreak(2)
                }
                "tr" -> {
                    startBlock(1)
                    node.childNodes().forEach { appendNode(it) }
                    ensureBreak(1)
                }
                "td", "th" -> {
                    startBlock(1)
                    if (tag == "th") {
                        withStyleScope(SpanStyle(fontWeight = FontWeight.Bold)) {
                            node.childNodes().forEach { appendNode(it) }
                        }
                    } else {
                        node.childNodes().forEach { appendNode(it) }
                    }
                    ensureBreak(1)
                }
                "ul", "ol" -> {
                    val depth = listStack.size + 1
                    val ordered = tag == "ol"
                    val itemCount = node.children().count { it.tagName().equals("li", ignoreCase = true) }
                    val reversed = ordered && node.hasAttr("reversed")
                    val startAttr = node.attr("start").trim().toIntOrNull()
                    val first = when {
                        !ordered -> 0
                        reversed -> startAttr ?: itemCount
                        else -> startAttr ?: 1
                    }
                    val widest = if (ordered) maxOf(first, if (reversed) first - itemCount + 1 else first + itemCount - 1) else 0
                    val digits = widest.toString().length
                    val hang = if (ordered) LIST_NUMBER_HANG_EM_PER_DIGIT * digits + LIST_NUMBER_HANG_EM else LIST_BULLET_HANG_EM
                    val gap = if (depth == 1) 2 else 1
                    ensureBreak(gap)
                    paraSerial++
                    listStack.addLast(ListCtx(ordered, first, reversed, hang, depth))
                    node.childNodes().forEach { appendNode(it) }
                    listStack.removeLast()
                    paraSerial++
                    ensureBreak(gap)
                }
                "li" -> {
                    // A stray <li> outside any list is treated as a one-item bullet list.
                    val list = listStack.lastOrNull() ?: ListCtx(false, 0, false, LIST_BULLET_HANG_EM, 1)
                    node.attr("value").trim().toIntOrNull()?.let { if (list.ordered) list.counter = it }
                    val marker = if (list.ordered) {
                        val n = list.counter
                        list.counter += if (list.countDown) -1 else 1
                        "$n. "
                    } else {
                        BULLETS[(list.depth - 1).coerceAtMost(BULLETS.lastIndex)] + " "
                    }
                    val item = ItemCtx(list)
                    ensureBreak(1)
                    paraSerial++
                    itemStack.addLast(item)
                    appendText(marker, isMarker = true)
                    item.markerWritten = true
                    node.childNodes().forEach { appendNode(it) }
                    itemStack.removeLast()
                    paraSerial++
                    ensureBreak(1)
                }
                else -> {
                    // Generic container: block containers get a line / paragraph
                    // break around their children (AR-01); anything else (span, font,
                    // custom tags…) is transparent.
                    val gap = when (tag) {
                        in PARAGRAPH_BLOCK_TAGS -> 2
                        in LINE_BLOCK_TAGS -> 1
                        else -> 0
                    }
                    if (gap > 0) startBlock(gap)
                    node.childNodes().forEach { appendNode(it) }
                    if (gap > 0) ensureBreak(gap)
                }
            }
        }
    }

    doc.body().childNodes().forEach { appendNode(it) }
    flushText()

    return segments
}

/**
 * Converts an HTML string to a single Compose [AnnotatedString], dropping any
 * `<img>` elements (their text has no representation in a flat [AnnotatedString]).
 *
 * Retained for callers that only need the text representation (e.g. search
 * indexing, plain-text export) or for tests exercising the parsing rules that
 * don't involve images. UI rendering should prefer [htmlToContentSegments] so
 * images actually render — see BUG-50.
 *
 * @param accentColor used for link span foreground color.
 * @param baseUri the article's URL, used to resolve relative `<img src>` values. See
 *                [htmlToContentSegments] — unused here beyond being threaded through,
 *                since this wrapper drops image segments entirely.
 */
fun htmlToAnnotatedString(
    html: String,
    accentColor: androidx.compose.ui.graphics.Color,
    baseUri: String = "",
): AnnotatedString = buildAnnotatedString {
    var previous: ContentSegment.Text? = null
    htmlToContentSegments(html, accentColor, baseUri).forEach { segment ->
        if (segment is ContentSegment.Text) {
            // A code block is its own segment: keep the paragraph gap that separates it from its neighbours.
            if (previous?.let { it.code || segment.code } == true) append("\n\n")
            append(segment.annotatedString)
            previous = segment
        }
    }
}

// ---------------------------------------------------------------------------
// ReaderScreen
// ---------------------------------------------------------------------------

/**
 * How the reader is hosted (Fold 8 adaptive layout, VISUAL_SPEC §Mobile (Android) · Inner screen).
 *
 * - [Push]: Compact. Drawn over the whole shell; `‹ {feed}` back, 24/24/80 body padding.
 * - [PaneWithBack]: Medium. Replaces the list inside the pane (rail stays); same top bar as
 *   [Push], body 32/32/56 with the text column capped at [READER_TEXT_COLUMN_MAX_WIDTH].
 * - [SideBySide]: Expanded. Sits beside the list, so there is no back (the list is already on
 *   screen): an optional hide-list button, then the feed name as plain `ink2` text, and no
 *   top-bar bottom border (the list header beside it is taller; two hairlines at different
 *   heights would read as a step across the pane divider). Body as [PaneWithBack].
 */
enum class ReaderVariant { Push, PaneWithBack, SideBySide }

/** Cap on the reader's text column in the pane variants (VISUAL_SPEC: 600dp, centred). */
val READER_TEXT_COLUMN_MAX_WIDTH: Dp = 600.dp

/** Test tag on the (possibly capped) text column inside the reader's scrolling body. */
const val READER_TEXT_COLUMN_TAG = "reader_text_column"

/** Test tag on a rendered article image (AR-13). */
const val READER_IMAGE_TAG = "reader_image"

/** Test tag on the caption under an article image (AR-15). */
const val READER_IMAGE_CAPTION_TAG = "reader_image_caption"

/** Test tag on a rendered embed row (AR-17). */
const val READER_EMBED_TAG = "reader_embed"

/** Test tag on the thumbnail of an embed row (AR-17). */
const val READER_EMBED_THUMBNAIL_TAG = "reader_embed_thumbnail"

/** Test tag on a rendered `<hr>` divider. */
const val READER_DIVIDER_TAG = "reader_divider"

/** Test tag on the reader's top bar. */
const val READER_TOP_BAR_TAG = "reader_top_bar"

/** Test tag on the back button (Push / PaneWithBack only). */
const val READER_BACK_TAG = "reader_back"

/** Test tag on the hide / show list button (SideBySide only, when a toggle is wired). */
const val READER_TOGGLE_LIST_TAG = "reader_toggle_list"

/** Tag on the left chevron inside the toggle while the list is shown (the action is "Hide list"). */
const val READER_TOGGLE_LIST_HIDE_ICON_TAG = "reader_toggle_list_icon_hide"

/** Tag on the right chevron inside the toggle while the list is hidden (the action is "Show list"). */
const val READER_TOGGLE_LIST_SHOW_ICON_TAG = "reader_toggle_list_icon_show"

/** Test tag on the `Aa` font-size button in the reader's top-bar cluster. */
const val READER_FONT_SIZE_BUTTON_TAG = "reader_font_size_button"

/**
 * Article reader. [AdaptiveShellContent] draws it over the shell (Compact), in place of the
 * list inside the pane (Medium) or beside the list (Expanded), per [variant].
 *
 * @param article   the article to display
 * @param fontSize  body font size in sp (from [UserPrefs.Snapshot.fontSize]); the body renders
 *                  at exactly this value, so there is no local copy to lose on a fold (READ-3/4).
 * @param onFontSizeChange called with the value picked in the `Aa` popover
 *                  ([FONT_SIZE_OPTIONS]); the host persists it (`FeedViewModel.updateFontSize`)
 *                  and passes the new value back as [fontSize].
 * @param scrollState the body's scroll position. Hoisted by the shell (keyed by article id,
 *                  saveable) so a fold / rotation keeps the reading position; the default is local.
 * @param fontPickerOpen whether the `Aa` popover is open. Same story: the shell hoists it so it
 *                  survives a layout change; the default is a per-reader `rememberSaveable`.
 * @param onBack    called when the back button is tapped, or on the system back
 *                  gesture/button (see [BackHandler]). Unused by [ReaderVariant.SideBySide],
 *                  which has no back affordance and leaves system back to the host.
 * @param variant   how the reader is hosted; see [ReaderVariant].
 * @param onToggleList [ReaderVariant.SideBySide] only: when non-null the top bar shows the
 *                  left / right chevron reader-shape button that hides / shows the list pane (NAV-6);
 *                  null renders no button, so there is never a dead one.
 * @param listHidden whether the list pane is currently hidden: flips the chevron to point right
 *                  "Show list" (otherwise a left chevron, "Hide list").
 * @param onOpenExternally  called with [article]'s url when the "↗ Open" button or the
 *                          footer URL is tapped (BUG-32 / READ-5); defaults to
 *                          [LocalUriHandler.openUri], which fires an `ACTION_VIEW` intent.
 *                          Override in tests to capture the URL without launching a real intent.
 */
@Composable
fun ReaderScreen(
    article: ArticleItem,
    fontSize: Int,
    onBack: () -> Unit,
    onFontSizeChange: (Int) -> Unit = {},
    onMarkAsUnread: () -> Unit = {},
    onOpenExternally: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    variant: ReaderVariant = ReaderVariant.Push,
    onToggleList: (() -> Unit)? = null,
    listHidden: Boolean = false,
    scrollState: ScrollState = rememberScrollState(),
    fontPickerOpen: MutableState<Boolean> = rememberSaveable { mutableStateOf(false) },
) {
    val colors = LocalFeedColors.current
    val typography = LocalFeedTypography.current
    val borderColor = colors.border
    val pane = variant != ReaderVariant.Push
    val uriHandler = LocalUriHandler.current
    val openExternally: (String) -> Unit = onOpenExternally ?: { url -> uriHandler.openUri(url) }

    // Handle the system back gesture/button too, not just the top-bar back tap, so
    // the selection-clearing in onBack always runs. Not in SideBySide: there the list is
    // on screen, so system back keeps its normal meaning and never clears the selection.
    // One handler for both so the order is deterministic: an open font-size popover swallows back
    // first (in SideBySide too, where it is the only thing back may close).
    BackHandler(enabled = variant != ReaderVariant.SideBySide || fontPickerOpen.value) {
        if (fontPickerOpen.value) fontPickerOpen.value = false else onBack()
    }

    val bodySegments = remember(article.description, article.title, colors.accent, article.url) {
        htmlToContentSegments(
            // A first block that only repeats the title is dropped: the title is printed above (AR-24).
            html = articleBodyHtml(article.description, article.title).ifBlank { "<p>${article.excerpt}</p>" },
            accentColor = colors.accent,
            baseUri = article.url,
        )
    }

    // In-page links (footnotes, tables of contents; AR-09): `#id` links are handled here instead of
    // being handed to the system, by scrolling the reader to the text segment holding the anchor.
    val coroutineScope = rememberCoroutineScope()
    val segmentCoordinates = remember(bodySegments) { arrayOfNulls<LayoutCoordinates>(bodySegments.size) }
    val segmentLayouts = remember(bodySegments) { arrayOfNulls<TextLayoutResult>(bodySegments.size) }
    var viewportCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val bodyUriHandler = remember(uriHandler, bodySegments, scrollState) {
        object : UriHandler {
            override fun openUri(uri: String) {
                if (!uri.startsWith("#")) return uriHandler.openUri(uri)
                val anchor = uri.substring(1).trim()
                val index = bodySegments.indexOfFirst { it is ContentSegment.Text && anchor in it.anchors }
                if (index < 0) return
                val offset = (bodySegments[index] as ContentSegment.Text).anchors.getValue(anchor)
                val segment = segmentCoordinates[index]
                val layout = segmentLayouts[index]
                val viewport = viewportCoordinates
                if (segment == null || layout == null || viewport == null || !segment.isAttached || !viewport.isAttached) return
                val line = layout.getLineForOffset(offset.coerceIn(0, layout.layoutInput.text.length))
                val targetY = segment.positionInWindow().y + layout.getLineTop(line)
                val delta = targetY - viewport.positionInWindow().y
                coroutineScope.launch { scrollState.animateScrollTo((scrollState.value + delta).toInt().coerceAtLeast(0)) }
            }
        }
    }

    // The Box is the popover's anchor: it is the reader's own bounds (the whole screen when
    // pushed, the reader pane beside the list), so the popover lands on the pane's top-right.
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ---- Sticky top bar ----
            ReaderTopBar(
                feedName = article.feedTitle ?: "Back",
                onBack = onBack,
                variant = variant,
                onToggleList = onToggleList,
                listHidden = listHidden,
                onOpenFontSizePicker = { fontPickerOpen.value = !fontPickerOpen.value },
                onMarkAsUnread = onMarkAsUnread,
                onOpenExternally = { openExternally(article.url) },
            )

            // ---- Scrollable body ----
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { viewportCoordinates = it }
                    .verticalScroll(scrollState)
                    .padding(
                        start = if (pane) 32.dp else 24.dp,
                        end = if (pane) 32.dp else 24.dp,
                        bottom = if (pane) 56.dp else 80.dp,
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // The text column: uncapped when pushed over the whole shell, capped at 600dp and
                // centred in the pane variants. The same node in every variant, so the body keeps
                // its composition position when the variant changes (a fold).
                Column(
                    modifier = Modifier
                        .widthIn(max = if (pane) READER_TEXT_COLUMN_MAX_WIDTH else Dp.Infinity)
                        .fillMaxWidth()
                        .testTag(READER_TEXT_COLUMN_TAG),
                ) {
                Spacer(modifier = Modifier.height(if (pane) 32.dp else 24.dp))

                // Meta line: sans 10.5sp uppercase 0.08em ink3
                val metaParts = buildList {
                    article.feedTitle?.let { add(it) }
                    article.author?.let { add(it) }
                    if (article.pubDate.isNotBlank()) add(article.pubDate)
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString(" · ").uppercase(),
                        style = typography.eyebrow.copy(
                            fontSize = 10.5.sp,
                            color = colors.ink3,
                            letterSpacing = 0.08.sp,
                        ),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // H1: serif 26sp/500 1.15 −0.02em ink
                Text(
                    text = article.title,
                    style = TextStyle(
                        fontFamily = SourceSerif4,
                        fontWeight = FontWeight.Medium,
                        fontSize = 26.sp,
                        lineHeight = (26 * 1.15).sp,
                        letterSpacing = (-0.02).sp,
                        color = colors.ink,
                    ),
                )

                // Dek: serif italic 16sp/1.5 ink2, 22dp below H1
                val dek = article.excerpt
                if (dek.isNotBlank()) {
                    Spacer(modifier = Modifier.height(22.dp))
                    Text(
                        text = dek,
                        style = TextStyle(
                            fontFamily = SourceSerif4,
                            fontWeight = FontWeight.Normal,
                            fontStyle = FontStyle.Italic,
                            fontSize = 16.sp,
                            lineHeight = (16 * 1.5).sp,
                            letterSpacing = 0.sp,
                            color = colors.ink2,
                        ),
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Link-rot inline reader note (ERR-9): shown when the article's link returned 4xx.
                val linkStatus = article.linkStatus
                if (linkStatus != null && linkStatus in 400..499) {
                    val articleUrl = article.url
                    val waybackUrl = "https://web.archive.org/web/*/$articleUrl"
                    val linkRotMessage = buildAnnotatedString {
                        append("The original page at $articleUrl now returns $linkStatus. You're reading the cached copy from ${article.pubDate}. ")
                        withLink(
                            LinkAnnotation.Url(
                                url = waybackUrl,
                                styles = TextLinkStyles(
                                    style = SpanStyle(
                                        color = colors.accent,
                                        textDecoration = TextDecoration.Underline,
                                    )
                                )
                            )
                        ) {
                            append("Try Wayback ↗")
                        }
                    }
                    InlineReaderNote(tone = FeedTone.Warn, message = linkRotMessage)
                    Spacer(modifier = Modifier.height(8.dp))
                }

                // Body: serif, user-configured font size, 1.65 line-height
                // Justified (#110): improves visual rag/readability consistency for flowing
                // body copy. No hyphenation is introduced — Compose's Justify wraps at word
                // boundaries and only stretches inter-word spacing.
                // Uses modern Text composable — LinkAnnotation.Url handles link clicks.
                //
                // Rendered as an ordered list of segments (BUG-50) rather than a single
                // AnnotatedString/Text, so inline <img> elements can be rendered with Coil's
                // AsyncImage in their original document position, alongside text segments.
                CompositionLocalProvider(LocalUriHandler provides bodyUriHandler) {
                    bodySegments.forEachIndexed { index, segment ->
                        when (segment) {
                            is ContentSegment.Text -> if (segment.code) {
                                ReaderCodeBlock(
                                    segment = segment,
                                    fontSize = fontSize,
                                    onTextLayout = { segmentLayouts[index] = it },
                                    textModifier = Modifier.onGloballyPositioned { segmentCoordinates[index] = it },
                                )
                            } else {
                                Text(
                                    text = segment.annotatedString,
                                    onTextLayout = { segmentLayouts[index] = it },
                                    style = TextStyle(
                                        fontFamily = SourceSerif4,
                                        fontWeight = FontWeight.Normal,
                                        fontSize = fontSize.sp,
                                        lineHeight = (fontSize * 1.65).sp,
                                        letterSpacing = 0.sp,
                                        color = colors.ink,
                                        textAlign = TextAlign.Justify,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onGloballyPositioned { segmentCoordinates[index] = it },
                                )
                            }
                            is ContentSegment.Table -> {
                                ReaderTable(
                                    table = segment,
                                    fontSize = fontSize,
                                    modifier = Modifier.padding(vertical = 12.dp),
                                )
                            }
                            is ContentSegment.Divider -> {
                                HorizontalDivider(
                                    modifier = Modifier
                                        .padding(vertical = 16.dp)
                                        .testTag(READER_DIVIDER_TAG),
                                    thickness = 1.dp,
                                    color = colors.border,
                                )
                            }
                            is ContentSegment.Image -> ReaderImage(segment, fontSize)
                            is ContentSegment.Embed -> ReaderEmbed(segment, fontSize)
                        }
                    }
                }

                // Footer: 28dp below body, 18dp top padding, 1px top border, sans 11sp ink3
                Spacer(modifier = Modifier.height(28.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            drawLine(
                                color = borderColor,
                                start = Offset(0f, 0f),
                                end = Offset(size.width, 0f),
                                strokeWidth = 1.dp.toPx(),
                            )
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 18.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = article.url,
                            style = TextStyle(
                                fontFamily = IbmPlexSans,
                                fontWeight = FontWeight.Normal,
                                fontSize = 11.sp,
                                color = colors.ink3,
                                textDecoration = TextDecoration.Underline,
                            ),
                            maxLines = 1,
                            modifier = Modifier
                                .clickable { openExternally(article.url) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }

                }

                // The reader is drawn full-screen over the shell with no tab bar below it, so
                // nothing else clears the navigation bar: end the scroll content above it.
                Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }

        if (fontPickerOpen.value) {
            FontSizePickerPopover(
                current = fontSize,
                onSelect = { value ->
                    // Picking sets the global preference and closes the popover immediately (SET-3).
                    onFontSizeChange(value)
                    fontPickerOpen.value = false
                },
                onDismiss = { fontPickerOpen.value = false },
            )
        }
    }
}

/**
 * An article image. A normal image fills the column; an icon (declared <= [ICON_MAX_PX] px, or
 * loading at that many dp) keeps its own size at the start of the line instead of being blown
 * up to the column width (AR-13). The image's `title`, when there is one, is a caption under it (AR-15).
 *
 * An image with a declared size is laid out at once. One without is laid out only when it has loaded,
 * from the painter's own size (pixels, converted with the screen density): nothing is reserved before
 * that, so it never appears at the column width and then shrinks.
 */
@Composable
internal fun ReaderImage(segment: ContentSegment.Image, fontSize: Int = 18) {
    Column {
        val declaredWidth = segment.width
        val declaredHeight = segment.height
        if (declaredWidth != null || declaredHeight != null) {
            val sizeModifier = when {
                declaredWidth != null && declaredHeight != null -> Modifier.padding(vertical = 4.dp).size(declaredWidth.dp, declaredHeight.dp)
                declaredWidth != null -> Modifier.padding(vertical = 4.dp).width(declaredWidth.dp)
                else -> Modifier.padding(vertical = 4.dp).height(declaredHeight!!.dp)
            }
            AsyncImage(
                model = segment.src,
                contentDescription = segment.alt.ifBlank { null },
                modifier = sizeModifier.testTag(READER_IMAGE_TAG),
                contentScale = when {
                    declaredWidth != null && declaredHeight != null -> ContentScale.Fit
                    declaredWidth != null -> ContentScale.FillWidth
                    else -> ContentScale.FillHeight
                },
                alignment = Alignment.CenterStart,
            )
        } else {
            val density = LocalDensity.current.density
            SubcomposeAsyncImage(
                model = segment.src,
                contentDescription = segment.alt.ifBlank { null },
                // No `fillMaxWidth` here: the box propagates its min constraints to its content, which
                // would stretch an icon to the column width. The content fills the column itself.
                alignment = Alignment.CenterStart,
                loading = {},
                success = { state ->
                    val natural = state.painter.intrinsicSize
                    val icon = if (natural.isSpecified) {
                        inlineImageSize(null, pixelsToDp(natural.width.roundToInt(), density), pixelsToDp(natural.height.roundToInt(), density))
                    } else null
                    val iconWidth = icon?.width
                    val iconHeight = icon?.height
                    SubcomposeAsyncImageContent(
                        modifier = (
                            if (iconWidth == null || iconHeight == null) Modifier.fillMaxWidth().padding(vertical = 12.dp)
                            else Modifier.padding(vertical = 4.dp).size(iconWidth.dp, iconHeight.dp)
                            ).testTag(READER_IMAGE_TAG),
                        contentScale = if (icon == null) ContentScale.FillWidth else ContentScale.Fit,
                        alignment = Alignment.CenterStart,
                    )
                },
            )
        }
        segment.caption?.let { caption ->
            val colors = LocalFeedColors.current
            Text(
                text = caption,
                style = TextStyle(
                    fontFamily = IbmPlexSans,
                    fontWeight = FontWeight.Normal,
                    fontSize = (fontSize * 0.8f).sp,
                    lineHeight = (fontSize * 0.8f * 1.5f).sp,
                    color = colors.ink3,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .testTag(READER_IMAGE_CAPTION_TAG),
            )
        }
    }
}

/**
 * The row standing in for an embedded video / player (AR-17): an optional 16:9 thumbnail with a play
 * glyph, the embed's title, the action (`▶ Watch on YouTube`, `Open embed`) and its host. The whole
 * card is one button that opens the embed's URL outside the reader through the [LocalUriHandler].
 */
@Composable
internal fun ReaderEmbed(segment: ContentSegment.Embed, fontSize: Int = 18) {
    val colors = LocalFeedColors.current
    val uriHandler = LocalUriHandler.current
    val shape = RoundedCornerShape(6.dp)
    Column(
        modifier = Modifier
            .padding(vertical = 12.dp)
            .fillMaxWidth()
            .background(colors.panel, shape)
            .border(1.dp, colors.border, shape)
            .clip(shape)
            .clickable(role = Role.Button, onClickLabel = segment.label.removePrefix("▶ ")) { uriHandler.openUri(segment.url) }
            .testTag(READER_EMBED_TAG),
    ) {
        segment.thumbnailUrl?.let { thumbnail ->
            Box(
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).testTag(READER_EMBED_THUMBNAIL_TAG),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = thumbnail,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
                Text(
                    text = "▶",
                    style = TextStyle(fontSize = 22.sp, color = Color.White),
                    modifier = Modifier
                        .background(Color(0x99000000), RoundedCornerShape(50))
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            segment.title?.let { title ->
                Text(
                    text = title,
                    style = TextStyle(
                        fontFamily = SourceSerif4,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = fontSize.sp,
                        lineHeight = (fontSize * 1.35f).sp,
                        color = colors.ink,
                    ),
                    maxLines = 3,
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
            Text(
                text = segment.label,
                style = TextStyle(
                    fontFamily = IbmPlexSans,
                    fontWeight = FontWeight.Medium,
                    fontSize = (fontSize * 0.85f).sp,
                    color = colors.accent,
                ),
            )
            Text(
                text = segment.host,
                style = TextStyle(
                    fontFamily = IbmPlexSans,
                    fontWeight = FontWeight.Normal,
                    fontSize = (fontSize * 0.7f).sp,
                    color = colors.ink3,
                ),
                maxLines = 1,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// ReaderTopBar
// ---------------------------------------------------------------------------

/**
 * Sticky top bar for the reader.
 *
 * - Left, [ReaderVariant.Push] / [ReaderVariant.PaneWithBack]: `‹ {feedName}` in 14sp accent,
 *   tappable as back button. [ReaderVariant.SideBySide]: no back; the optional hide-list
 *   button ([onToggleList]) then `{feedName}` as plain 14sp `ink2` text.
 * - Right cluster (4dp gap): small buttons (↩ / Aa / ↗ Open), each with
 *   6/10dp padding, 4dp corner radius, 1dp border in [FeedColors.border],
 *   [FeedColors.panel] background, 12sp [FeedColors.ink2] text.
 *
 * Top inset respects [WindowInsets.statusBars] (14dp typical on Android).
 * A 1px bottom border in [FeedColors.border] separates the bar from content, except in
 * [ReaderVariant.SideBySide].
 */
@Composable
fun ReaderTopBar(
    feedName: String,
    onBack: () -> Unit,
    onOpenFontSizePicker: () -> Unit,
    onMarkAsUnread: () -> Unit = {},
    onOpenExternally: () -> Unit = {},
    modifier: Modifier = Modifier,
    variant: ReaderVariant = ReaderVariant.Push,
    onToggleList: (() -> Unit)? = null,
    listHidden: Boolean = false,
) {
    val colors = LocalFeedColors.current
    val borderColor = colors.border
    val sideBySide = variant == ReaderVariant.SideBySide

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.statusBars)
            .testTag(READER_TOP_BAR_TAG)
            .drawBehind {
                // 1px bottom border (none beside the list: see ReaderVariant.SideBySide)
                if (!sideBySide) {
                    drawLine(
                        color = borderColor,
                        start = Offset(0f, size.height),
                        end = Offset(size.width, size.height),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (sideBySide) {
                // No back: the list is already on screen. Hide-list button (when wired), then
                // the feed name as plain ink2 text.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    if (onToggleList != null) {
                        val label = if (listHidden) "Show list" else "Hide list"
                        // A chevron, not the `⇤` / `⇥` text glyphs: those render far smaller
                        // and lighter than the neighbouring `↩` / `Aa` / `↗ Open` labels and
                        // read as an empty box. Points left to hide the list, right to show it.
                        TopBarIconButton(
                            icon = if (listHidden) Icons.AutoMirrored.Filled.KeyboardArrowRight
                            else Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            iconTag = if (listHidden) READER_TOGGLE_LIST_SHOW_ICON_TAG
                            else READER_TOGGLE_LIST_HIDE_ICON_TAG,
                            onClick = onToggleList,
                            modifier = Modifier
                                .semantics { contentDescription = label }
                                .testTag(READER_TOGGLE_LIST_TAG),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        text = feedName,
                        style = TextStyle(
                            fontFamily = IbmPlexSans,
                            fontWeight = FontWeight.Normal,
                            fontSize = 14.sp,
                            color = colors.ink2,
                        ),
                        modifier = Modifier
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                            .weight(1f, fill = false),
                        maxLines = 1,
                    )
                }
            } else {
                // Back button: "‹ feedName"
                Text(
                    text = "‹ $feedName",
                    style = TextStyle(
                        fontFamily = IbmPlexSans,
                        fontWeight = FontWeight.Normal,
                        fontSize = 14.sp,
                        color = colors.accent,
                    ),
                    modifier = Modifier
                        .clickable(onClick = onBack)
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                        .weight(1f)
                        .testTag(READER_BACK_TAG),
                    maxLines = 1,
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            // Right cluster: ↩ / Aa / ↗
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TopBarButton(label = "↩", onClick = onMarkAsUnread)
                TopBarButton(
                    label = "Aa",
                    onClick = onOpenFontSizePicker,
                    modifier = Modifier
                        .semantics { contentDescription = "Font size" }
                        .testTag(READER_FONT_SIZE_BUTTON_TAG),
                )
                TopBarButton(label = "↗ Open", onClick = onOpenExternally)
            }
        }
    }
}

/**
 * Small button in the reader top-bar cluster.
 * [ButtonSize.Small] padding/font, 4dp corner radius, 1dp border, [FeedColors.panel] background.
 */
@Composable
private fun TopBarButton(
    label: String,
    onClick: () -> Unit,
    labelColor: androidx.compose.ui.graphics.Color? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFeedColors.current
    val typography = LocalFeedTypography.current
    val color = labelColor ?: colors.ink2
    val sizeTokens = ButtonSize.Small.tokens()

    Text(
        text = label,
        style = typography.settingsHint.copy(
            fontSize = sizeTokens.fontSize,
            color = color,
        ),
        // heightIn + centered text: apply the Small tier's 32dp minHeight, matching
        // how the add-feed dialog's hand-rolled pills reach their tier's min height.
        modifier = modifier
            .heightIn(min = sizeTokens.minHeight)
            .background(color = colors.panel, shape = RoundedCornerShape(4.dp))
            .border(width = 1.dp, color = colors.border, shape = RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(sizeTokens.contentPadding)
            .wrapContentHeight(Alignment.CenterVertically),
    )
}

/**
 * [TopBarButton]'s chrome (Small tier padding, 4dp corner radius, 1dp border, `panel` fill) around
 * an icon instead of a text label. The 20dp glyph in the 6dp vertical padding makes the button the
 * same 32dp tall as its text neighbours; the icon is `ink2` like their labels. [iconTag] tags the
 * icon (unmerged) so tests can tell which way a chevron points.
 */
@Composable
private fun TopBarIconButton(
    icon: ImageVector,
    iconTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFeedColors.current
    val sizeTokens = ButtonSize.Small.tokens()

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = sizeTokens.minHeight)
            .background(color = colors.panel, shape = RoundedCornerShape(4.dp))
            .border(width = 1.dp, color = colors.border, shape = RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(sizeTokens.contentPadding),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null, // the button's own description ("Hide list" / "Show list") speaks
            tint = colors.ink2,
            modifier = Modifier.size(20.dp).testTag(iconTag),
        )
    }
}

private val previewReaderArticle = ArticleItem(
    id = "a04",
    title = "A short history of the marginalia",
    description = """
        <p>Long before the highlight and the bookmark, readers wrote in the gutters of their
        books — arguments, jokes, grocery lists, recipes, the names of children not yet born.</p>
        <p>The marginalia is the oldest form of annotation. It predates the index, the footnote,
        and the hyperlink. It is personal, irreversible, and intimate in a way that no digital
        annotation yet manages to be.</p>
    """.trimIndent(),
    pubDate = "9h ago",
    source = "atlas",
    url = "https://atlasessays.org/marginalia",
    feedTitle = "Atlas",
    feedId = 4,
    feedHue = 152,
    isRead = false,
    author = "Various",
    minutesToRead = 18,
    excerpt = "Long before the highlight and the bookmark, readers wrote in the gutters of their books.",
)

@Preview(showBackground = true, name = "ReaderScreen – normal font")
@Composable
private fun ReaderScreenPreview() {
    FeedTheme {
        ReaderScreen(
            article = previewReaderArticle,
            fontSize = 18,
            onBack = {},
        )
    }
}

@Preview(showBackground = true, name = "ReaderScreen – large font")
@Composable
private fun ReaderScreenLargeFontPreview() {
    FeedTheme {
        ReaderScreen(
            article = previewReaderArticle,
            fontSize = 22,
            onBack = {},
        )
    }
}
