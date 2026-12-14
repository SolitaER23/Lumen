package app.lumen.player.ui

import app.lumen.player.util.L10n
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.lumen.player.data.Track
import app.lumen.player.playback.PlayMode
import com.gpo.yoin.symbols.YoinSymbols

/** 队列行固定高度：拖动排序的下标换算依赖它（48dp 行 + 上下 1dp 间距 + 内容高度）。 */
private val QueueRowHeight = 64.dp

/**
 * 播放队列页：
 * - 当前曲目用 primaryContainer 高亮，进入页面 / 切歌时自动滚动到它；
 * - 长按行首的把手拖动排序（Media3 的 moveMediaItems，随机播放中同样可用）；
 * - 点按任意一首直接跳播、行尾按钮从队列移除；
 * - 随机播放时顶部提示：列表是队列顺序，实际播放顺序由随机排序决定；
 * - 队列为空时显示空状态。
 */
@Composable
fun QueueScreen(
    queue: List<Track>,
    currentIndex: Int,
    playMode: PlayMode,
    onBack: () -> Unit,
    onPlayAt: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    val rowHeightPx = with(LocalDensity.current) { QueueRowHeight.toPx() }

    // 拖动状态：dragIndex = 被拖的行当前下标，dragOffset = 相对所在行槽的像素位移
    var dragIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    // 按「当前曲目 id」做 key：拖动排序只改位置不改曲目，不会触发回滚；
    // 进入页面或真正切歌（播放器换了一首）才滚动定位。
    val currentId = queue.getOrNull(currentIndex)?.id
    LaunchedEffect(currentId) {
        if (currentId != null && currentIndex in queue.indices) {
            listState.animateScrollToItem(currentIndex)
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            LumenTopBar(
                title = L10n.tf("播放队列 · ${queue.size} 首", "Queue · ${queue.size} tracks"),
                onBack = onBack,
            )
        },
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            if (queue.isEmpty()) {
                EmptyQueue()
            } else {
                Column(Modifier.fillMaxSize()) {
                    if (playMode == PlayMode.SHUFFLE) {
                        Text(
                            L10n.t("随机播放中 · 实际播放顺序由随机排序决定"),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = LumenSizes.l, vertical = LumenSizes.xs),
                        )
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = LumenSizes.xs, bottom = LumenSizes.contentBottom),
                    ) {
                        itemsIndexed(
                            queue,
                            key = { _, t -> t.id },
                            contentType = { _, _ -> "queue" },
                        ) { i, track ->
                            QueueRow(
                                track = track,
                                position = i,
                                active = i == currentIndex,
                                dragging = i == dragIndex,
                                dragOffset = dragOffset,
                                onPlay = { onPlayAt(i) },
                                onRemove = { onRemove(i) },
                                onDragStart = {
                                    dragIndex = i
                                    dragOffset = 0f
                                },
                                onDrag = { dy ->
                                    val cur = dragIndex
                                    if (cur != null) {
                                        var off = dragOffset + dy
                                        var idx = cur
                                        // 位移超过半行就换位，一次拖动可以连跨多行
                                        while (off > rowHeightPx / 2f && idx < queue.lastIndex) {
                                            idx += 1
                                            off -= rowHeightPx
                                        }
                                        while (off < -rowHeightPx / 2f && idx > 0) {
                                            idx -= 1
                                            off += rowHeightPx
                                        }
                                        if (idx != cur) {
                                            onMove(cur, idx)
                                            dragIndex = idx
                                        }
                                        dragOffset = off
                                    }
                                },
                                onDragEnd = {
                                    dragIndex = null
                                    dragOffset = 0f
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyQueue() {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = LumenSizes.xl),
        ) {
            Icon(
                YoinSymbols.Queue,
                contentDescription = null,
                tint = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(36.dp),
            )
            Spacer(Modifier.height(LumenSizes.s))
            Text(
                L10n.t("播放队列是空的"),
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(LumenSizes.xs))
            Text(
                L10n.t("从专辑页播放任意一首后，它会出现在这里"),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun QueueRow(
    track: Track,
    position: Int,
    active: Boolean,
    dragging: Boolean,
    dragOffset: Float,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberLumenHaptics()
    // pointerInput(Unit) 不随下标变化重启：拖动中行被换到新下标时手势仍是同一个，
    // 所以回调要读最新值而不是组合时的旧值。
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnDrag by rememberUpdatedState(onDrag)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    val contentColor = if (active) scheme.onPrimaryContainer else scheme.onSurface
    val secondaryColor = if (active) scheme.onPrimaryContainer.copy(alpha = 0.72f) else scheme.onSurfaceVariant
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (active) scheme.primaryContainer else Color.Transparent,
        contentColor = contentColor,
        modifier = Modifier
            .fillMaxWidth()
            .height(QueueRowHeight)
            .padding(horizontal = LumenSizes.s, vertical = 1.dp)
            .zIndex(if (dragging) 1f else 0f)
            .graphicsLayer {
                translationY = if (dragging) dragOffset else 0f
                if (dragging) {
                    shadowElevation = 8.dp.toPx()
                    scaleX = 1.01f
                    scaleY = 1.01f
                }
            },
    ) {
        Row(
            Modifier.fillMaxSize().padding(start = 2.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 拖动手柄：长按后拖动排序（只有这里接收拖动手势，不与整行的点按冲突）
            Box(
                Modifier
                    .width(36.dp)
                    .fillMaxHeight()
                    .pointerInput(Unit) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                haptics.longPress()
                                latestOnDragStart()
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                latestOnDrag(amount.y)
                            },
                            onDragEnd = {
                                haptics.gestureEnd()
                                latestOnDragEnd()
                            },
                            onDragCancel = { latestOnDragEnd() },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    YoinSymbols.DragHandle,
                    contentDescription = L10n.t("拖动排序"),
                    tint = secondaryColor,
                    modifier = Modifier.size(22.dp),
                )
            }
            // 点按行内容跳播
            Row(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable {
                        haptics.confirm()
                        onPlay()
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "%02d".format(position + 1),
                    style = MaterialTheme.typography.labelMedium,
                    color = secondaryColor,
                    modifier = Modifier.width(30.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        track.artist,
                        style = MaterialTheme.typography.labelMedium,
                        color = secondaryColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(LumenSizes.xs))
                Text(
                    "%d:%02d".format(track.seconds / 60, track.seconds % 60),
                    style = MaterialTheme.typography.labelMedium,
                    color = secondaryColor,
                )
            }
            IconButton(
                onClick = {
                    haptics.tap()
                    onRemove()
                },
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    YoinSymbols.Delete,
                    contentDescription = L10n.t("从队列移除"),
                    tint = secondaryColor,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
