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
