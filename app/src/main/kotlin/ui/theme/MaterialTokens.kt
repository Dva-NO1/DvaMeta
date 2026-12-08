package ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val AsteriskShapes = Shapes(
    extraSmall = AsteriskShapeTokens.ExtraSmallContainer,
    small = AsteriskShapeTokens.SmallContainer,
    medium = AsteriskShapeTokens.InnerContainer,
    large = AsteriskShapeTokens.ListCard,
    extraLarge = AsteriskShapeTokens.PageCard,
    largeIncreased = AsteriskShapeTokens.PageCard,
    extraLargeIncreased = AsteriskShapeTokens.HeroContainer,
    extraExtraLarge = AsteriskShapeTokens.HeroContainer,
)

private val BaseTypography = Typography()

/**
 * Sporty esports-telemetry typography built on Material 3 defaults:
 * crisper weights and tightened display/title tracking while preserving system font scaling.
 */
internal val AsteriskTypography = BaseTypography.copy(
    headlineSmall = BaseTypography.headlineSmall.copy(
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.25).sp,
    ),
    titleLarge = BaseTypography.titleLarge.copy(
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.15).sp,
    ),
    titleMedium = BaseTypography.titleMedium.copy(
        fontWeight = FontWeight.SemiBold,
    ),
    labelLarge = BaseTypography.labelLarge.copy(
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.15.sp,
    ),
    labelMedium = BaseTypography.labelMedium.copy(
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.25.sp,
    ),
)

internal object AsteriskShapeTokens {
    val ExtraSmallContainerRadius = 8.dp
    val SmallContainerRadius = 11.dp
    val InnerContainerRadius = 13.dp
    val ListCardRadius = 15.dp
    val PageCardRadius = 17.dp
    val SheetRadius = 20.dp
    val HeroContainerRadius = 20.dp

    val ExtraSmallContainer = RoundedCornerShape(ExtraSmallContainerRadius)
    val SmallContainer = CutCornerShape(
        topStart = SmallContainerRadius,
        bottomEnd = SmallContainerRadius,
        topEnd = 4.dp,
        bottomStart = 4.dp,
    )
    val InnerContainer = RoundedCornerShape(InnerContainerRadius)
    val ListCard = CutCornerShape(
        topStart = ListCardRadius,
        bottomEnd = ListCardRadius,
        topEnd = 5.dp,
        bottomStart = 5.dp,
    )
    val PageCard = CutCornerShape(
        topStart = PageCardRadius,
        bottomEnd = PageCardRadius,
        topEnd = 6.dp,
        bottomStart = 6.dp,
    )
    val HeroContainer = CutCornerShape(
        topStart = HeroContainerRadius,
        bottomEnd = HeroContainerRadius,
        topEnd = 7.dp,
        bottomStart = 7.dp,
    )
    val Sheet = RoundedCornerShape(
        topStart = SheetRadius,
        topEnd = SheetRadius,
    )
    val Pill = CircleShape
}

@Immutable
internal data class AsteriskSpacing(
    val extraSmall: Dp = 4.dp,
    val small: Dp = 8.dp,
    val medium: Dp = 12.dp,
    val large: Dp = 16.dp,
    val largePlus: Dp = 20.dp,
    val extraLarge: Dp = 24.dp,
    val huge: Dp = 32.dp,
)

internal val LocalSpacing = staticCompositionLocalOf { AsteriskSpacing() }
