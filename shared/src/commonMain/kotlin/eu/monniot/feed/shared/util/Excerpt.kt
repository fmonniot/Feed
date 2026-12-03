package eu.monniot.feed.shared.util

/** Elements whose content is never prose: stylesheets, scripts, vector graphics, `<title>`, `<noscript>` fallbacks. */
private val NON_PROSE_ELEMENTS = setOf("style", "script", "svg", "title", "noscript")
private val WHITESPACE_REGEX = Regex("[\\s\\u00A0]+")
private const val EXCERPT_LENGTH = 180
private const val WORDS_PER_MINUTE = 220

/**
 * Strip HTML from [html] and return plain text (AR-25): comments and the content of `<style>`,
 * `<script>`, `<svg>`, `<title>` and `<noscript>` are dropped, tags become spaces, every character
 * reference (named, decimal, hexadecimal) is decoded once, and whitespace (non-breaking spaces
 * included) collapses to single spaces. One linear scan, no regex backtracking: this runs over every
 * article of a list, some of them megabytes long.
 */
fun stripHtml(html: String): String {
    val text = StringBuilder()
    var i = 0
    while (i < html.length) {
        val lt = html.indexOf('<', i)
        if (lt < 0) {
            text.append(html, i, html.length)
            break
        }
        text.append(html, i, lt)
        i = skipMarkup(html, lt, text)
    }
    return WHITESPACE_REGEX.replace(decodeHtmlEntities(text.toString()), " ").trim()
}

/**
 * Handles the `<` at [lt]: a comment, a tag (with the content of a [NON_PROSE_ELEMENTS] element) or a
 * stray `<` that is text. Appends a space for what it drops and returns where scanning resumes.
 */
private fun skipMarkup(html: String, lt: Int, out: StringBuilder): Int {
    if (html.startsWith("<!--", lt)) {
        out.append(' ')
        val end = html.indexOf("-->", lt + 4)
        return if (end < 0) html.length else end + 3
    }
    val first = html.getOrNull(lt + 1)
    if (first == null || !(first == '/' || first == '!' || first == '?' || first in 'a'..'z' || first in 'A'..'Z')) {
        out.append('<') // `a < b` is text
        return lt + 1
    }
    val tagEnd = markupEnd(html, lt)
    out.append(' ')
    if (tagEnd < 0) return html.length // an unfinished tag at the very end
    if (first != '/' && first != '!' && first != '?' && html[tagEnd - 1] != '/') {
        var nameEnd = lt + 1
        while (nameEnd < tagEnd && !html[nameEnd].isWhitespace() && html[nameEnd] != '/') nameEnd++
        val name = html.substring(lt + 1, nameEnd).lowercase()
        if (name in NON_PROSE_ELEMENTS) {
            var close = html.indexOf("</$name", tagEnd, ignoreCase = true)
            while (close >= 0) {
                val after = html.getOrNull(close + 2 + name.length)
                if (after == null || after == '>' || after == '/' || after.isWhitespace()) break
                close = html.indexOf("</$name", close + 1, ignoreCase = true)
            }
            if (close >= 0) {
                val closeEnd = html.indexOf('>', close)
                return if (closeEnd < 0) html.length else closeEnd + 1
            }
            // Never closed: only the tag goes, not the rest of the article.
        }
    }
    return tagEnd + 1
}

/**
 * The `>` that ends the tag at [start], ignoring `>` inside a quoted attribute value (a quote opens a
 * value only right after `=`); the first `>` when a quote never closes; -1 when there is none.
 */
private fun markupEnd(html: String, start: Int): Int {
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
    return html.indexOf('>', start)
}

/**
 * Return the first ~[EXCERPT_LENGTH] characters of [html] after stripping HTML tags.
 * Appends "…" if the text was truncated.
 */
fun excerpt(html: String): String {
    val text = stripHtml(html)
    return if (text.length <= EXCERPT_LENGTH) {
        text
    } else {
        // Never cut a surrogate pair (an emoji) in half.
        val end = if (text[EXCERPT_LENGTH - 1].isHighSurrogate()) EXCERPT_LENGTH - 1 else EXCERPT_LENGTH
        text.take(end).trimEnd() + "…"
    }
}

/**
 * Estimate reading time in minutes for [html] content.
 * Uses word count / 220 wpm, with a minimum of 1 minute. Only prose counts (see [stripHtml]): CSS and
 * JS never do, and an image-only body (xkcd, Design Milk) has no words, so it reads as 1 minute, the
 * minimum, rather than 0.
 */
fun minutesToRead(html: String): Int {
    val text = stripHtml(html)
    if (text.isBlank()) return 1
    val wordCount = text.split(WHITESPACE_REGEX).count { it.isNotBlank() }
    return maxOf(1, wordCount / WORDS_PER_MINUTE)
}
