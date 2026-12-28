package com.lladlam.melox.ui.tablet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.lladlam.melox.ui.AppTab
import com.lladlam.melox.ui.player.dockDestinations
import com.lladlam.melox.ui.layout.LocalLunoraViewport
import com.lladlam.melox.ui.layout.LunoraViewport
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.settings.MeloXSplitChromePosition

/** A vertical rail occupies 80dp of a pane. Leave room for labels and clickable rows,
 * including the shorter side of an asymmetric folding display. */
internal fun LunoraViewport?.navigationForWindow(
    override: MeloXSplitChromePosition?,
): MeloXSplitChromePosition {
    if (this?.tabletRail == true) return MeloXSplitChromePosition.Left
    if (override != null) return override
    if (this == null || !splitAllowed || height < 480f)
        return MeloXSplitChromePosition.BottomLeft
    val left = paneGap?.leftEnd?.div(physicalDensity) ?: width / 2f
    val right = paneGap?.rightStart?.let { width - it / physicalDensity } ?: width / 2f
    return when {
        left >= 390f -> MeloXSplitChromePosition.Left
        right >= 390f -> MeloXSplitChromePosition.Right
        else -> MeloXSplitChromePosition.BottomLeft
    }
}

@Composable
internal fun splitNavigation(): MeloXSplitChromePosition =
    LocalLunoraViewport.current.navigationForWindow(
        MeloXSettingsRuntime.splitNavigationPosition.takeUnless { MeloXSettingsRuntime.autoSplitNavigation },
    )

@Composable
internal fun rememberTabletTabs(available: List<AppTab>, active: AppTab): List<AppTab> {
    val order = MeloXSettingsRuntime.activeDockTabs
    val count = MeloXSettingsRuntime.activeDockCount
    val more = MeloXSettingsRuntime.dockMoreVisible
    val hidden = MeloXSettingsRuntime.dockMoreHidden
    return remember(available, active, order, count, more, hidden) {
        tabletTabs(available, active, order, count, more, hidden)
    }
}

/** Keep pinned pages first. The rail provides its own search and settings
 * entries. A page opened from a direct link stays reachable until we leave it. */
internal fun tabletTabs(
    available: List<AppTab>, active: AppTab, order: List<String>, count: Int, more: Boolean, hidden: Set<String>,
): List<AppTab> {
    val byName = available.associateBy { it.name }
    // Search is provided by the rail and Mine is a phone-only slot. Neither
    // should remove an actual destination from a tablet with More disabled.
    val destinations = available.filter { it != AppTab.Search && it != AppTab.Settings }
    val preferred = order.distinct().filter { name -> destinations.any { it.name == name } }
    val pinned = if (count in 2..com.lladlam.melox.ui.settings.DOCK_TAB_LIMIT) {
        (preferred + destinations.map { it.name }).distinct().take(count)
    } else preferred.ifEmpty {
        // A phone-only order (Search + Mine) or a service switch must not
        // leave the rail with just Settings once the current page changes.
        destinations.take(2).map { it.name }
    }
    val others = if (more) dockDestinations(available, pinned, hidden) else emptyList()
    return (pinned.mapNotNull(byName::get) + others + active + AppTab.Settings)
        .filter { it != AppTab.Search && it in available }
        .distinct()
}
