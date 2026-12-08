// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package ui.charts

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp

/**
 * Draws [values] (`0f..1f`, `NaN` = no sample) as a smoothed line plus a decorative gradient area.
 *
 * The area is purely visual: it runs from the line down to the baseline and fades to transparent, so
 * it never changes what the line says or how the axis is laid out.
 */
fun DrawScope.drawSmoothAreaLine(
    values: FloatArray,
    color: Color,
    strokeWidth: Float,
    areaAlpha: Float = 0.34f,
) {
    if (values.size < 2 || size.width <= 0f || size.height <= 0f) return
    val scratch = SmoothAreaLineScratchPool.get() ?: SmoothAreaLineScratch().also(SmoothAreaLineScratchPool::set)
    val stroke = scratch.strokeFor(strokeWidth)
    val step = size.width / (values.size - 1)
    val height = size.height

    var index = 0
    while (index < values.size) {
        if (values[index].isNaN()) {
            index += 1
            continue
        }
        var last = index
        while (last + 1 < values.size && !values[last + 1].isNaN()) last += 1
        if (last == index) {
            // A single sample has no line to draw; mark it with a dot so a lone reading is visible.
            drawCircle(
                color = color,
                radius = strokeWidth,
                center = Offset(
                    x = step * index,
                    y = sampleY(values[index], height),
                ),
            )
        } else {
            val line = scratch.linePath.apply { rewind() }
            val minY = buildSmoothedSegmentPath(
                path = line,
                values = values,
                startIndex = index,
                endIndex = last,
                step = step,
                height = height,
            )
            val area = scratch.areaPath.apply {
                rewind()
                addPath(line)
                lineTo(step * last, height)
                lineTo(step * index, height)
                close()
            }
            // Anchor the fade at the series' own crest so a low series still shows a fill.
            val fillBrush = scratch.brushFor(color, areaAlpha, minY, height)
            drawPath(path = area, brush = fillBrush)
            drawPath(path = line, color = color, style = stroke)
        }
        index = last + 1
    }
}

/**
 * Cached `drawWithCache` variant for two smooth area curves sharing one plot canvas. Paths,
 * gradient brushes, and the stroke are built only when [primaryValues], [secondaryValues], colors,
 * or canvas size change, eliminating per-frame allocations during scrolling.
 */
internal fun Modifier.drawDualSmoothAreaLines(
    primaryValues: FloatArray,
    primaryColor: Color,
    secondaryValues: FloatArray,
    secondaryColor: Color,
    strokeWidth: Dp,
    areaAlpha: Float = 0.34f,
): Modifier = drawWithCache {
    val strokePx = strokeWidth.toPx()
    val stroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val primaryLayers = buildCachedSeries(primaryValues, primaryColor, areaAlpha, size)
    val secondaryLayers = buildCachedSeries(secondaryValues, secondaryColor, areaAlpha, size)
    onDrawBehind {
        primaryLayers.draw(this, primaryColor, strokePx, stroke)
        secondaryLayers.draw(this, secondaryColor, strokePx, stroke)
    }
}

private class CachedAreaSegment(
    val linePath: Path,
    val areaPath: Path,
    val fillBrush: Brush,
)

private class CachedAreaSeries(
    val segments: List<CachedAreaSegment>,
    val dots: List<Offset>,
) {
    fun draw(scope: DrawScope, color: Color, dotRadius: Float, stroke: Stroke) {
        for (i in segments.indices) {
            val segment = segments[i]
            scope.drawPath(path = segment.areaPath, brush = segment.fillBrush)
            scope.drawPath(path = segment.linePath, color = color, style = stroke)
        }
        for (i in dots.indices) {
            scope.drawCircle(color = color, radius = dotRadius, center = dots[i])
        }
    }

    companion object {
        val Empty = CachedAreaSeries(emptyList(), emptyList())
    }
}

private fun buildCachedSeries(
    values: FloatArray,
    color: Color,
    areaAlpha: Float,
    size: Size,
): CachedAreaSeries {
    if (values.size < 2 || size.width <= 0f || size.height <= 0f) return CachedAreaSeries.Empty
    val step = size.width / (values.size - 1)
    val height = size.height
    var segments: MutableList<CachedAreaSegment>? = null
    var dots: MutableList<Offset>? = null

    var index = 0
    while (index < values.size) {
        if (values[index].isNaN()) {
            index += 1
            continue
        }
        var last = index
        while (last + 1 < values.size && !values[last + 1].isNaN()) last += 1
        if (last == index) {
            (dots ?: mutableListOf<Offset>().also { dots = it }).add(
                Offset(x = step * index, y = sampleY(values[index], height)),
            )
        } else {
            val line = Path()
            val minY = buildSmoothedSegmentPath(
                path = line,
                values = values,
                startIndex = index,
                endIndex = last,
                step = step,
                height = height,
            )
            val area = Path().apply {
                addPath(line)
                lineTo(step * last, height)
                lineTo(step * index, height)
                close()
            }
            val brush = Brush.verticalGradient(
                0f to color.copy(alpha = areaAlpha),
                1f to color.copy(alpha = 0f),
                startY = minY,
                endY = height,
            )
            (segments ?: mutableListOf<CachedAreaSegment>().also { segments = it }).add(
                CachedAreaSegment(line, area, brush),
            )
        }
        index = last + 1
    }
    return if (segments == null && dots == null) {
        CachedAreaSeries.Empty
    } else {
        CachedAreaSeries(segments ?: emptyList(), dots ?: emptyList())
    }
}

private fun sampleY(rawValue: Float, height: Float): Float =
    height - rawValue.coerceIn(0f, 1f) * height

/**
 * Populates [path] with a Catmull-Rom cubic Bézier curve for `values[startIndex..endIndex]` and
 * returns the minimum y coordinate along the segment without allocating intermediate point lists.
 */
private fun buildSmoothedSegmentPath(
    path: Path,
    values: FloatArray,
    startIndex: Int,
    endIndex: Int,
    step: Float,
    height: Float,
): Float {
    val firstX = step * startIndex
    val firstY = sampleY(values[startIndex], height)
    path.moveTo(firstX, firstY)
    var minY = firstY
    if (endIndex - startIndex == 1) {
        val nextY = sampleY(values[endIndex], height)
        if (nextY < minY) minY = nextY
        path.lineTo(step * endIndex, nextY)
        return minY
    }
    for (i in startIndex until endIndex) {
        val i0 = (i - 1).coerceAtLeast(startIndex)
        val i1 = i
        val i2 = i + 1
        val i3 = (i + 2).coerceAtMost(endIndex)

        val x0 = step * i0
        val y0 = sampleY(values[i0], height)
        val x1 = step * i1
        val y1 = sampleY(values[i1], height)
        val x2 = step * i2
        val y2 = sampleY(values[i2], height)
        val x3 = step * i3
        val y3 = sampleY(values[i3], height)

        if (y2 < minY) minY = y2

        val c1x = x1 + (x2 - x0) / 6f
        val c1y = (y1 + (y2 - y0) / 6f).coerceIn(0f, height)
        val c2x = x2 - (x3 - x1) / 6f
        val c2y = (y2 - (y3 - y1) / 6f).coerceIn(0f, height)
        path.cubicTo(c1x, c1y, c2x, c2y, x2, y2)
    }
    return minY
}

private class SmoothAreaLineScratch {
    val linePath = Path()
    val areaPath = Path()

    private var cachedStrokeWidth = Float.NaN
    private var cachedStroke: Stroke? = null

    private var cachedBrushColor = Color.Unspecified
    private var cachedBrushAlpha = Float.NaN
    private var cachedBrushStartY = Float.NaN
    private var cachedBrushEndY = Float.NaN
    private var cachedBrush: Brush? = null

    fun strokeFor(width: Float): Stroke {
        val existing = cachedStroke
        if (existing != null && cachedStrokeWidth == width) return existing
        return Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round).also {
            cachedStrokeWidth = width
            cachedStroke = it
        }
    }

    fun brushFor(color: Color, areaAlpha: Float, startY: Float, endY: Float): Brush {
        val existing = cachedBrush
        if (
            existing != null &&
            cachedBrushColor == color &&
            cachedBrushAlpha == areaAlpha &&
            cachedBrushStartY == startY &&
            cachedBrushEndY == endY
        ) {
            return existing
        }
        return Brush.verticalGradient(
            0f to color.copy(alpha = areaAlpha),
            1f to color.copy(alpha = 0f),
            startY = startY,
            endY = endY,
        ).also {
            cachedBrushColor = color
            cachedBrushAlpha = areaAlpha
            cachedBrushStartY = startY
            cachedBrushEndY = endY
            cachedBrush = it
        }
    }
}

private val SmoothAreaLineScratchPool = ThreadLocal<SmoothAreaLineScratch>()
