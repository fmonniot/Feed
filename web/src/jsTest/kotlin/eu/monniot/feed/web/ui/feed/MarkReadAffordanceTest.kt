package eu.monniot.feed.web.ui.feed

import eu.monniot.feed.shared.ArticleItem
import eu.monniot.feed.shared.data.Density
import eu.monniot.feed.web.ui.dom.render
import kotlinx.browser.document
import kotlinx.html.dom.append
import org.w3c.dom.HTMLElement
import org.w3c.dom.events.Event
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * DOM-level tests for the FEED-8 row-level mark-read affordance and
 * the READ-7 reader mark-unread button.
 */
class MarkReadAffordanceTest {

    private fun unreadArticle() = ArticleItem(
        id = "test-42",
        title = "Test Article",
        description = "<p>Content.</p>",
        pubDate = "1h ago",
        source = "Feed",
        url = "https://example.com/1",
        feedTitle = "Test Feed",
        feedId = 1,
        feedHue = 0,
        isRead = false,
        minutesToRead = 3,
        excerpt = "Test excerpt",
    )

    // -------------------------------------------------------------------------
    // Row-level ✓ button (FEED-8)
    // -------------------------------------------------------------------------

    @Test
    fun markReadButtonPresentForUnreadArticle() {
        val host = document.createElement("div") as HTMLElement
        host.append {
            articleRow(item = unreadArticle(), isSelected = false, density = Density.Regular)
        }
        val btn = host.querySelector("[data-mark-read]")
        assertNotNull(btn, "[data-mark-read] button must be present for an unread article")
    }

    @Test
    fun markReadButtonAbsentForReadArticle() {
        val host = document.createElement("div") as HTMLElement
        host.append {
            articleRow(
                item = unreadArticle().copy(isRead = true),
                isSelected = false,
                density = Density.Regular,
            )
        }
        val btn = host.querySelector("[data-mark-read]")
        assertNull(btn, "[data-mark-read] button must NOT be present for a read article")
    }

    @Test
    fun markReadButtonCarriesArticleId() {
        val host = document.createElement("div") as HTMLElement
        host.append {
            articleRow(item = unreadArticle(), isSelected = false, density = Density.Regular)
        }
        val btn = host.querySelector("[data-mark-read]") as? HTMLElement
        assertNotNull(btn)
        val articleId = btn.getAttribute("data-article-id")
        assertNotNull(articleId, "button must carry data-article-id")
        kotlin.test.assertEquals("test-42", articleId)
    }

    @Test
    fun unreadDotStillPresentAlongsideMarkReadButton() {
        val host = document.createElement("div") as HTMLElement
        host.append {
            articleRow(item = unreadArticle(), isSelected = false, density = Density.Regular)
        }
        // The unread dot is a 6×6 div with background: var(--feed-accent)
        val dots = host.querySelectorAll("div")
        var foundDot = false
        for (i in 0 until dots.length) {
            val div = dots.item(i) as? HTMLElement ?: continue
            val style = div.getAttribute("style") ?: ""
            if (style.contains("--feed-accent") && style.contains("border-radius: 50%")) {
                foundDot = true
                break
            }
        }
        kotlin.test.assertTrue(foundDot, "unread dot must still be present alongside the mark-read button")
    }

    @Test
    fun markReadButtonFillsImmediatelyWhenPending() {
        val host = document.createElement("div") as HTMLElement
        host.append {
            articleRow(item = unreadArticle(), isSelected = false, density = Density.Regular)
        }
        val btn = host.querySelector("[data-mark-read]") as HTMLElement

        showMarkReadPending(btn)

        kotlin.test.assertTrue(btn.hasAttribute("data-pending"))
        kotlin.test.assertEquals("var(--feed-accent)", btn.style.background)
    }

    @Test
    fun pendingMarkReadButtonRendersFilled() {
        // A re-render while the write is still queued must keep the click's fill:
        // the store still says unread, so the fill comes from the pending flag.
        val host = document.createElement("div") as HTMLElement
        host.append {
            articleRow(
                item = unreadArticle(),
                isSelected = false,
                density = Density.Regular,
                markReadPending = true,
            )
        }
        val btn = host.querySelector("[data-mark-read]") as HTMLElement
        kotlin.test.assertTrue(btn.hasAttribute("data-pending"))
        kotlin.test.assertEquals("var(--feed-accent)", btn.style.background)
        kotlin.test.assertEquals("white", btn.style.color)
    }

    @Test
    fun markReadButtonNotFilledWhenNotPending() {
        val host = document.createElement("div") as HTMLElement
        host.append {
            articleRow(item = unreadArticle(), isSelected = false, density = Density.Regular)
        }
        val btn = host.querySelector("[data-mark-read]") as HTMLElement
        kotlin.test.assertFalse(btn.hasAttribute("data-pending"))
        kotlin.test.assertEquals("var(--feed-ink3)", btn.style.color)
    }

    @Test
    fun hoveringPendingMarkReadButtonKeepsItsFill() {
        val host = document.createElement("div") as HTMLElement
        host.append {
            articleRow(item = unreadArticle(), isSelected = false, density = Density.Regular)
        }
        val btn = host.querySelector("[data-mark-read]") as HTMLElement
        wireMarkReadHover(btn)

        showMarkReadPending(btn)
        btn.dispatchEvent(Event("mouseenter"))
        kotlin.test.assertEquals("var(--feed-accent)", btn.style.background, "mouseenter must keep the fill")
        btn.dispatchEvent(Event("mouseleave"))
        kotlin.test.assertEquals("var(--feed-accent)", btn.style.background, "mouseleave must keep the fill")
    }

    @Test
    fun hoveringIdleMarkReadButtonHighlightsIt() {
        val host = document.createElement("div") as HTMLElement
        host.append {
            articleRow(item = unreadArticle(), isSelected = false, density = Density.Regular)
        }
        val btn = host.querySelector("[data-mark-read]") as HTMLElement
        wireMarkReadHover(btn)

        btn.dispatchEvent(Event("mouseenter"))
        kotlin.test.assertEquals("var(--feed-panel)", btn.style.background)
        btn.dispatchEvent(Event("mouseleave"))
        // Browsers disagree on how a shorthand set to `transparent` reads back:
        // older Chrome returns "transparent", Chrome 159 returns "none".
        val reset = btn.style.background
        kotlin.test.assertTrue(
            reset == "transparent" || reset == "none",
            "Expected background to reset to transparent, was <$reset>",
        )
    }

    @Test
    fun startMarkReadMarksTheButtonPendingUntilTheWriteSettles() {
        markReadPendingIds.clear()
        val host = document.createElement("div") as HTMLElement
        host.append {
            articleRow(item = unreadArticle(), isSelected = false, density = Density.Regular)
        }
        val btn = host.querySelector("[data-mark-read]") as HTMLElement
        var rerenders = 0

        startMarkRead(btn, "test-42", markAsRead = { /* still in flight */ }, rerender = { rerenders++ })

        kotlin.test.assertTrue(btn.hasAttribute("data-pending"))
        kotlin.test.assertEquals(setOf("test-42"), markReadPendingIds.toSet())
        kotlin.test.assertEquals(0, rerenders)
        markReadPendingIds.clear()
    }

    @Test
    fun startMarkReadDropsPendingAndRerendersWhenTheWriteFails() {
        markReadPendingIds.clear()
        val host = document.createElement("div") as HTMLElement
        host.append {
            articleRow(item = unreadArticle(), isSelected = false, density = Density.Regular)
        }
        val btn = host.querySelector("[data-mark-read]") as HTMLElement
        var rerenders = 0

        startMarkRead(btn, "test-42", markAsRead = { onFailure -> onFailure() }, rerender = { rerenders++ })

        kotlin.test.assertTrue(markReadPendingIds.isEmpty(), "a failed write must not leave the ✓ pending")
        kotlin.test.assertEquals(1, rerenders, "a failed write must redraw the row with an empty ✓")
    }

    @Test
    fun pruneMarkReadPendingKeepsOnlyDisplayedUnreadArticles() {
        markReadPendingIds.clear()
        markReadPendingIds.addAll(listOf("still-unread", "now-read", "gone"))

        pruneMarkReadPending(
            listOf(
                unreadArticle().copy(id = "still-unread"),
                unreadArticle().copy(id = "now-read", isRead = true),
            ),
        )

        kotlin.test.assertEquals(setOf("still-unread"), markReadPendingIds.toSet())
        markReadPendingIds.clear()
    }

    // -------------------------------------------------------------------------
    // Reader ↩ Mark unread button (READ-7)
    // -------------------------------------------------------------------------

    @Test
    fun readerMarkUnreadButtonPresent() {
        val host = document.createElement("div") as HTMLElement
        render(host) { renderReaderActionGroup() }
        val btn = host.querySelector("#reader-mark-unread-btn")
        assertNotNull(btn, "reader-mark-unread-btn must be present in the reader action group")
    }

    @Test
    fun readerMarkUnreadButtonHasCorrectLabel() {
        val host = document.createElement("div") as HTMLElement
        render(host) { renderReaderActionGroup() }
        val btn = host.querySelector("#reader-mark-unread-btn") as? HTMLElement
        assertNotNull(btn)
        kotlin.test.assertTrue(
            btn.textContent?.contains("Mark unread") == true,
            "button label must contain 'Mark unread', got: ${btn.textContent}"
        )
    }

    @Test
    fun readerOpenButtonStillPresent() {
        val host = document.createElement("div") as HTMLElement
        render(host) { renderReaderActionGroup() }
        assertNotNull(host.querySelector("#reader-open-btn"), "Open button must still be present")
    }

    @Test
    fun readerShareButtonRemoved() {
        val host = document.createElement("div") as HTMLElement
        render(host) { renderReaderActionGroup() }
        assertNull(
            host.querySelector("#reader-share-btn"),
            "Share button must be removed (ticket #90 — share is not implemented and off product vision)"
        )
    }

    // -------------------------------------------------------------------------
    // Article-list header mark-all-read action (FEED-13, #121)
    // -------------------------------------------------------------------------

    @Test
    fun markAllReadButtonPresentWhenUnreadInView() {
        val host = document.createElement("div") as HTMLElement
        host.append {
            articleListHeaderContent(
                title = "Unread",
                subtitle = "3 unread · 10 total",
                unreadCount = 3,
            )
        }
        assertNotNull(
            host.querySelector("#article-list-mark-all-read"),
            "#article-list-mark-all-read must be present when the view has unread articles",
        )
        val btn = host.querySelector("#article-list-mark-all-read") as? HTMLElement
        assertNotNull(btn)
        kotlin.test.assertTrue(
            btn.textContent?.contains("Mark all read") == true,
            "button label must contain 'Mark all read', got: ${btn.textContent}",
        )
    }

    @Test
    fun markAllReadButtonAbsentWhenNoUnreadInView() {
        val host = document.createElement("div") as HTMLElement
        host.append {
            articleListHeaderContent(
                title = "Unread",
                subtitle = "0 unread · 10 total",
                unreadCount = 0,
            )
        }
        assertNull(host.querySelector("#article-list-mark-all-read"), "mark-all-read must be absent with no unread in view")
    }

    // -------------------------------------------------------------------------
    // Multi-select header affordance (#9)
    // -------------------------------------------------------------------------

    @Test
    fun selectToggleButtonPresentInDefaultHeader() {
        val host = document.createElement("div") as HTMLElement
        host.append {
            articleListHeaderContent(
                title = "Unread",
                subtitle = "3 unread · 10 total",
                unreadCount = 3,
            )
        }
        val toggle = host.querySelector("#article-list-select-toggle") as? HTMLElement
        assertNotNull(toggle, "The Select toggle must be present in the default header (#9)")
        kotlin.test.assertTrue(
            toggle.textContent?.contains("Select") == true,
            "toggle label must contain 'Select', got: ${toggle.textContent}",
        )
    }

    @Test
    fun selectionActionBarReplacesMarkAllWhenSelectModeActive() {
        val host = document.createElement("div") as HTMLElement
        host.append {
            articleListHeaderContent(
                title = "Unread",
                subtitle = "3 unread · 10 total",
                unreadCount = 3,
                selectModeActive = true,
                selectedCount = 2,
            )
        }
        assertNotNull(host.querySelector("#article-list-selection-cancel"), "Cancel button must be present in select mode")
        val markBtn = host.querySelector("#article-list-selection-mark-read") as? HTMLElement
        assertNotNull(markBtn, "Batch mark-read button must be present in select mode")
        kotlin.test.assertTrue(
            markBtn.textContent?.contains("2") == true,
            "batch button must show the selected count, got: ${markBtn.textContent}",
        )
        assertNull(host.querySelector("#article-list-mark-all-read"), "mark-all-read must be hidden in select mode")
        assertNull(host.querySelector("#article-list-select-toggle"), "Select toggle must be hidden in select mode")
    }
}
