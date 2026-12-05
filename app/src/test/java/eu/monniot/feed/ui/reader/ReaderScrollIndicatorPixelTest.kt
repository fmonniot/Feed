package eu.monniot.feed.ui.reader

import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import eu.monniot.feed.ui.feed.scrollStateScrollbar
import kotlinx.coroutines.launch
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pixel-level check of [scrollStateScrollbar] on a `verticalScroll` column, the same shape as the
 * reader body: no thumb at rest, a thumb while scrolling, and — the part a tag-only assertion
 * can't see — the thumb is drawn over the fixed viewport (so it rides down the track as the content
 * scrolls) rather than scrolling away with the content. That last property is what the modifier
 * order `scrollStateScrollbar` *before* `verticalScroll` buys; swap them and the final assertion fails.
 *
 * NATIVE graphics so `captureToImage` returns real pixels; the clock is driven by hand so the
 * thumb is sampled while the 1.5 s fade-out delay is still pending.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ReaderScrollIndicatorPixelTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val state = ScrollState(0)
    private lateinit var scrollTo: (Int) -> Unit
    private var compositions = 0

    private fun setContent() {
        composeTestRule.setContent {
            val scope = rememberCoroutineScope()
            scrollTo = { target -> scope.launch { state.animateScrollTo(target, tween(durationMillis = 600)) } }
            Box(Modifier.size(width = 200.dp, height = 300.dp).testTag("host")) {
                // Runs on every recomposition of this scope — the one that calls scrollStateScrollbar.
                SideEffect { compositions++ }
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(Color.White)
                        .scrollStateScrollbar(state)
                        .verticalScroll(state),
                ) {
                    repeat(20) { Box(Modifier.fillMaxWidth().height(100.dp)) }
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    private fun image(): ImageBitmap = composeTestRule.onNodeWithTag("host").captureToImage()

    /** Rows (y) of the thumb column that are not the white background. */
    private fun ImageBitmap.thumbRows(): List<Int> {
        val map = toPixelMap()
        val x = width - 4 // 4dp thumb inset 2dp from the right edge: x in [w-6, w-2)
        return (0 until height).filter { y -> map[x, y] != Color.White }
    }

    @Test
    fun noThumbAtRest() {
        setContent()
        assertTrue("no thumb expected before any scroll", image().thumbRows().isEmpty())
    }

    @Test
    fun thumbIsASmallBarOverTheViewportAndSitsMidTrackWhenHalfwayScrolled() {
        setContent()
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.runOnIdle { scrollTo(state.maxValue / 2) }
        composeTestRule.mainClock.advanceTimeBy(700) // 600 ms scroll; fade-out delay (1.5 s) not yet over

        assertTrue("scrolled halfway, value=${state.value}", state.value == state.maxValue / 2)
        val image = image()
        val rows = image.thumbRows()
        assertFalse("a thumb must be visible after scrolling", rows.isEmpty())

        // Content is ~6.7x the viewport, so the thumb is a short bar, centred on the track at the
        // halfway point. If the modifier ran *inside* verticalScroll its "track" would be the whole
        // scrolled content: the bar would be viewport-high and cover every row of the column.
        val h = image.height
        assertTrue("thumb must be short (not content-high), spans ${rows.size} of $h rows", rows.size < h / 2)
        assertTrue(
            "thumb should be centred at the halfway point, rows=${rows.first()}..${rows.last()} of $h",
            rows.first() > h / 4 && rows.last() < h * 3 / 4,
        )
    }

    /**
     * The fade animates the thumb's alpha every frame; that must only invalidate *draw*. If the
     * alpha State were read during composition (as a plain Float), the scope hosting the modifier —
     * in the app, the whole reader screen — would recompose on every frame of the fade.
     */
    @Test
    fun fadingTheThumbDoesNotRecomposeTheHost() {
        setContent()
        composeTestRule.mainClock.autoAdvance = false
        val before = compositions

        composeTestRule.runOnIdle { scrollTo(state.maxValue / 2) }
        composeTestRule.mainClock.advanceTimeBy(700) // ~40 frames: scroll + the 150 ms fade-in

        // isScrolling legitimately flips twice (start, end); a per-frame read would add one per frame.
        val extra = compositions - before
        assertTrue("host recomposed $extra times during a scroll + fade-in", extra <= 4)
    }
}
