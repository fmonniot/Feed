package eu.monniot.feed.shared.util

import eu.monniot.feed.shared.api.Article
import eu.monniot.feed.shared.sync.FeedMeta
import eu.monniot.feed.shared.toArticleItem
import kotlin.test.Test
import kotlin.test.assertEquals

class ArticleMetaTest {

    // --- AR-22: titles ---

    @Test
    fun ar22_emptyBlankAndNullTitlesAreUntitled() {
        // Alexander Guz: 12 articles with title = "" (and one NULL).
        assertEquals("Untitled", cleanTitle(null))
        assertEquals("Untitled", cleanTitle(""))
        assertEquals("Untitled", cleanTitle("   "))
        assertEquals("Untitled", cleanTitle("\n\t  "))
        assertEquals("Untitled", cleanTitle("&nbsp;"))
    }

    @Test
    fun ar22_entitiesAreDecodedOnce() {
        // Stark Raving Finkle 11087 shape.
        assertEquals("Tools & Benchmarking", cleanTitle("Tools &amp; Benchmarking"))
        assertEquals("It’s “here” – really…", cleanTitle("It&rsquo;s &ldquo;here&rdquo; &ndash; really&hellip;"))
        assertEquals("It’s", cleanTitle("It&#8217;s"))
        assertEquals("It’s", cleanTitle("It&#x2019;s"))
        // One decode only: the text "&lt;" stays "&lt;" after "&amp;lt;".
        assertEquals("a &lt; b", cleanTitle("a &amp;lt; b"))
    }

    @Test
    fun ar22_whitespaceNewlinesAndTabsCollapse() {
        // Phoronix 15175 shape.
        assertEquals("Linux 6.8 Released", cleanTitle("Linux  6.8\n\tReleased "))
        assertEquals("a b", cleanTitle("a  b"))
    }

    @Test
    fun ar22_templateJunkIsKeptAsText() {
        assertEquals("{{ post.title }}", cleanTitle("{{ post.title }}"))
    }

    @Test
    fun ar22_theSharedMappingAppliesToEveryClient() {
        fun article(title: String?) = Article(
            id = 1, feed_id = 1, guid = "g", title = title, content = "<p>x</p>", link = null, author = null,
            published = 1_700_000_000, is_read = false, fetched_at = 1_700_000_100,
        )
        val feeds = emptyMap<Int, FeedMeta>()
        assertEquals("Untitled", article("").toArticleItem(feeds).title)
        assertEquals("Untitled", article(null).toArticleItem(feeds).title)
        assertEquals("Tools & Benchmarking", article("Tools &amp; Benchmarking").toArticleItem(feeds).title)
    }

    @Test
    fun ar22_theSharedDecoderKnowsTheCommonNamedAndWindows1252References() {
        assertEquals("café — ©", decodeHtmlEntities("caf&eacute; &mdash; &copy;"))
        assertEquals("« a » · b", decodeHtmlEntities("&laquo; a &raquo; &middot; b"))
        assertEquals("’ … €", decodeHtmlEntities("&#146; &#133; &#128;"))
        assertEquals("&unknownname; &#0;", decodeHtmlEntities("&unknownname; &#0;"))
    }
}
