package eu.monniot.feed.shared.util

/** A `<` that opens a tag, a closing tag, a comment/doctype or a processing instruction. */
private val MARKUP_START = Regex("<[a-zA-Z/!?]")
private val PARAGRAPH_BREAK = Regex("\n[ \t]*\n(?:[ \t]*\n)*")

/**
 * Whether [body] has no markup at all: a plain-text article (Minko Gechev's feed, AR-21) whose
 * newlines are its only structure.
 */
fun isPlainTextBody(body: String): Boolean = body.isNotBlank() && !MARKUP_START.containsMatchIn(body)

/**
 * Turns a plain-text article body into HTML so a browser keeps its line structure instead of
 * collapsing every newline into a space (AR-21 / AR-31): blank lines separate `<p>` paragraphs and a
 * single newline is a `<br>`. `<` and `>` are escaped; existing character references (`&amp;`) are left
 * alone, as a feed that put them in a plain description means them. A body that does contain markup is
 * returned unchanged.
 */
fun plainTextBodyToHtml(body: String): String {
    if (!isPlainTextBody(body)) return body
    val text = body.replace("\r\n", "\n").replace('\r', '\n').trim('\n')
    return PARAGRAPH_BREAK.split(text)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("") { paragraph ->
            val lines = paragraph.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            "<p>" + lines.joinToString("<br>") { it.replace("<", "&lt;").replace(">", "&gt;") } + "</p>"
        }
}

/** The first block of a body: `<h1>`, `<h2>`, `<h3>` or `<p>`, after optional whitespace and comments. */
private val LEADING_BLOCK = Regex(
    "^(?:\\s|<!--[\\s\\S]*?-->)*<(h1|h2|h3|p)(?:\\s[^>]*)?>([\\s\\S]*?)</\\1\\s*>",
    RegexOption.IGNORE_CASE,
)

/** Content that is not text but still makes a body worth showing. */
private val MEDIA_TAG = Regex("<(img|picture|video|audio|iframe|object|embed|table|svg|math|hr)[\\s/>]", RegexOption.IGNORE_CASE)

/** A title and a heading compare equal when they differ only in whitespace, case, entities and curly quotes. */
private fun titleKey(text: String): String =
    decodeHtmlEntities(Regex("<[^>]*>").replace(text, " ")).lowercase()
        .replace('\u00A0', ' ')
        .replace('‘', '\'').replace('’', '\'').replace('“', '"').replace('”', '"')
        .replace('–', '-').replace('—', '-')
        .replace(Regex("\\s+"), " ").trim()

/**
 * Removes the first block of [html] when it only repeats [title] (AR-24): 163 prod articles start
 * with the title as an `<h1>`/`<h2>`/`<p>`, and the reader already prints it above the body. Only the very
 * first element is considered (`<h1>`, `<h2>`, `<h3>` or `<p>`), the text must match after whitespace, case,
 * character-reference and quote normalisation, and nothing is removed when the body would be left
 * with no text and no media.
 */
fun dropLeadingTitle(html: String, title: String): String {
    if (title.isBlank() || title == UNTITLED) return html
    val match = LEADING_BLOCK.find(html) ?: return html
    val inner = match.groupValues[2]
    // A block that holds media (a figure in a <p>) is content, not a title.
    if (MEDIA_TAG.containsMatchIn(inner)) return html
    val key = titleKey(inner)
    if (key.isEmpty() || key != titleKey(title)) return html
    val rest = html.substring(match.range.last + 1)
    if (stripHtml(rest).isEmpty() && !MEDIA_TAG.containsMatchIn(rest)) return html
    return rest.trimStart()
}

/**
 * The HTML a reader renders for an article: [description] with a plain-text body turned into
 * paragraphs (AR-21) and a first block that repeats the [title] dropped (AR-24).
 */
fun articleBodyHtml(description: String, title: String): String =
    plainTextBodyToHtml(dropLeadingTitle(description, title))
