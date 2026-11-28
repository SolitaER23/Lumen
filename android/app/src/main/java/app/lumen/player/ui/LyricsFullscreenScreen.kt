package app.lumen.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.lumen.player.data.LyricLine
import app.lumen.player.ui.lyrics.FadingEdges
import app.lumen.player.ui.lyrics.LyricsView
import app.lumen.player.ui.lyrics.hasLyricsTimeline
import app.lumen.player.ui.lyrics.rememberLyricsModel
import app.lumen.player.ui.lyrics.rememberLyricsViewState
import app.lumen.player.util.L10n
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * 全屏歌词页（Apple Music 风格）。
 *
 * 歌词渲染用从 utpal-barman/music-lyrics-android 移植的 [LyricsView]：
 * 当前行放大高亮、换行时整块歌词平滑上移、上下边缘渐隐、点行跳转。
 *
 * 与播放页的分工：
 * - 播放页保留原来的内联歌词区（常驻，逐行滚动）；
 * - 这里只做"沉浸式全屏"：曲名/艺人 + 歌词 + 进度与控制，返回即回到播放页。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LyricsFullscreenScreen(
    title: String,
    artist: String,
    lyrics: List<LyricLine>?,
    lyricsLoading: Boolean,
    positionProvider: () -> Long = { 0L },
    durationMs: Long = 0L,
    playing: Boolean = false,
    onBack: () -> Unit = {},
    onToggle: () -> Unit = {},
    onPrev: () -> Unit = {},
    onNext: () -> Unit = {},
    onSeek: (Long) -> Unit = {},
    onSeekPlay: (Long) -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberLumenHaptics()
    val timeline = remember(lyrics) { lyrics?.hasLyricsTimeline() == true }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = LumenSizes.xs, vertical = LumenSizes.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    haptics.tap()
                    onBack()
                },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    YoinSymbols.Back,
                    contentDescription = L10n.t("返回"),
                    tint = scheme.onSurface,
                )
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = LumenSizes.xs),
            ) {
                Text(
                    title.ifBlank { L10n.t("未在播放") },
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (artist.isNotBlank()) {
                    Text(
                        artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = {
                    haptics.toggle(false)
                    onBack()
                },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    YoinSymbols.Lyrics,
                    contentDescription = L10n.t("收起歌词"),
                    tint = scheme.primary,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                lyricsLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LumenLoading()
                }
                lyrics.isNullOrEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            YoinSymbols.Lyrics,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.size(32.dp),
                        )
                        Spacer(Modifier.height(LumenSizes.xs))
                        Text(
                            L10n.t("这首歌没有歌词"),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> FullLyricsBody(
                    lines = lyrics,
                    timeline = timeline,
                    positionProvider = positionProvider,
                    onSeekPlay = onSeekPlay,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        FullLyricsControls(
            positionProvider = positionProvider,
            durationMs = durationMs,
            playing = playing,
            onToggle = onToggle,
            onPrev = onPrev,
            onNext = onNext,
            onSeek = onSeek,
        )
    }
}

/**
 * 歌词本体：有时间轴时按播放位置推进高亮；纯文本歌词只排布、不高亮、不跳转
 * （否则点任何一行都会 seek 到 0）。
 */
@Composable
private fun FullLyricsBody(
    lines: List<LyricLine>,
    timeline: Boolean,
    positionProvider: () -> Long,
    onSeekPlay: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val model = rememberLyricsModel(lines)
    val initialPosition: (() -> Long)? = if (timeline) ({ positionProvider() }) else null
    val state = rememberLyricsViewState(model, initialPositionMs = initialPosition)

    if (timeline) {
        LaunchedEffect(state) {
            snapshotFlow { positionProvider() }
                .distinctUntilChanged()
                .collect { state.sync(it) }
        }
    }

    LyricsView(
        state = state,
        modifier = modifier,
        activeColor = MaterialTheme.colorScheme.primary,
        inactiveColor = MaterialTheme.colorScheme.onSurface,
        fontSize = 26.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 1.3.em,
        fadingEdges = FadingEdges(top = 72.dp, bottom = 56.dp),
        anchorFraction = 0.30f,
        inactiveAlpha = if (timeline) 0.35f else 0.8f,
        onLineClick = if (timeline) {
            { index -> onSeekPlay(lines[index].startMs.coerceAtLeast(0L)) }
        } else {
            null
        },
    )
}

/**
 * 底部播放控制。
 *
 * 进度只在 [FullLyricsControls] 内部读取：位置每 250ms 变一次，
 * 这样只重组这一小块，歌词视图不受影响。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FullLyricsControls(
    positionProvider: () -> Long,
    durationMs: Long,
    playing: Boolean,
    onToggle: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberLumenHaptics()
    val known = durationMs > 0L
    val positionMs = positionProvider()
    val progress = if (known) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    val shown = scrubbing ?: progress

    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = LumenSizes.l, end = LumenSizes.l, top = LumenSizes.xs, bottom = LumenSizes.s),
    ) {
        Slider(
            value = shown,
            onValueChange = { scrubbing = it },
            onValueChangeFinished = {
                val f = scrubbing
                if (f != null && known) onSeek((f * durationMs).toLong())
                scrubbing = null
            },
            enabled = known,
            modifier = Modifier.fillMaxWidth(),
            colors = SliderDefaults.colors(
                thumbColor = scheme.primary,
                activeTrackColor = scheme.primary,
                inactiveTrackColor = scheme.surfaceContainerHighest,
            ),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = LumenSizes.xs)) {
            Text(
                formatTime(if (known) (shown * durationMs).toLong() else positionMs),
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Text(
                if (known) "-" + formatTime(durationMs - positionMs) else "--:--",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(LumenSizes.m))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    haptics.tap()
                    onPrev()
                },
                modifier = Modifier.size(56.dp),
            ) {
                Icon(
                    YoinSymbols.SkipPrevious,
                    contentDescription = L10n.t("上一首"),
                    tint = scheme.onSurface,
                    modifier = Modifier.size(32.dp),
                )
            }
            Spacer(Modifier.size(LumenSizes.m))
            FilledIconButton(
                onClick = {
                    haptics.confirm()
                    onToggle()
                },
                modifier = Modifier.size(72.dp),
            ) {
                Icon(
                    if (playing) YoinSymbols.PauseFilled else YoinSymbols.PlayFilled,
                    contentDescription = if (playing) L10n.t("暂停") else L10n.t("播放"),
                    modifier = Modifier.size(32.dp),
                )
            }
            Spacer(Modifier.size(LumenSizes.m))
            IconButton(
                onClick = {
                    haptics.tap()
                    onNext()
                },
                modifier = Modifier.size(56.dp),
            ) {
                Icon(
                    YoinSymbols.SkipNext,
                    contentDescription = L10n.t("下一首"),
                    tint = scheme.onSurface,
                    modifier = Modifier.size(32.dp),
                )
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}