package eu.monniot.feed.shared.util

// What a dropped embed (`<iframe>`, `<video>`, `<object>`) is replaced with: a tappable row that
// opens the thing in the browser or its app, instead of nothing (AR-17). Shared by the Android reader
// (htmlToContentSegments) and the web reader (sanitizeHtml); the clients only draw the row. No
// embedded content is ever loaded in the reader itself.

/** What kind of element an embed came from. */
enum class EmbedKind { IFRAME, VIDEO, OBJECT }

/**
 * A link row standing in for an embed.
 *
 * @property url where a tap goes: the watch page for YouTube / Vimeo players, the embed's own URL otherwise. Always `http(s)`.
 * @property title the embed's `title` attribute, when it has one.
 * @property label the action, e.g. `▶ Watch on YouTube` or `Open embed`.
 * @property host the embed's host without a leading `www.`, shown under the label.
 * @property thumbnailUrl a still image of the video when one can be derived without a request to the embed itself.
 */
data class EmbedLink(
    val url: String,
    val title: String?,
    val label: String,
    val host: String,
    val thumbnailUrl: String?,
)

/** The longest embed title kept, in characters. */
const val EMBED_TITLE_MAX_LENGTH = 200

// The authority (group 1) cannot hold `@` (userinfo: `https://art19.com:x@evil.com/` shows one host and
// opens another) or `\` (a browser reads it as `/`), and what follows it must start a path, query or
// fragment; such URLs get no row.
private val EMBED_URL = Regex("^https?://([^/?#\\\\@\\s\"'<>]+)((?:[/?#][^\\s\"'<>]*)?)$", RegexOption.IGNORE_CASE)
private val YOUTUBE_ID = Regex("^[A-Za-z0-9_-]{11}$")
private val YOUTUBE_LIST = Regex("^[A-Za-z0-9_-]{10,64}$")
private val VIMEO_ID = Regex("^[0-9]{1,12}$")

private val YOUTUBE_HOSTS = setOf("youtube.com", "m.youtube.com", "youtube-nocookie.com", "music.youtube.com")

/** Podcast / audio players: the label says "Listen", not "Open". */
private val AUDIO_HOSTS = mapOf(
    "art19.com" to "Art19",
    "transistor.fm" to "Transistor",
    "simplecast.com" to "Simplecast",
    "podcasts.apple.com" to "Apple Podcasts",
    "open.spotify.com" to "Spotify",
    "soundcloud.com" to "SoundCloud",
)

private fun cleanEmbedUrl(raw: String): String? {
    var url = raw.filter { it.code > 0x1F && it.code != 0x7F }.trim()
    if (url.startsWith("//")) url = "https:$url"
    return url.takeIf { EMBED_URL.matches(it) }
}

private fun queryParam(query: String, name: String): String? =
    query.removePrefix("?").split('&').firstNotNullOfOrNull { pair ->
        val eq = pair.indexOf('=')
        if (eq > 0 && pair.substring(0, eq) == name) pair.substring(eq + 1) else null
    }

/**
 * The link row for an embed whose source is [src], or null when there is nothing worth linking
 * to: a source that is not an absolute (or protocol-relative) `http(s)` URL, an analytics beacon
 * (a 0x0 iframe, Google Tag Manager's `ns.html`), or nothing at all.
 *
 * - YouTube (`youtube.com`, `youtube-nocookie.com`, `youtu.be`): `/embed/<id>` and `/v/<id>`
 *   become `https://www.youtube.com/watch?v=<id>` with the thumbnail `i.ytimg.com/vi/<id>/hqdefault.jpg`;
 *   `/embed/videoseries?list=<id>` becomes the playlist page.
 * - Vimeo: `player.vimeo.com/video/<id>` becomes `https://vimeo.com/<id>`.
 * - Known podcast players: "Listen on <name>". Other [EmbedKind.VIDEO]: "Play video".
 * - Anything else: "Open embed" with the source URL as it is.
 *
 * [poster] is the `<video poster>` URL (absolute), used as the thumbnail of a non-YouTube video.
 * [decodeEntities] is false when [title] was already decoded by an HTML parser (see [imageCaption]).
 */
fun embedLink(
    src: String,
    title: String?,
    kind: EmbedKind = EmbedKind.IFRAME,
    poster: String? = null,
    decodeEntities: Boolean = true,
): EmbedLink? {
    val url = cleanEmbedUrl(src) ?: return null
    if (isKnownTrackerUrl(url)) return null
    val match = EMBED_URL.find(url) ?: return null
    val rawHost = match.groupValues[1].lowercase().substringBefore(':')
    val host = rawHost.removePrefix("www.")
    val rest = match.groupValues[2]
    val path = rest.substringBefore('?').substringBefore('#')
    val query = if (rest.contains('?')) rest.substringAfter('?').substringBefore('#') else ""
    val cleanTitle = title?.let { raw ->
        (if (decodeEntities) decodeHtmlEntities(raw) else raw).map { if (it.code < 0x20 || it.code == 0x7F) ' ' else it }.joinToString("")
            .replace(Regex("\\s+"), " ").trim().take(EMBED_TITLE_MAX_LENGTH)
    }?.takeIf { it.isNotEmpty() }

    fun youtube(id: String) = EmbedLink(
        url = "https://www.youtube.com/watch?v=$id",
        title = cleanTitle,
        label = "▶ Watch on YouTube",
        host = "youtube.com",
        thumbnailUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
    )

    fun isHost(domain: String) = host == domain || host.endsWith(".$domain")

    if (isHost("youtu.be")) {
        val id = path.removePrefix("/").substringBefore('/')
        if (YOUTUBE_ID.matches(id)) return youtube(id)
    } else if (YOUTUBE_HOSTS.any { isHost(it) }) {
        val segments = path.split('/').filter { it.isNotEmpty() }
        val id = when {
            segments.size >= 2 && (segments[0] == "embed" || segments[0] == "v") -> segments[1]
            segments.size == 1 && segments[0] == "watch" -> queryParam(query, "v").orEmpty()
            else -> ""
        }
        // `videoseries` is the playlist player's placeholder id (and happens to be 11 characters long).
        if (YOUTUBE_ID.matches(id) && id != "videoseries") return youtube(id)
        val list = queryParam(query, "list")
        if (segments.firstOrNull() == "embed" && list != null && YOUTUBE_LIST.matches(list)) {
            return EmbedLink(
                url = "https://www.youtube.com/playlist?list=$list",
                title = cleanTitle,
                label = "▶ Watch on YouTube",
                host = "youtube.com",
                thumbnailUrl = null,
            )
        }
    } else if (host == "player.vimeo.com") {
        val id = path.split('/').filter { it.isNotEmpty() }.let { if (it.size == 2 && it[0] == "video") it[1] else "" }
        if (VIMEO_ID.matches(id)) {
            return EmbedLink("https://vimeo.com/$id", cleanTitle, "▶ Watch on Vimeo", "vimeo.com", null)
        }
    } else if (host == "vimeo.com") {
        return EmbedLink(url, cleanTitle, "▶ Watch on Vimeo", host, null)
    }

    val audio = AUDIO_HOSTS.entries.firstOrNull { isHost(it.key) }
    val posterUrl = poster?.let { cleanEmbedUrl(it) }
    return EmbedLink(
        url = url,
        title = cleanTitle,
        label = when {
            audio != null -> "▶ Listen on ${audio.value}"
            kind == EmbedKind.VIDEO -> "▶ Play video"
            else -> "Open embed"
        },
        host = host,
        thumbnailUrl = if (kind == EmbedKind.VIDEO) posterUrl else null,
    )
}
