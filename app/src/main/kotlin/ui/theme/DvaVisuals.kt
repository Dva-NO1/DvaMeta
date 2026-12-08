// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package ui.theme

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Core Overwatch D.Va / MEKA palette constants derived from the DvaMETA artwork.
 * All visual modifiers below rely strictly on zero-allocation `drawWithCache` passes
 * (no real-time blur, no offscreen compositing, no infinite idle animations).
 */
internal object DvaPalette {
    val HotPink = Color(0xFFFF4D9D)
    val NeonSakura = Color(0xFFFF5CA8)
    val DeepMagenta = Color(0xFFCC146C)
    val PlugsuitSky = Color(0xFF6A87CB)
    val MekaHoloCyan = Color(0xFF2FE4FF)
    val MekaSkyCyan = Color(0xFF56C2FF)
    val HeadsetLime = Color(0xFF48E596)

    val AvatarRingBrush: Brush = Brush.linearGradient(
        colors = listOf(HotPink, MekaHoloCyan, HeadsetLime, NeonSakura),
    )

    val DvaSwatchBrush: Brush = Brush.linearGradient(
        colors = listOf(HotPink, NeonSakura, MekaSkyCyan),
    )
}

/**
 * Cached Overwatch D.Va Bunny geometric emblem vector (24dp viewport).
 * Built once and reused across the UI with zero recomposition allocation.
 */
internal val DvaBunnyIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "DvaBunny",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = SolidColor(Color.White),
            pathFillType = PathFillType.EvenOdd,
        ) {
            // Outer silhouette: continuous left ear -> cheeks/chin -> right ear -> crown bridge
            moveTo(11.2f, 9.7f)
            lineTo(8.9f, 2.8f)
            curveTo(8.4f, 1.6f, 6.8f, 1.5f, 5.9f, 2.2f)
            curveTo(5.1f, 2.8f, 5.1f, 3.9f, 5.5f, 5.0f)
            lineTo(7.6f, 10.7f)
            curveTo(5.0f, 11.8f, 3.6f, 13.8f, 3.6f, 16.1f)
            curveTo(3.6f, 19.5f, 7.1f, 21.9f, 12.0f, 21.9f)
            curveTo(16.9f, 21.9f, 20.4f, 19.5f, 20.4f, 16.1f)
            curveTo(20.4f, 13.8f, 19.0f, 11.8f, 16.4f, 10.7f)
            lineTo(18.5f, 5.0f)
            curveTo(18.9f, 3.9f, 18.9f, 2.8f, 18.1f, 2.2f)
            curveTo(17.2f, 1.5f, 15.6f, 1.6f, 15.1f, 2.8f)
            lineTo(12.8f, 9.7f)
            quadTo(12.0f, 9.5f, 11.2f, 9.7f)
            close()
            // Left angled eye cutout
            moveTo(6.9f, 14.1f)
            lineTo(10.4f, 15.3f)
            lineTo(8.0f, 17.6f)
            close()
            // Right angled eye cutout
            moveTo(17.1f, 14.1f)
            lineTo(13.6f, 15.3f)
            lineTo(16.0f, 17.6f)
            close()
            // Nose cutout
            moveTo(10.9f, 17.6f)
            lineTo(13.1f, 17.6f)
            lineTo(12.0f, 19.2f)
            close()
        }
    }.build()
}

/**
 * Builds the D.Va Bunny silhouette [Path] scaled into [boxSize] at ([originX], [originY]).
 * Intended to be called once inside `drawWithCache` so draw frames allocate zero objects.
 */
private fun buildDvaBunnyPath(
    boxSize: Float,
    originX: Float,
    originY: Float,
): Path {
    val s = boxSize / 24f
    fun x(vx: Float): Float = originX + vx * s
    fun y(vy: Float): Float = originY + vy * s

    return Path().apply {
        fillType = PathFillType.EvenOdd
        moveTo(x(11.2f), y(9.7f))
        lineTo(x(8.9f), y(2.8f))
        cubicTo(x(8.4f), y(1.6f), x(6.8f), y(1.5f), x(5.9f), y(2.2f))
        cubicTo(x(5.1f), y(2.8f), x(5.1f), y(3.9f), x(5.5f), y(5.0f))
        lineTo(x(7.6f), y(10.7f))
        cubicTo(x(5.0f), y(11.8f), x(3.6f), y(13.8f), x(3.6f), y(16.1f))
        cubicTo(x(3.6f), y(19.5f), x(7.1f), y(21.9f), x(12.0f), y(21.9f))
        cubicTo(x(16.9f), y(21.9f), x(20.4f), y(19.5f), x(20.4f), y(16.1f))
        cubicTo(x(20.4f), y(13.8f), x(19.0f), y(11.8f), x(16.4f), y(10.7f))
        lineTo(x(18.5f), y(5.0f))
        cubicTo(x(18.9f), y(3.9f), x(18.9f), y(2.8f), x(18.1f), y(2.2f))
        cubicTo(x(17.2f), y(1.5f), x(15.6f), y(1.6f), x(15.1f), y(2.8f))
        lineTo(x(12.8f), y(9.7f))
        quadraticTo(x(12.0f), y(9.5f), x(11.2f), y(9.7f))
        close()
        moveTo(x(6.9f), y(14.1f))
        lineTo(x(10.4f), y(15.3f))
        lineTo(x(8.0f), y(17.6f))
        close()
        moveTo(x(17.1f), y(14.1f))
        lineTo(x(13.6f), y(15.3f))
        lineTo(x(16.0f), y(17.6f))
        close()
        moveTo(x(10.9f), y(17.6f))
        lineTo(x(13.1f), y(17.6f))
        lineTo(x(12.0f), y(19.2f))
        close()
    }
}

/**
 * Static MEKA cockpit HUD backdrop decoration drawn purely in `drawWithCache`:
 * - Subtle diagonal holographic sheen preserving WCAG text contrast
 * - Top 2.dp pink-to-cyan-to-lime esports hairline accent strip
 * - Low-alpha geometric corner HUD brackets
 * - Optional trailing D.Va Bunny emblem watermark
 */
internal fun Modifier.dvaMekaHeroDecoration(
    accentStart: Color,
    accentEnd: Color,
    contentColor: Color,
    showWatermark: Boolean = true,
): Modifier = drawWithCache {
    val sheenBrush = Brush.linearGradient(
        colors = listOf(
            Color.Transparent,
            accentEnd.copy(alpha = 0.14f),
            accentStart.copy(alpha = 0.08f),
        ),
        start = Offset.Zero,
        end = Offset(size.width, size.height),
    )
    val topBarHeightPx = 2.dp.toPx()
    val topBarInsetPx = 18.dp.toPx().coerceAtMost(size.width * 0.2f)
    val topBarBrush = Brush.horizontalGradient(
        colors = listOf(
            accentStart.copy(alpha = 0.0f),
            accentStart.copy(alpha = 0.85f),
            accentEnd.copy(alpha = 0.90f),
            DvaPalette.HeadsetLime.copy(alpha = 0.80f),
            DvaPalette.HeadsetLime.copy(alpha = 0.0f),
        ),
        startX = topBarInsetPx,
        endX = (size.width - topBarInsetPx).coerceAtLeast(topBarInsetPx + 1f),
    )
    val bracketColor = contentColor.copy(alpha = 0.22f)
    val bracketStroke = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round)
    val bracketInset = 9.dp.toPx()
    val bracketLen = 8.dp.toPx()
    val bracketsPath = Path().apply {
        // Top-start L bracket
        moveTo(bracketInset, bracketInset + bracketLen)
        lineTo(bracketInset, bracketInset)
        lineTo(bracketInset + bracketLen, bracketInset)
        // Bottom-end L bracket
        val rx = size.width - bracketInset
        val by = size.height - bracketInset
        moveTo(rx - bracketLen, by)
        lineTo(rx, by)
        lineTo(rx, by - bracketLen)
    }
    val watermarkColor = contentColor.copy(alpha = 0.09f)
    val watermarkPath = if (showWatermark && size.height > 0f) {
        val markSize = (size.height * 0.96f).coerceIn(52.dp.toPx(), 92.dp.toPx())
        buildDvaBunnyPath(
            boxSize = markSize,
            originX = size.width - markSize * 0.84f,
            originY = (size.height - markSize) * 0.5f + 4.dp.toPx(),
        )
    } else {
        null
    }

    onDrawBehind {
        drawRect(brush = sheenBrush)
        watermarkPath?.let { path ->
            drawPath(path = path, color = watermarkColor)
        }
        drawPath(
            path = bracketsPath,
            color = bracketColor,
            style = bracketStroke,
        )
        drawRect(
            brush = topBarBrush,
            topLeft = Offset(topBarInsetPx, 0f),
            size = Size(
                width = (size.width - topBarInsetPx * 2f).coerceAtLeast(0f),
                height = topBarHeightPx,
            ),
        )
    }
}

/**
 * Crisp 1.dp MEKA telemetry hairline border drawn via zero-alloc `drawWithCache`.
 * Selected cards get a D.Va pink-to-cyan gradient border; idle cards get a subtle
 * slate hairline that frames surfaces cleanly in both Dark and Light themes.
 */
internal fun Modifier.dvaCardBorder(
    selected: Boolean,
    primaryColor: Color,
    secondaryColor: Color,
    outlineColor: Color,
    cornerRadius: Dp = AsteriskShapeTokens.PageCardRadius,
    strokeWidth: Dp = if (selected) 1.5.dp else 1.dp,
): Modifier = drawWithCache {
    val strokePx = strokeWidth.toPx()
    val halfStroke = strokePx / 2f
    val radiusPx = (cornerRadius.toPx() - halfStroke).coerceAtLeast(0f)
    val corner = CornerRadius(radiusPx, radiusPx)
    val rectTopLeft = Offset(halfStroke, halfStroke)
    val rectSize = Size(
        width = (size.width - strokePx).coerceAtLeast(0f),
        height = (size.height - strokePx).coerceAtLeast(0f),
    )
    val stroke = Stroke(width = strokePx)
    val brush = if (selected) {
        Brush.linearGradient(
            colors = listOf(primaryColor, secondaryColor),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
    } else {
        SolidColor(outlineColor)
    }
    onDrawWithContent {
        drawContent()
        drawRoundRect(
            brush = brush,
            topLeft = rectTopLeft,
            size = rectSize,
            cornerRadius = corner,
            style = stroke,
        )
    }
}

/**
 * Full-width MEKA pink-cyan-lime hairline beam along the top edge of docked consoles and command bars.
 */
internal fun Modifier.dvaTopBeam(
    primaryColor: Color,
    secondaryColor: Color,
    thickness: Dp = 1.5.dp,
): Modifier = drawWithCache {
    val h = thickness.toPx()
    val brush = Brush.horizontalGradient(
        colors = listOf(
            primaryColor.copy(alpha = 0.85f),
            secondaryColor.copy(alpha = 0.90f),
            DvaPalette.HeadsetLime.copy(alpha = 0.70f),
            primaryColor.copy(alpha = 0.85f),
        ),
    )
    onDrawWithContent {
        drawContent()
        drawRect(
            brush = brush,
            topLeft = Offset.Zero,
            size = Size(size.width, h),
        )
    }
}

/**
 * Crisp left-edge vertical telemetry status bar (used on MEKA node tiles and active profile deck).
 */
internal fun Modifier.dvaLeadingStatusBar(
    color: Color,
    width: Dp = 3.5.dp,
    verticalInset: Dp = 10.dp,
): Modifier = drawWithCache {
    val w = width.toPx()
    val inset = verticalInset.toPx().coerceAtMost(size.height * 0.25f)
    val corner = CornerRadius(w / 2f, w / 2f)
    val topLeft = Offset(0f, inset)
    val barSize = Size(w, (size.height - inset * 2f).coerceAtLeast(0f))
    onDrawWithContent {
        drawContent()
        drawRoundRect(
            color = color,
            topLeft = topLeft,
            size = barSize,
            cornerRadius = corner,
        )
    }
}

/**
 * Tab 2 ("分流" / App Routing) icon — Overwatch D.Va Micro Missiles split-stream glyph:
 * MEKA launch diamond at the base bifurcating into twin angled missile darts.
 */
internal val DvaMicroMissilesRouteIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "DvaMicroMissilesRoute",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        // Split trajectory streams
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2.1f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(12.0f, 18.2f)
            lineTo(12.0f, 12.6f)
            lineTo(6.6f, 7.0f)
            moveTo(12.0f, 12.6f)
            lineTo(17.4f, 7.0f)
        }
        // Left Micro-Missile warhead dart (pointing top-left)
        path(fill = SolidColor(Color.White)) {
            moveTo(3.4f, 3.6f)
            lineTo(9.4f, 4.4f)
            lineTo(7.1f, 6.8f)
            lineTo(4.7f, 9.2f)
            close()
        }
        // Right Micro-Missile warhead dart (pointing top-right)
        path(fill = SolidColor(Color.White)) {
            moveTo(20.6f, 3.6f)
            lineTo(19.3f, 9.2f)
            lineTo(16.9f, 6.8f)
            lineTo(14.6f, 4.4f)
            close()
        }
        // MEKA diamond launch hub + tiny bunny-ear stabilizer notches
        path(fill = SolidColor(Color.White)) {
            moveTo(12.0f, 16.4f)
            lineTo(14.8f, 19.2f)
            lineTo(12.0f, 22.0f)
            lineTo(9.2f, 19.2f)
            close()
        }
        // Subtle targeting reticle pips flanking the junction
        path(fill = SolidColor(Color.White)) {
            moveTo(6.0f, 13.0f)
            lineTo(8.3f, 13.0f)
            lineTo(7.6f, 14.5f)
            lineTo(5.3f, 14.5f)
            close()
            moveTo(18.0f, 13.0f)
            lineTo(15.7f, 13.0f)
            lineTo(16.4f, 14.5f)
            lineTo(18.7f, 14.5f)
            close()
        }
    }.build()
}

/**
 * Tab 3 ("节点" / Nodes) icon — Overwatch D.Va MEKA Boosters / Defense Matrix relay glyph:
 * hexagonal MEKA core flanked by twin aerospace thruster wing chevrons and bottom jet arc.
 */
internal val DvaBoostersNodeIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "DvaBoostersNode",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        // Hollow hexagonal MEKA relay frame + inner diamond core
        path(
            fill = SolidColor(Color.White),
            pathFillType = PathFillType.EvenOdd,
        ) {
            // Outer hexagon
            moveTo(12.0f, 3.0f)
            lineTo(17.6f, 6.2f)
            lineTo(17.6f, 12.6f)
            lineTo(12.0f, 15.8f)
            lineTo(6.4f, 12.6f)
            lineTo(6.4f, 6.2f)
            close()
            // Inner hexagon cutout
            moveTo(12.0f, 5.4f)
            lineTo(15.4f, 7.4f)
            lineTo(15.4f, 11.4f)
            lineTo(12.0f, 13.4f)
            lineTo(8.6f, 11.4f)
            lineTo(8.6f, 7.4f)
            close()
            // Center glowing diamond core
            moveTo(12.0f, 7.6f)
            lineTo(13.8f, 9.4f)
            lineTo(12.0f, 11.2f)
            lineTo(10.2f, 9.4f)
            close()
        }
        // Left & right MEKA booster stabilizer wings + lower thrust chevron
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2.0f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            // Left wing chevron
            moveTo(4.7f, 6.8f)
            lineTo(2.2f, 9.4f)
            lineTo(4.7f, 12.0f)
            // Right wing chevron
            moveTo(19.3f, 6.8f)
            lineTo(21.8f, 9.4f)
            lineTo(19.3f, 12.0f)
            // Lower booster jet chevron
            moveTo(7.0f, 17.3f)
            lineTo(12.0f, 20.8f)
            lineTo(17.0f, 17.3f)
        }
    }.build()
}

/**
 * Tab 4 ("配置" / Vault) icon — Overwatch D.Va MEKA Tactical Data Cartridge:
 * chamfered config module crowned with twin signature D.Va bunny-ear tabs and etched config rows.
 */
internal val DvaMekaVaultIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "DvaMekaVault",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = SolidColor(Color.White),
            pathFillType = PathFillType.EvenOdd,
        ) {
            // Chamfered cartridge body with twin top bunny-ear tabs
            moveTo(5.6f, 5.2f)
            lineTo(7.2f, 2.2f)
            lineTo(9.4f, 2.2f)
            lineTo(10.3f, 5.2f)
            lineTo(13.7f, 5.2f)
            lineTo(14.6f, 2.2f)
            lineTo(16.8f, 2.2f)
            lineTo(18.4f, 5.2f)
            lineTo(19.6f, 6.4f)
            lineTo(19.6f, 18.6f)
            lineTo(16.4f, 21.8f)
            lineTo(4.4f, 21.8f)
            lineTo(4.4f, 6.4f)
            close()
            // Carved config data line 1
            moveTo(7.5f, 9.2f)
            lineTo(16.5f, 9.2f)
            lineTo(16.5f, 11.0f)
            lineTo(7.5f, 11.0f)
            close()
            // Carved config data line 2
            moveTo(7.5f, 13.0f)
            lineTo(14.6f, 13.0f)
            lineTo(14.6f, 14.8f)
            lineTo(7.5f, 14.8f)
            close()
            // Carved config data line 3 (short chip tag)
            moveTo(7.5f, 16.8f)
            lineTo(11.8f, 16.8f)
            lineTo(11.8f, 18.6f)
            lineTo(7.5f, 18.6f)
            close()
        }
    }.build()
}

/**
 * Tab 5 ("设置" / Settings) icon — Overwatch D.Va Pilot Headset + MEKA Hex Tuning Core:
 * iconic arched D.Va headphones with twin triangular ear-fins framing a central hex mech nut.
 */
internal val DvaHeadsetSettingsIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "DvaHeadsetSettings",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        // Arched pilot headband
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2.1f,
            strokeLineCap = StrokeCap.Round,
        ) {
            moveTo(4.4f, 12.6f)
            curveTo(4.4f, 6.4f, 7.6f, 3.2f, 12.0f, 3.2f)
            curveTo(16.4f, 3.2f, 19.6f, 6.4f, 19.6f, 12.6f)
        }
        // Left & right D.Va triangular headset ear-cups with angled upper fins
        path(fill = SolidColor(Color.White)) {
            // Left ear-cup + upper fin
            moveTo(2.4f, 11.2f)
            lineTo(4.2f, 7.8f)
            lineTo(6.1f, 10.6f)
            lineTo(6.4f, 17.6f)
            lineTo(3.8f, 18.2f)
            lineTo(2.1f, 15.0f)
            close()
            // Right ear-cup + upper fin
            moveTo(21.6f, 11.2f)
            lineTo(19.8f, 7.8f)
            lineTo(17.9f, 10.6f)
            lineTo(17.6f, 17.6f)
            lineTo(20.2f, 18.2f)
            lineTo(21.9f, 15.0f)
            close()
        }
        // Central MEKA hexagonal tuning gear core
        path(
            fill = SolidColor(Color.White),
            pathFillType = PathFillType.EvenOdd,
        ) {
            moveTo(12.0f, 10.4f)
            lineTo(15.7f, 12.5f)
            lineTo(15.7f, 16.9f)
            lineTo(12.0f, 19.0f)
            lineTo(8.3f, 16.9f)
            lineTo(8.3f, 12.5f)
            close()
            moveTo(12.0f, 12.9f)
            lineTo(13.7f, 14.7f)
            lineTo(12.0f, 16.5f)
            lineTo(10.3f, 14.7f)
            close()
        }
    }.build()
}

/**
 * Zero-allocation Overwatch Ultimate Meter segmented radial gauge drawn around the 86dp MEKA
 * reactor button: soft radial aura glow, crisp luminous 12-segment HUD ring, and 4 cardinal ticks.
 */
internal fun Modifier.dvaUltChargeRing(
    active: Boolean,
    primaryColor: Color,
    secondaryColor: Color,
    idleColor: Color,
): Modifier = drawWithCache {
    val ringStrokePx = (if (active) 3.4.dp else 2.6.dp).toPx()
    val inset = ringStrokePx / 2f + 1.5.dp.toPx()
    val arcSize = Size(
        width = (size.width - inset * 2f).coerceAtLeast(0f),
        height = (size.height - inset * 2f).coerceAtLeast(0f),
    )
    val arcTopLeft = Offset(inset, inset)
    val arcStroke = Stroke(width = ringStrokePx, cap = StrokeCap.Butt)
    val cx = size.width / 2f
    val cy = size.height / 2f
    val outerR = size.minDimension / 2f
    val haloBrush = Brush.radialGradient(
        colors = if (active) {
            listOf(
                primaryColor.copy(alpha = 0.42f),
                secondaryColor.copy(alpha = 0.22f),
                Color.Transparent,
            )
        } else {
            listOf(
                primaryColor.copy(alpha = 0.26f),
                secondaryColor.copy(alpha = 0.14f),
                Color.Transparent,
            )
        },
        center = Offset(cx, cy),
        radius = outerR * 1.15f,
    )
    val activeBrush = Brush.sweepGradient(
        colors = listOf(DvaPalette.HotPink, DvaPalette.MekaHoloCyan, DvaPalette.HeadsetLime, DvaPalette.HotPink),
    )
    val readyBrush = Brush.sweepGradient(
        colors = listOf(primaryColor, secondaryColor, primaryColor),
    )
    val tickStrokePx = 1.8.dp.toPx()
    val tickLen = 4.dp.toPx()

    onDrawBehind {
        drawCircle(brush = haloBrush, radius = outerR * 1.12f, center = Offset(cx, cy))
        val segmentCount = 12
        val gapDeg = 5.5f
        val sweepDeg = (360f / segmentCount) - gapDeg
        for (i in 0 until segmentCount) {
            val startAngle = -90f + i * (360f / segmentCount) + gapDeg / 2f
            val brush = when {
                active -> activeBrush
                i % 2 == 0 -> readyBrush
                else -> SolidColor(idleColor.copy(alpha = 0.72f))
            }
            drawArc(
                brush = brush,
                startAngle = startAngle,
                sweepAngle = sweepDeg,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = arcStroke,
            )
        }
        // 4 crisp Overwatch cardinal reticle ticks
        val tickColor = if (active) DvaPalette.HeadsetLime else secondaryColor
        for (k in 0 until 4) {
            val rad = k * (PI / 2.0)
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            drawLine(
                color = tickColor,
                start = Offset(cx + cosA * (outerR - tickLen), cy + sinA * (outerR - tickLen)),
                end = Offset(cx + cosA * outerR, cy + sinA * outerR),
                strokeWidth = tickStrokePx,
                cap = StrokeCap.Round,
            )
        }
    }
}

/**
 * Tiny signature D.Va pink cheek-mark whisker stripes (`//`) for section headers & brand accents.
 * Zero-allocation `drawWithCache` vector micro-emblem.
 */
@Composable
internal fun DvaCheekMarks(
    modifier: Modifier = Modifier,
    color: Color = DvaPalette.NeonSakura,
    secondaryColor: Color = DvaPalette.MekaSkyCyan,
) {
    Spacer(
        modifier = modifier
            .size(width = 14.dp, height = 10.dp)
            .drawWithCache {
                val w = size.width
                val h = size.height
                val stripe1 = Path().apply {
                    moveTo(w * 0.22f, h)
                    lineTo(w * 0.44f, 0f)
                    lineTo(w * 0.62f, 0f)
                    lineTo(w * 0.40f, h)
                    close()
                }
                val stripe2 = Path().apply {
                    moveTo(w * 0.58f, h)
                    lineTo(w * 0.80f, 0f)
                    lineTo(w * 0.98f, 0f)
                    lineTo(w * 0.76f, h)
                    close()
                }
                onDrawBehind {
                    drawPath(stripe1, color = color)
                    drawPath(stripe2, color = secondaryColor)
                }
            },
    )
}
