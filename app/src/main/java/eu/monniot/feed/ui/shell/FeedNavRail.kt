package eu.monniot.feed.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
 * One bottom-tab-bar destination — glyph in an accent-soft pill over a label, accent when
 * [selected], `ink3` otherwise. Used by [FeedTabBar] (Compact) only; the rail has its own,
 * more compact [RailDestinationItem]. It is a [RowScope] extension because it carries a
 * `weight(1f)`: the tab bar lays four of them in a row.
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
 * One rail destination, sized like the story board's `FoldRail` (the rail is chrome, so it is
 * much lighter than the tab bar's Material item): full rail width, 8dp vertical padding; an
 * 18dp glyph in a fully rounded pill with 4dp x 18dp padding (`accentSoft` when [selected],
 * transparent otherwise); 3dp gap; a 10sp label, weight 600 when selected / 500 otherwise.
 * `accent` when selected, `ink3` otherwise. About 57dp tall (the Material bar item is ~80dp).
 * Selected-state semantics match [NavDestinationItem] (a selectable tab carrying
 * [navItemTag]).
 */
@Composable
internal fun RailDestinationItem(
    destination: TabDestination,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFeedColors.current
    val typography = LocalFeedTypography.current
    val contentColor = if (selected) colors.accent else colors.ink3

    Column(
        modifier = modifier
            .testTag(navItemTag(destination.route))
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.Tab)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(if (selected) colors.accentSoft else Color.Transparent)
                .padding(horizontal = 18.dp, vertical = 4.dp),
        ) {
            Icon(
                imageVector = destination.icon,
                contentDescription = destination.label,
                tint = contentColor,
                modifier = Modifier.size(RailIconSize).testTag(railIconTag(destination.route)),
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = destination.label,
            style = typography.navItem.copy(
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = contentColor,
        )
    }
}

/** Glyph size inside a rail destination's pill (story board `FoldRail`: 18). */
internal val RailIconSize: Dp = 18.dp

/** Test tag on a rail destination's glyph: `nav_rail_icon_<route>`. */
internal fun railIconTag(route: String) = "nav_rail_icon_$route"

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
            letterSpacing = (-0.01).em, // story board `FoldRail` wordmark; the login one keeps -0.02em
        )
        Column(
            modifier = Modifier.align(Alignment.Center).width(NavRailWidth),
            // Story board `FoldRail`: 4dp between destinations.
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            tabDestinations.forEach { destination ->
                RailDestinationItem(
                    destination = destination,
                    selected = currentRoute == destination.route,
                    onClick = { onNavigate(destination.route) },
                )
            }
        }
    }
}

/** Drops the 15sp rail wordmark onto the 30sp page title's baseline (story board: `FOLD_WORDMARK_NUDGE`). */
private val RailWordmarkNudge = 13.dp
