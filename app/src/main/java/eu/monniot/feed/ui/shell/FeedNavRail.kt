package eu.monniot.feed.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.monniot.feed.ui.components.FeedWordmark
import eu.monniot.feed.ui.theme.LocalFeedColors
import eu.monniot.feed.ui.theme.LocalFeedTypography

/** Test tag on the left navigation rail (Medium / Expanded). */
internal const val NAV_RAIL_TAG = "shell_nav_rail"

/** Test tag of one destination in either the tab bar or the rail: `nav_item_<route>`. */
internal fun navItemTag(route: String) = "nav_item_$route"

/**
 * One tab destination — glyph in an accent-soft pill over a label, accent when [selected],
 * `ink3` otherwise. The single item shared by [FeedTabBar] (Compact) and [FeedNavRail]
 * (Medium / Expanded), so the two chromes can't drift apart (VISUAL_SPEC: the rail's
 * destinations are "identical to the tab bar"). It is a [RowScope] extension because it
 * carries a `weight(1f)`: the tab bar lays four of them in a row, the rail wraps each in a
 * rail-wide row.
 */
@Composable
internal fun RowScope.NavDestinationItem(
    destination: TabDestination,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFeedColors.current
    val typography = LocalFeedTypography.current
    val contentColor = if (selected) colors.accent else colors.ink3

    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        modifier = modifier.testTag(navItemTag(destination.route)),
        icon = {
            Icon(
                imageVector = destination.icon,
                contentDescription = destination.label,
                tint = contentColor,
            )
        },
        label = {
            Text(
                text = destination.label,
                style = typography.navItem,
                color = contentColor,
            )
        },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = colors.accent,
            selectedTextColor = colors.accent,
            unselectedIconColor = colors.ink3,
            unselectedTextColor = colors.ink3,
            indicatorColor = colors.accentSoft,
        ),
    )
}

/**
 * The left navigation rail shown from 600dp up in place of the bottom tab bar (VISUAL_SPEC §Mobile
 * (Android) · Inner screen): [NavRailWidth] wide, full height, `panel` background, 1px right
 * `border`. Padding is `top-inset + 14` / `bottom-inset + 14`. The "Feed." wordmark is pinned at
 * the top, nudged 13dp down so it sits on the page title's baseline beside it; the four
 * destinations are centred vertically between the paddings. The rail never hides.
 */
@Composable
internal fun FeedNavRail(
    currentRoute: String,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFeedColors.current
    val borderColor = colors.border

    Box(
        modifier = modifier
            .testTag(NAV_RAIL_TAG)
            .width(NavRailWidth)
            .fillMaxHeight()
            .background(colors.panel)
            .drawBehind {
                // 1px right hairline: it is chrome, so it recedes.
                val x = size.width - 0.5.dp.toPx()
                drawLine(
                    color = borderColor,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top))
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
            .padding(top = 14.dp, bottom = 14.dp),
    ) {
        FeedWordmark(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = RailWordmarkNudge),
            fontSize = 15.sp,
        )
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            tabDestinations.forEach { destination ->
                Row(modifier = Modifier.width(NavRailWidth)) {
                    NavDestinationItem(
                        destination = destination,
                        selected = currentRoute == destination.route,
                        onClick = { onNavigate(destination.route) },
                    )
                }
            }
        }
    }
}

/** Drops the 15sp rail wordmark onto the 30sp page title's baseline (story board: `FOLD_WORDMARK_NUDGE`). */
private val RailWordmarkNudge = 13.dp
