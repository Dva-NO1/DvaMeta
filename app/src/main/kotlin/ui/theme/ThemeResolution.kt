package ui.theme

import app.modes.ColorModeDark
import app.modes.ColorModeLight
import app.modes.ColorModeThemeDark
import app.modes.ColorModeThemeLight

internal enum class ThemeColorSource {
    DvaMeka,
    SystemDynamic,
    CustomSeed,
}

internal data class ThemeResolution(
    val isDark: Boolean,
    val colorSource: ThemeColorSource,
    val usesSystemDynamicColor: Boolean = colorSource == ThemeColorSource.SystemDynamic,
    val usesCustomSeed: Boolean = colorSource == ThemeColorSource.CustomSeed,
)

internal fun resolveTheme(
    colorMode: Int,
    systemDark: Boolean,
    supportsSystemDynamicColor: Boolean,
    requestSystemDynamicColor: Boolean = false,
    hasCustomSeed: Boolean = false,
): ThemeResolution {
    val isDark = when (colorMode) {
        ColorModeLight, ColorModeThemeLight -> false
        ColorModeDark, ColorModeThemeDark -> true
        else -> systemDark
    }
    val colorSource = when {
        hasCustomSeed -> ThemeColorSource.CustomSeed
        requestSystemDynamicColor && supportsSystemDynamicColor -> ThemeColorSource.SystemDynamic
        else -> ThemeColorSource.DvaMeka
    }
    return ThemeResolution(
        isDark = isDark,
        colorSource = colorSource,
    )
}
