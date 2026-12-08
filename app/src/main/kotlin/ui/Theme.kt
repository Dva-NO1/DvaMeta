// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package ui

import android.animation.ValueAnimator
import android.app.Activity
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat
import app.modes.ColorModeSystem
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.rememberDynamicColorScheme
import ui.theme.AsteriskMotion
import ui.theme.AsteriskShapes
import ui.theme.AsteriskSpacing
import ui.theme.AsteriskTypography
import ui.theme.LocalReduceMotion
import ui.theme.LocalSpacing
import ui.theme.ThemeColorSource
import ui.theme.ThemeResolution
import ui.theme.resolveTheme

val LocalColorMode = compositionLocalOf { ColorModeSystem }
private val LocalResolvedDarkTheme = compositionLocalOf { false }

private const val ThemeSchemeSwitchFraction = 0.35f
private const val ThemeTransitionMaxAlpha = 0.12f

/** Seed index 0 always renders the signature bespoke Overwatch D.Va MEKA theme. */
internal const val SeedIndexDvaMeka = 0

/** Seed index 1 explicitly opts into Android 12+ Material You wallpaper dynamic colors. */
internal const val SeedIndexSystemDynamic = 1

/** Sentinel [Color] returned by [keyColorFor] for [SeedIndexSystemDynamic]. */
internal val SystemDynamicKeyColor: Color = Color.Unspecified

/**
 * Bespoke Dark Mode ("MEKA Cockpit Obsidian"):
 * Deep cockpit navy-carbon surfaces paired with D.Va Neon Sakura Pink,
 * MEKA Holo Sky/Cyan, and Headset Lime-Mint. All foreground/surface pairs exceed WCAG AA (4.5:1).
 */
private val DvaMekaDarkColorScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFFF5CA8),
    onPrimary = Color(0xFF3A001E),
    primaryContainer = Color(0xFF691440),
    onPrimaryContainer = Color(0xFFFFD8E8),
    inversePrimary = Color(0xFFCC146C),
    secondary = Color(0xFF56C2FF),
    onSecondary = Color(0xFF002D45),
    secondaryContainer = Color(0xFF103D5C),
    onSecondaryContainer = Color(0xFFCBEAFF),
    tertiary = Color(0xFF52E5A0),
    onTertiary = Color(0xFF003820),
    tertiaryContainer = Color(0xFF104C32),
    onTertiaryContainer = Color(0xFFB9FBD7),
    background = Color(0xFF0D111E),
    onBackground = Color(0xFFEEF2FF),
    surface = Color(0xFF0D111E),
    onSurface = Color(0xFFEEF2FF),
    surfaceVariant = Color(0xFF1E2740),
    onSurfaceVariant = Color(0xFFB8C4E0),
    surfaceTint = Color(0xFFFF5CA8),
    inverseSurface = Color(0xFFE7ECF8),
    inverseOnSurface = Color(0xFF141A2D),
    error = Color(0xFFFF6B8B),
    onError = Color(0xFF3A0013),
    errorContainer = Color(0xFF6E1630),
    onErrorContainer = Color(0xFFFFD9E1),
    outline = Color(0xFF3E4B6E),
    outlineVariant = Color(0xFF283350),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF2E3B5E),
    surfaceDim = Color(0xFF090C16),
    surfaceContainerLowest = Color(0xFF090C16),
    surfaceContainerLow = Color(0xFF141A2D),
    surfaceContainer = Color(0xFF1A2238),
    surfaceContainerHigh = Color(0xFF222C47),
    surfaceContainerHighest = Color(0xFF2A3656),
)

/**
 * Bespoke Light Mode ("D.Va Esports Pearl"):
 * Airy blush-pearl surfaces paired with vibrant D.Va Magenta-Pink,
 * Plugsuit Cobalt-Sky, and MEKA Mint-Teal. All foreground/surface pairs exceed WCAG AA (4.5:1).
 */
private val DvaMekaLightColorScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFFCC146C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFD8E8),
    onPrimaryContainer = Color(0xFF420020),
    inversePrimary = Color(0xFFFF82BD),
    secondary = Color(0xFF2E66C8),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCE8FF),
    onSecondaryContainer = Color(0xFF0A265C),
    tertiary = Color(0xFF00865A),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC4F6DE),
    onTertiaryContainer = Color(0xFF002F1D),
    background = Color(0xFFFDF7FA),
    onBackground = Color(0xFF1E1722),
    surface = Color(0xFFFDF7FA),
    onSurface = Color(0xFF1E1722),
    surfaceVariant = Color(0xFFF0E2EC),
    onSurfaceVariant = Color(0xFF534658),
    surfaceTint = Color(0xFFCC146C),
    inverseSurface = Color(0xFF2A2231),
    inverseOnSurface = Color(0xFFFBF0F5),
    error = Color(0xFFC42B52),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFD9E0),
    onErrorContainer = Color(0xFF470016),
    outline = Color(0xFF88768E),
    outlineVariant = Color(0xFFDFCCE0),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFEAE0E7),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8EEF4),
    surfaceContainer = Color(0xFFF2E4EE),
    surfaceContainerHigh = Color(0xFFEAD9E6),
    surfaceContainerHighest = Color(0xFFE2CEDE),
)

@Composable
fun AppTheme(
    colorMode: Int = ColorModeSystem,
    keyColor: Color? = null,
    systemDark: Boolean,
    content: @Composable () -> Unit,
) {
    val requestSystemDynamic = keyColor == SystemDynamicKeyColor
    val hasCustomSeed = keyColor != null && !requestSystemDynamic
    val resolution = resolveTheme(
        colorMode = colorMode,
        systemDark = systemDark,
        supportsSystemDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
        requestSystemDynamicColor = requestSystemDynamic,
        hasCustomSeed = hasCustomSeed,
    )
    val animationsEnabled = rememberSystemAnimationsEnabled()
    val themeTransitionMotion = AsteriskMotion.effects<Float>(reducedMotion = !animationsEnabled)
    val materialScheme = rememberAsteriskColorScheme(resolution, keyColor)
    var displayedScheme by remember { mutableStateOf(materialScheme) }
    var displayedIsDark by remember { mutableStateOf(resolution.isDark) }
    var systemBarIsDark by remember { mutableStateOf(resolution.isDark) }
    var transitionActive by remember { mutableStateOf(false) }
    var transitionStartTint by remember { mutableStateOf(materialScheme.primaryContainer) }
    var transitionEndTint by remember { mutableStateOf(materialScheme.primaryContainer) }
    val transitionProgress = remember { Animatable(1f) }

    LaunchedEffect(materialScheme, resolution.isDark) {
        if (displayedScheme === materialScheme && displayedIsDark == resolution.isDark) {
            transitionProgress.snapTo(1f)
            transitionActive = false
            systemBarIsDark = resolution.isDark
            return@LaunchedEffect
        }

        transitionProgress.snapTo(0f)
        transitionStartTint = displayedScheme.primaryContainer
        transitionEndTint = materialScheme.primaryContainer
        transitionActive = true

        withFrameNanos { }
        var targetApplied = false
        transitionProgress.animateTo(
            targetValue = 1f,
            animationSpec = themeTransitionMotion,
        ) {
            if (!targetApplied && value >= ThemeSchemeSwitchFraction) {
                displayedScheme = materialScheme
                displayedIsDark = resolution.isDark
                systemBarIsDark = resolution.isDark
                targetApplied = true
            }
        }
        if (!targetApplied) {
            displayedScheme = materialScheme
            displayedIsDark = resolution.isDark
            systemBarIsDark = resolution.isDark
        }
        transitionActive = false
    }

    CompositionLocalProvider(
        LocalColorMode provides colorMode,
        LocalResolvedDarkTheme provides displayedIsDark,
        LocalReduceMotion provides !animationsEnabled,
    ) {
        CompositionLocalProvider(LocalSpacing provides AsteriskSpacing()) {
            AsteriskMaterialTheme(colorScheme = displayedScheme) {
                SystemBarAppearance(
                    colorScheme = displayedScheme,
                    isDark = systemBarIsDark,
                )
                ThemeTransitionOverlay(
                    transitionActive = transitionActive,
                    transitionProgress = transitionProgress,
                    startTint = transitionStartTint,
                    endTint = transitionEndTint,
                    content = content,
                )
            }
        }
    }
}

@Composable
internal fun AsteriskOverlayTheme(
    colorMode: Int,
    seedIndex: Int,
    content: @Composable () -> Unit,
) {
    val keyColor = keyColorFor(seedIndex)
    val requestSystemDynamic = keyColor == SystemDynamicKeyColor
    val hasCustomSeed = keyColor != null && !requestSystemDynamic
    val resolution = resolveTheme(
        colorMode = colorMode,
        systemDark = isSystemInDarkTheme(),
        supportsSystemDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
        requestSystemDynamicColor = requestSystemDynamic,
        hasCustomSeed = hasCustomSeed,
    )
    CompositionLocalProvider(
        LocalColorMode provides colorMode,
        LocalResolvedDarkTheme provides resolution.isDark,
        LocalReduceMotion provides !rememberSystemAnimationsEnabled(),
        LocalSpacing provides AsteriskSpacing(),
    ) {
        AsteriskMaterialTheme(rememberAsteriskColorScheme(resolution, keyColor), content)
    }
}

@Composable
private fun rememberSystemAnimationsEnabled(): Boolean {
    val context = LocalContext.current
    var animationsEnabled by remember(context) {
        mutableStateOf(systemAnimationsEnabled())
    }
    DisposableEffect(context.contentResolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                animationsEnabled = systemAnimationsEnabled()
            }
        }
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return animationsEnabled
}

@Composable
private fun rememberAsteriskColorScheme(resolution: ThemeResolution, keyColor: Color?): ColorScheme {
    when (resolution.colorSource) {
        ThemeColorSource.DvaMeka -> {
            return if (resolution.isDark) DvaMekaDarkColorScheme else DvaMekaLightColorScheme
        }

        ThemeColorSource.SystemDynamic -> {
            val context = LocalContext.current
            val configuration = LocalConfiguration.current
            val systemDynamicScheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                remember(context, configuration, resolution.isDark) {
                    if (resolution.isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                }
            } else {
                if (resolution.isDark) DvaMekaDarkColorScheme else DvaMekaLightColorScheme
            }
            return systemDynamicScheme.copy(
                background = if (resolution.isDark) {
                    lerp(systemDynamicScheme.background, Color.Black, 0.1f)
                } else {
                    lerp(systemDynamicScheme.background, Color.White, 0.3f)
                },
            ).let { scheme -> if (resolution.isDark) scheme.withExpandedContainerRamp() else scheme }
        }

        ThemeColorSource.CustomSeed -> {
            val seed = keyColor?.takeUnless { it == SystemDynamicKeyColor } ?: DefaultSeedColor
            val generatedScheme = rememberDynamicColorScheme(
                seedColor = seed,
                isDark = resolution.isDark,
                style = PaletteStyle.TonalSpot,
                specVersion = ColorSpec.SpecVersion.SPEC_2025,
            )
            return generatedScheme.copy(
                background = if (resolution.isDark) {
                    lerp(generatedScheme.background, Color.Black, 0.1f)
                } else {
                    lerp(generatedScheme.background, Color.White, 0.3f)
                },
            ).let { scheme -> if (resolution.isDark) scheme.withExpandedContainerRamp() else scheme }
        }
    }
}

private fun systemAnimationsEnabled(): Boolean = ValueAnimator.areAnimatorsEnabled()

/**
 * Dark schemes generated from a dark wallpaper compress the neutral ramp:
 * `surfaceContainer` .. `surfaceContainerHighest` can land within a few RGB
 * steps of each other, so a floating bar and the cards behind it end up the
 * same tone. Rebuild the ramp as fixed steps from `surface` toward
 * `onSurface`, close to the Material 3 baseline dark tones (roughly
 * 26 / 33 / 43 / 54), while keeping the scheme's tint.
 */
private fun ColorScheme.withExpandedContainerRamp(): ColorScheme = copy(
    // Lowest must stay below `surface`, otherwise M3's inverted dark hierarchy
    // would put a recessed backdrop above the page.
    surfaceContainerLowest = lerp(surface, Color.Black, 0.10f),
    surfaceContainerLow = lerp(surface, onSurface, 0.06f),
    surfaceContainer = lerp(surface, onSurface, 0.11f),
    surfaceContainerHigh = lerp(surface, onSurface, 0.17f),
    surfaceContainerHighest = lerp(surface, onSurface, 0.23f),
)

@Composable
private fun AsteriskMaterialTheme(
    colorScheme: ColorScheme,
    content: @Composable () -> Unit,
) {
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        shapes = AsteriskShapes,
        typography = AsteriskTypography,
        content = content,
    )
}

@Composable
private fun ThemeTransitionOverlay(
    transitionActive: Boolean,
    transitionProgress: Animatable<Float, AnimationVector1D>,
    startTint: Color,
    endTint: Color,
    content: @Composable () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        content()
        if (transitionActive) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        onDrawBehind {
                            val progress = transitionProgress.value.coerceIn(0f, 1f)
                            val intensity = if (progress <= ThemeSchemeSwitchFraction) {
                                progress / ThemeSchemeSwitchFraction
                            } else {
                                (1f - progress) / (1f - ThemeSchemeSwitchFraction)
                            }
                            drawRect(
                                color = lerp(startTint, endTint, progress),
                                alpha = intensity.coerceIn(0f, 1f) * ThemeTransitionMaxAlpha,
                            )
                        }
                    },
            )
        }
    }
}

@Composable
fun isInDarkTheme(): Boolean = LocalResolvedDarkTheme.current

val KeyColors: List<Color> = listOf(
    Color(0xFF3482FF),
    Color(0xFF36D167),
    Color(0xFF7C4DFF),
    Color(0xFFFFB21D),
    Color(0xFFFF5722),
    Color(0xFFFEDFE1),
    Color(0xFF00BCD4),
    Color(0xFF6F4E37),
)

fun keyColorFor(index: Int): Color? = when {
    index <= SeedIndexDvaMeka -> null
    index == SeedIndexSystemDynamic -> SystemDynamicKeyColor
    else -> KeyColors.getOrNull(index - 2)
}

private val DefaultSeedColor = Color(0xFFFF4D9D)

/** Dialog windows need their own system bar appearance; activity flags do not reach them. */
@Composable
internal fun DialogSystemBarAppearance() {
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: return
    val isDark = isInDarkTheme()
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }
    }
}

@Composable
private fun SystemBarAppearance(
    colorScheme: ColorScheme,
    isDark: Boolean,
) {
    val view = LocalView.current
    if (view.isInEditMode) return
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        window.setBackgroundDrawable(colorScheme.surface.toArgb().toDrawable())
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }
    }
}
