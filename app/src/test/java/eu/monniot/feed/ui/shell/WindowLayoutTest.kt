package eu.monniot.feed.ui.shell

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pure-function coverage for [windowLayoutFor] (Fold 8 adaptive layout, #137):
 * Compact < 600dp, Medium 600–839dp, Expanded >= 840dp.
 */
class WindowLayoutTest {

    @Test
    fun belowMediumBreakpoint_isCompact() {
        assertEquals(WindowLayout.Compact, windowLayoutFor(599))
    }

    @Test
    fun atMediumBreakpoint_isMedium() {
        assertEquals(WindowLayout.Medium, windowLayoutFor(600))
    }

    @Test
    fun belowExpandedBreakpoint_isMedium() {
        assertEquals(WindowLayout.Medium, windowLayoutFor(839))
    }

    @Test
    fun atExpandedBreakpoint_isExpanded() {
        assertEquals(WindowLayout.Expanded, windowLayoutFor(840))
    }

    @Test
    fun foldCoverWidth_isCompact() {
        assertEquals(WindowLayout.Compact, windowLayoutFor(475))
    }

    @Test
    fun foldInnerPortraitWidth_isMedium() {
        assertEquals(WindowLayout.Medium, windowLayoutFor(704))
    }

    @Test
    fun foldInnerLandscapeWidth_isExpanded() {
        assertEquals(WindowLayout.Expanded, windowLayoutFor(933))
    }

    @Test
    fun extremes_areClamped() {
        assertEquals(WindowLayout.Compact, windowLayoutFor(0))
        assertEquals(WindowLayout.Expanded, windowLayoutFor(3000))
    }
}
