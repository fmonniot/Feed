package eu.monniot.feed.web.ui.feed

import eu.monniot.feed.shared.util.EmbedKind
import eu.monniot.feed.shared.util.EmbedLink
import eu.monniot.feed.shared.util.ICON_MAX_PX
import eu.monniot.feed.shared.util.decodeHtmlEntities
import eu.monniot.feed.shared.util.declaredIconSize
import eu.monniot.feed.shared.util.embedLink
import eu.monniot.feed.shared.util.imageCaption
import eu.monniot.feed.shared.util.isTrackingImage

/**
 * Minimal HTML allowlist sanitizer for article body content.
 *
 * Allowed tags: <p>, <a href>, <strong>, <em>, <blockquote>,
 *               inline formatting (<b>, <i>, <u>, <del>, <sup>, <sub>, … see [INLINE_FORMAT_TAGS]),
 *               <ul>, <ol>, <li>, <img src alt>, <h1>–<h6>,
 *               <br>, <pre>, <code>, <samp>, <kbd>,
 *               block containers (<div>, <section>, <figure>, … see [BLOCK_CONTAINER_TAGS]),
 *               tables (<table>, <tr>, <td>, … see [TABLE_TAGS])
 *
 * Stripped unconditionally: <script>, <style>, inline event
 * handlers (on*="..."), non-allowlisted URL schemes. <iframe>, <video> and
 * <object data> are never emitted either: each is replaced by a plain link row
 * (`a[data-embed]`) to the video / embed (AR-17).
 *
 * URL scheme policy (allowlist, not denylist):
 *  - <a href>: permits http:, https:, protocol-relative (//), and relative
 *    URLs (no scheme). Everything else — including javascript:, data:,
 *    vbscript:, etc. — is rejected and the href dropped entirely.
 *    `mailto:` and `tel:` are kept too (without `target`). Relative URLs are resolved against `baseUrl` (the article's URL) when given.
 *  - <img src>: permits http:, https:, protocol-relative (//), relative URLs
 *    (no scheme), data:image/ (embedded images; SVG only in the narrow form of [isSafeSvgDataUri]). Everything else is
 *    rejected and the whole image dropped. Relative URLs are resolved against `baseUrl`.
 *    Tracking pixels are dropped too.
 *
 * Attribute values are normalised before scheme-checking: ASCII control
 * characters (U+0000–U+001F) are stripped and the result is trimmed, matching
 * what browsers do when they parse URLs. This defeats whitespace-prefix and
 * embedded-tab/newline bypass techniques.
 *
 * All other tags are stripped (their text content is preserved where
 * applicable — block-level unknowns are replaced with their inner text).
 */
fun sanitizeHtml(html: String, baseUrl: String? = null): String {
    if (html.isBlank()) return ""

    // Step 1: Strip dangerous whole-element tags (script/style/iframe) with their content.
    // Using a character-by-character approach to avoid DOT_MATCHES_ALL which is
    // not available in Kotlin/JS (see: KT-22168).
    // Step 0: <xmp> (obsolete "show the markup literally") becomes an escaped <pre>, before any
    // tag handling can mistake the code's own `<`/`>` for markup (AR-06).
    var result = convertXmpToPre(html)
    // Comments (`<!--[if mso]> … <![endif]-->`) are markup we never render, and tags inside one must
    // not be read as real elements by the passes below.
    result = stripComments(result)
    // MathML (KaTeX output) carries the TeX source in <annotation>: not content, and shown next to
    // the rendered formula it duplicated every formula ("n2n^2", AR-19).
    result = stripElementWithContent(result, "annotation-xml")
    result = stripElementWithContent(result, "annotation")
    // Embeds (`<iframe>`, `<video>`, `<object data>`) are replaced by a placeholder per embed, and by
    // a plain link row once the rest of the document has been rewritten (AR-17). This runs before the
    // script/style strip so an `<iframe srcdoc="<script>…">` goes away whole.
    val embeds = mutableListOf<EmbedLink>()
    var embedMarker = "feedembed"
    while (result.contains(embedMarker)) embedMarker += "x"
    result = replaceEmbeds(result, baseUrl, embeds, embedMarker)
    result = stripTagWithContent(result, "script")
    result = stripTagWithContent(result, "style")
    result = stripTagWithContent(result, "iframe")

    // Step 1b: Drop hidden elements (display:none, hidden, aria-hidden) with their subtree (AR-14).
    result = stripHiddenElements(result)

    // Step 2: Re-emit allowed tags with safe attributes only; drop all other tags
    result = rewriteTags(result, SanitizeContext(anchorTargets = collectAnchorTargets(result), baseUrl = baseUrl))
    result = BLANK_PARAGRAPH.replace(result, "")
    result = BLANK_SPACER_DIV_RUN.replace(result, "<div><br></div>")

    if (embeds.isNotEmpty()) result = substituteEmbedRows(result, embeds, embedMarker)

    return result
}

/**
 * Replaces the placeholders [replaceEmbeds] left with their link rows. Only placeholders in *text*
 * between tags are replaced; one that ended up inside a tag (in an attribute value) is deleted, so a
 * row's markup can never be spliced into an attribute (review of AR-17). The scan reuses
 * [scanTags] on the already rewritten output, where every attribute value is escaped and so cannot
 * contain `>`.
 *
 * A row inside an open `<a>` would nest an anchor in an anchor, and the HTML parser then splits the
 * outer link. So there the outer anchor is closed before the row and reopened (without its `id`)
 * after it: `<a href=x>[video] Read more</a>` stays a working link around "Read more".
 */
private fun substituteEmbedRows(html: String, embeds: List<EmbedLink>, marker: String): String {
    val markerPattern = Regex("${Regex.escape(marker)}(\\d+)_")
    val out = StringBuilder()
    var openAnchor: String? = null
    fun text(segment: String) {
        var last = 0
        for (m in markerPattern.findAll(segment)) {
            out.append(segment, last, m.range.first)
            last = m.range.last + 1
            val row = embeds.getOrNull(m.groupValues[1].toInt())?.let { renderEmbedRow(it) } ?: continue
            val anchor = openAnchor
            if (anchor == null) {
                out.append(row)
            } else {
                out.append("</a>").append(row).append(anchor.replace(Regex("\\sid=\"[^\"]*\""), ""))
            }
        }
        out.append(segment, last, segment.length)
    }
    var last = 0
    for (tag in scanTags(html)) {
        text(html.substring(last, tag.range.first))
        out.append(markerPattern.replace(tag.value, ""))
        last = tag.range.last + 1
        if (tag.name == "a") {
            openAnchor = if (tag.closing) null else tag.value
        }
    }
    text(html.substring(last))
    return out.toString()
}

private val EMBED_TAGS = listOf("iframe", "video", "object")

/** True when [lower] has a `<[tag]` at [at] that really opens that tag (not `<iframes`, `<scriptfoo`). */
private fun isOpenTagAt(lower: String, at: Int, tag: String): Boolean =
    lower.startsWith("<$tag", at) &&
        lower.getOrNull(at + 1 + tag.length).let { it == null || it == '>' || it == '/' || it.isWhitespace() }

/** The embed tag name opening at [at] in [lower] (`<iframe `, `<video>`), or null. */
private fun embedTagAt(lower: String, at: Int): String? = EMBED_TAGS.firstOrNull { isOpenTagAt(lower, at, it) }

/**
 * The next tag at or after [from] that [match] accepts (it returns the tag name for a `<` index, or
 * null) and that is real markup: tags are skipped whole with a quote-aware scan, so an `<iframe` or
 * `<script` inside another tag's attribute value (`<img alt="<iframe …>">`) is not found (review of
 * AR-17). Returns `(-1, "")` when there is none.
 */
private fun nextTagOutsideTags(html: String, from: Int, match: (Int) -> String?): Pair<Int, String> {
    var p = from
    while (true) {
        val lt = html.indexOf('<', p)
        if (lt < 0) return -1 to ""
        match(lt)?.let { return lt to it }
        if (html.getOrNull(lt + 1)?.isAsciiLetter() == true) {
            val end = tagEndOrFallback(html, lt)
            if (end < 0) return -1 to ""
            p = end + 1
        } else {
            p = lt + 1
        }
    }
}

private fun Char.isAsciiLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

private fun nextEmbedOutsideTags(html: String, lower: String, from: Int): Pair<Int, String> =
    nextTagOutsideTags(html, from) { embedTagAt(lower, it) }

/**
 * Index of the `>` that ends the tag opening at [start], ignoring `>` inside quoted attribute values
 * (an `<iframe srcdoc="<p>…">` is full of them), or -1 when the tag never ends. A quote only opens a
 * value right after `=`, so a stray apostrophe in an unquoted value does not swallow the document.
 */
private fun findTagEnd(html: String, start: Int): Int {
    var i = start + 1
    var quote: Char? = null
    var previous = ' '
    while (i < html.length) {
        val c = html[i]
        if (quote != null) {
            if (c == quote) quote = null
        } else if ((c == '"' || c == '\'') && previous == '=') {
            quote = c
        } else if (c == '>') {
            return i
        }
        if (quote == null && !c.isWhitespace()) previous = c
        i++
    }
    return -1
}

/**
 * [findTagEnd], or, when a quote never closes (`<p class="a>text`), the first `>` after [start]: a
 * stray quote must not swallow the rest of the article. -1 when there is no `>` at all.
 */
private fun tagEndOrFallback(html: String, start: Int): Int {
    val end = findTagEnd(html, start)
    return if (end >= 0) end else html.indexOf('>', start)
}

/**
 * A tag found by [scanTags]. [attrs] is everything between the tag name and the closing `>`; [value]
 * the whole tag. [terminated] is false for a tag that never ends (the document stops inside it), whose
 * range runs to the end of the document.
 */
private class TagMatch(
    val range: IntRange,
    val closing: Boolean,
    val name: String,
    val attrs: String,
    val value: String,
    val terminated: Boolean = true,
)

/**
 * Every tag of [html], in order, found with a quote-aware scan (AR-30): a `>` inside a quoted
 * attribute value (`<abbr title="a > b">`, `<data-lsp lsp="Array&lt;User>.forEach(…">`) does not end
 * the tag, and the tag name runs to the first whitespace, `/` or `>` (so `<scriptfoo>` and `<b-x>` are
 * not `<script>` and `<b>`). Only a tag that never ends is returned unterminated, and only when
 * [includeUnterminated] is set.
 */
private fun scanTags(html: String, includeUnterminated: Boolean = false): List<TagMatch> {
    val out = ArrayList<TagMatch>()
    var i = 0
    while (true) {
        val lt = html.indexOf('<', i)
        if (lt < 0) break
        val closing = html.getOrNull(lt + 1) == '/'
        val nameStart = lt + 1 + (if (closing) 1 else 0)
        if (html.getOrNull(nameStart)?.isAsciiLetter() != true) {
            i = lt + 1
            continue
        }
        var nameEnd = nameStart
        while (nameEnd < html.length && !html[nameEnd].isWhitespace() && html[nameEnd] != '/' && html[nameEnd] != '>') nameEnd++
        val end = tagEndOrFallback(html, lt)
        if (end < 0) {
            if (includeUnterminated) {
                out += TagMatch(lt until html.length, closing, "", "", html.substring(lt), terminated = false)
            }
            break
        }
        out += TagMatch(
            lt..end, closing, asciiLowercase(html.substring(nameStart, nameEnd)),
            html.substring(nameEnd, end), html.substring(lt, end + 1),
        )
        i = end + 1
    }
    return out
}

/** A URL attribute of an embed as an absolute URL: entity-decoded, relative ones resolved against [baseUrl]. */
private fun embedUrl(raw: String?, baseUrl: String?): String {
    val url = normalizeUrlForCheck(decodeHtmlEntities(raw ?: ""))
    if (url.isEmpty() || url.startsWith("//") || hasScheme(url.lowercase())) return url
    return resolveRelativeHref(url, baseUrl)
}

/**
 * Replaces each `<iframe>`, `<video>` and `<object data>` with `[marker]<n>_` and records the link row for it in
 * [rows] (AR-17); nothing is ever embedded. The element's content (an iframe's raw text, a video's
 * fallback sentence) goes with it. An element gets no row, and just disappears, when it is hidden
 * (AR-14), is an iframe with `srcdoc` (no URL to open), is a tracking beacon, or has no usable
 * `http(s)` URL ([embedLink]). An `<object>` without such a URL is left alone, so its fallback content
 * survives. An element that nothing closes ends at its opening tag; an opening tag that never ends
 * drops the rest of the document, like other malformed markup here.
 */
private fun replaceEmbeds(html: String, baseUrl: String?, rows: MutableList<EmbedLink>, marker: String): String {
    val lower = asciiLowercase(html)
    if (EMBED_TAGS.none { lower.contains("<$it") }) return html
    val out = StringBuilder()
    var i = 0
    while (i < html.length) {
        val (open, tag) = nextEmbedOutsideTags(html, lower, i)
        if (open < 0) {
            out.append(html, i, html.length)
            break
        }
        out.append(html, i, open)
        val tagEnd = findTagEnd(html, open)
        if (tagEnd < 0) break
        val rawAttrs = html.substring(open + 1 + tag.length, tagEnd)
        val attrs = parseAttributes(rawAttrs)
        fun attr(name: String): String? = attrs.firstOrNull { it.first == name }?.second
        val close = lower.indexOf("</$tag", tagEnd + 1)
        val closeEnd = if (close < 0) -1 else html.indexOf('>', close)
        // Where the element ends: its closing tag, or its opening tag when nothing closes it.
        val end = if (closeEnd < 0) tagEnd + 1 else closeEnd + 1
        val inner = if (closeEnd < 0) "" else html.substring(tagEnd + 1, close)

        val hidden = isHiddenElement(rawAttrs)
        val link: EmbedLink? = when {
            hidden -> null
            tag == "iframe" -> {
                val src = embedUrl(attr("src"), baseUrl)
                if (attrs.any { it.first == "srcdoc" } || isTrackingImage(src, attr("width"), attr("height"))) null
                else embedLink(src, attr("title"))
            }
            tag == "video" -> {
                val sourceSrc = scanTags(inner).filter { !it.closing && it.name == "source" }.firstNotNullOfOrNull { m ->
                    parseAttributes(m.attrs).firstOrNull { it.first == "src" }?.second?.takeIf { it.isNotBlank() }
                }
                val src = embedUrl(attr("src")?.takeIf { it.isNotBlank() } ?: sourceSrc, baseUrl)
                embedLink(src, attr("title"), EmbedKind.VIDEO, embedUrl(attr("poster"), baseUrl).ifEmpty { null })
            }
            else -> embedLink(embedUrl(attr("data"), baseUrl), attr("title"), EmbedKind.OBJECT)
        }
        if (tag == "object" && link == null && !hidden) {
            // Nothing to link to: leave the element for the later passes (its tag goes, its fallback stays).
            out.append(html, open, tagEnd + 1)
            i = tagEnd + 1
            continue
        }
        if (link != null) out.append(marker).append(rows.size).append('_').also { rows += link }
        i = end
    }
    return out.toString()
}

/**
 * The row for an embed: a plain link (never an iframe) with an optional thumbnail, title, action and
 * host. Everything dynamic is escaped; the `data-embed*` attributes only exist on what this builds,
 * because [rewriteTags] keeps none from the article.
 */
private fun renderEmbedRow(link: EmbedLink): String = buildString {
    append("<a data-embed href=\"").append(escapeAttr(link.url)).append("\" target=\"_blank\" rel=\"noopener noreferrer\">")
    link.thumbnailUrl?.let { append("<img data-embed-thumb src=\"").append(escapeAttr(it)).append("\" alt=\"\" loading=\"lazy\">") }
    link.title?.let { append("<span data-embed-title>").append(escapeText(it)).append("</span>") }
    append("<span data-embed-label>").append(escapeText(link.label)).append("</span>")
    append("<span data-embed-host>").append(escapeText(link.host)).append("</span>")
    append("</a>")
}

/**
 * Lowercases ASCII letters only, so the result has the same length as [s] and its indices stay
 * valid for slicing [s]. (`String.lowercase()` can change the length: `"İ"` becomes two chars.)
 */
private fun asciiLowercase(s: String): String =
    buildString(s.length) { s.forEach { append(if (it in 'A'..'Z') it + 32 else it) } }

/**
 * Rewrites `<xmp>code</xmp>` to `<pre>` + HTML-escaped code + `</pre>`. Everything inside `<xmp>`
 * is literal text per the HTML spec, so it is escaped rather than parsed. An unterminated `<xmp>`
 * runs to the end of the document, as in browsers.
 */
private fun convertXmpToPre(html: String): String {
    val lower = asciiLowercase(html)
    if (!lower.contains("<xmp")) return html
    val out = StringBuilder()
    var i = 0
    while (i < html.length) {
        val open = Regex("<xmp(?=[\\s>/])").find(lower, i)
        if (open == null) {
            out.append(html, i, html.length)
            break
        }
        out.append(html, i, open.range.first)
        val tagEnd = html.indexOf('>', open.range.first)
        if (tagEnd == -1) {
            // Malformed opening tag: drop the rest rather than leak a half tag.
            break
        }
        val close = lower.indexOf("</xmp", tagEnd + 1)
        val contentEnd = if (close == -1) html.length else close
        val content = html.substring(tagEnd + 1, contentEnd)
        out.append("<pre>")
        out.append(content.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"))
        out.append("</pre>")
        if (close == -1) break
        val closeEnd = html.indexOf('>', close)
        i = if (closeEnd == -1) html.length else closeEnd + 1
    }
    return out.toString()
}

/**
 * Removes every `<[tagName]>…</[tagName]>` with its content, found outside other tags' attribute
 * values and ending at a real closing tag (`</script>`, `</script >`): `<scriptfoo>` is not a script,
 * and an `<img alt="<script>">` is not either (AR-30). An opening tag nothing closes strips to the end
 * of the document, as a browser would swallow it into the script.
 *
 * Uses a simple linear scan rather than regex with DOT_MATCHES_ALL (which
 * is not supported by the Kotlin/JS regex engine).
 */
private fun stripTagWithContent(html: String, tagName: String): String {
    val lower = asciiLowercase(html)
    if (!lower.contains("<$tagName")) return html
    val result = StringBuilder()
    var i = 0
    while (i < html.length) {
        val (openIdx, _) = nextTagOutsideTags(html, i) { at -> tagName.takeIf { isOpenTagAt(lower, at, tagName) } }
        if (openIdx < 0) {
            result.append(html, i, html.length)
            break
        }
        result.append(html, i, openIdx)
        val closeIdx = findClosingTag(lower, tagName, openIdx + 1)
        if (closeIdx < 0) break // no closing tag: strip to the end
        i = html.indexOf('>', closeIdx).let { if (it < 0) html.length else it + 1 }
    }
    return result.toString()
}

/** Index of the next `</[tag]` in [lower] at or after [from] that is a real closing tag (not `</scriptfoo`), or -1. */
private fun findClosingTag(lower: String, tag: String, from: Int): Int {
    var i = lower.indexOf("</$tag", from)
    while (i >= 0) {
        val after = lower.getOrNull(i + 2 + tag.length)
        if (after == null || after == '>' || after == '/' || after.isWhitespace()) return i
        i = lower.indexOf("</$tag", i + 1)
    }
    return -1
}

/**
 * Removes every `<[tag]>…</[tag]>` with its content. Unlike [stripTagWithContent] the tag name must
 * end at a delimiter (`<annotation` does not match `<annotation-xml`) and an element nothing closes
 * loses only its opening tag, never the rest of the document.
 */
private fun stripElementWithContent(html: String, tag: String): String {
    val lower = asciiLowercase(html)
    if (!lower.contains("<$tag")) return html
    val out = StringBuilder()
    var i = 0
    while (i < html.length) {
        val (open, _) = nextTagOutsideTags(html, i) { at -> tag.takeIf { isOpenTagAt(lower, at, tag) } }
        if (open < 0) {
            out.append(html, i, html.length)
            break
        }
        out.append(html, i, open)
        val tagEnd = tagEndOrFallback(html, open)
        if (tagEnd < 0) break
        val close = findClosingTag(lower, tag, tagEnd + 1)
        val closeEnd = if (close < 0) -1 else html.indexOf('>', close)
        i = if (closeEnd < 0) tagEnd + 1 else closeEnd + 1
    }
    return out.toString()
}

/**
 * MathML elements whose nesting is tracked so exponents and indices survive as `<sup>` / `<sub>`
 * (AR-19). No MathML element is ever emitted: the browser's MathML support (and its mutation-XSS
 * history) is not part of the allowlist, only the visible text and the sup/sub/`/`/`√` marks.
 */
private val MATH_TAGS = setOf(
    "math", "semantics", "mrow", "mi", "mn", "mo", "mtext", "ms", "mspace", "mstyle", "mpadded", "mphantom",
    "msup", "msub", "msubsup", "mfrac", "msqrt", "mroot", "munder", "mover", "munderover", "menclose", "merror",
    "mtable", "mtr", "mtd", "mfenced",
)

/** An open MathML element: [wrapper] is the `sup` / `sub` it is emitted inside, if any. */
private class MathFrame(val name: String, val wrapper: String?, var children: Int = 0)

/**
 * What a MathML tag becomes (AR-19): the second child of `msup` / `msub` is wrapped in `sup` / `sub`
 * (`msubsup`: sub then sup), the second child of `mfrac` is preceded by a slash, `msqrt` by `√`, and
 * the cells of a matrix are separated by spaces and its rows by line breaks.
 * [stack] holds the open MathML elements; the tag itself is never emitted.
 */
private fun rewriteMathTag(tag: String, closing: Boolean, attrs: String, stack: ArrayDeque<MathFrame>): String {
    if (closing) {
        val at = stack.indexOfLast { it.name == tag }
        if (at < 0) return ""
        val out = StringBuilder()
        while (stack.size > at) stack.removeLast().wrapper?.let { out.append("</").append(it).append('>') }
        return out.toString()
    }
    val parent = stack.lastOrNull()
    val index = parent?.children ?: 0
    parent?.let { it.children++ }
    val wrapper = when (parent?.name) {
        "msup" -> if (index == 1) "sup" else null
        "msub" -> if (index == 1) "sub" else null
        "msubsup" -> when (index) { 1 -> "sub"; 2 -> "sup"; else -> null }
        else -> null
    }
    val prefix = (if (parent?.name == "mfrac" && index == 1) "/" else "") +
        (if (tag == "msqrt") "\u221A" else "") +
        // A matrix: cells of a row are separated by a space, rows by a line break (review of AR-19).
        (if (tag == "mtd" && index > 0) " " else "") +
        (if (tag == "mtr" && index > 0) "<br>" else "")
    if (!attrs.trimEnd().endsWith("/")) stack.addLast(MathFrame(tag, wrapper)) // `<mspace/>` has no content or end tag
    else return (if (wrapper != null) "<$wrapper></$wrapper>" else "") + prefix
    return (if (wrapper != null) "<$wrapper>" else "") + prefix
}

/**
 * `<p></p>`, `<p>&nbsp;</p>`, `<p><br></p>` (also with whitespace around): spacer paragraphs (AR-28). Paragraphs
 * already have a margin between them, so a spacer only makes the gap bigger; it is dropped. Matched on the
 * rewritten output, where a paragraph with an id (an anchor target) is `<p id=…>` and so never matches.
 */
private val BLANK_PARAGRAPH = Regex("<p>(?:\\s|&nbsp;|&#160;|&#[xX]0*[aA]0;|<br>)*</p>")

/** A run of Blogger-style spacer divs (`<div><br></div>`) is one blank line. */
private val BLANK_SPACER_DIV_RUN = Regex("(?:<div><br></div>\\s*){2,}")

/** The most `<br>` in a row that are kept (a paragraph gap); the rest of a run is dropped (AR-28). */
private const val MAX_BR_RUN = 2

/**
 * Block containers kept as real elements so the browser lays them out as blocks
 * (AR-01). They carry no attributes. Inside `<pre>` they are *not* kept: a
 * Blogger-style `<pre><div>line</div></pre>` becomes plain lines (see [rewriteTags]).
 */
private val BLOCK_CONTAINER_TAGS = setOf(
    "div", "section", "article", "header", "footer", "nav", "aside", "main",
    "figure", "figcaption", "details", "summary", "dl", "dt", "dd", "address",
    "center",
)

/**
 * Table tags (AR-04). `<table>` is wrapped in a horizontally scrollable `<div data-table-scroll>`
 * so a wide data table scrolls instead of overflowing the reading column.
 */
private val TABLE_TAGS = setOf("table", "thead", "tbody", "tfoot", "tr", "th", "td", "caption")

/**
 * Inline formatting tags kept as attribute-less elements (AR-08), so `<strike>AI</strike>` stays
 * struck through and footnote markers stay raised. `<abbr>` may keep a `title` (see
 * [buildAllowedAttributes]).
 */
private val INLINE_FORMAT_TAGS = setOf(
    "b", "i", "u", "ins", "del", "strike", "s", "sup", "sub", "small", "mark", "abbr", "cite", "q",
)

/** Set of allowed tag names (lowercase) */
private val ALLOWED_TAGS = setOf(
    "p", "a", "strong", "em", "blockquote", "ul", "ol", "li", "img",
    "h1", "h2", "h3", "h4", "h5", "h6",
    "br", "hr", "pre", "code", "samp", "kbd",
) + INLINE_FORMAT_TAGS + BLOCK_CONTAINER_TAGS + TABLE_TAGS

/**
 * Rewrites every tag in one pass: allowed tags are re-emitted with only their
 * safe attributes, everything else is dropped (its text content stays).
 *
 * Tracks `<pre>` nesting: inside a code block the block containers of
 * [BLOCK_CONTAINER_TAGS] are not elements any more — a closing one becomes a
 * newline (so `<pre><div>a</div><div>b</div></pre>` keeps one line per div) and an
 * opening one disappears.
 */
private fun rewriteTags(html: String, ctx: SanitizeContext): String {
    var preDepth = 0
    val mathStack = ArrayDeque<MathFrame>()
    val out = StringBuilder()
    var last = 0
    var brRun = 0
    for (match in scanTags(html, includeUnterminated = true)) {
        // Text between tags ends a run of <br>; whitespace does not.
        if (html.substring(last, match.range.first).isNotBlank()) brRun = 0
        out.append(html, last, match.range.first)
        last = match.range.last + 1
        // A tag the document ends inside of is dropped: browsers drop it too, and left as text a later
        // `>` (an appended embed row) could close it.
        if (!match.terminated) continue
        val closing = match.closing
        val tag = match.name
        val attrs = match.attrs

        if (tag == "pre") {
            preDepth = if (closing) maxOf(0, preDepth - 1) else preDepth + 1
        }

        // Runs of <br> make one paragraph gap, not a hole (AR-28); code keeps every line break.
        if (tag == "br" && !closing && preDepth == 0) {
            brRun++
            if (brRun > MAX_BR_RUN) continue
        } else if (!(closing && tag == "br")) {
            brRun = 0
        }

        out.append(
            when {
                tag in MATH_TAGS -> rewriteMathTag(tag, closing, attrs, mathStack)
                // A dropped tag that an in-page link points at (`<span id="fn1">`) leaves an empty
                // anchor behind, so the link still has somewhere to scroll to (AR-09).
                tag !in ALLOWED_TAGS -> if (closing) "" else anchorMarker(attrs, ctx)
                // Tags flattened inside code still leave an anchor behind when they are a link target.
                preDepth > 0 && (tag in BLOCK_CONTAINER_TAGS || tag == "tr") -> if (closing) "\n" else anchorMarker(attrs, ctx)
                // A table inside code keeps its cells apart: a tab after each cell.
                preDepth > 0 && (tag == "td" || tag == "th") -> if (closing) "\t" else anchorMarker(attrs, ctx)
                preDepth > 0 && tag in TABLE_TAGS -> if (closing) "" else anchorMarker(attrs, ctx)
                // <center> is deprecated markup for a centred block: keep the effect, drop the tag.
                tag == "center" -> if (closing) "</div>" else "<div style=\"text-align:center\"${idAttr(tag, attrs, ctx)}>"
                tag == "table" -> if (closing) "</table></div>" else "<div data-table-scroll><table${idAttr(tag, attrs, ctx)}>"
                tag == "img" && !closing -> sanitizeImg(attrs, ctx)
                closing -> "</$tag>"
                else -> {
                    val cleanedAttrs = buildAllowedAttributes(tag, attrs, ctx)
                    if (cleanedAttrs.isEmpty()) "<$tag>" else "<$tag $cleanedAttrs>"
                }
            },
        )
    }
    out.append(html, last, html.length)
    return out.toString()
}

/** Returns only the safe attributes for a given tag */
private fun buildAllowedAttributes(tag: String, rawAttrs: String, ctx: SanitizeContext): String {
    val parts = mutableListOf<String>()

    when (tag) {
        "a" -> {
            // Exact attribute name: `data-href="#x"` must not be taken for the link's href.
            val href = parseAttributes(rawAttrs).firstOrNull { it.first == "href" }?.second?.takeIf { it.isNotBlank() }
            val fragment = href?.let { inPageFragment(it) }
            if (fragment != null) {
                // In-page link (AR-09): scrolled to inside the reader, never navigated to, so no
                // target/rel. Links whose target does not exist are left as plain text.
                if (fragment in ctx.anchorTargets) parts += "href=\"#$ANCHOR_ID_PREFIX$fragment\""
            } else if (href != null && isMailOrTelHref(href)) {
                // mailto:/tel: (AR-11) hand over to the mail client / dialer: no new tab.
                parts += "href=\"${escapeAttr(normalizeUrlForCheck(href))}\""
                parts += "rel=\"noopener noreferrer\""
            } else if (href != null && isAllowedHref(href)) {
                parts += "href=\"${escapeAttr(resolveRelativeHref(href, ctx.baseUrl))}\""
                parts += "rel=\"noopener noreferrer\""
                parts += "target=\"_blank\""
            }
        }
        "ol" -> {
            // Numbering attributes (AR-03): only values that cannot carry markup.
            extractAttr(rawAttrs, "start")?.trim()?.toIntOrNull()?.let { parts += "start=\"$it\"" }
            if (parseAttributes(rawAttrs).any { it.first == "reversed" }) parts += "reversed"
            extractAttr(rawAttrs, "type")?.trim()?.takeIf { it in setOf("1", "a", "A", "i", "I") }
                ?.let { parts += "type=\"$it\"" }
        }
        "details" -> {
            // Expanded by default when the author said so; the reader can still toggle it.
            if (parseAttributes(rawAttrs).any { it.first == "open" }) parts += "open"
        }
        "th", "td" -> {
            extractAttr(rawAttrs, "colspan")?.trim()?.toIntOrNull()?.takeIf { it in 1..100 }
                ?.let { parts += "colspan=\"$it\"" }
            extractAttr(rawAttrs, "rowspan")?.trim()?.toIntOrNull()?.takeIf { it in 1..100 }
                ?.let { parts += "rowspan=\"$it\"" }
        }
        "abbr" -> {
            // The expansion shown on hover. Control characters are dropped; escaping happens below.
            extractAttr(rawAttrs, "title")?.filter { it.code > 0x1F && it.code != 0x7F }?.trim()
                ?.takeIf { it.isNotEmpty() }?.take(200)
                ?.let { parts += "title=\"${escapeAttr(it)}\"" }
        }
        "li" -> {
            extractAttr(rawAttrs, "value")?.trim()?.toIntOrNull()?.let { parts += "value=\"$it\"" }
        }
        // All other allowed tags: no attributes needed (p, strong, em, etc.)
    }

    // The id an in-page link targets (AR-09), on whichever tag carries it.
    anchorIdFor(tag, rawAttrs, ctx)?.let { parts += "id=\"$ANCHOR_ID_PREFIX$it\"" }

    return parts.joinToString(" ")
}

/**
 * Rebuilds an `<img>` from its safe parts only, or returns an empty string when there is nothing
 * safe and worth showing to emit:
 *  - `src` is entity-decoded, checked against [isAllowedSrc], and a relative one is resolved against
 *    the article's URL (AR-12);
 *  - tracking pixels (declared 1x1, or a known stat endpoint) are dropped, so the page is never
 *    requested (AR-13);
 *  - the `title` becomes a caption under the image (AR-15);
 *  - `alt` is kept; an icon-sized image (declared at most [ICON_MAX_PX] px) keeps its declared size
 *    instead of being laid out at its natural size, everything else is only capped to the column
 *    width (AR-13).
 * A dropped image that an in-page link points at still leaves its anchor behind (AR-09).
 */
private fun sanitizeImg(rawAttrs: String, ctx: SanitizeContext): String {
    val attrs = parseAttributes(rawAttrs)
    fun attr(name: String): String? = attrs.firstOrNull { it.first == name }?.second
    val decodedSrc = attr("src")?.let { normalizeUrlForCheck(decodeHtmlEntities(it)) }
    if (decodedSrc.isNullOrEmpty() || !isAllowedSrc(decodedSrc)) return anchorMarker(rawAttrs, ctx)
    val src = resolveRelativeHref(decodedSrc, ctx.baseUrl)
    if (isTrackingImage(src, attr("width"), attr("height"))) return anchorMarker(rawAttrs, ctx)

    val alt = decodeHtmlEntities(attr("alt") ?: "")
    val icon = declaredIconSize(attr("width"), attr("height"))
    val style = when {
        icon == null -> "max-width:100%;height:auto"
        icon.width != null && icon.height != null -> "max-width:100%;width:${icon.width}px;height:${icon.height}px"
        icon.width != null -> "max-width:100%;width:${icon.width}px;height:auto"
        else -> "max-width:100%;width:auto;height:${icon.height}px"
    }
    val img = "<img src=\"${escapeAttr(src)}\" alt=\"${escapeAttr(alt)}\" style=\"$style\"${idAttr("img", rawAttrs, ctx)}>"
    // The `title` (xkcd's punchline) is shown under the image as a caption (AR-15). It is plain text
    // from `imageCaption`, so it is escaped as text content here.
    val caption = imageCaption(attr("title"), attr("alt"))
    return if (caption == null) img else "$img<span data-image-caption>${escapeText(caption)}</span>"
}

/**
 * Resolves a relative link (`/about`, `next`, `../x`, `?page=2`) against the article's URL
 * [baseUrl], so it does not resolve against the app's own origin (AR-10). Absolute and
 * protocol-relative URLs are returned untouched, as is everything when [baseUrl] is missing or is
 * not an http(s) URL.
 */
private fun resolveRelativeHref(raw: String, baseUrl: String?): String {
    if (baseUrl.isNullOrBlank()) return raw
    val url = normalizeUrlForCheck(raw)
    if (url.startsWith("//") || hasScheme(url.lowercase())) return raw
    val base = baseUrl.trim()
    if (!base.startsWith("http://", ignoreCase = true) && !base.startsWith("https://", ignoreCase = true)) return raw
    val resolved = resolveUrl(url, base) ?: return raw
    // Never let resolution produce anything but a web URL.
    return if (resolved.startsWith("http://") || resolved.startsWith("https://")) resolved else raw
}

/** `new URL(url, base).href`, or null when the browser cannot parse the pair. */
private fun resolveUrl(url: String, base: String): String? =
    js("(function () { try { return new URL(url, base).href; } catch (e) { return null; } })()") as String?

private val HIDDEN_HINT = Regex("hidden|display|visibility", RegexOption.IGNORE_CASE)

/** Elements without content or closing tag. */
private val VOID_TAGS = setOf(
    "area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr",
)

/**
 * True for an element the author hides: `hidden`, `aria-hidden="true"`, or an inline `style` with
 * `display:none` / `visibility:hidden` (whitespace, case and `!important` tolerated). Matching the
 * attribute *name* (not a substring) keeps `class="hidden"` — a CSS hook we cannot apply — visible.
 */
private fun isHiddenElement(rawAttrs: String): Boolean {
    val attrs = parseAttributes(rawAttrs)
    if (attrs.any { it.first == "hidden" }) return true
    if (attrs.firstOrNull { it.first == "aria-hidden" }?.second?.trim()?.lowercase() == "true") return true
    val style = attrs.firstOrNull { it.first == "style" }?.second ?: return false
    return style.split(';').any { declaration ->
        val colon = declaration.indexOf(':')
        if (colon < 0) return@any false
        val name = declaration.substring(0, colon).trim().lowercase()
        val value = declaration.substring(colon + 1).lowercase().replace("!important", "").trim()
        (name == "display" && value == "none") || (name == "visibility" && (value == "hidden" || value == "collapse"))
    }
}

/** Opening tags that implicitly close an open `<p>` (the HTML parser's "closes a p element" list). */
private val CLOSES_P = setOf(
    "address", "article", "aside", "blockquote", "details", "div", "dl", "fieldset", "figcaption", "figure",
    "footer", "form", "h1", "h2", "h3", "h4", "h5", "h6", "header", "hr", "main", "nav", "ol", "p", "pre",
    "section", "table", "ul",
)

/**
 * Elements whose end tag HTML lets authors omit, mapped to the opening tags that end them when met
 * directly in their content (`<li>x<li>y` is two items). Needed to find where a hidden one stops.
 */
private val IMPLICIT_END = mapOf(
    "p" to CLOSES_P,
    "li" to setOf("li"),
    "dt" to setOf("dt", "dd"),
    "dd" to setOf("dt", "dd"),
    "tr" to setOf("tr", "tbody", "thead", "tfoot"),
    "td" to setOf("td", "th", "tr", "tbody", "thead", "tfoot"),
    "th" to setOf("td", "th", "tr", "tbody", "thead", "tfoot"),
    "option" to setOf("option", "optgroup"),
)

/** Removes `<!-- … -->` comments (an unterminated one runs to the end, as in browsers). */
private fun stripComments(html: String): String {
    if (!html.contains("<!--")) return html
    val out = StringBuilder()
    var i = 0
    while (i < html.length) {
        val open = html.indexOf("<!--", i)
        if (open == -1) {
            out.append(html, i, html.length)
            break
        }
        out.append(html, i, open)
        val close = html.indexOf("-->", open + 4)
        if (close == -1) break
        i = close + 3
    }
    return out.toString()
}

/**
 * Removes every hidden element (see [isHiddenElement]) together with its subtree (AR-14): the
 * Android Developers' Blog hero `<img style="display:none">`, `<span style="display: none">`
 * blocks, decorative `aria-hidden` icons. The end of the subtree is the matching closing tag;
 * elements with an omissible end tag (`<p>`, `<li>`, …) also end where the next sibling starts, and
 * markup that never closes the element ends it where an enclosing element closes. As a last resort
 * (nothing closes it at all) only the text up to the next tag goes, never the rest of the article.
 */
private fun stripHiddenElements(html: String): String {
    if (!HIDDEN_HINT.containsMatchIn(html)) return html
    val matches = scanTags(html)
    val out = StringBuilder()
    var copied = 0
    var mi = 0
    while (mi < matches.size) {
        val m = matches[mi]
        val tag = m.name
        if (m.closing || !isHiddenElement(m.attrs)) {
            mi++
            continue
        }
        out.append(html, copied, m.range.first)
        var end = m.range.last + 1
        if (tag !in VOID_TAGS && !m.value.endsWith("/>")) {
            val endedBy = IMPLICIT_END[tag]
            var sameTag = 0 // nested openings of the hidden element's own tag
            var depth = 0 // open elements inside the hidden one
            var j = mi + 1
            // Nothing closes it: drop the text up to the next tag, not the rest of the document.
            end = matches.getOrNull(mi + 1)?.range?.first ?: html.length
            while (j < matches.size) {
                val c = matches[j]
                val name = c.name
                j++
                if (name in VOID_TAGS) continue
                if (!c.closing) {
                    if (depth == 0 && endedBy != null && name in endedBy) {
                        end = c.range.first // the next sibling starts: the hidden element ended implicitly
                        break
                    }
                    if (name == tag) sameTag++
                    depth++
                } else if (name == tag && sameTag == 0) {
                    end = c.range.last + 1
                    break
                } else if (depth == 0) {
                    end = c.range.first // closes an ancestor: the hidden element was left open
                    break
                } else {
                    if (name == tag) sameTag--
                    depth--
                }
            }
        }
        copied = end
        while (mi < matches.size && matches[mi].range.first < end) mi++
    }
    out.append(html, copied, html.length)
    return out.toString()
}

/** Per-document state shared by the tag rewriting pass. */
private class SanitizeContext(
    /** Ids that exist in the document *and* are linked to by an in-page `href="#…"` (AR-09). */
    val anchorTargets: Set<String>,
    /** The article's URL, which relative links are resolved against (AR-10); null leaves them as they are. */
    val baseUrl: String?,
)

/**
 * Element ids and `<a name>` anchors are re-emitted under this prefix, so an article's `id="reader-body"`
 * (or any other id the app itself uses) can never shadow or collide with the reader's own elements.
 */
internal const val ANCHOR_ID_PREFIX = "article-anchor-"

/** Ids kept on elements: ASCII-ish, no quote/space/markup characters. */
private fun isValidAnchorId(id: String): Boolean =
    id.isNotEmpty() && id.length <= 200 && id.all { it.isLetterOrDigit() || it == '_' || it == '-' || it == '.' || it == ':' }

/** The fragment of an in-page link (`#fn1` gives `fn1`), or null when [raw] is not a `#…` link. */
private fun inPageFragment(raw: String): String? {
    val url = normalizeUrlForCheck(raw)
    if (!url.startsWith("#")) return null
    return url.substring(1)
}

/** The first of the `id` / (`<a>` only) `name` values of an element that an in-page link targets. */
private fun anchorIdFor(tag: String, rawAttrs: String, ctx: SanitizeContext): String? {
    if (ctx.anchorTargets.isEmpty()) return null
    val attrs = parseAttributes(rawAttrs)
    val id = attrs.firstOrNull { it.first == "id" }?.second?.trim()
    if (id != null && id in ctx.anchorTargets) return id
    if (tag == "a") {
        val name = attrs.firstOrNull { it.first == "name" }?.second?.trim()
        if (name != null && name in ctx.anchorTargets) return name
    }
    return null
}

/** ` id="…"` (with the leading space) when the element is an in-page link target, else empty. */
private fun idAttr(tag: String, rawAttrs: String, ctx: SanitizeContext): String =
    anchorIdFor(tag, rawAttrs, ctx)?.let { " id=\"$ANCHOR_ID_PREFIX$it\"" } ?: ""

/** An empty `<a id>` standing in for a dropped element that is an in-page link target. */
private fun anchorMarker(rawAttrs: String, ctx: SanitizeContext): String {
    val id = anchorIdFor("", rawAttrs, ctx) ?: return ""
    return "<a id=\"$ANCHOR_ID_PREFIX$id\"></a>"
}

/**
 * Fragments that some `<a href="#…">` links to *and* that exist as an `id` (or `<a name>`) in
 * [html] (AR-09). A link to anything else cannot scroll anywhere, so it is rendered as plain text.
 */
private fun collectAnchorTargets(html: String): Set<String> {
    val existing = HashSet<String>()
    val linked = HashSet<String>()
    for (match in scanTags(html)) {
        if (match.closing) continue
        val tag = match.name
        val attrs = parseAttributes(match.attrs)
        for ((name, value) in attrs) {
            val v = value.trim()
            if (name == "id" || (name == "name" && tag == "a")) {
                if (isValidAnchorId(v)) existing += v
            } else if (name == "href" && tag == "a") {
                inPageFragment(v)?.takeIf { isValidAnchorId(it) }?.let { linked += it }
            }
        }
    }
    return existing intersect linked
}

/**
 * Quote-aware attribute parser: `(lowercased name, raw value)` in source order. Unlike
 * [extractAttr] it cannot mistake `data-id="x"` for `id` or find an attribute name inside another
 * attribute's value (`class="hidden"`).
 */
private fun parseAttributes(raw: String): List<Pair<String, String>> {
    val out = mutableListOf<Pair<String, String>>()
    var i = 0
    val n = raw.length
    while (i < n) {
        while (i < n && (raw[i].isWhitespace() || raw[i] == '/')) i++
        if (i >= n) break
        val nameStart = i
        while (i < n && !raw[i].isWhitespace() && raw[i] != '=' && raw[i] != '/') i++
        val name = raw.substring(nameStart, i).lowercase()
        while (i < n && raw[i].isWhitespace()) i++
        var value = ""
        if (i < n && raw[i] == '=') {
            i++
            while (i < n && raw[i].isWhitespace()) i++
            if (i < n && (raw[i] == '"' || raw[i] == '\'')) {
                val quote = raw[i]
                i++
                val valueStart = i
                while (i < n && raw[i] != quote) i++
                value = raw.substring(valueStart, i)
                if (i < n) i++
            } else {
                val valueStart = i
                while (i < n && !raw[i].isWhitespace()) i++
                value = raw.substring(valueStart, i)
            }
        }
        if (name.isNotEmpty()) out += name to value
    }
    return out
}

/**
 * Normalises a URL attribute value for scheme checking.
 *
 * Browsers strip ASCII control characters (U+0000–U+001F, including tab,
 * newline, carriage-return) and U+007F (DEL) from URLs before processing them.
 * An attacker can embed these characters to defeat a naive
 * `startsWith("javascript:")` check (e.g. `"jav\tascript:alert(1)"` or
 * `" javascript:alert(1)"`). We apply the same normalisation before our
 * allowlist check.
 */
private fun normalizeUrlForCheck(value: String): String =
    value.filter { it.code > 0x1F && it.code != 0x7F }.trim()

/** `mailto:` and `tel:` links, the only non-web schemes an `<a href>` may keep (AR-11). */
private fun isMailOrTelHref(raw: String): Boolean {
    val lower = normalizeUrlForCheck(raw).lowercase()
    return (lower.startsWith("mailto:") && lower.length > "mailto:".length) ||
        (lower.startsWith("tel:") && lower.length > "tel:".length)
}

/**
 * Returns true if the href value is safe for an <a> element.
 *
 * Allowed: http:, https:, protocol-relative (//), and relative URLs (those
 * that contain no scheme — i.e. no ":" before the first "/", "?", or "#",
 * or no ":" at all). Everything else is rejected.
 */
private fun isAllowedHref(raw: String): Boolean {
    val url = normalizeUrlForCheck(raw)
    if (url.isEmpty()) return false
    val lower = url.lowercase()
    return when {
        lower.startsWith("http://") -> true
        lower.startsWith("https://") -> true
        lower.startsWith("//") -> true
        // Relative URL: no scheme present. A scheme would appear as
        // "word:" before any path separator. Reject if we see that pattern.
        else -> !hasScheme(lower)
    }
}

/**
 * Returns true if the src value is safe for an <img> element.
 *
 * Allowed: http:, https:, protocol-relative (//), relative URLs (no scheme),
 * data:image/ raster images, and a base64 `data:image/svg+xml` that passes
 * [isSafeSvgDataUri].
 *
 * data:text/ and other data: subtypes are rejected to prevent script execution
 * via data:text/html or data:application/javascript.
 */
private fun isAllowedSrc(raw: String): Boolean {
    val url = normalizeUrlForCheck(raw)
    if (url.isEmpty()) return false
    val lower = url.lowercase()
    return when {
        lower.startsWith("http://") -> true
        lower.startsWith("https://") -> true
        lower.startsWith("//") -> true
        // SVG is XML that can embed <script>: only the narrow form of isSafeSvgDataUri passes.
        lower.startsWith("data:image/svg") -> isSafeSvgDataUri(url)
        lower.startsWith("data:image/") -> true
        // Relative URLs: allowed when no scheme is present
        else -> !hasScheme(lower)
    }
}

/** The longest `data:image/svg+xml` URL (in characters) an `<img src>` may carry (AR-16). */
private const val SVG_DATA_URI_MAX_LENGTH = 1_000_000

private val SVG_DATA_URI_PAYLOAD = Regex("^[A-Za-z0-9+/]*={0,2}$")

/** Markup that has no place in an image: scripts, embedded HTML, event handlers, script URLs. */
private val UNSAFE_SVG_CONTENT = Regex(
    "<\\s*(script|foreignobject|iframe|object|embed)|\\son[a-z]+\\s*=|javascript:|data:text/html",
    RegexOption.IGNORE_CASE,
)

/**
 * `data:image/svg+xml` in an `<img src>` (AR-16; V8 blog 11767 has 12 of them), accepted only when
 * every one of these holds:
 *  - the URL is at most [SVG_DATA_URI_MAX_LENGTH] characters;
 *  - it is the base64 form (`data:image/svg+xml[;charset=utf-8];base64,<payload>`). A percent-encoded or
 *    raw payload would put `<` / `>` / quotes inside the attribute, which this regex-based sanitizer
 *    cannot reason about (AR-30), so it stays blocked;
 *  - the decoded document contains no script-capable markup ([UNSAFE_SVG_CONTENT]).
 * Why this is safe at all: a browser renders an SVG loaded through `<img>` in "secure static mode": no
 * script, no event handlers, no external resource loads, no `<foreignObject>` interaction. The content
 * check is defense-in-depth for older engines, in the spirit of the check this replaces. Only
 * [isAllowedSrc] (the `<img src>` path) calls it: `<a href="data:…">` is still rejected everywhere.
 */
private fun isSafeSvgDataUri(url: String): Boolean {
    if (url.length > SVG_DATA_URI_MAX_LENGTH) return false
    val comma = url.indexOf(',')
    if (comma < 0) return false
    val header = url.substring(0, comma).lowercase().split(';')
    if (header.first() != "data:image/svg+xml") return false
    val params = header.drop(1)
    if (params.isEmpty() || params.last() != "base64") return false
    if (params.dropLast(1).any { it != "charset=utf-8" && it != "charset=utf8" }) return false
    val payload = url.substring(comma + 1)
    if (payload.isEmpty() || !SVG_DATA_URI_PAYLOAD.matches(payload)) return false
    val decoded = decodeBase64(payload) ?: return false
    if (!decoded.contains("<svg", ignoreCase = true)) return false
    return !UNSAFE_SVG_CONTENT.containsMatchIn(decoded)
}

/** `atob` on [payload], decoded as UTF-8; null when it is not valid base64. */
private fun decodeBase64(payload: String): String? =
    js("(function () { try { return new TextDecoder('utf-8').decode(Uint8Array.from(atob(payload), function (c) { return c.charCodeAt(0); })); } catch (e) { return null; } })()") as String?

/**
 * Returns true if [lower] (already lowercased) looks like it contains a URL
 * scheme — i.e. it matches `[a-z][a-z0-9+\-.]*:` at the start.
 *
 * We use this to distinguish relative URLs (safe) from unknown-scheme URLs
 * (unsafe) in [isAllowedHref].
 */
private fun hasScheme(lower: String): Boolean {
    // A scheme is defined by RFC 3986 as: ALPHA *( ALPHA / DIGIT / "+" / "-" / "." )
    // followed by ":". We only need to detect this pattern; we do not need to
    // parse the full URL.
    val colonIdx = lower.indexOf(':')
    if (colonIdx <= 0) return false
    // RFC 3986: the first character of a scheme must be ALPHA; subsequent chars
    // may be ALPHA / DIGIT / "+" / "-" / ".". Without this check a path segment
    // like "1999:the-talk" (digit-first) would be wrongly classified as a scheme
    // and rejected as an unsafe relative URL.
    if (!lower[0].isLetter()) return false
    return lower.substring(0, colonIdx).all { it.isLetter() || it.isDigit() || it == '+' || it == '-' || it == '.' }
}

/** The value of the attribute [name] (exact name, case-insensitive), or null when absent or blank. */
private fun extractAttr(attrs: String, name: String): String? =
    parseAttributes(attrs).firstOrNull { it.first == name.lowercase() }?.second?.ifBlank { null }

private fun escapeText(value: String): String =
    value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

private fun escapeAttr(value: String): String =
    value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
