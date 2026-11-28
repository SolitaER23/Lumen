package app.lumen.player.ui.lyrics

import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * 四条边的渐隐（源自 utpal-barman/music-lyrics-android，Apache-2.0）。
 * 用 BlendMode.DstIn 把内容自身的 alpha 按渐变擦掉，得到 Apple Music 歌词区的淡出边缘。
 */
@Immutable
data class FadingEdges(
    val start: Dp = 0.dp,
    val top: Dp = 0.dp,
    val end: Dp = 0.dp,
    val bottom: Dp = 0.dp,
) {
    companion object {
        val None = FadingEdges()
    }
}

internal fun Modifier.fadingEdges(
    edges: FadingEdges,
    gradientStartAlpha: Float = 1f,
    gradientEndAlpha: Float = 0f,
): Modifier = if (edges != FadingEdges.None) {
    this.fadingEdges(
        startEdgeLength = edges.start,
        topEdgeLength = edges.top,
        endEdgeLength = edges.end,
        bottomEdgeLength = edges.bottom,
        gradientStartAlpha = gradientStartAlpha,
        gradientEndAlpha = gradientEndAlpha,
    )
} else {
    this
}

internal fun Modifier.fadingEdges(
    startEdgeLength: Dp,
    topEdgeLength: Dp,
    endEdgeLength: Dp,
    bottomEdgeLength: Dp,
    gradientStartAlpha: Float = 1f,
    gradientEndAlpha: Float = 0f,
): Modifier = composed {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val density = LocalDensity.current
    val startEdgeLengthPx = with(density) { startEdgeLength.toPx() }
    val topEdgeLengthPx = with(density) { topEdgeLength.toPx() }
    val endEdgeLengthPx = with(density) { endEdgeLength.toPx() }
    val bottomEdgeLengthPx = with(density) { bottomEdgeLength.toPx() }

    // 用 Offscreen 离屏缓冲让 DstIn 只擦自己的内容。
    // 上游原本用 alpha = 0.99f 来"逼"出图层，但滚动时硬件层会只重绘部分区域，
    // 真机上表现为歌词区域出现块状残留（错帧），换成显式 Offscreen 更稳。
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
            // 透明 → 黑
            val colorsT2B = listOf(
                Color.Black.copy(alpha = gradientEndAlpha),
                Color.Black.copy(alpha = gradientStartAlpha),
            )
            // 黑 → 透明
            val colorsB2T = colorsT2B.reversed()

            val width = size.width
            val height = size.height
            val startBrush = if (isRtl) {
                Brush.horizontalGradient(colors = colorsB2T, startX = width - startEdgeLengthPx, endX = width)
            } else {
                Brush.horizontalGradient(colors = colorsT2B, startX = 0f, endX = startEdgeLengthPx)
            }
            val endBrush = if (isRtl) {
                Brush.horizontalGradient(colors = colorsT2B, startX = 0f, endX = endEdgeLengthPx)
            } else {
                Brush.horizontalGradient(colors = colorsB2T, startX = width - endEdgeLengthPx, endX = width)
            }
            val topBrush = Brush.verticalGradient(colors = colorsT2B, startY = 0f, endY = topEdgeLengthPx)
            val bottomBrush = Brush.verticalGradient(colors = colorsB2T, startY = height - bottomEdgeLengthPx, endY = height)

            onDrawWithContent {
                drawContent()
                if (startEdgeLengthPx > 0) {
                    val s = Size(startEdgeLengthPx, height)
                    drawRect(
                        startBrush,
                        topLeft = if (isRtl) Offset(0f, width - startEdgeLengthPx) else Offset(0f, 0f),
                        size = s,
                        blendMode = BlendMode.DstIn,
                    )
                }
                if (endEdgeLengthPx > 0) {
                    val s = Size(endEdgeLengthPx, height)
                    drawRect(
                        brush = endBrush,
                        topLeft = Offset(if (isRtl) 0f else width - endEdgeLengthPx, 0f),
                        size = s,
                        blendMode = BlendMode.DstIn,
                    )
                }
                if (topEdgeLengthPx > 0) {
                    drawRect(
                        brush = topBrush,
                        topLeft = Offset(0f, 0f),
                        size = Size(width, topEdgeLengthPx),
                        blendMode = BlendMode.DstIn,
                    )
                }
                if (bottomEdgeLengthPx > 0) {
                    drawRect(
                        brush = bottomBrush,
                        topLeft = Offset(0f, height - bottomEdgeLengthPx),
                        size = Size(width, bottomEdgeLengthPx),
                        blendMode = BlendMode.DstIn,
                    )
                }
            }
        }
}