package app.lumen.player.ui

import app.lumen.player.util.L10n
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import com.gpo.yoin.symbols.YoinSymbols

/**
 * 底部迷你播放条（M3 Expressive surface）：
 *
 * - 整条是 `Surface` 的「点击即直达播放页」，圆角用 `shapes.extraLarge`；
 * - 封面由调用方注入共享元素 modifier（迷你条不在页面作用域内，必须用自身的
 *   AnimatedVisibilityScope），这样它和播放页封面是同一个元素；
 * - 播放进度是环绕「播放/暂停」按钮的一圈弧线（不再单占底部一条横线），
 *   和按钮本体一起构成主操作；进度在绘制阶段读取，不触发重组。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun YoinBar(
    modifier: Modifier = Modifier,
    title: String,
    artist: String,
    coverUrl: String,
    playing: Boolean,
    enabled: Boolean,
    /** 封面修饰：由调用方注入共享元素 key（迷你条不在页面作用域内） */
    coverModifier: Modifier = Modifier,
    /** 是否显示进度环（低频状态：有没有歌、时长是否已知） */
    showProgress: Boolean = false,
    /**
     * 进度 0f–1f；null 表示未知/不可用。
     * 用 lambda 而不是 Float：进度环在绘制阶段读取它，
     * 调用方每 250ms 推进的 positionMs 不会让迷你条每秒重组 4 次。
     */
    progressProvider: () -> Float? = { null },
    onOpenPlayer: () -> Unit,
    onToggle: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberLumenHaptics()
    Surface(
        onClick = {
            haptics.navigate()
            onOpenPlayer()
        },
        enabled = enabled,
        shape = MaterialTheme.shapes.extraLarge,
        color = scheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth().padding(horizontal = LumenSizes.s).height(LumenSizes.miniBarHeight),
    ) {
        Row(
            Modifier.fillMaxSize().padding(start = LumenSizes.xs, end = LumenSizes.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (enabled) {
                Box(coverModifier.size(46.dp).clip(MaterialTheme.shapes.medium)) {
                    AsyncImage(
                        model = coverUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.width(LumenSizes.xs))
                // 动效规格必须在组合期取好，transitionSpec 不是 @Composable
                val trackSpatial = MaterialTheme.motionScheme
                    .defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
                val trackFast = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                AnimatedContent(
                    targetState = title,
                    transitionSpec = {
                        // 切换曲目是同类内容替换：横向 spatial + 快速 effects，与全应用同一套节奏
                        (slideInHorizontally(trackSpatial) { it / 3 } + fadeIn(trackFast)) togetherWith
                            (slideOutHorizontally(trackSpatial) { -it / 3 } + fadeOut(trackFast))
                    },
                    label = "track",
                    modifier = Modifier.weight(1f),
                ) { t ->
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            t,
                            style = MaterialTheme.typography.bodyMediumEmphasized,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // 播放/暂停 + 环绕它的一圈进度：横线进度条已去掉，
                // 44dp 按钮外面留 2dp 呼吸位、3dp 弧线，一圈就是这首的进度。
                Box(
                    modifier = Modifier.size(54.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (showProgress) {
                        // 轨道用 onSurface 的低透明度：深浅色、任意封面取色下对比都成立
                        val ringTrack = scheme.onSurface.copy(alpha = 0.16f)
                        val ringProgress = scheme.primary
                        Canvas(Modifier.fillMaxSize()) {
                            // 在绘制阶段读进度：positionMs 每 250ms 变一次，只重绘不重组
                            val fraction = (progressProvider() ?: 0f).coerceIn(0f, 1f)
                            val stroke = 3.dp.toPx()
                            val diameter = size.minDimension - stroke
                            val arcTopLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                            val arcSize = Size(diameter, diameter)
                            val arcStyle = Stroke(width = stroke, cap = StrokeCap.Round)
                            drawArc(
                                color = ringTrack,
                                startAngle = -90f,
                                sweepAngle = 360f,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = arcStyle,
                            )
                            if (fraction > 0f) {
                                drawArc(
                                    color = ringProgress,
                                    startAngle = -90f,
                                    sweepAngle = 360f * fraction,
                                    useCenter = false,
                                    topLeft = arcTopLeft,
                                    size = arcSize,
                                    style = arcStyle,
                                )
                            }
                        }
                    }
                    FilledIconButton(
                        onClick = {
                            // 播放/暂停是主操作：给出 Confirm 级别的确认感
                            haptics.confirm()
                            onToggle()
                        },
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(
                            if (playing) YoinSymbols.PauseFilled else YoinSymbols.PlayFilled,
                            contentDescription = if (playing) L10n.t("暂停") else L10n.t("播放"),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            } else {
                Icon(
                    YoinSymbols.MusicNote,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp).padding(start = LumenSizes.xs),
                )
                Spacer(Modifier.width(LumenSizes.s))
                Column(Modifier.weight(1f)) {
                    Text(
                        L10n.tf("还没有播放", "Nothing playing"),
                        style = MaterialTheme.typography.bodyMediumEmphasized,
                        color = scheme.onSurfaceVariant,
                    )
                    Text(
                        L10n.tf("从专辑里挑一张开始", "Pick an album to start"),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
