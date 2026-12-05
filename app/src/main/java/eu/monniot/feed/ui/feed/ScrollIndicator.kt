package eu.monniot.feed.ui.feed

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Test tag applied to the scrollbar indicator container, allowing tests to
 * verify the scroll indicator is present in the composition.
 */
const val ScrollIndicatorTestTag = "ScrollIndicator"

/**
 * Test tag applied to the reader body's scrollbar container. Distinct from
 * [ScrollIndicatorTestTag] because in the side-by-side layout the article list and the
 * reader are on screen together and a test must be able to tell them apart.
 */
const val ReaderScrollIndicatorTestTag = "ReaderScrollIndicator"

/**
 * Where the scrollbar thumb sits, as fractions of the track.
 *
 * @property sizeFraction thumb height as a fraction of the track height (0..1].
 * @property positionFraction thumb travel, 0 = top of track, 1 = bottom.
 */
internal data class ThumbGeometry(val sizeFraction: Float, val positionFraction: Float)

/**
 * Estimates scrollbar thumb geometry for a list whose rows have different heights.
 *
 * A [LazyColumn][androidx.compose.foundation.lazy.LazyColumn] only knows the size of
 * the rows it has composed, so the total content height has to be estimated. Two
 * choices make the result smooth rather than "chunky":
 *
 *  1. The scroll position is measured in pixels, including how far the first visible
 *     row is scrolled off the top, so the thumb moves every frame. An index-only
 *     position only changes when a whole row enters or leaves the viewport.
 *  2. The average row height is taken over **a window of recently measured rows** (up to 200),
 *     not just the rows currently on screen. A visible-rows average changes whenever the visible
 *     set changes, which makes the thumb jitter; a cumulative one converges and then
 *     barely moves.
 */
internal class ScrollbarEstimator(private val windowSize: Int = DEFAULT_WINDOW) {
    // Insertion-ordered: re-recording an index moves it to the end, and the oldest entry is
    // evicted past [windowSize]. The window is large enough that the average barely moves as rows
    // scroll by, but it forgets stale sizes after a density change, a feed switch, or removals.
    private val measured = LinkedHashMap<Int, Int>()
    private var measuredSum = 0L

    /** Records the pixel [size] of the row at [index]. Re-recording an index replaces it. */
    fun record(index: Int, size: Int) {
        measured.remove(index)?.let { measuredSum -= it }
        measured[index] = size
        measuredSum += size
        if (measured.size > windowSize) {
            val eldest = measured.entries.iterator().next()
            measuredSum -= eldest.value
            measured.remove(eldest.key)
        }
    }

    /**
     * @param totalItems number of rows in the list.
     * @param firstIndex index of the first (possibly partially visible) row.
     * @param firstScrolledPx how many pixels of that first row are scrolled above the viewport.
     * @param viewportPx height of the viewport.
     * @param contentPaddingPx before + after content padding, which scrolls with the content.
     * @param canScrollForward whether the list can scroll further down; pins the thumb to the end when not.
     * @return null when nothing has been measured or the content fits in the viewport.
     */
    fun geometry(
        totalItems: Int,
        firstIndex: Int,
        firstScrolledPx: Int,
        viewportPx: Int,
        contentPaddingPx: Int,
        canScrollForward: Boolean,
    ): ThumbGeometry? {
        if (totalItems <= 0 || measured.isEmpty() || viewportPx <= 0) return null

        val avgItemPx = measuredSum.toFloat() / measured.size
        val contentPx = avgItemPx * totalItems + contentPaddingPx
        if (contentPx <= viewportPx) return null

        val scrolledPx = firstIndex * avgItemPx + firstScrolledPx
        val maxScrollPx = contentPx - viewportPx
        val position = if (!canScrollForward) 1f else (scrolledPx / maxScrollPx).coerceIn(0f, 1f)

        return ThumbGeometry(
            sizeFraction = (viewportPx / contentPx).coerceIn(0f, 1f),
            positionFraction = position,
        )
    }

    private companion object {
        const val DEFAULT_WINDOW = 200
    }
}

/**
 * Thumb geometry for a [ScrollState]-backed scroll container (e.g. the reader body).
 *
 * Unlike a lazy list, a `verticalScroll` column has measured all of its content, so
 * [value] / [maxValue] are exact pixel figures and no estimation is needed: the thumb
 * tracks the finger pixel for pixel.
 *
 * @param value current scroll offset in px ([ScrollState.value]).
 * @param maxValue maximum scroll offset in px ([ScrollState.maxValue]).
 * @param viewportPx height of the scroll viewport in px.
 * @return null when the content fits (nothing to scroll) or the max is not known yet
 *   ([ScrollState.maxValue] is `Int.MAX_VALUE` until the first layout).
 */
internal fun scrollStateThumbGeometry(value: Int, maxValue: Int, viewportPx: Int): ThumbGeometry? {
    if (maxValue <= 0 || maxValue == Int.MAX_VALUE || viewportPx <= 0) return null
    val contentPx = viewportPx.toLong() + maxValue
    return ThumbGeometry(
        sizeFraction = (viewportPx.toFloat() / contentPx).coerceIn(0f, 1f),
        positionFraction = (value.toFloat() / maxValue).coerceIn(0f, 1f),
    )
}

/**
 * Fade-in / fade-out alpha for a scrollbar (as a [State], see the note on the return value): 1 while [isScrolling] and for [fadeOutDelayMs]
 * after it stops, then fading to 0. Shared by every scrollbar modifier in this file.
 */
@Composable
private fun rememberScrollbarAlpha(isScrolling: Boolean, fadeOutDelayMs: Long): State<Float> {
    // The "visible" flag stays true while scrolling and for a delay after
    var indicatorVisible by remember { mutableStateOf(false) }

    LaunchedEffect(isScrolling) {
        if (isScrolling) {
            indicatorVisible = true
        } else {
            delay(fadeOutDelayMs)
            indicatorVisible = false
        }
    }

    // Returned as State, not Float: callers must read it inside drawWithContent so a fade frame
    // only invalidates draw. Reading it during composition would recompose the whole host
    // (the reader body!) on every frame of the fade.
    return animateFloatAsState(
        targetValue = if (indicatorVisible) 1f else 0f,
        animationSpec = tween(durationMillis = if (indicatorVisible) 150 else 500),
        label = "scrollbar-alpha",
    )
}

/** Draws the thumb described by [geometry] on the right edge of this scope's track. */
private fun DrawScope.drawScrollbarThumb(
    geometry: ThumbGeometry,
    color: Color,
    thumbWidthDp: Float,
    cornerRadiusDp: Float,
    minHeightDp: Float,
    rightInsetDp: Float,
) {
    val thumbWidthPx = thumbWidthDp * density
    val rightInsetPx = rightInsetDp * density
    val cornerRadiusPx = cornerRadiusDp * density

    val trackHeight = size.height
    val thumbHeight = (geometry.sizeFraction * trackHeight).coerceAtLeast(minHeightDp * density)
    val thumbTop = geometry.positionFraction * (trackHeight - thumbHeight)

    drawRoundRect(
        color = color,
        topLeft = Offset(x = size.width - thumbWidthPx - rightInsetPx, y = thumbTop),
        size = Size(thumbWidthPx, thumbHeight),
        cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
    )
}

/**
 * Draws a thin vertical scroll indicator on the right edge of a [LazyColumn][androidx.compose.foundation.lazy.LazyColumn],
 * reflecting the current scroll position via [listState].
 *
 * The indicator appears when the list is actively scrolling and fades out after
 * [fadeOutDelayMs] of inactivity. It uses `ink3` at 30% alpha to match the
 * Paper palette's quiet, low-contrast aesthetic.
 *
 * Design rationale: the indicator is 4dp wide with 2dp corner radius, inset 2dp
 * from the right edge. It has a minimum height of 32dp so it remains a visible
 * touch target even in very long lists. The colour is `onSurface`-equivalent at
 * low alpha — specifically `ink` (#1a1f28) at 0.3 — so it recedes against the
 * `bg` background without competing with article titles.
 */
@Composable
fun Modifier.lazyColumnScrollbar(
    listState: LazyListState,
    thumbColor: Color = Color(0x4D1A1F28), // ink (#1a1f28) at 0.30 alpha
    thumbWidthDp: Float = 4f,
    thumbCornerRadiusDp: Float = 2f,
    thumbMinHeightDp: Float = 32f,
    rightInsetDp: Float = 2f,
    fadeOutDelayMs: Long = 1500L,
): Modifier {
    val isScrolling by remember { derivedStateOf { listState.isScrollInProgress } }
    val alpha = rememberScrollbarAlpha(isScrolling, fadeOutDelayMs)

    val layoutInfo by remember { derivedStateOf { listState.layoutInfo } }
    val estimator = remember { ScrollbarEstimator() }

    return this
        .testTag(ScrollIndicatorTestTag)
        .drawWithContent {
            drawContent()

            val info = layoutInfo
            val visibleItems = info.visibleItemsInfo
            if (info.totalItemsCount == 0 || visibleItems.isEmpty()) return@drawWithContent

            // Record even while the thumb is hidden, so the estimate is already warm when a scroll starts.
            visibleItems.forEach { estimator.record(it.index, it.size) }

            val alphaNow = alpha.value
            if (alphaNow == 0f) return@drawWithContent

            val geometry = estimator.geometry(
                totalItems = info.totalItemsCount,
                firstIndex = listState.firstVisibleItemIndex,
                firstScrolledPx = listState.firstVisibleItemScrollOffset,
                viewportPx = info.viewportSize.height,
                contentPaddingPx = info.beforeContentPadding + info.afterContentPadding,
                canScrollForward = listState.canScrollForward,
            ) ?: return@drawWithContent

            drawScrollbarThumb(
                geometry = geometry,
                color = thumbColor.copy(alpha = thumbColor.alpha * alphaNow),
                thumbWidthDp = thumbWidthDp,
                cornerRadiusDp = thumbCornerRadiusDp,
                minHeightDp = thumbMinHeightDp,
                rightInsetDp = rightInsetDp,
            )
        }
}

/**
 * The same scroll indicator as [lazyColumnScrollbar], for a `verticalScroll(scrollState)`
 * container such as the reader body.
 *
 * Apply it **before** `verticalScroll` in the modifier chain so the thumb is drawn over the
 * fixed viewport rather than scrolling away with the content. Because a [ScrollState] knows
 * its exact content size, the thumb needs no estimation (see [scrollStateThumbGeometry]).
 */
@Composable
fun Modifier.scrollStateScrollbar(
    scrollState: ScrollState,
    thumbColor: Color = Color(0x4D1A1F28), // ink (#1a1f28) at 0.30 alpha
    thumbWidthDp: Float = 4f,
    thumbCornerRadiusDp: Float = 2f,
    thumbMinHeightDp: Float = 32f,
    rightInsetDp: Float = 2f,
    fadeOutDelayMs: Long = 1500L,
): Modifier {
    val isScrolling by remember { derivedStateOf { scrollState.isScrollInProgress } }
    val alpha = rememberScrollbarAlpha(isScrolling, fadeOutDelayMs)

    return this
        .testTag(ReaderScrollIndicatorTestTag)
        .drawWithContent {
            drawContent()
            val alphaNow = alpha.value
            if (alphaNow == 0f) return@drawWithContent

            val geometry = scrollStateThumbGeometry(
                value = scrollState.value,
                maxValue = scrollState.maxValue,
                viewportPx = size.height.toInt(),
            ) ?: return@drawWithContent

            drawScrollbarThumb(
                geometry = geometry,
                color = thumbColor.copy(alpha = thumbColor.alpha * alphaNow),
                thumbWidthDp = thumbWidthDp,
                cornerRadiusDp = thumbCornerRadiusDp,
                minHeightDp = thumbMinHeightDp,
                rightInsetDp = rightInsetDp,
            )
        }
}
