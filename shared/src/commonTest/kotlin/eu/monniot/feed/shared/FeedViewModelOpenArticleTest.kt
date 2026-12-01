package eu.monniot.feed.shared

import com.russhwolf.settings.Settings
import eu.monniot.feed.shared.api.AuthApi
import eu.monniot.feed.shared.api.ServerUrlStore
import eu.monniot.feed.shared.api.SessionManager
import eu.monniot.feed.shared.data.UserPrefs
import eu.monniot.feed.shared.test.FakeFeedRepository
import eu.monniot.feed.shared.test.InMemorySettings
import eu.monniot.feed.shared.test.makeArticle
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * #138: the open article is VM state. `openArticle` / `closeArticle` drive
 * `selectedArticleId`, and `selectedArticle` resolves the article **by id**
 * (via `FeedRepository.observeArticle`) so it keeps resolving when the selection
 * outlives the current page window or filter (tab switch, fold).
 */
class FeedViewModelOpenArticleTest {

    /** Marks articles read for real in [itemsFlow] and records the calls. */
    private class RecordingRepo(items: MutableStateFlow<List<ArticleItem>>) :
        FakeFeedRepository(itemsFlow = items) {
        val markedRead = mutableListOf<Int>()

        override suspend fun markAsRead(articleId: Int) {
            markedRead += articleId
            itemsFlow.update { all ->
                all.map { if (it.id == articleId.toString()) it.copy(isRead = true) else it }
            }
        }
    }

    private fun makeVm(repo: FakeFeedRepository, scope: CoroutineScope): FeedViewModel {
        val settings: Settings = InMemorySettings()
        return FeedViewModel(
            repository = repo,
            authApi = AuthApi(HttpClient(MockEngine { respond("", HttpStatusCode.OK) })),
            sessionManager = SessionManager(InMemorySettings()),
            clearCookies = {},
            serverUrlStore = ServerUrlStore(settings),
            userPrefs = UserPrefs(settings),
            coroutineScope = scope,
        )
    }

    /**
     * `selectedArticle` is `WhileSubscribed`, so reading `.value` needs a live
     * collector (a bare `.first()` would return the stale initial `null`).
     */
    private fun TestScope.keepSubscribed(vm: FeedViewModel) {
        backgroundScope.launch { vm.selectedArticle.collect { } }
        backgroundScope.launch { vm.articleItems.collect { } }
    }

    @Test
    fun openArticleSelectsAndMarksRead() = runTest {
        val items = MutableStateFlow(listOf(makeArticle(id = "1"), makeArticle(id = "2")))
        val repo = RecordingRepo(items)
        val vm = makeVm(repo, CoroutineScope(coroutineContext + Job()))
        keepSubscribed(vm)

        vm.selectFeed(null)
        vm.openArticle("2")
        testScheduler.advanceUntilIdle()

        assertEquals("2", vm.selectedArticleId.value)
        assertEquals(listOf(2), repo.markedRead, "opening must mark the article read")
        val selected = assertNotNull(vm.selectedArticle.value)
        assertEquals("2", selected.id)
        assertTrue(selected.isRead, "the reader sees the article's updated read state")
        vm.close()
    }

    @Test
    fun closeArticleClearsSelectionAndArticleDropsOutOfUnread() = runTest {
        val items = MutableStateFlow(listOf(makeArticle(id = "1"), makeArticle(id = "2")))
        val repo = RecordingRepo(items)
        val vm = makeVm(repo, CoroutineScope(coroutineContext + Job()))
        keepSubscribed(vm)

        vm.selectFeed(null) // Unread view
        vm.openArticle("2")
        testScheduler.advanceUntilIdle()
        assertEquals(
            listOf("1", "2"),
            vm.articleItems.filterNotNull().first().map { it.id },
            "the just-opened article stays listed while it is selected (keepArticleId)",
        )

        vm.closeArticle()
        testScheduler.advanceUntilIdle()

        assertNull(vm.selectedArticleId.value)
        assertNull(vm.selectedArticle.value, "no selection means no reader")
        assertEquals(
            listOf("1"),
            vm.articleItems.filterNotNull().first().map { it.id },
            "once closed, the read article drops out of the Unread view",
        )
        vm.close()
    }

    @Test
    fun selectedArticleResolvesArticleOutsideTheCurrentPageWindow() = runTest {
        // One more than a full page: the oldest article is past the first window.
        val all = (1..FeedViewModel.DEFAULT_PAGE_SIZE + 1).map { makeArticle(id = it.toString()) }
        val pastWindow = all.last().id
        val repo = RecordingRepo(MutableStateFlow(all))
        val vm = makeVm(repo, CoroutineScope(coroutineContext + Job()))
        keepSubscribed(vm)

        vm.selectFeed(null, showAll = true)
        vm.openArticle(pastWindow)
        testScheduler.advanceUntilIdle()

        assertFalse(
            vm.articleItems.filterNotNull().first().any { it.id == pastWindow },
            "precondition: the article is not in the current page window",
        )
        assertEquals(pastWindow, vm.selectedArticle.value?.id, "yet the reader still resolves it")
        vm.close()
    }

    @Test
    fun selectedArticleResolvesArticleOutsideTheCurrentFilter() = runTest {
        val inFeed1 = makeArticle(id = "1").copy(feedId = 1)
        val inFeed2 = makeArticle(id = "2").copy(feedId = 2)
        val repo = RecordingRepo(MutableStateFlow(listOf(inFeed1, inFeed2)))
        val vm = makeVm(repo, CoroutineScope(coroutineContext + Job()))
        keepSubscribed(vm)

        vm.openArticle("1")
        vm.selectFeed(2) // the list moves on to another feed; the selection survives
        testScheduler.advanceUntilIdle()

        assertEquals(listOf("2"), vm.articleItems.filterNotNull().first().map { it.id })
        assertEquals("1", vm.selectedArticle.value?.id, "the open article outlives the filter change")
        vm.close()
    }

    @Test
    fun selectedArticleIsNullForUnknownOrNonNumericIds() = runTest {
        val repo = RecordingRepo(MutableStateFlow(listOf(makeArticle(id = "1"))))
        val vm = makeVm(repo, CoroutineScope(coroutineContext + Job()))
        keepSubscribed(vm)
        testScheduler.advanceUntilIdle()
        assertNull(vm.selectedArticle.value, "nothing selected yet")

        vm.selectArticle("404")
        testScheduler.advanceUntilIdle()
        assertNull(vm.selectedArticle.value, "an id that is not in the mirror resolves to null")

        vm.selectArticle("not-a-number")
        testScheduler.advanceUntilIdle()
        assertNull(vm.selectedArticle.value, "a non-numeric id resolves to null")

        vm.selectArticle("1")
        testScheduler.advanceUntilIdle()
        assertEquals("1", vm.selectedArticle.value?.id)
        vm.close()
    }

    @Test
    fun selectedArticleFollowsReadStateChanges() = runTest {
        val items = MutableStateFlow(listOf(makeArticle(id = "1")))
        val repo = RecordingRepo(items)
        val vm = makeVm(repo, CoroutineScope(coroutineContext + Job()))
        keepSubscribed(vm)

        vm.selectArticle("1")
        testScheduler.advanceUntilIdle()
        assertFalse(vm.selectedArticle.value!!.isRead)

        vm.markAsRead("1")
        testScheduler.advanceUntilIdle()
        assertTrue(vm.selectedArticle.value!!.isRead, "mark-read re-emits the open article")
        vm.close()
    }

    @Test
    fun logoutClearsTheSelection() = runTest {
        val repo = RecordingRepo(MutableStateFlow(listOf(makeArticle(id = "1"))))
        val vm = makeVm(repo, CoroutineScope(coroutineContext + Job()))
        keepSubscribed(vm)

        vm.openArticle("1")
        testScheduler.advanceUntilIdle()
        assertEquals("1", vm.selectedArticleId.value, "precondition: an article is open")

        vm.logout()
        testScheduler.advanceUntilIdle()

        assertNull(vm.selectedArticleId.value, "the next session must not inherit the open article")
        assertNull(vm.selectedArticle.value)
        vm.close()
    }
}
