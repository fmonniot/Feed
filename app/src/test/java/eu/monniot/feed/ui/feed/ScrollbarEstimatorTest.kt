package eu.monniot.feed.ui.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-logic tests for the scrollbar thumb estimate used by [lazyColumnScrollbar]. */
class ScrollbarEstimatorTest {

    private fun estimatorWithUniformRows(count: Int, sizePx: Int) =
        ScrollbarEstimator().apply { repeat(count) { record(it, sizePx) } }

    @Test
    fun thumbMovesContinuouslyWithinASingleRow() {
        // Regression: the thumb used to be index-based and only moved when a whole
        // row entered/left the viewport. Scrolling inside one row must now move it.
        val e = estimatorWithUniformRows(count = 10, sizePx = 100)
        fun position(scrolledPx: Int) = e.geometry(
            totalItems = 100, firstIndex = 5, firstScrolledPx = scrolledPx,
            viewportPx = 1000, contentPaddingPx = 0, canScrollForward = true,
        )!!.positionFraction

        val positions = (0..90 step 10).map(::position)
        assertTrue("strictly increasing: $positions", positions.zipWithNext().all { (a, b) -> b > a })
    }

    @Test
    fun positionIsPixelProportionalForUniformRows() {
        val e = estimatorWithUniformRows(count = 10, sizePx = 100)
        // content = 100 * 100 = 10_000, viewport = 1_000 → max scroll 9_000.
        // Scrolled = 5 rows + 50px = 550px → 550 / 9000.
        val g = e.geometry(100, firstIndex = 5, firstScrolledPx = 50, viewportPx = 1000,
            contentPaddingPx = 0, canScrollForward = true)!!
        assertEquals(550f / 9000f, g.positionFraction, 1e-6f)
        assertEquals(0.1f, g.sizeFraction, 1e-6f)
    }

    @Test
    fun averageIsCumulativeSoVisibleSetChangesDoNotJitterTheThumb() {
        val e = ScrollbarEstimator()
        // 50 rows of 100px, then a couple of unusually tall rows come into view.
        repeat(50) { e.record(it, 100) }
        val before = e.geometry(200, 10, 0, 1000, 0, true)!!
        e.record(50, 400); e.record(51, 400)
        val after = e.geometry(200, 10, 0, 1000, 0, true)!!

        // A visible-rows average would swing the size by ~2-3x; the cumulative one barely moves.
        assertEquals(before.sizeFraction, after.sizeFraction, before.sizeFraction * 0.2f)
    }

    @Test
    fun reRecordingAnIndexReplacesItsSize() {
        val e = ScrollbarEstimator()
        e.record(0, 100)
        e.record(0, 300)
        // avg must be 300, not 200: content = 300 * 10 = 3000, viewport 1500 → size 0.5
        assertEquals(0.5f, e.geometry(10, 0, 0, 1500, 0, true)!!.sizeFraction, 1e-6f)
    }

    @Test
    fun oldSizesAreForgottenOnceTheWindowFills() {
        // e.g. the user switches density: rows go from 100px to 300px. After a window's worth of
        // new measurements the stale 100px rows must no longer drag the average.
        val e = ScrollbarEstimator(windowSize = 10)
        repeat(10) { e.record(it, 100) }
        repeat(10) { e.record(100 + it, 300) }
        // avg must be 300: content = 300 * 10 = 3000, viewport 1500 → size 0.5
        assertEquals(0.5f, e.geometry(10, 0, 0, 1500, 0, true)!!.sizeFraction, 1e-6f)
    }

    @Test
    fun reRecordingAnIndexDoesNotGrowTheWindow() {
        val e = ScrollbarEstimator(windowSize = 3)
        repeat(50) { e.record(0, 100) }
        e.record(1, 100); e.record(2, 100)
        // index 0 is still there (re-recording refreshed it rather than leaking entries): avg 100.
        assertEquals(0.5f, e.geometry(20, 0, 0, 1000, 0, true)!!.sizeFraction, 1e-6f)
    }

    @Test
    fun pinnedToEndWhenCannotScrollForward() {
        val e = estimatorWithUniformRows(10, 100)
        val g = e.geometry(100, firstIndex = 80, firstScrolledPx = 0, viewportPx = 1000,
            contentPaddingPx = 0, canScrollForward = false)!!
        assertEquals(1f, g.positionFraction, 0f)
    }

    @Test
    fun positionIsClampedToUnitRange() {
        val e = estimatorWithUniformRows(10, 100)
        val g = e.geometry(100, firstIndex = 99, firstScrolledPx = 500, viewportPx = 1000,
            contentPaddingPx = 0, canScrollForward = true)!!
        assertEquals(1f, g.positionFraction, 0f)
    }

    @Test
    fun contentPaddingCountsTowardsScrollableRange() {
        val e = estimatorWithUniformRows(10, 100)
        val without = e.geometry(20, 5, 0, 1000, 0, true)!!
        val with = e.geometry(20, 5, 0, 1000, 500, true)!!
        assertTrue(with.sizeFraction < without.sizeFraction)
        assertTrue(with.positionFraction < without.positionFraction)
    }

    @Test
    fun nullWhenContentFitsOrNothingMeasured() {
        assertNull(ScrollbarEstimator().geometry(10, 0, 0, 1000, 0, true))
        val e = estimatorWithUniformRows(3, 100)
        assertNull(e.geometry(totalItems = 3, firstIndex = 0, firstScrolledPx = 0,
            viewportPx = 1000, contentPaddingPx = 0, canScrollForward = false))
        assertNull(e.geometry(0, 0, 0, 1000, 0, true))
        assertNotNull(e.geometry(30, 0, 0, 1000, 0, true))
    }
}

/** Pure-logic tests for the exact thumb geometry used on the reader body ([scrollStateScrollbar]). */
class ScrollStateThumbGeometryTest {

    @Test
    fun thumbIsProportionalAndTracksScrollPixelForPixel() {
        // viewport 1000 + maxValue 3000 → content 4000 → thumb is a quarter of the track.
        val top = scrollStateThumbGeometry(value = 0, maxValue = 3000, viewportPx = 1000)!!
        val mid = scrollStateThumbGeometry(value = 1500, maxValue = 3000, viewportPx = 1000)!!
        val end = scrollStateThumbGeometry(value = 3000, maxValue = 3000, viewportPx = 1000)!!
        assertEquals(0.25f, top.sizeFraction, 1e-6f)
        assertEquals(0f, top.positionFraction, 0f)
        assertEquals(0.5f, mid.positionFraction, 1e-6f)
        assertEquals(1f, end.positionFraction, 0f)
    }

    @Test
    fun everyPixelOfScrollMovesTheThumb() {
        val positions = (0..50).map {
            scrollStateThumbGeometry(value = it, maxValue = 5000, viewportPx = 1000)!!.positionFraction
        }
        assertTrue("strictly increasing: $positions", positions.zipWithNext().all { (a, b) -> b > a })
    }

    @Test
    fun nullWhenContentFitsOrMaxNotYetKnown() {
        assertNull(scrollStateThumbGeometry(value = 0, maxValue = 0, viewportPx = 1000))
        // ScrollState.maxValue is Int.MAX_VALUE until the first layout pass.
        assertNull(scrollStateThumbGeometry(value = 0, maxValue = Int.MAX_VALUE, viewportPx = 1000))
        assertNull(scrollStateThumbGeometry(value = 0, maxValue = 3000, viewportPx = 0))
    }

    @Test
    fun overscrolledValueIsClamped() {
        val g = scrollStateThumbGeometry(value = 9000, maxValue = 3000, viewportPx = 1000)!!
        assertEquals(1f, g.positionFraction, 0f)
    }
}
