package eu.monniot.feed.web.data

import eu.monniot.feed.shared.api.Article
import eu.monniot.feed.shared.sync.ArticleFilter
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.promise
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Tests for [IndexedDbArticleStore] covering the full [ArticleStore] contract surface:
 * upsert-by-id, deleteByIds, windowed observePage (ordered published DESC, seq DESC),
 * observeUnreadCount aggregate, cursor round-trip + persistence across simulated reload,
 * and clear().
 *
 * Each test uses a unique database name to avoid interference between tests that may
 * run in any order within the same browser tab.
 */
class IndexedDbArticleStoreTest {

    private val openedDbs = mutableListOf<String>()

    private suspend fun createStore(): IndexedDbArticleStore {
        val name = "test_articles_${Random.nextInt(0, Int.MAX_VALUE)}"
        openedDbs.add(name)
        return IndexedDbArticleStore.open(name)
    }

    @AfterTest
    fun cleanup() {
        // Delete test databases. We fire-and-forget here as deleteDatabase
        // is asynchronous and test teardown doesn't await promises.
        val factory = getIndexedDB()
        for (name in openedDbs) {
            factory.deleteDatabase(name)
        }
        openedDbs.clear()
    }

    // -- Helpers --

    private fun article(
        id: Int,
        feedId: Int = 1,
        published: Long? = 1000L,
        seq: Long = id.toLong(),
        isRead: Boolean = false,
        title: String? = "Article $id",
    ): Article = Article(
        id = id,
        feed_id = feedId,
        guid = "guid-$id",
        title = title,
        content = "Content for $id",
        link = "https://example.com/$id",
        author = "Author",
        published = published,
        is_read = isRead,
        fetched_at = 500L,
        seq = seq,
    )

    // -----------------------------------------------------------------------
    // Upsert
    // -----------------------------------------------------------------------

    @Test
    fun upsertInsertsNewArticles() = runTest {
        val store = createStore()
        val articles = listOf(article(1), article(2), article(3))
        store.upsert(articles)

        val page = store.observePage(ArticleFilter.All, 0..99).first()
        assertEquals(3, page.size)
        assertTrue(page.any { it.id == 1 })
        assertTrue(page.any { it.id == 2 })
        assertTrue(page.any { it.id == 3 })
        store.close()
    }

    @Test
    fun upsertReplacesExistingById() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1, isRead = false)))

        // Replace: same id, different is_read
        store.upsert(listOf(article(1, isRead = true)))

        val page = store.observePage(ArticleFilter.All, 0..99).first()
        assertEquals(1, page.size)
        assertEquals(true, page[0].is_read)
        store.close()
    }

    @Test
    fun upsertEmptyListIsNoOp() = runTest {
        val store = createStore()
        store.upsert(emptyList())
        val page = store.observePage(ArticleFilter.All, 0..99).first()
        assertEquals(0, page.size)
        store.close()
    }

    // -----------------------------------------------------------------------
    // DeleteByIds
    // -----------------------------------------------------------------------

    @Test
    fun deleteByIdsRemovesArticles() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1), article(2), article(3)))
        store.deleteByIds(listOf(1L, 3L))

        val page = store.observePage(ArticleFilter.All, 0..99).first()
        assertEquals(1, page.size)
        assertEquals(2, page[0].id)
        store.close()
    }

    @Test
    fun deleteByIdsWithNonExistentIdIsNoOp() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1)))
        store.deleteByIds(listOf(999L))

        val page = store.observePage(ArticleFilter.All, 0..99).first()
        assertEquals(1, page.size)
        store.close()
    }

    @Test
    fun deleteByIdsEmptyListIsNoOp() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1)))
        store.deleteByIds(emptyList())

        val page = store.observePage(ArticleFilter.All, 0..99).first()
        assertEquals(1, page.size)
        store.close()
    }

    // -----------------------------------------------------------------------
    // markRead
    // -----------------------------------------------------------------------

    @Test
    fun markReadTogglesReadState() = runTest {
        val store = createStore()
        store.upsert(listOf(
            article(1, isRead = false),
            article(2, isRead = false),
        ))
        assertEquals(2, store.observeUnreadCount(ArticleFilter.All).first())

        // Mark article 1 as read
        store.markRead(1, true)

        val page1 = store.observePage(ArticleFilter.All, 0..99).first()
        assertEquals(true, page1.first { it.id == 1 }.is_read)
        assertEquals(false, page1.first { it.id == 2 }.is_read)
        assertEquals(1, store.observeUnreadCount(ArticleFilter.All).first())

        // Toggle back to unread
        store.markRead(1, false)

        val page2 = store.observePage(ArticleFilter.All, 0..99).first()
        assertEquals(false, page2.first { it.id == 1 }.is_read)
        assertEquals(2, store.observeUnreadCount(ArticleFilter.All).first())
        store.close()
    }

    @Test
    fun markReadNonExistentIdIsNoOp() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1, isRead = false)))

        // markRead on a non-existent id should not throw
        store.markRead(999, true)

        // Original article unchanged
        val page = store.observePage(ArticleFilter.All, 0..99).first()
        assertEquals(1, page.size)
        assertEquals(false, page[0].is_read)
        store.close()
    }

    @Test
    fun markReadBatch_updatesAllIds_withSingleVersionBump() = runTest {
        // Headline regression pin for the "countdown" bug: a bulk mark of N articles
        // must bump the version exactly once (one observer recompute), not once per id.
        val store = createStore()
        store.upsert((1..10).map { article(it, isRead = false) })
        assertEquals(10, store.observeUnreadCount(ArticleFilter.All).first())

        val before = store.currentVersion
        store.markRead((1..10).toList(), true)

        assertEquals(
            before + 1, store.currentVersion,
            "bulk mark must bump the version exactly once, not once per id",
        )
        assertEquals(0, store.observeUnreadCount(ArticleFilter.All).first())
        store.close()
    }

    @Test
    fun markReadBatch_skipsMissingIds() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1, isRead = false), article(2, isRead = false)))

        // 999 doesn't exist — the batch must mark 1 and 2 and not throw.
        store.markRead(listOf(1, 999, 2), true)

        assertEquals(0, store.observeUnreadCount(ArticleFilter.All).first())
        store.close()
    }

    @Test
    fun markReadBatch_emptyList_noTransactionNoBump() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1, isRead = false)))

        val before = store.currentVersion
        store.markRead(emptyList(), true)

        assertEquals(before, store.currentVersion, "empty batch must not open a transaction")
        assertEquals(1, store.observeUnreadCount(ArticleFilter.All).first())
        store.close()
    }

    // -----------------------------------------------------------------------
    // unreadIds (bulk-read fan-out)
    // -----------------------------------------------------------------------

    @Test
    fun unreadIdsAllReturnsOnlyUnread() = runTest {
        val store = createStore()
        store.upsert(listOf(
            article(1, feedId = 1, isRead = false),
            article(2, feedId = 1, isRead = true),
            article(3, feedId = 2, isRead = false),
        ))

        assertEquals(setOf(1, 3), store.unreadIds(ArticleFilter.All).toSet(),
            "unreadIds(All) must return every unread id, excluding read ones")
        store.close()
    }

    @Test
    fun unreadIdsByFeedScopesToFeed() = runTest {
        val store = createStore()
        store.upsert(listOf(
            article(1, feedId = 7, isRead = false),
            article(2, feedId = 7, isRead = true),
            article(3, feedId = 9, isRead = false),
        ))

        assertEquals(listOf(1), store.unreadIds(ArticleFilter.ByFeed(7)),
            "unreadIds(ByFeed) must return only that feed's unread ids")
        assertEquals(listOf(3), store.unreadIds(ArticleFilter.ByFeed(9)))
        store.close()
    }

    @Test
    fun unreadIdsEmptyWhenAllRead() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1, isRead = true), article(2, isRead = true)))
        assertEquals(emptyList(), store.unreadIds(ArticleFilter.All))
        store.close()
    }

    // -----------------------------------------------------------------------
    // deleteByFeedId
    // -----------------------------------------------------------------------

    @Test
    fun deleteByFeedIdRemovesOnlyThatFeed() = runTest {
        val store = createStore()
        store.upsert(listOf(
            article(1, feedId = 10, isRead = false),
            article(2, feedId = 10, isRead = true),
            article(3, feedId = 20, isRead = false),
            article(4, feedId = 30, isRead = false),
        ))
        assertEquals(4, store.observePage(ArticleFilter.All, 0..99).first().size)

        // Delete feed 10
        store.deleteByFeedId(10)

        val remaining = store.observePage(ArticleFilter.All, 0..99).first()
        assertEquals(2, remaining.size)
        assertEquals(setOf(3, 4), remaining.map { it.id }.toSet())

        // Unread badge reflects the deletion
        assertEquals(2, store.observeUnreadCount(ArticleFilter.All).first())
        store.close()
    }

    @Test
    fun deleteByFeedIdNonExistentFeedIsNoOp() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1, feedId = 10)))

        store.deleteByFeedId(999)

        val remaining = store.observePage(ArticleFilter.All, 0..99).first()
        assertEquals(1, remaining.size)
        store.close()
    }

    // -----------------------------------------------------------------------
    // observePage — ordering: published DESC, seq DESC, nulls last
    // -----------------------------------------------------------------------

    @Test
    fun observePageOrdersPublishedDescSeqDesc() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, published = 1000, seq = 10),
                article(2, published = 2000, seq = 20),
                article(3, published = 2000, seq = 30),
                article(4, published = 3000, seq = 40),
            )
        )

        val page = store.observePage(ArticleFilter.All, 0..99).first()
        val ids = page.map { it.id }
        // Expected: published 3000 first, then 2000 (seq 30 before 20), then 1000
        assertEquals(listOf(4, 3, 2, 1), ids)
        store.close()
    }

    @Test
    fun observePageNullPublishedSortsLast() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, published = null, seq = 100),
                article(2, published = 500, seq = 50),
                article(3, published = null, seq = 200),
            )
        )

        val page = store.observePage(ArticleFilter.All, 0..99).first()
        val ids = page.map { it.id }
        // Non-null published first (only id=2), then null published by seq DESC (id=3, id=1)
        assertEquals(listOf(2, 3, 1), ids)
        store.close()
    }

    // -----------------------------------------------------------------------
    // observePage — windowing (offset/limit)
    // -----------------------------------------------------------------------

    @Test
    fun observePageRespectsWindow() = runTest {
        val store = createStore()
        // Insert 5 articles with distinct published times for clear ordering
        store.upsert(
            (1..5).map { i -> article(i, published = (i * 1000).toLong(), seq = i.toLong()) }
        )

        // Window 1..2 should get 2 articles, skipping the first
        val page = store.observePage(ArticleFilter.All, 1..2).first()
        assertEquals(2, page.size)
        // Order is published DESC: 5, 4, 3, 2, 1
        // Skip 1, take 2 => ids 4, 3
        assertEquals(listOf(4, 3), page.map { it.id })
        store.close()
    }

    @Test
    fun observePageEmptyWindowReturnsEmpty() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1)))

        // Window past available data
        val page = store.observePage(ArticleFilter.All, 10..19).first()
        assertEquals(0, page.size)
        store.close()
    }

    // -----------------------------------------------------------------------
    // observePage — filters
    // -----------------------------------------------------------------------

    @Test
    fun observePageFilterUnreadOnly() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, isRead = false, published = 3000, seq = 30),
                article(2, isRead = true, published = 2000, seq = 20),
                article(3, isRead = false, published = 1000, seq = 10),
            )
        )

        val page = store.observePage(ArticleFilter.UnreadOnly(), 0..99).first()
        assertEquals(2, page.size)
        assertEquals(listOf(1, 3), page.map { it.id })
        store.close()
    }

    @Test
    fun observePageFilterByFeed() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, feedId = 10, published = 3000, seq = 30),
                article(2, feedId = 20, published = 2000, seq = 20),
                article(3, feedId = 10, published = 1000, seq = 10),
            )
        )

        val page = store.observePage(ArticleFilter.ByFeed(10), 0..99).first()
        assertEquals(2, page.size)
        assertEquals(listOf(1, 3), page.map { it.id })
        store.close()
    }

    @Test
    fun observePageFilterWithOffset() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, feedId = 10, published = 5000, seq = 50),
                article(2, feedId = 20, published = 4000, seq = 40),
                article(3, feedId = 10, published = 3000, seq = 30),
                article(4, feedId = 20, published = 2000, seq = 20),
                article(5, feedId = 10, published = 1000, seq = 10),
            )
        )
        // ByFeed(10) matches ids 1, 3, 5 in desc published order.
        // Window 1..1 should skip id=1, return id=3
        val page = store.observePage(ArticleFilter.ByFeed(10), 1..1).first()
        assertEquals(1, page.size)
        assertEquals(3, page[0].id)
        store.close()
    }

    @Test
    fun observePageUnreadFilterWithOffset() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, isRead = false, published = 5000, seq = 50),
                article(2, isRead = true, published = 4000, seq = 40),
                article(3, isRead = false, published = 3000, seq = 30),
                article(4, isRead = false, published = 2000, seq = 20),
            )
        )
        // UnreadOnly matches ids 1, 3, 4 in desc published order.
        // Window 1..2 should skip id=1, return ids 3, 4
        val page = store.observePage(ArticleFilter.UnreadOnly(), 1..2).first()
        assertEquals(2, page.size)
        assertEquals(listOf(3, 4), page.map { it.id })
        store.close()
    }

    @Test
    fun observePageUnreadFilterKeepsReadArticleAtSortPosition() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, isRead = false, published = 3000, seq = 30),
                article(2, isRead = true, published = 2000, seq = 20),
                article(3, isRead = false, published = 1000, seq = 10),
                article(4, isRead = true, published = 500, seq = 5),
            )
        )

        // keepArticleId=2 keeps the read article between the unread ones;
        // the other read article (4) stays excluded.
        val page = store.observePage(ArticleFilter.UnreadOnly(keepArticleId = 2), 0..99).first()
        assertEquals(listOf(1, 2, 3), page.map { it.id })
        store.close()
    }

    @Test
    fun observePageUnreadFilterKeepIdAppliesWithinWindow() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, isRead = false, published = 5000, seq = 50),
                article(2, isRead = true, published = 4000, seq = 40),
                article(3, isRead = false, published = 3000, seq = 30),
                article(4, isRead = false, published = 2000, seq = 20),
            )
        )

        // Matching ids in order: 1, 2 (kept), 3, 4. Window 1..2 => ids 2, 3.
        val page = store.observePage(ArticleFilter.UnreadOnly(keepArticleId = 2), 1..2).first()
        assertEquals(listOf(2, 3), page.map { it.id })
        store.close()
    }

    // -----------------------------------------------------------------------
    // observeUnreadCount — aggregate
    // -----------------------------------------------------------------------

    @Test
    fun observeUnreadCountAll() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, isRead = false),
                article(2, isRead = true),
                article(3, isRead = false),
            )
        )

        val count = store.observeUnreadCount(ArticleFilter.All).first()
        assertEquals(2, count)
        store.close()
    }

    @Test
    fun observeUnreadCountUnreadOnly() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, isRead = false),
                article(2, isRead = true),
                article(3, isRead = false),
            )
        )

        // UnreadOnly filter: count of unread articles that pass the filter (which is all unread)
        val count = store.observeUnreadCount(ArticleFilter.UnreadOnly()).first()
        assertEquals(2, count)
        store.close()
    }

    @Test
    fun observeUnreadCountExcludesKeptReadArticle() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, isRead = false),
                article(2, isRead = true),
                article(3, isRead = false),
            )
        )

        // The kept read article is visible in the page but never counted.
        val count = store.observeUnreadCount(ArticleFilter.UnreadOnly(keepArticleId = 2)).first()
        assertEquals(2, count)
        store.close()
    }

    @Test
    fun observeUnreadCountByFeed() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, feedId = 10, isRead = false),
                article(2, feedId = 10, isRead = true),
                article(3, feedId = 20, isRead = false),
                article(4, feedId = 10, isRead = false),
            )
        )

        val count = store.observeUnreadCount(ArticleFilter.ByFeed(10)).first()
        assertEquals(2, count)
        store.close()
    }

    @Test
    fun observeUnreadCountEmptyStore() = runTest {
        val store = createStore()
        val count = store.observeUnreadCount(ArticleFilter.All).first()
        assertEquals(0, count)
        store.close()
    }

    @Test
    fun observeUnreadCountUpdatesAfterUpsert() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1, isRead = false)))

        assertEquals(1, store.observeUnreadCount(ArticleFilter.All).first())

        // Mark as read via upsert
        store.upsert(listOf(article(1, isRead = true)))
        assertEquals(0, store.observeUnreadCount(ArticleFilter.All).first())
        store.close()
    }

    // -----------------------------------------------------------------------
    // observeTotalCount — unfiltered aggregate (BUG-43)
    // -----------------------------------------------------------------------

    @Test
    fun observeTotalCountIsUnfilteredAcrossFeedsAndReadState() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, feedId = 10, isRead = false),
                article(2, feedId = 10, isRead = true),
                article(3, feedId = 20, isRead = false),
            )
        )

        val count = store.observeTotalCount().first()
        assertEquals(3, count)
        store.close()
    }

    @Test
    fun observeTotalCountEmptyStore() = runTest {
        val store = createStore()
        val count = store.observeTotalCount().first()
        assertEquals(0, count)
        store.close()
    }

    @Test
    fun observeTotalCountUpdatesAfterUpsertAndDelete() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1), article(2)))
        assertEquals(2, store.observeTotalCount().first())

        store.upsert(listOf(article(3)))
        assertEquals(3, store.observeTotalCount().first())

        store.deleteByIds(listOf(1L))
        assertEquals(2, store.observeTotalCount().first())
        store.close()
    }

    // -----------------------------------------------------------------------
    // observeArticle — by-id observation, independent of any page window (#138)
    // -----------------------------------------------------------------------

    @Test
    fun observeArticleEmitsThePresentArticle() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1, feedId = 10), article(2, feedId = 20, title = "Second")))

        val found = store.observeArticle(2).first()
        assertEquals(2, found?.id)
        assertEquals("Second", found?.title)
        assertEquals(20, found?.feed_id)
        store.close()
    }

    @Test
    fun observeArticleEmitsNullForAMissingId() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1)))

        assertEquals(null, store.observeArticle(404).first())
        store.close()
    }

    @Test
    fun observeArticleResolvesAnArticleBeyondAnyPageWindow() = runTest {
        val store = createStore()
        // Oldest article sorts last; a 2-row window cannot contain it.
        store.upsert(listOf(article(1, published = 100L), article(2, published = 200L), article(3, published = 300L)))

        assertEquals(listOf(3, 2), store.observePage(ArticleFilter.All, 0..1).first().map { it.id })
        assertEquals(1, store.observeArticle(1).first()?.id)
        store.close()
    }

    @Test
    fun observeArticleReflectsReadStateAndDeletion() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1, isRead = false)))
        assertEquals(false, store.observeArticle(1).first()?.is_read)

        store.markRead(1, true)
        assertEquals(true, store.observeArticle(1).first()?.is_read)

        store.deleteByIds(listOf(1L))
        assertEquals(null, store.observeArticle(1).first())
        store.close()
    }

    /**
     * A live collector must be re-notified when the row changes — the reader relies on
     * this to flip its read state without being re-subscribed. Runs on the real
     * dispatcher (see [withTransactionObservesCompletionWhenTxCommitsMidBlock]).
     */
    @OptIn(DelicateCoroutinesApi::class)
    @Test
    fun observeArticleReEmitsWhenTheRowChanges() = GlobalScope.promise {
        val store = createStore()
        store.upsert(listOf(article(1, isRead = false)))

        val emissions = mutableListOf<Boolean?>()
        val collector = launch { store.observeArticle(1).collect { emissions += it?.is_read } }
        withTimeoutOrNull(4000) { while (emissions.isEmpty()) delay(10) }
        assertEquals(listOf<Boolean?>(false), emissions, "initial emission is the unread article")

        store.markRead(1, true)
        withTimeoutOrNull(4000) { while (emissions.size < 2) delay(10) }
        collector.cancel()

        assertEquals(listOf<Boolean?>(false, true), emissions, "a read-state change re-emits")
        store.close()
    }

    // -----------------------------------------------------------------------
    // observeCount(filter) — filter-scoped total, ignoring the observePage window
    // -----------------------------------------------------------------------

    @Test
    fun observeCountAllCountsReadAndUnread() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, feedId = 10, isRead = false),
                article(2, feedId = 10, isRead = true),
                article(3, feedId = 20, isRead = false),
            )
        )

        val count = store.observeCount(ArticleFilter.All).first()
        assertEquals(3, count)
        store.close()
    }

    @Test
    fun observeCountByFeedCountsReadAndUnreadForThatFeedOnly() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, feedId = 10, isRead = false),
                article(2, feedId = 10, isRead = true),
                article(3, feedId = 20, isRead = false),
            )
        )

        val count = store.observeCount(ArticleFilter.ByFeed(10)).first()
        assertEquals(2, count, "must count both read and unread articles in feed 10, excluding feed 20")
        store.close()
    }

    @Test
    fun observeCountUnreadOnlyMatchesUnreadCount() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, isRead = false),
                article(2, isRead = true),
                article(3, isRead = false),
            )
        )

        val count = store.observeCount(ArticleFilter.UnreadOnly()).first()
        assertEquals(2, count, "UnreadOnly's total must equal the unread count")
        store.close()
    }

    /**
     * Regression: the article-list header's "N total" subtitle must reflect
     * every article matching the filter, not just the rows a single
     * [ArticleStore.observePage] window (e.g. 50 rows) would return.
     */
    @Test
    fun observeCountByFeedExceedsObservePageWindow() = runTest {
        val store = createStore()
        val feedId = 5
        store.upsert((1..120).map { i -> article(i, feedId = feedId) })

        val windowed = store.observePage(ArticleFilter.ByFeed(feedId), 0..49).first()
        val count = store.observeCount(ArticleFilter.ByFeed(feedId)).first()

        assertEquals(50, windowed.size, "observePage stays capped to the requested window")
        assertEquals(120, count, "observeCount must reflect all 120 articles, not the 50-row window")
        store.close()
    }

    @Test
    fun observeCountUpdatesAfterUpsertAndDeleteByFeedId() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1, feedId = 10), article(2, feedId = 10)))
        assertEquals(2, store.observeCount(ArticleFilter.ByFeed(10)).first())

        store.upsert(listOf(article(3, feedId = 10)))
        assertEquals(3, store.observeCount(ArticleFilter.ByFeed(10)).first())

        store.deleteByFeedId(10)
        assertEquals(0, store.observeCount(ArticleFilter.ByFeed(10)).first())
        store.close()
    }

    // -----------------------------------------------------------------------
    // Cursor persistence
    // -----------------------------------------------------------------------

    @Test
    fun cursorDefaultsToZero() = runTest {
        val store = createStore()
        assertEquals(0L, store.cursor())
        store.close()
    }

    @Test
    fun setCursorAndReadBack() = runTest {
        val store = createStore()
        store.setCursor(42L)
        assertEquals(42L, store.cursor())
        store.close()
    }

    @Test
    fun cursorPersistsAcrossReopen() = runTest {
        // Use a fixed db name so we can "reopen" the same DB
        val dbName = "test_cursor_persist_${Random.nextInt(0, Int.MAX_VALUE)}"
        openedDbs.add(dbName)

        val store1 = IndexedDbArticleStore.open(dbName)
        store1.setCursor(99L)
        store1.close()

        // Simulate a page reload by reopening the same database
        val store2 = IndexedDbArticleStore.open(dbName)
        assertEquals(99L, store2.cursor())
        store2.close()
    }

    // -----------------------------------------------------------------------
    // Persistence across simulated reload
    // -----------------------------------------------------------------------

    @Test
    fun articlesSurviveReopen() = runTest {
        val dbName = "test_persist_articles_${Random.nextInt(0, Int.MAX_VALUE)}"
        openedDbs.add(dbName)

        val store1 = IndexedDbArticleStore.open(dbName)
        store1.upsert(
            listOf(
                article(1, published = 2000, seq = 20),
                article(2, published = 1000, seq = 10),
            )
        )
        store1.close()

        // Reopen: articles must still be there
        val store2 = IndexedDbArticleStore.open(dbName)
        val page = store2.observePage(ArticleFilter.All, 0..99).first()
        assertEquals(2, page.size)
        assertEquals(listOf(1, 2), page.map { it.id })
        store2.close()
    }

    // -----------------------------------------------------------------------
    // clear()
    // -----------------------------------------------------------------------

    @Test
    fun clearRemovesAllArticlesAndCursor() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1), article(2)))
        store.setCursor(50L)

        store.clear()

        val page = store.observePage(ArticleFilter.All, 0..99).first()
        assertEquals(0, page.size)
        assertEquals(0L, store.cursor())
        store.close()
    }

    // -----------------------------------------------------------------------
    // Article field round-trip
    // -----------------------------------------------------------------------

    @Test
    fun allArticleFieldsRoundTrip() = runTest {
        val store = createStore()
        val original = Article(
            id = 42,
            feed_id = 7,
            guid = "unique-guid",
            title = "Test Title",
            content = "<p>Some HTML</p>",
            link = "https://example.com/article",
            author = "Jane Doe",
            published = 1719500000L,
            is_read = true,
            fetched_at = 1719400000L,
            link_status = 200,
            link_checked_at = 1719450000L,
            seq = 99L,
        )
        store.upsert(listOf(original))

        val retrieved = store.observePage(ArticleFilter.All, 0..0).first().single()
        assertEquals(original.id, retrieved.id)
        assertEquals(original.feed_id, retrieved.feed_id)
        assertEquals(original.guid, retrieved.guid)
        assertEquals(original.title, retrieved.title)
        assertEquals(original.content, retrieved.content)
        assertEquals(original.link, retrieved.link)
        assertEquals(original.author, retrieved.author)
        assertEquals(original.published, retrieved.published)
        assertEquals(original.is_read, retrieved.is_read)
        assertEquals(original.fetched_at, retrieved.fetched_at)
        assertEquals(original.link_status, retrieved.link_status)
        assertEquals(original.link_checked_at, retrieved.link_checked_at)
        assertEquals(original.seq, retrieved.seq)
        store.close()
    }

    @Test
    fun nullableFieldsRoundTrip() = runTest {
        val store = createStore()
        val original = Article(
            id = 1,
            feed_id = 1,
            guid = "g",
            title = null,
            content = null,
            link = null,
            author = null,
            published = null,
            is_read = false,
            fetched_at = null,
            link_status = null,
            link_checked_at = null,
            seq = 5L,
        )
        store.upsert(listOf(original))

        val retrieved = store.observePage(ArticleFilter.All, 0..0).first().single()
        assertEquals(null, retrieved.title)
        assertEquals(null, retrieved.content)
        assertEquals(null, retrieved.link)
        assertEquals(null, retrieved.author)
        assertEquals(null, retrieved.published)
        assertEquals(null, retrieved.fetched_at)
        assertEquals(null, retrieved.link_status)
        assertEquals(null, retrieved.link_checked_at)
        store.close()
    }

    // -----------------------------------------------------------------------
    // Regression: stuck-"Syncing…" transaction completion-handler race
    // -----------------------------------------------------------------------

    /**
     * An IndexedDB transaction auto-commits — firing `oncomplete` — as soon as it
     * goes idle and control returns to the event loop, which happens *during* any
     * `await` inside the transaction block. The original [IndexedDbArticleStore.withTransaction]
     * registered `oncomplete` only *after* the block returned, so a transaction
     * that committed mid-block fired `oncomplete` into the void and the caller
     * suspended forever. In the real app the first victim was the single-`get`
     * readonly `cursor()` read at the top of `SyncEngine.sync()`: it hung while
     * holding the sync mutex, so every refresh wedged and the sidebar sat on
     * "Syncing…" permanently.
     *
     * This runs on the real dispatcher (via [GlobalScope.promise], not `runTest`'s
     * virtual scheduler, which linearizes dispatches and hides the race) and forces
     * the failing interleaving deterministically: the block awaits a `get`, then
     * yields a real macrotask ([delay]) during which the idle readonly transaction
     * commits. On the buggy ordering `withTransaction` never observes completion and
     * this times out to `null`; with the fix it returns normally.
     */
    @OptIn(DelicateCoroutinesApi::class)
    @Test
    fun withTransactionObservesCompletionWhenTxCommitsMidBlock() = GlobalScope.promise {
        val store = createStore()
        val result = withTimeoutOrNull(4000) {
            store.withTransaction(arrayOf(IndexedDbArticleStore.STORE_META), "readonly") { tx ->
                val s = tx.objectStore(IndexedDbArticleStore.STORE_META)
                // Mirror cursor(): await a single get, leaving the tx idle.
                suspendCancellableCoroutine<dynamic> { cont ->
                    val req = s.get("syncCursor")
                    req.onsuccess = { cont.resume(req.result) }
                    req.onerror = { cont.resumeWithException(RuntimeException("get failed")) }
                }
                // Hand control back to the event loop so the idle readonly tx
                // commits before the old code would have attached its handler.
                delay(50)
                "done"
            }
        }
        assertEquals(
            "done",
            result,
            "withTransaction must observe oncomplete even when the tx commits during block (regression: stuck 'Syncing…')",
        )
        store.close()
    }

    // -----------------------------------------------------------------------
    // Abort/error detail surfacing (BUG-42)
    // -----------------------------------------------------------------------

    /**
     * `withTransaction`'s `onabort` handler used to drop `tx.error`, surfacing only a
     * bare "Transaction aborted" with no way to tell a quota overrun from a constraint
     * violation from anything else. This forces a real abort — via a `ConstraintError`
     * from `add()`-ing a duplicate primary key, which the browser aborts by default
     * unless the request's error event is canceled — and asserts the thrown message
     * carries the underlying `tx.error` detail (mirroring how `awaitRequest`/cursor
     * paths already interpolate `req.error`).
     */
    @Test
    fun withTransactionAbort_surfacesUnderlyingErrorDetail() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1)))

        val error = try {
            store.withTransaction(
                arrayOf(IndexedDbArticleStore.STORE_ARTICLES),
                "readwrite",
            ) { tx ->
                val objStore = tx.objectStore(IndexedDbArticleStore.STORE_ARTICLES)
                // add() (unlike put()) rejects a pre-existing key with a ConstraintError,
                // which — left uncanceled — aborts the transaction with tx.error set.
                val req = objStore.asDynamic().add(js("({id: 1})")).unsafeCast<IDBRequest>()
                // Attach a no-op handler so the browser doesn't log an "uncaught" error
                // event; not calling preventDefault() still lets the default abort happen.
                req.onerror = { }
            }
            null
        } catch (e: Throwable) {
            e
        }

        assertTrue(error != null, "expected withTransaction to throw when the tx aborts")
        val message = error.message ?: ""
        assertTrue(
            message.contains("Constraint", ignoreCase = true),
            "expected the aborted-transaction message to carry the underlying error detail, got: $message",
        )
        store.close()
    }

    /**
     * Non-quota aborts must NOT be reported as [IndexedDbQuotaExceededException] — only
     * a real `QuotaExceededError` should take that branch. Same `ConstraintError` setup
     * as above, asserting the exception type this time.
     */
    @Test
    fun withTransactionAbort_constraintErrorIsNotReportedAsQuotaExceeded() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1)))

        val error = try {
            store.withTransaction(
                arrayOf(IndexedDbArticleStore.STORE_ARTICLES),
                "readwrite",
            ) { tx ->
                val objStore = tx.objectStore(IndexedDbArticleStore.STORE_ARTICLES)
                val req = objStore.asDynamic().add(js("({id: 1})")).unsafeCast<IDBRequest>()
                req.onerror = { }
            }
            null
        } catch (e: Throwable) {
            e
        }

        assertTrue(error != null, "expected withTransaction to throw when the tx aborts")
        assertTrue(
            error !is IndexedDbQuotaExceededException,
            "a ConstraintError abort must not be misreported as quota exceeded",
        )
        store.close()
    }

    /**
     * Positive pin for the quota branch. The Karma abort tests above only prove a
     * `ConstraintError` does *not* take the quota branch; nothing exercises
     * `isQuotaExceededError` returning true, so a typo in the name string or a broken
     * `error?.name` cast would pass the suite. Forcing real quota exhaustion is
     * impractical, but the classification doesn't need it — [abortExceptionFor] is the
     * extracted, directly-testable mapping, driven here with a fake DOMException.
     */
    @Test
    fun abortExceptionFor_quotaErrorMapsToQuotaException() {
        val ex = abortExceptionFor(js("({name: 'QuotaExceededError'})"))
        assertTrue(
            ex is IndexedDbQuotaExceededException,
            "a QuotaExceededError abort must map to IndexedDbQuotaExceededException, got: ${ex::class.simpleName}",
        )
        assertTrue(
            (ex.message ?: "").contains("quota", ignoreCase = true),
            "the quota exception message must mention quota, got: ${ex.message}",
        )
    }

    @Test
    fun abortExceptionFor_otherErrorMapsToGenericException() {
        val ex = abortExceptionFor(js("({name: 'ConstraintError'})"))
        assertTrue(
            ex !is IndexedDbQuotaExceededException,
            "a non-quota abort must not be misreported as quota exceeded",
        )
        assertTrue(
            (ex.message ?: "").contains("Transaction aborted"),
            "the generic exception message must carry the aborted-transaction detail, got: ${ex.message}",
        )
    }

    @Test
    fun abortExceptionFor_nullErrorMapsToGenericException() {
        // An explicit tx.abort() leaves both tx.error and the last request error null.
        val ex = abortExceptionFor(null)
        assertTrue(
            ex !is IndexedDbQuotaExceededException,
            "a null error (explicit tx.abort()) must not be misreported as quota exceeded",
        )
    }

    // -----------------------------------------------------------------------
    // versionchange handling (BUG-42) — another tab's upgrade closes this connection
    // -----------------------------------------------------------------------

    /**
     * When another tab opens the database at a higher version, IndexedDB fires
     * `versionchange` on every existing connection; the store closes ours so that
     * upgrade can proceed. That leaves this connection dead, and the spec fires
     * `close` only on *abnormal* closure — so a self-initiated `close()` gives no
     * signal. The store must instead flag itself so the next operation fails with a
     * diagnosable "reload" message rather than an opaque `InvalidStateError`.
     *
     * No second tab is needed: opening a second connection at `version + 1` from the
     * same page fires `versionchange` on the first connection. That second open's
     * `onsuccess` only fires once every other connection has closed, so awaiting it
     * proves our `onversionchange` handler ran.
     */
    @Test
    fun versionChange_closesConnectionAndFlagsStore() = runTest {
        val dbName = "test_versionchange_${Random.nextInt(0, Int.MAX_VALUE)}"
        openedDbs.add(dbName)

        val store = IndexedDbArticleStore.open(dbName)
        assertTrue(!store.versionChangeClosed, "store starts with an open connection")

        // Open a second connection at a higher version. Its onsuccess blocks until the
        // first connection closes in response to versionchange, so awaiting it is our
        // synchronization point.
        val upgraded = suspendCancellableCoroutine<IDBDatabase> { cont ->
            // The store opened at DB_VERSION; request the next version up.
            val req = getIndexedDB().open(dbName, IndexedDbArticleStore.DB_VERSION + 1)
            req.onsuccess = { cont.resume(req.result.unsafeCast<IDBDatabase>()) }
            req.onerror = { cont.resumeWithException(RuntimeException("upgrade open failed: ${req.error}")) }
            req.asDynamic().onblocked = {
                cont.resumeWithException(RuntimeException("upgrade stayed blocked — versionchange handler did not close the old connection"))
            }
        }

        assertTrue(
            store.versionChangeClosed,
            "the versionchange handler must flag the store as closed once another tab upgrades",
        )

        // A subsequent operation must fail fast with a diagnosable message, not an
        // opaque InvalidStateError from db.transaction() on a closed connection.
        val error = try {
            store.observeUnreadCount(ArticleFilter.All).first()
            null
        } catch (e: Throwable) {
            e
        }
        assertTrue(error != null, "operations on a version-change-closed store must throw")
        assertTrue(
            (error.message ?: "").contains("reload", ignoreCase = true),
            "the failure must be diagnosable (mention reloading), got: ${error.message}",
        )

        upgraded.close()
    }

    // -----------------------------------------------------------------------
    // Offline mutation queue (ticket #107 / FU-2)
    // -----------------------------------------------------------------------

    @Test
    fun enqueueMutationStoresEntry() = runTest {
        val store = createStore()
        store.enqueueMutation(id = 1, isRead = true)

        val mutations = store.pendingMutations()
        assertEquals(mapOf(1 to true), mutations)
        store.close()
    }

    @Test
    fun enqueueMutationOverwritesPreviousForSameId() = runTest {
        val store = createStore()
        store.enqueueMutation(id = 5, isRead = true)
        store.enqueueMutation(id = 5, isRead = false)  // last-write-wins

        val mutations = store.pendingMutations()
        assertEquals(mapOf(5 to false), mutations)
        store.close()
    }

    @Test
    fun dequeueMutationRemovesEntry() = runTest {
        val store = createStore()
        store.enqueueMutation(id = 3, isRead = true)
        store.enqueueMutation(id = 7, isRead = false)

        store.dequeueMutation(3, isRead = true)

        val mutations = store.pendingMutations()
        assertEquals(mapOf(7 to false), mutations)
        store.close()
    }

    @Test
    fun dequeueNonExistentMutationIsNoOp() = runTest {
        val store = createStore()
        store.enqueueMutation(id = 2, isRead = true)

        store.dequeueMutation(999, isRead = true)  // not in queue

        val mutations = store.pendingMutations()
        assertEquals(mapOf(2 to true), mutations)
        store.close()
    }

    @Test
    fun dequeueMutationValueMismatchKeepsNewerEntry() = runTest {
        // A slow markAsRead(3) PUT acks after a newer offline markAsUnread(3)
        // overwrote the entry with false. Dequeuing with the *flushed* value
        // (true) must not drop the newer (3 -> false) mutation.
        val store = createStore()
        store.enqueueMutation(id = 3, isRead = false)

        store.dequeueMutation(3, isRead = true)

        assertEquals(
            mapOf(3 to false), store.pendingMutations(),
            "stale ack must not clobber the newer un-acked mutation",
        )
        store.close()
    }

    @Test
    fun enqueueMutations_storesAllEntries_lastWriteWins() = runTest {
        val store = createStore()
        store.enqueueMutations(listOf(1, 2, 3), isRead = true)
        // Re-enqueue one id with the opposite value via a second batch — LWW.
        store.enqueueMutations(listOf(2), isRead = false)

        assertEquals(
            mapOf(1 to true, 2 to false, 3 to true), store.pendingMutations(),
        )
        store.close()
    }

    @Test
    fun dequeueMutations_valueGuard_removesOnlyMatchingEntries() = runTest {
        // The per-id value guard must survive batching: dequeuing [1,2,3] with the
        // flushed value `true` removes 1 and 3, but keeps 2 (queued as false).
        val store = createStore()
        store.enqueueMutations(listOf(1, 3), isRead = true)
        store.enqueueMutations(listOf(2), isRead = false)

        store.dequeueMutations(listOf(1, 2, 3), isRead = true)

        assertEquals(
            mapOf(2 to false), store.pendingMutations(),
            "stale acks must not clobber a newer un-acked mutation, even in a batch",
        )
        store.close()
    }

    @Test
    fun pendingMutationsEmptyWhenNoneQueued() = runTest {
        val store = createStore()
        assertTrue(store.pendingMutations().isEmpty())
        store.close()
    }

    @Test
    fun pendingMutationsReturnsAllEntries() = runTest {
        val store = createStore()
        store.enqueueMutation(id = 10, isRead = true)
        store.enqueueMutation(id = 20, isRead = false)
        store.enqueueMutation(id = 30, isRead = true)

        val mutations = store.pendingMutations()
        assertEquals(3, mutations.size)
        assertEquals(true, mutations[10])
        assertEquals(false, mutations[20])
        assertEquals(true, mutations[30])
        store.close()
    }

    /**
     * Process-death simulation: enqueue a mutation, close the store, reopen from
     * the same IndexedDB, and verify the mutation is still present.
     */
    @Test
    fun mutationQueueSurvivesProcessDeath() = runTest {
        val dbName = "test_mutation_persist_${Random.nextInt(0, Int.MAX_VALUE)}"
        openedDbs.add(dbName)

        val store1 = IndexedDbArticleStore.open(dbName)
        store1.enqueueMutation(id = 42, isRead = true)
        store1.close()

        // Simulate page reload: reopen the same IndexedDB.
        val store2 = IndexedDbArticleStore.open(dbName)
        val mutations = store2.pendingMutations()
        assertEquals(mapOf(42 to true), mutations,
            "pending mutation must survive process death (store reopen)")
        store2.close()
    }

    /**
     * clear() must NOT erase pending mutations — they are user-generated data
     * that must survive a full_resync so SyncEngine can flush them afterward.
     */
    @Test
    fun clearDoesNotErasePendingMutations() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1)))
        store.setCursor(10L)
        store.enqueueMutation(id = 1, isRead = true)

        store.clear()  // triggered by full_resync

        // Articles and cursor are cleared.
        assertEquals(0, store.observePage(ArticleFilter.All, 0..99).first().size)
        assertEquals(0L, store.cursor())
        // Pending mutations survive.
        assertEquals(mapOf(1 to true), store.pendingMutations(),
            "pending mutations must NOT be cleared by clear() — they survive full_resync")
        store.close()
    }

    // -----------------------------------------------------------------------
    // v1 -> v2 upgrade path (ticket #107 / FU-2)
    // -----------------------------------------------------------------------

    /**
     * Build a v1 database by hand — only the `articles`/`meta` stores, exactly
     * the layout every existing web user's browser holds today — and seed it
     * with real data, mirroring [IndexedDbArticleStoreTest.article] shape.
     */
    private suspend fun createV1Database(name: String) {
        suspendCancellableCoroutine<Unit> { cont ->
            val request = getIndexedDB().open(name, 1)
            request.onupgradeneeded = {
                val db = request.result.unsafeCast<IDBDatabase>()
                val store = db.createObjectStore(
                    IndexedDbArticleStore.STORE_ARTICLES,
                    js("({keyPath: 'id'})"),
                )
                store.createIndex("by_published_seq", arrayOf("published", "seq"))
                store.createIndex("by_feed_id", "feed_id")
                db.createObjectStore(IndexedDbArticleStore.STORE_META, js("({keyPath: 'key'})"))
            }
            request.onsuccess = {
                val db = request.result.unsafeCast<IDBDatabase>()
                val tx = db.transaction(
                    arrayOf(IndexedDbArticleStore.STORE_ARTICLES, IndexedDbArticleStore.STORE_META),
                    "readwrite",
                )
                val articleRecord = js("{}")
                articleRecord.id = 1
                articleRecord.feed_id = 1
                articleRecord.guid = "guid-1"
                articleRecord.title = "Pre-existing article"
                articleRecord.content = "Content"
                articleRecord.link = "https://example.com/1"
                articleRecord.author = "Author"
                articleRecord.published = 1000.0
                articleRecord.is_read = false
                articleRecord.fetched_at = 500.0
                articleRecord.seq = 1.0
                tx.objectStore(IndexedDbArticleStore.STORE_ARTICLES).put(articleRecord)

                val cursorRecord = js("{}")
                cursorRecord.key = "syncCursor"
                cursorRecord.value = 77.0
                tx.objectStore(IndexedDbArticleStore.STORE_META).put(cursorRecord)

                tx.oncomplete = {
                    db.close()
                    cont.resume(Unit)
                }
                tx.onerror = { cont.resumeWithException(RuntimeException("seed tx error")) }
            }
            request.onerror = { cont.resumeWithException(RuntimeException("v1 open failed")) }
        }
    }

    @Test
    fun upgradeFromV1CreatesPendingMutationsAndKeepsExistingData() = runTest {
        val dbName = "test_v1_upgrade_${Random.nextInt(0, Int.MAX_VALUE)}"
        openedDbs.add(dbName)

        createV1Database(dbName)

        // Every existing web user hits this path on first load after the ship:
        // IndexedDbArticleStore.open bumps the version to DB_VERSION, which must run the
        // incremental onupgradeneeded branch (oldVersion = 1) rather than the
        // fresh-install one, leaving pre-existing data untouched.
        val store = IndexedDbArticleStore.open(dbName)

        assertTrue(
            store.pendingMutations().isEmpty(),
            "pending_mutations store must exist and be queryable after the v1->v2 upgrade",
        )
        // The queue is actually usable post-upgrade, not just present.
        store.enqueueMutation(id = 5, isRead = true)
        assertEquals(mapOf(5 to true), store.pendingMutations())

        val page = store.observePage(ArticleFilter.All, 0..99).first()
        assertEquals(1, page.size, "pre-existing v1 article must survive the upgrade")
        assertEquals(1, page[0].id)
        assertEquals("Pre-existing article", page[0].title)
        assertEquals(77L, store.cursor(), "pre-existing v1 cursor must survive the upgrade")

        store.close()
    }

    // -----------------------------------------------------------------------
    // v2 -> v3 upgrade path (BUG-63 part 1: adds the `feeds` object store)
    // -----------------------------------------------------------------------

    /**
     * Build a v2 database by hand — `articles`/`meta`/`pending_mutations`, exactly the
     * layout every existing web user's browser holds today, before this fix's `feeds`
     * store existed — and seed it with real data.
     */
    private suspend fun createV2Database(name: String) {
        suspendCancellableCoroutine<Unit> { cont ->
            val request = getIndexedDB().open(name, 2)
            request.onupgradeneeded = {
                val db = request.result.unsafeCast<IDBDatabase>()
                val store = db.createObjectStore(
                    IndexedDbArticleStore.STORE_ARTICLES,
                    js("({keyPath: 'id'})"),
                )
                store.createIndex("by_published_seq", arrayOf("published", "seq"))
                store.createIndex("by_feed_id", "feed_id")
                db.createObjectStore(IndexedDbArticleStore.STORE_META, js("({keyPath: 'key'})"))
                db.createObjectStore(
                    IndexedDbArticleStore.STORE_PENDING_MUTATIONS,
                    js("({keyPath: 'id'})"),
                )
            }
            request.onsuccess = {
                val db = request.result.unsafeCast<IDBDatabase>()
                val tx = db.transaction(
                    arrayOf(IndexedDbArticleStore.STORE_ARTICLES, IndexedDbArticleStore.STORE_META),
                    "readwrite",
                )
                val articleRecord = js("{}")
                articleRecord.id = 9
                articleRecord.feed_id = 3
                articleRecord.guid = "guid-9"
                articleRecord.title = "Pre-existing v2 article"
                articleRecord.content = "Content"
                articleRecord.link = "https://example.com/9"
                articleRecord.author = "Author"
                articleRecord.published = 2000.0
                articleRecord.is_read = false
                articleRecord.fetched_at = 900.0
                articleRecord.seq = 9.0
                tx.objectStore(IndexedDbArticleStore.STORE_ARTICLES).put(articleRecord)

                val cursorRecord = js("{}")
                cursorRecord.key = "syncCursor"
                cursorRecord.value = 88.0
                tx.objectStore(IndexedDbArticleStore.STORE_META).put(cursorRecord)

                tx.oncomplete = {
                    db.close()
                    cont.resume(Unit)
                }
                tx.onerror = { cont.resumeWithException(RuntimeException("seed tx error")) }
            }
            request.onerror = { cont.resumeWithException(RuntimeException("v2 open failed")) }
        }
    }

    @Test
    fun upgradeFromV2CreatesFeedsStoreAndKeepsExistingArticles() = runTest {
        val dbName = "test_v2_upgrade_${Random.nextInt(0, Int.MAX_VALUE)}"
        openedDbs.add(dbName)

        createV2Database(dbName)

        // This is the real-world path for BUG-63 part 1: every current web user is
        // already on v2 (pending_mutations shipped, feeds did not). Opening after this
        // fix bumps the version to 3, which must run the incremental onupgradeneeded
        // branch (oldVersion = 2) and add only the `feeds` store, leaving the v2 data
        // (articles, cursor, and — implicitly, since it's a separate store entirely —
        // pending mutations) untouched.
        val store = IndexedDbArticleStore.open(dbName)

        val page = store.observePage(ArticleFilter.All, 0..99).first()
        assertEquals(1, page.size, "pre-existing v2 article must survive the v2->v3 upgrade")
        assertEquals(9, page[0].id)
        assertEquals("Pre-existing v2 article", page[0].title)
        assertEquals(88L, store.cursor(), "pre-existing v2 cursor must survive the v2->v3 upgrade")

        // The new feeds store is present and usable post-upgrade via IndexedDbFeedStore,
        // opened against the same already-upgraded database.
        val feedStore = IndexedDbFeedStore.open(dbName)
        assertEquals(emptyMap(), feedStore.observeAll().first(),
            "feeds store must exist (empty) after the v2->v3 upgrade")

        store.close()
        feedStore.close()
    }

    // -----------------------------------------------------------------------
    // Indexed queries (mark-read latency)
    // -----------------------------------------------------------------------

    /**
     * Write a record that [jsToArticle] cannot deserialize (no `guid`), so any
     * query that loads it fails. Pins that a query doesn't walk rows outside its
     * result — the cost that made "mark read" lag by seconds.
     */
    private suspend fun putPoisonedRecord(
        store: IndexedDbArticleStore,
        id: Int,
        feedId: Int,
        published: Double,
        isRead: Boolean,
    ) {
        store.withTransaction(arrayOf(IndexedDbArticleStore.STORE_ARTICLES), "readwrite", bumpVersion = true) { tx ->
            val record = js("{}")
            record.id = id
            record.feed_id = feedId
            record.published = published
            record.is_read = isRead
            record.seq = id.toDouble()
            setIndexKeys(record)
            tx.objectStore(IndexedDbArticleStore.STORE_ARTICLES).put(record)
        }
    }

    @Test
    fun unreadQueriesNeverLoadReadArticles() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1, published = 1000), article(2, published = 3000)))
        putPoisonedRecord(store, id = 99, feedId = 1, published = 2000.0, isRead = true)

        val page = store.observePage(ArticleFilter.UnreadOnly(), 0..49).first()

        assertEquals(listOf(2, 1), page.map { it.id })
        assertEquals(2, store.observeUnreadCount(ArticleFilter.All).first())
        assertEquals(2, store.observeUnreadCount(ArticleFilter.ByFeed(1)).first())
        assertEquals(setOf(1, 2), store.unreadIds(ArticleFilter.All).toSet())
        assertEquals(setOf(1, 2), store.unreadIds(ArticleFilter.ByFeed(1)).toSet())
        store.close()
    }

    @Test
    fun pageQueriesStopAtTheEndOfTheirScopeAndWindow() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1, published = 3000), article(2, published = 2000)))
        putPoisonedRecord(store, id = 99, feedId = 2, published = 1000.0, isRead = false)

        assertEquals(listOf(1, 2), store.observePage(ArticleFilter.All, 0..1).first().map { it.id })
        assertEquals(listOf(1, 2), store.observePage(ArticleFilter.ByFeed(1), 0..49).first().map { it.id })
        store.close()
    }

    @Test
    fun markReadMovesArticleOutOfUnreadIndexesAndBack() = runTest {
        val store = createStore()
        store.upsert(listOf(article(1, published = 2000), article(2, published = 1000)))

        store.markRead(1, isRead = true)
        assertEquals(listOf(2), store.observePage(ArticleFilter.UnreadOnly(), 0..49).first().map { it.id })
        assertEquals(1, store.observeUnreadCount(ArticleFilter.ByFeed(1)).first())

        store.markRead(1, isRead = false)
        assertEquals(listOf(1, 2), store.observePage(ArticleFilter.UnreadOnly(), 0..49).first().map { it.id })
        assertEquals(2, store.observeUnreadCount(ArticleFilter.ByFeed(1)).first())
        store.close()
    }

    @Test
    fun unreadPageSlotsKeptReadArticleAmongNullPublished() = runTest {
        val store = createStore()
        store.upsert(
            listOf(
                article(1, published = null, seq = 10),
                article(2, published = null, seq = 20, isRead = true),
                article(3, published = null, seq = 30),
                article(4, published = 500, seq = 5),
            )
        )

        val filter = ArticleFilter.UnreadOnly(keepArticleId = 2)
        assertEquals(listOf(4, 3, 2, 1), store.observePage(filter, 0..49).first().map { it.id })
        assertEquals(listOf(3, 2), store.observePage(filter, 1..2).first().map { it.id })
        store.close()
    }

    // -----------------------------------------------------------------------
    // v4 -> v5 upgrade path (derived-key indexes)
    // -----------------------------------------------------------------------

    /** A v4 database: articles carry no derived keys and use the old index. */
    private suspend fun createV4Database(name: String, withMalformedRecord: Boolean = false) {
        suspendCancellableCoroutine<Unit> { cont ->
            val request = getIndexedDB().open(name, 4)
            request.onupgradeneeded = {
                val db = request.result.unsafeCast<IDBDatabase>()
                val store = db.createObjectStore(IndexedDbArticleStore.STORE_ARTICLES, js("({keyPath: 'id'})"))
                store.createIndex("by_published_seq", arrayOf("published", "seq"))
                store.createIndex("by_feed_id", "feed_id")
                db.createObjectStore(IndexedDbArticleStore.STORE_META, js("({keyPath: 'key'})"))
                db.createObjectStore(IndexedDbArticleStore.STORE_PENDING_MUTATIONS, js("({keyPath: 'id'})"))
                db.createObjectStore(IndexedDbFeedStore.STORE_FEEDS, js("({keyPath: 'id'})"))
                db.createObjectStore(IndexedDbCategoryStore.STORE_CATEGORIES, js("({keyPath: 'id'})"))
            }
            request.onsuccess = {
                val db = request.result.unsafeCast<IDBDatabase>()
                val tx = db.transaction(arrayOf(IndexedDbArticleStore.STORE_ARTICLES), "readwrite")
                fun put(id: Int, feedId: Int, published: Double?, isRead: Boolean?) {
                    val record = js("{}")
                    record.id = id
                    record.feed_id = feedId
                    record.guid = "guid-$id"
                    record.published = published
                    if (isRead != null) record.is_read = isRead
                    record.seq = id.toDouble()
                    tx.objectStore(IndexedDbArticleStore.STORE_ARTICLES).put(record)
                }
                put(1, feedId = 1, published = 1000.0, isRead = false)
                put(2, feedId = 2, published = 2000.0, isRead = true)
                put(3, feedId = 1, published = null, isRead = false)
                if (withMalformedRecord) put(4, feedId = 2, published = 1500.0, isRead = null)
                tx.oncomplete = {
                    db.close()
                    cont.resume(Unit)
                }
                tx.onerror = { cont.resumeWithException(RuntimeException("seed tx error")) }
            }
            request.onerror = { cont.resumeWithException(RuntimeException("v4 open failed")) }
        }
    }

    @Test
    fun upgradeFromV4BackfillsIndexKeysOnExistingArticles() = runTest {
        val dbName = "test_v4_upgrade_${Random.nextInt(0, Int.MAX_VALUE)}"
        openedDbs.add(dbName)
        createV4Database(dbName)

        val store = IndexedDbArticleStore.open(dbName)

        assertEquals(listOf(2, 1, 3), store.observePage(ArticleFilter.All, 0..49).first().map { it.id })
        assertEquals(listOf(1, 3), store.observePage(ArticleFilter.ByFeed(1), 0..49).first().map { it.id })
        assertEquals(listOf(1, 3), store.observePage(ArticleFilter.UnreadOnly(), 0..49).first().map { it.id })
        assertEquals(2, store.observeUnreadCount(ArticleFilter.All).first())
        assertEquals(0, store.observeUnreadCount(ArticleFilter.ByFeed(2)).first())
        store.close()
    }

    @Test
    fun upgradeFromV4SurvivesAnArticleWithoutReadState() = runTest {
        // A throw in the backfill would abort the upgrade, and every later open would
        // retry it and fail the same way.
        val dbName = "test_v4_upgrade_malformed_${Random.nextInt(0, Int.MAX_VALUE)}"
        openedDbs.add(dbName)
        createV4Database(dbName, withMalformedRecord = true)

        val store = IndexedDbArticleStore.open(dbName)

        assertEquals(listOf(2, 4, 1, 3), store.observePage(ArticleFilter.All, 0..49).first().map { it.id })
        val repaired = store.observePage(ArticleFilter.ByFeed(2), 0..49).first().single { it.id == 4 }
        assertEquals(false, repaired.is_read, "a record without is_read is treated as unread")
        assertEquals(3, store.observeUnreadCount(ArticleFilter.All).first())
        store.close()
    }
}
