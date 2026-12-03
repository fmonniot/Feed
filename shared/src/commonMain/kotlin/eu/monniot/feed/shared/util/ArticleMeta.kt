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

/** 1990-01-01T00:00:00Z: nothing in a feed is older (year 0001 and the 1970 epoch are "no date" markers). */
const val EARLIEST_VALID_PUBLISHED = 631_152_000L

/** How far past "now" a published date may be before it is a bug upstream, not a post-dated entry. */
const val FUTURE_TOLERANCE_SECONDS = 86_400L

private fun isPlausibleTimestamp(seconds: Long, nowSeconds: Long): Boolean =
    seconds in EARLIEST_VALID_PUBLISHED..(nowSeconds + FUTURE_TOLERANCE_SECONDS)

/**
 * The timestamp (epoch seconds) an article is dated with (AR-23): its `published` date unless that is
 * missing or implausible (year 0001 / Go zero date, the 1970 epoch, or more than a day past [nowSeconds]),
 * then the time it was fetched, and null when neither is usable (no date is shown).
 */
fun effectivePublished(published: Long?, fetchedAt: Long?, nowSeconds: Long): Long? = when {
    published != null && isPlausibleTimestamp(published, nowSeconds) -> published
    fetchedAt != null && isPlausibleTimestamp(fetchedAt, nowSeconds) -> fetchedAt
    else -> null
}
