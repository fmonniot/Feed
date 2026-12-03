package eu.monniot.feed.shared.util

// Pure helpers about `<img>` elements in article bodies, shared by the Android reader
// (htmlToContentSegments) and the web reader (sanitizeHtml) so both make the same decisions
// (spec/ARTICLE_RENDERING_CASES.md, AR-13 and AR-15).

/** An image whose declared width or height is at most this many CSS pixels is a tracking pixel (AR-13). */
const val TRACKING_PIXEL_MAX_PX = 2

/** An image declared (or, once loaded, measuring) at most this many CSS pixels per side is an icon: shown at its own size (AR-13). */
const val ICON_MAX_PX = 64

/** The longest `<img title>` shown as a caption, in characters (AR-15). */
const val IMAGE_CAPTION_MAX_LENGTH = 1000

/** A size in CSS pixels (dp on Android) where either side may be unknown. */
data class DeclaredSize(val width: Int?, val height: Int?)

/**
 * Reads a `width` / `height` attribute: `32`, ` 32 ` and `32px` give 32; percentages, `auto`,
 * empty values and anything else (or an absurd number of digits) give null.
 */
fun parseImageDimension(raw: String?): Int? {
    val value = raw?.trim()?.lowercase()?.removeSuffix("px")?.trim() ?: return null
    if (value.isEmpty() || value.length > 5 || !value.all { it in '0'..'9' }) return null
    return value.toInt()
}

private val URL_HOST_AND_PATH = Regex("^(?:https?:)?//([^/?#:]+)(?::\\d+)?([^?#]*)", RegexOption.IGNORE_CASE)

/**
 * True for an image URL of a known analytics / view-counting endpoint (AR-13): Medium's
 * `medium.com/_/stat`, WordPress.com's `pixel.wp.com` / `stats.wp.com`, FeedBurner's `~4` beacon,
 * Google Analytics / DoubleClick / Tag Manager, Facebook's `/tr` pixel. [src] must be absolute or protocol-relative.
 */
fun isKnownTrackerUrl(src: String): Boolean {
    val match = URL_HOST_AND_PATH.find(src.trim()) ?: return false
    val host = match.groupValues[1].lowercase()
    val path = match.groupValues[2].lowercase()
    fun hostIs(domain: String) = host == domain || host.endsWith(".$domain")
    return when {
        hostIs("medium.com") -> path.startsWith("/_/stat")
        hostIs("pixel.wp.com") || hostIs("stats.wp.com") -> true
        hostIs("feedburner.com") -> path.contains("/~r/") && path.contains("/~4/")
        hostIs("google-analytics.com") || hostIs("doubleclick.net") || hostIs("googletagmanager.com") -> true
        hostIs("facebook.com") -> path == "/tr" || path == "/tr/"
        else -> false
    }
}

/**
 * True for a tracking pixel (AR-13): an image declared at most [TRACKING_PIXEL_MAX_PX] pixels wide
 * or tall (`width="1" height="1"`), or one served from a known stat endpoint ([isKnownTrackerUrl]).
 * Such an image is invisible, and fetching it only tells its server that the article was read.
 */
fun isTrackingImage(src: String, width: String?, height: String?): Boolean {
    val w = parseImageDimension(width)
    val h = parseImageDimension(height)
    if ((w != null && w <= TRACKING_PIXEL_MAX_PX) || (h != null && h <= TRACKING_PIXEL_MAX_PX)) return true
    return isKnownTrackerUrl(src)
}

/**
 * The declared size of an icon-sized image (AR-13): the validated `width` / `height` attributes when
 * at least one is given and none is larger than [ICON_MAX_PX], else null (a normal image, which
 * fills the column up to its natural size).
 */
fun declaredIconSize(width: String?, height: String?): DeclaredSize? {
    val w = parseImageDimension(width)?.takeIf { it > 0 }
    val h = parseImageDimension(height)?.takeIf { it > 0 }
    if (w == null && h == null) return null
    if ((w ?: 0) > ICON_MAX_PX || (h ?: 0) > ICON_MAX_PX) return null
    return DeclaredSize(w, h)
}

/**
 * A size in device pixels as density-independent pixels (Android: `px / density`), rounded and at
 * least 1. A loaded bitmap measures its natural size in pixels; icon classification and display
 * need dp ([inlineImageSize]).
 */
fun pixelsToDp(pixels: Int, density: Float): Int =
    if (pixels <= 0 || density <= 0f) 0 else kotlin.math.round(pixels / density).toInt().coerceAtLeast(1)

/**
 * The size an image is shown at when it must not be stretched to the column width (AR-13):
 * its [declared] icon size if there is one, else its natural size once it is known ([naturalWidth] x
 * [naturalHeight], in dp: see [pixelsToDp]) and no larger than [ICON_MAX_PX] on either side. Null
 * means "fill the column".
 */
fun inlineImageSize(declared: DeclaredSize?, naturalWidth: Int?, naturalHeight: Int?): DeclaredSize? {
    if (declared != null && (declared.width != null || declared.height != null)) return declared
    if (naturalWidth == null || naturalHeight == null || naturalWidth <= 0 || naturalHeight <= 0) return null
    if (naturalWidth > ICON_MAX_PX || naturalHeight > ICON_MAX_PX) return null
    return DeclaredSize(naturalWidth, naturalHeight)
}

/** HTML 4 Latin-1 names for U+00A0..U+00FF, in code point order. */
private val LATIN1_ENTITY_NAMES = (
    "nbsp iexcl cent pound curren yen brvbar sect uml copy ordf laquo not shy reg macr deg plusmn sup2 sup3 acute micro " +
        "para middot cedil sup1 ordm raquo frac14 frac12 frac34 iquest Agrave Aacute Acirc Atilde Auml Aring AElig Ccedil " +
        "Egrave Eacute Ecirc Euml Igrave Iacute Icirc Iuml ETH Ntilde Ograve Oacute Ocirc Otilde Ouml times Oslash Ugrave " +
        "Uacute Ucirc Uuml Yacute THORN szlig agrave aacute acirc atilde auml aring aelig ccedil egrave eacute ecirc euml " +
        "igrave iacute icirc iuml eth ntilde ograve oacute ocirc otilde ouml divide oslash ugrave uacute ucirc uuml yacute " +
        "thorn yuml"
    ).split(' ')

/** The named references an article body or title commonly uses (AR-22, AR-25). */
private val NAMED_ENTITIES: Map<String, String> = buildMap {
    put("amp", "&"); put("lt", "<"); put("gt", ">"); put("quot", "\""); put("apos", "'")
    LATIN1_ENTITY_NAMES.forEachIndexed { i, name -> put(name, (0xA0 + i).toChar().toString()) }
    putAll(
        mapOf(
            "hellip" to "…", "mdash" to "—", "ndash" to "–", "lsquo" to "‘", "rsquo" to "’", "sbquo" to "‚",
            "ldquo" to "“", "rdquo" to "”", "bdquo" to "„", "lsaquo" to "‹", "rsaquo" to "›", "bull" to "•",
            "trade" to "™", "euro" to "€", "dagger" to "†", "Dagger" to "‡", "permil" to "‰", "prime" to "′",
            "Prime" to "″", "larr" to "←", "rarr" to "→", "uarr" to "↑", "darr" to "↓", "harr" to "↔",
            "lArr" to "⇐", "rArr" to "⇒", "hArr" to "⇔", "minus" to "−", "infin" to "∞", "ne" to "≠",
            "le" to "≤", "ge" to "≥", "asymp" to "≈", "sum" to "∑", "radic" to "√", "ensp" to "\u2002",
            "emsp" to "\u2003", "thinsp" to "\u2009", "zwnj" to "\u200C", "zwj" to "\u200D", "oelig" to "œ",
            "OElig" to "Œ", "scaron" to "š", "Scaron" to "Š", "Yuml" to "Ÿ", "fnof" to "ƒ", "circ" to "ˆ",
            "tilde" to "˜", "hearts" to "♥", "check" to "✓",
        ),
    )
}

/** What the numeric references `&#128;`..`&#159;` mean to a browser (windows-1252, not C1 controls). */
private val WINDOWS_1252 = mapOf(
    0x80 to '€', 0x82 to '‚', 0x83 to 'ƒ', 0x84 to '„', 0x85 to '…', 0x86 to '†', 0x87 to '‡', 0x88 to 'ˆ',
    0x89 to '‰', 0x8A to 'Š', 0x8B to '‹', 0x8C to 'Œ', 0x8E to 'Ž', 0x91 to '‘', 0x92 to '’', 0x93 to '“',
    0x94 to '”', 0x95 to '•', 0x96 to '–', 0x97 to '—', 0x98 to '˜', 0x99 to '™', 0x9A to 'š', 0x9B to '›',
    0x9C to 'œ', 0x9E to 'ž', 0x9F to 'Ÿ',
)

private val ENTITY = Regex("&(?:#[xX]([0-9a-fA-F]{1,6})|#([0-9]{1,7})|([a-zA-Z][a-zA-Z0-9]{1,9}));")

/**
 * Decodes the character references an HTML attribute value may contain: the common named ones
 * (`&amp; &quot; &#39; &hellip;` …) and numeric ones (`&#8217;`, `&#x2019;`). Unknown references are
 * left as written. The browser would have decoded these before using the attribute, so values we
 * read from raw markup (an `<img src>` with `?a=1&amp;b=2`, an `<img title>` with `&quot;`) need it.
 */
fun decodeHtmlEntities(raw: String): String {
    if (!raw.contains('&')) return raw
    return ENTITY.replace(raw) { m ->
        val hex = m.groupValues[1]
        val dec = m.groupValues[2]
        val name = m.groupValues[3]
        when {
            hex.isNotEmpty() -> codePointToString(hex.toInt(16)) ?: m.value
            dec.isNotEmpty() -> codePointToString(dec.toInt()) ?: m.value
            else -> NAMED_ENTITIES[name] ?: m.value
        }
    }
}

private fun codePointToString(cp: Int): String? = when {
    cp in WINDOWS_1252 -> WINDOWS_1252.getValue(cp).toString()
    cp == 0 || cp > 0x10FFFF || cp in 0xD800..0xDFFF -> null
    cp < 0x10000 -> cp.toChar().toString()
    else -> {
        val v = cp - 0x10000
        charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString()
    }
}

/**
 * The caption to show under an image from its `title` attribute (AR-15): xkcd puts the punchline
 * there. Character references are decoded, control characters become spaces (and runs of
 * whitespace collapse), the text is cut at [IMAGE_CAPTION_MAX_LENGTH] characters with an ellipsis,
 * and null is returned when there is nothing to show or the title only repeats the [alt] text.
 * The result is plain text: whoever renders it as HTML must escape it. [decodeEntities] is false for
 * callers whose HTML parser already decoded the attribute (jsoup on Android): decoding twice would turn
 * `&amp;lt;` (the text "&lt;") into "<".
 */
fun imageCaption(title: String?, alt: String?, decodeEntities: Boolean = true): String? {
    if (title == null) return null
    val text = (if (decodeEntities) decodeHtmlEntities(title) else title)
        .map { if (it.code < 0x20 || it.code == 0x7F) ' ' else it }
        .joinToString("")
        .replace(Regex("\\s+"), " ")
        .trim()
    if (text.isEmpty()) return null
    val altText = alt?.let { (if (decodeEntities) decodeHtmlEntities(it) else it).replace(Regex("\\s+"), " ").trim() }
    if (altText != null && altText.equals(text, ignoreCase = true)) return null
    if (text.length <= IMAGE_CAPTION_MAX_LENGTH) return text
    // Do not cut a surrogate pair in half.
    var end = IMAGE_CAPTION_MAX_LENGTH
    if (text[end - 1].isHighSurrogate()) end--
    return text.substring(0, end).trimEnd() + "…"
}
