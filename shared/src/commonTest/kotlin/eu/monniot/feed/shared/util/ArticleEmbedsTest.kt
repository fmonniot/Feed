package eu.monniot.feed.shared.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Pure embed-row logic shared by both readers (spec/ARTICLE_RENDERING_CASES.md, AR-17). */
class ArticleEmbedsTest {

    @Test
    fun ar17_youtubeEmbedBecomesAWatchLinkWithAThumbnail() {
        // 126 prod articles use this shape.
        val link = embedLink("https://www.youtube.com/embed/dQw4w9WgXcQ?feature=oembed", "Never Gonna Give You Up")!!
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", link.url)
        assertEquals("Never Gonna Give You Up", link.title)
        assertEquals("▶ Watch on YouTube", link.label)
        assertEquals("youtube.com", link.host)
        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", link.thumbnailUrl)
    }

    @Test
    fun ar17_youtubeNocookieProtocolRelativeAndShortLinksAreRecognised() {
        // 34 prod articles use youtube-nocookie.
        for (src in listOf(
            "https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ",
            "//www.youtube.com/embed/dQw4w9WgXcQ",
            "http://youtube.com/embed/dQw4w9WgXcQ?rel=0&start=10",
            "https://youtu.be/dQw4w9WgXcQ",
            "https://m.youtube.com/watch?v=dQw4w9WgXcQ&t=5",
            "https://www.youtube.com/v/dQw4w9WgXcQ",
        )) {
            assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", embedLink(src, null)?.url, src)
        }
    }

    @Test
    fun ar17_youtubePlaylistEmbedLinksToThePlaylist() {
        val link = embedLink("https://www.youtube.com/embed/videoseries?list=PLabcdefghijk123", null)!!
        assertEquals("https://www.youtube.com/playlist?list=PLabcdefghijk123", link.url)
        assertEquals("▶ Watch on YouTube", link.label)
        assertNull(link.thumbnailUrl)
    }

    @Test
    fun ar17_aMalformedYoutubeIdCannotInjectIntoTheUrl() {
        // The id is interpolated into a URL, so only the exact 11-character alphabet is accepted.
        // Quotes and markup characters make the whole URL unusable.
        assertNull(embedLink("https://www.youtube.com/embed/abc\"onmouseover=\"x", null))
        assertNull(embedLink("https://www.youtube.com/embed/<script>", null))
        // A wrong-length id is not a YouTube video: the generic row keeps the URL, without a thumbnail.
        val generic = embedLink("https://www.youtube.com/embed/short", null)!!
        assertEquals("Open embed", generic.label)
        assertNull(generic.thumbnailUrl)
    }

    @Test
    fun ar17_vimeoPlayerBecomesTheVimeoPage() {
        val link = embedLink("https://player.vimeo.com/video/123456789?h=abc", "Talk")!!
        assertEquals("https://vimeo.com/123456789", link.url)
        assertEquals("▶ Watch on Vimeo", link.label)
    }

    @Test
    fun ar17_podcastPlayersAreListenRows() {
        val link = embedLink("https://art19.com/shows/x/episodes/y/embed", "Episode 12")!!
        assertEquals("▶ Listen on Art19", link.label)
        assertEquals("https://art19.com/shows/x/episodes/y/embed", link.url)
        assertEquals("art19.com", link.host)
        assertEquals("▶ Listen on Transistor", embedLink("https://share.transistor.fm/e/abc123", null)?.label)
    }

    @Test
    fun ar17_otherEmbedsAreOpenEmbedRowsWithTheSourceUrl() {
        val link = embedLink("https://speakerdeck.com/player/abc", "Slides")!!
        assertEquals("Open embed", link.label)
        assertEquals("https://speakerdeck.com/player/abc", link.url)
        assertEquals("speakerdeck.com", link.host)
        assertNull(link.thumbnailUrl)
    }

    @Test
    fun ar17_videoRowsUseThePosterAsTheThumbnail() {
        val link = embedLink("https://cdn.example.com/clip.mp4", null, EmbedKind.VIDEO, "https://cdn.example.com/poster.jpg")!!
        assertEquals("▶ Play video", link.label)
        assertEquals("https://cdn.example.com/poster.jpg", link.thumbnailUrl)
        assertNull(embedLink("https://cdn.example.com/clip.mp4", null, EmbedKind.VIDEO, "javascript:alert(1)")!!.thumbnailUrl)
    }

    @Test
    fun ar17_onlyHttpAndHttpsSourcesGetARow() {
        for (src in listOf(
            "", "   ", "about:blank", "javascript:alert(1)", "data:text/html,<p>x</p>", "file:///etc/passwd",
            "vbscript:x", "/relative/embed", "embed.html", "ftp://example.com/x",
        )) {
            assertNull(embedLink(src, null), src)
        }
        assertEquals("https://example.com/x", embedLink("  https://example.com/x ", null)?.url)
        assertEquals("https://example.com/x", embedLink("ht\ttps://example.com/x", null)?.url)
    }

    @Test
    fun ar17_trackingIframesGetNoRow() {
        assertNull(embedLink("https://www.googletagmanager.com/ns.html?id=GTM-ABC", null))
        assertNull(embedLink("https://www.facebook.com/tr?id=1&ev=PageView", null))
    }

    @Test
    fun ar17_titlesAreDecodedCleanedAndCapped() {
        assertEquals("A & B \"c\"", embedLink("https://example.com/e", "A &amp; B &quot;c&quot;")?.title)
        assertEquals("one two", embedLink("https://example.com/e", "one\n\ttwo\u0000")?.title)
        assertNull(embedLink("https://example.com/e", "   ")?.title)
        assertEquals(EMBED_TITLE_MAX_LENGTH, embedLink("https://example.com/e", "x".repeat(900))?.title?.length)
    }

    @Test
    fun review_aUrlWithUserinfoInItsAuthorityGetsNoRow() {
        // Showed "Listen on Art19" but opened evil.com.
        for (src in listOf(
            "https://art19.com:x@evil.com/phish",
            "https://user@art19.com/x",
            "https://www.youtube.com@evil.com/embed/dQw4w9WgXcQ",
            "https://art19.com\\@evil.com/x",
            "https://art19.com\\.evil.com/x",
            "//art19.com:x@evil.com/phish",
        )) {
            assertNull(embedLink(src, null), src)
        }
        // Ports, paths, queries and fragments are still fine.
        assertEquals("art19.com", embedLink("https://art19.com:8443/shows/x", null)?.host)
        assertEquals("example.com", embedLink("https://example.com?x=1", null)?.host)
        assertEquals("example.com", embedLink("https://example.com#f", null)?.host)
        assertEquals("https://example.com/a@b", embedLink("https://example.com/a@b", null)?.url)
    }

    @Test
    fun review_decodingCanBeSkippedForAnAlreadyDecodedTitle() {
        assertEquals("Use &lt; here", embedLink("https://example.com/e", "Use &amp;lt; here")?.title)
        assertEquals("Use &lt; here", embedLink("https://example.com/e", "Use &lt; here", decodeEntities = false)?.title)
    }
}
