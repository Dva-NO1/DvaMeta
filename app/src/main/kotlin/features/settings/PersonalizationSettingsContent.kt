// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package features.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.R
import app.modes.MainSwitchLocationHomeCard
import app.modes.MainSwitchLocationNavigationBar
import app.modes.NavigationBarStyleClassic
import app.modes.NavigationBarStyleCompact
import ui.KeyColors
import ui.SeedIndexDvaMeka
import ui.SeedIndexSystemDynamic
import ui.components.AsteriskSegmentItem
import ui.components.AsteriskSegmentedControl
import ui.components.IconAccent
import ui.icons.AsteriskIcons as Icons
import ui.theme.DvaPalette

/**
 * Personalization controls hosted by the Appearance section's popup.
 *
 * Renders the light/system/dark theme selector, the accent colour picker
 * (index 0: signature D.Va MEKA pink-cyan swatch, index 1: system dynamic
 * wallpaper sweep, indices 2+: solid colour presets), the network activity
 * chart style, navigation controls and main switch location.
 */
@Composable
internal fun PersonalizationSettingsContent(
    colorModeOptions: List<String>,
    colorMode: Int,
    keyColorOptions: List<String>,
    seedIndex: Int,
    chartStyleOptions: List<String>,
    networkActivityStyle: Int,
    navigationBarStyle: Int,
    mainSwitchLocation: Int,
    autoHideNavigationBar: Boolean,
    onColorModeChange: (Int) -> Unit,
    onSeedIndexChange: (Int) -> Unit,
    onNetworkActivityStyleChange: (Int) -> Unit,
    onNavigationBarStyleChange: (Int) -> Unit,
    onMainSwitchLocationChange: (Int) -> Unit,
    onAutoHideNavigationBarChange: (Boolean) -> Unit,
) {
    SettingsSegmentedRow(
        title = stringResource(R.string.settings_color_mode),
        options = colorModeOptions,
        selectedIndex = colorMode,
        onSelectedIndexChange = onColorModeChange,
    )
    ThemeColorDotPicker(
        options = keyColorOptions,
        selectedIndex = seedIndex,
        onSelectedIndexChange = onSeedIndexChange,
    )
    SettingsSegmentedRow(
        title = stringResource(R.string.settings_network_activity_style),
        options = chartStyleOptions,
        selectedIndex = networkActivityStyle,
        onSelectedIndexChange = onNetworkActivityStyleChange,
    )
    SettingsSegmentedRow(
        title = stringResource(R.string.settings_navigation_bar_style),
        options = listOf(
            stringResource(R.string.option_nav_bar_classic),
            stringResource(R.string.option_nav_bar_compact),
        ),
        // Bind to the persisted constants, not list positions, so reordering
        // the labels can never change which bar the stored value selects.
        values = listOf(NavigationBarStyleClassic, NavigationBarStyleCompact),
        selectedIndex = navigationBarStyle,
        onSelectedIndexChange = onNavigationBarStyleChange,
    )
    SettingsSegmentedRow(
        title = stringResource(R.string.settings_main_switch_location),
        options = listOf(
            stringResource(R.string.option_main_switch_navigation_bar),
            stringResource(R.string.option_main_switch_home_card),
        ),
        values = listOf(MainSwitchLocationNavigationBar, MainSwitchLocationHomeCard),
        selectedIndex = mainSwitchLocation,
        onSelectedIndexChange = onMainSwitchLocationChange,
    )
    SwitchPreference(
        title = stringResource(R.string.settings_auto_hide_navigation_bar),
        summary = stringResource(R.string.settings_auto_hide_navigation_bar_summary),
        icon = Icons.Rounded.ExpandMore,
        checked = autoHideNavigationBar,
        onCheckedChange = onAutoHideNavigationBarChange,
        accent = IconAccent.MaskBlueVariant,
    )
}

@Composable
private fun SettingsSegmentedRow(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    values: List<Int> = options.indices.toList(),
) {
    val optionValues = if (values.size == options.size) values else options.indices.toList()
    val safeIndex = optionValues.indexOf(selectedIndex).coerceAtLeast(0)
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        AsteriskSegmentedControl(
            items = options.mapIndexed { index, label -> AsteriskSegmentItem(optionValues[index], label) },
            selectedValue = optionValues[safeIndex],
            onSelected = onSelectedIndexChange,
        )
    }
}

@Composable
private fun ThemeColorDotPicker(
    options: List<String>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
) {
    val title = stringResource(R.string.settings_theme_color)
    val safeIndex = if (selectedIndex in options.indices) selectedIndex else SeedIndexDvaMeka
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            options.getOrNull(safeIndex)?.let { activeLabel ->
                Text(
                    text = activeLabel,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        // Keep the compact single-row picker scrollable on narrow screens.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEachIndexed { index, label ->
                val isSelected = safeIndex == index
                val accent = accentColorFor(index)
                val interactionSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .semantics { contentDescription = label }
                        .selectable(
                            selected = isSelected,
                            interactionSource = interactionSource,
                            indication = null,
                            role = Role.RadioButton,
                        ) {
                            onSelectedIndexChange(index)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .border(
                                    width = 2.dp,
                                    color = accent,
                                    shape = CircleShape,
                                ),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .background(
                                brush = when (index) {
                                    SeedIndexDvaMeka -> DvaPalette.DvaSwatchBrush
                                    SeedIndexSystemDynamic -> DynamicAccentBrush
                                    else -> solidBrush(accent)
                                },
                                shape = CircleShape,
                            ),
                    )
                }
            }
        }
    }
}

private fun solidBrush(color: Color): Brush = SolidColor(color)

private val DynamicAccentBrush: Brush = Brush.sweepGradient(
    0.00f to Color(0xFFFF3B30),
    0.17f to Color(0xFFFF9500),
    0.33f to Color(0xFFFFCC00),
    0.50f to Color(0xFF34C759),
    0.67f to Color(0xFF007AFF),
    0.83f to Color(0xFF5856D6),
    1.00f to Color(0xFFFF3B30),
)

@Composable
private fun accentColorFor(index: Int): Color = when (index) {
    SeedIndexDvaMeka -> DvaPalette.HotPink
    SeedIndexSystemDynamic -> MaterialTheme.colorScheme.primary
    else -> KeyColors.getOrNull(index - 2) ?: MaterialTheme.colorScheme.primary
}
