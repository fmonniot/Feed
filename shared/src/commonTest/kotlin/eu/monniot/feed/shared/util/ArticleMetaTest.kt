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

    // --- AR-23: dates ---

    private val now = 1_800_000_000L // 2027-01-15
    private val fetched = now - 3_600

    @Test
    fun ar23_aPlausiblePublishedDateIsKept() {
        assertEquals(now - 86_400 * 3, effectivePublished(now - 86_400 * 3, fetched, now))
        // A little post-dating (under a day) is normal.
        assertEquals(now + 3_600, effectivePublished(now + 3_600, fetched, now))
    }

    @Test
    fun ar23_yearOne_epoch_andFarFutureFallBackToFetchedAt() {
        // Guillaume Bogard 13469: Go zero date; Peace Maker 12949: 0; Crystal 5110: 2027-07-02 read in 2026.
        assertEquals(fetched, effectivePublished(-62_135_596_800L, fetched, now))
        assertEquals(fetched, effectivePublished(0L, fetched, now))
        assertEquals(fetched, effectivePublished(now + 86_400L * 200, fetched, now))
        assertEquals(fetched, effectivePublished(null, fetched, now))
    }

    @Test
    fun ar23_noUsableDateAtAllIsNull() {
        assertEquals(null, effectivePublished(0L, null, now))
        assertEquals(null, effectivePublished(null, 0L, now))
        assertEquals(null, effectivePublished(-62_135_596_800L, now + 86_400L * 400, now))
    }

    @Test
    fun ar23_theMappedArticleShowsTheFallbackDate() {
        fun article(published: Long?, fetchedAt: Long?) = Article(
            id = 1, feed_id = 1, guid = "g", title = "t", content = "c", link = null, author = null,
            published = published, is_read = false, fetched_at = fetchedAt,
        )
        val feeds = emptyMap<Int, FeedMeta>()
        assertEquals("2 days ago", article(-62_135_596_800L, now - 86_400 * 2).toArticleItem(feeds, now).pubDate)
        assertEquals("1 hour ago", article(0L, now - 3_600).toArticleItem(feeds, now).pubDate)
        assertEquals("3 days ago", article(now - 86_400 * 3, now).toArticleItem(feeds, now).pubDate)
        assertEquals("", article(0L, null).toArticleItem(feeds, now).pubDate)
        // Was "in 7 months"-style output pinned to the top: the future date reads as fetched.
        assertEquals("just now", article(now + 86_400L * 200, now).toArticleItem(feeds, now).pubDate)
    }
}
