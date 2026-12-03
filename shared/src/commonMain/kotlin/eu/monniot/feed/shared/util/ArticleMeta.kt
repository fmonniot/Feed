package eu.monniot.feed.shared.util

/** What a title-less article is called (AR-22). */
const val UNTITLED = "Untitled"

private fun Char.isTitleSpace(): Boolean = isWhitespace() || code < 0x20 || code == 0x7F || this == ' '

/**
 * The title to show for an article (AR-22): character references decoded once (`Tools &amp;
 * Benchmarking` is plain text, not HTML), every run of whitespace, newline, tab and control character
 * collapsed to one space, and [UNTITLED] for a missing or blank title (14 prod titles are empty
 * strings, not null). The result is plain text.
 */
fun cleanTitle(raw: String?): String {
    if (raw == null) return UNTITLED
    val sb = StringBuilder()
    var pendingSpace = false
    for (c in decodeHtmlEntities(raw)) {
        if (c.isTitleSpace()) {
            pendingSpace = sb.isNotEmpty()
        } else {
            if (pendingSpace) sb.append(' ')
            pendingSpace = false
            sb.append(c)
        }
    }
    return if (sb.isEmpty()) UNTITLED else sb.toString()
}
