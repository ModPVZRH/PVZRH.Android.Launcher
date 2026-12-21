package com.bepinex.android.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bepinex.android.R
import com.bepinex.android.ui.liquid.LiquidBottomTab
import com.bepinex.android.ui.liquid.LiquidBottomTabs
import com.bepinex.android.ui.liquid.LiquidSideTab
import com.bepinex.android.ui.liquid.LiquidSideTabs
import com.bepinex.android.ui.theme.LocalBackdrop

internal enum class MainTab(
    @get:StringRes val label: Int,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
    val requiresGame: Boolean = false
) {
    Games(R.string.nav_games, Icons.Outlined.SportsEsports, Icons.Filled.SportsEsports),
    Modpacks(R.string.nav_modpacks, Icons.Outlined.FolderZip, Icons.Filled.FolderZip, requiresGame = true),
    Market(R.string.nav_market, Icons.Outlined.Storefront, Icons.Filled.Storefront),
    Settings(R.string.nav_settings, Icons.Outlined.Settings, Icons.Filled.Settings, requiresGame = true)
}

@Composable
internal fun LauncherNavigation(
    pager: PagerState,
    rail: Boolean,
    hasGame: Boolean,
    animationDisabled: Boolean,
    onSelect: (Int) -> Unit,
    modpacksModifier: Modifier,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val tabs = MainTab.entries
    // The draggable lens has fixed slots and can land on any tab. Use native
    // items when labels need more room, a tab is disabled or motion is reduced.
    val compact = LocalDensity.current.fontScale <= 1.2f &&
        (!rail || LocalConfiguration.current.screenHeightDp >= 320)
    val glass = LocalBackdrop.current.takeIf { compact && hasGame && !animationDisabled }
    val labelStyle = navigationLabelStyle(rail)
    fun MainTab.anchor() = if (this == MainTab.Modpacks) modpacksModifier else Modifier

    if (rail && glass != null) {
        LiquidSideTabs(
            selectedTabIndex = { pager.currentPage },
            onTabSelected = onSelect,
            backdrop = glass,
            tabsCount = tabs.size,
            modifier = modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
                .width(88.dp)
                .padding(start = 8.dp, top = 12.dp, bottom = 12.dp)
                .selectableGroup()
        ) {
            tabs.forEach { tab ->
                val selected = pager.currentPage == tab.ordinal
                LiquidSideTab(selected = selected, onClick = { onSelect(tab.ordinal) }, modifier = tab.anchor()) {
                    TabIcon(tab, selected)
                    TabLabel(tab, labelStyle)
                }
            }
        }
    } else if (glass != null) {
        LiquidBottomTabs(
            selectedTabIndex = { pager.currentPage },
            onTabSelected = onSelect,
            backdrop = glass,
            tabsCount = tabs.size,
            modifier = modifier.navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .selectableGroup()
        ) {
            tabs.forEach { tab ->
                val selected = pager.currentPage == tab.ordinal
                LiquidBottomTab(selected = selected, onClick = { onSelect(tab.ordinal) }, modifier = tab.anchor()) {
                    TabIcon(tab, selected)
                    TabLabel(tab, labelStyle)
                }
            }
        }
    } else if (rail) {
        NavigationRail(
            modifier = modifier.clip(RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)),
            containerColor = scheme.surfaceContainerLow
        ) {
            val colors = NavigationRailItemDefaults.colors(
                selectedIconColor = scheme.onPrimaryContainer,
                selectedTextColor = scheme.primary,
                indicatorColor = scheme.primaryContainer
            )
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                tabs.forEach { tab ->
                    val selected = pager.currentPage == tab.ordinal
                    NavigationRailItem(
                        selected = selected,
                        onClick = { onSelect(tab.ordinal) },
                        icon = { TabIcon(tab, selected) },
                        label = { TabLabel(tab, labelStyle) },
                        enabled = hasGame || !tab.requiresGame,
                        modifier = tab.anchor(),
                        colors = colors
                    )
                }
            }
        }
    } else {
        NavigationBar(
            modifier = modifier.clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)),
            containerColor = scheme.surfaceContainerLow,
            tonalElevation = 0.dp
        ) {
            val colors = NavigationBarItemDefaults.colors(
                selectedIconColor = scheme.onPrimaryContainer,
                selectedTextColor = scheme.primary,
                indicatorColor = scheme.primaryContainer
            )
            tabs.forEach { tab ->
                val selected = pager.currentPage == tab.ordinal
                NavigationBarItem(
                    selected = selected,
                    onClick = { onSelect(tab.ordinal) },
                    icon = { TabIcon(tab, selected) },
                    label = { TabLabel(tab, labelStyle) },
                    enabled = hasGame || !tab.requiresGame,
                    modifier = tab.anchor(),
                    colors = colors
                )
            }
        }
    }
}

@Composable
private fun TabIcon(tab: MainTab, selected: Boolean) {
    Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null)
}

@Composable
private fun navigationLabelStyle(rail: Boolean): TextStyle {
    val style = MaterialTheme.typography.labelMedium
    val density = LocalDensity.current
    if (density.fontScale <= 1f) return style

    // Keep a common size across all four tabs. Scale the labels with the user
    // setting until the widest translation fills its slot, never below 1x.
    val labels = MainTab.entries.map { stringResource(it.label) }
    val windowPixels = LocalWindowInfo.current.containerSize.width
    val width = with(density) { windowPixels.toDp() }
    val slot = if (rail) 64.dp else width / labels.size - 16.dp
    val measurer = rememberTextMeasurer()
    return remember(measurer, style, labels, slot, density) {
        with(density) {
            val widest = labels.maxOf { measurer.measure(it, style, softWrap = false).size.width }
            val factor = (slot.toPx() / widest.coerceAtLeast(1)).coerceIn(0f, 1f)
            style.copy(fontSize = maxOf(12.dp, style.fontSize.toDp() * factor).toSp())
        }
    }
}

@Composable
private fun TabLabel(tab: MainTab, style: TextStyle) {
    Text(
        stringResource(tab.label),
        style = style,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}
