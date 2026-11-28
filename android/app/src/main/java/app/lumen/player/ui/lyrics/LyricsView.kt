package app.lumen.player.ui.lyrics

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Apple Music 风格歌词视图（源自 utpal-barman/music-lyrics-android，Apache-2.0）。
 *
 * 保留的上游效果：
 * - 当前行放大 + 高亮，切换行时用低阻尼 spring 回弹；
 * - 换行时整块歌词先瞬间滚到目标位置，再给可见行加一个 1 秒的位移补偿动画，
 *   于是看起来是"文字平滑上移"，而不是列表硬跳；
 * - 非当前行按距离做透明度衰减，行与行之间有先后差（越靠后的行延迟越大）。
 *
 * Lumen 侧的改动：
 * - 颜色改由调用方给（跟随 M3 主题，不再固定黑白）；
 * - 当前行锚点可调（anchorFraction），全屏时把当前行放在偏上的三分之一处；
 * - 中途进入时首帧直接对准当前行（无动画），不会停在第一行；
 * - 触感/水波纹换成 M3 的 ripple，去掉对 material2 的依赖。
 */
@Composable
fun LyricsView(
    state: LyricsViewState,
    modifier: Modifier = Modifier,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    inactiveColor: Color = MaterialTheme.colorScheme.onSurface,
    fontSize: TextUnit = 28.sp,
    fontWeight: FontWeight = FontWeight.Bold,
    lineHeight: TextUnit = 1.25.em,
    fadingEdges: FadingEdges = FadingEdges.None,
    /** 当前行在视口中的纵向锚点比例：0 = 顶，0.5 = 居中 */
    anchorFraction: Float = 0.32f,
    activeScale: Float = 1.06f,
    inactiveScale: Float = 1f,
    activeAlpha: Float = 1f,
    inactiveAlpha: Float = 0.35f,
    /** 行点击：默认由调用方决定跳转（无时间轴时传 null，避免 seek 到 0） */
    onLineClick: ((Int) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val density = LocalDensity.current

    var lyricsHeight by remember { mutableStateOf(0) }
    val itemsInfo = remember(state) { mutableMapOf<Int, ItemInfo>() }

    var initialItemsOffsetY by remember(state) { mutableStateOf(0) }
    var currItemsOffsetY by remember(state) { mutableStateOf(0) }
    var animationItemsRange by remember(state) { mutableStateOf(-1..-1) }
    var itemsAnimationJob by remember(state) { mutableStateOf<Job?>(null) }

    // 注意：锚点必须在调用时读 lyricsHeight（它是 State）。
    // 组合期算好的 val 会被 LaunchedEffect 里捕获的旧闭包用上，
    // 表现就是"首帧还没有高度 → 当前行被顶到最上面"。
    fun anchorPx(): Float = lyricsHeight * anchorFraction
    val topPad = with(density) { anchorPx().toDp() }
    val bottomPad = with(density) { (lyricsHeight * (1f - anchorFraction)).toDp() }

    fun updateItemInfo(index: Int, itemCoordinates: LayoutCoordinates) {
        itemsInfo[index] = ItemInfo(
            offsetY = itemCoordinates.positionInParent().y.toInt(),
            height = itemCoordinates.size.height,
        )
    }

    /** 第 index 行应该滚到的位置；未布局时返回 null。 */
    fun targetScrollFor(index: Int): Int? {
        val info = itemsInfo[index] ?: return null
        val max = scrollState.maxValue.coerceAtLeast(0)
        return (info.offsetY - anchorPx().toInt()).coerceIn(0, max)
    }

    /** 只对"视口内会动到的行"做位移补偿，屏幕外的行不参与动画。 */
    fun getAnimationItemsRange(currentIndex: Int): IntRange {
        val lines = state.lyrics?.lines ?: return -1..-1
        val currItemInfo = itemsInfo[currentIndex] ?: return -1..-1
        val scrollY = scrollState.value
        var start = -1
        var end = -1
        for (i in lines.indices) {
            val itemInfo = itemsInfo[i] ?: continue
            val itemTop = itemInfo.offsetY
            val itemBottom = itemTop + itemInfo.height
            if (itemBottom < scrollY) {
                continue
            } else if (start == -1) {
                start = i
            }
            if (itemTop > currItemInfo.offsetY + lyricsHeight) {
                break
            } else {
                end = i
            }
        }
        return start..end
    }

    fun getItemOffsetY(index: Int): Int {
        if (index !in animationItemsRange) return 0
        if (initialItemsOffsetY == 0) return 0
        if (index > state.currentLineIndex) {
            // 后面的行产生"延迟"感：越远越晚跟上
            val factor = 1f + (index - state.currentLineIndex) * 0.08f
            val progress = currItemsOffsetY.toFloat() / initialItemsOffsetY
            val finalProgress = (progress * factor).coerceAtMost(1f)
            return (initialItemsOffsetY * finalProgress).toInt()
        }
        return currItemsOffsetY
    }

    fun startItemsAnimation(targetItemIndex: Int) {
        val targetScrollY = targetScrollFor(targetItemIndex) ?: return
        itemsAnimationJob?.cancel()
        itemsAnimationJob = scope.launch {
            val diff = targetScrollY - scrollState.value
            animationItemsRange = getAnimationItemsRange(targetItemIndex)
            scrollState.scrollTo(targetScrollY)
            Snapshot.withoutReadObservation { initialItemsOffsetY = diff }
            currItemsOffsetY = diff
            animate(
                initialValue = diff.toFloat(),
                targetValue = 0f,
                animationSpec = tween(durationMillis = 1000),
            ) { value, _ ->
                currItemsOffsetY = value.toInt()
            }
        }
    }

    // 换歌（歌词模型变化）时先把滚动位置归零：否则新歌会继承上一首的滚动偏移，
    // 表现为"纯文本歌词的第一行被顶到屏幕外面去"。
    LaunchedEffect(state) {
        if (scrollState.value != 0) scrollState.scrollTo(0)
    }

    // 首次布局完成后直接对准当前行：中途进入全屏不会"卡在第一行等下一次换行"。
    // 首帧 scrollState.maxValue 还是 0（会把 target 夹到 0），顶部占位也要等测量后
    // 才变成 anchorPx；所以这里逐帧校正，连续几帧目标位置不再变化才算就位。
    LaunchedEffect(state) {
        var frames = 0
        var settled = 0
        while (frames < 90 && settled < 3) {
            if (lyricsHeight > 0 && scrollState.maxValue > 0) {
                val idx = state.currentLineIndex
                // 纯文本歌词没有"当前行"：布局稳定后直接结束，不必占着帧回调
                if (idx < 0) return@LaunchedEffect
                val target = targetScrollFor(idx)
                if (target != null) {
                    if (kotlin.math.abs(scrollState.value - target) <= 4) {
                        settled++
                    } else {
                        settled = 0
                        scrollState.scrollTo(target)
                    }
                }
            }
            withFrameNanos { }
            frames++
        }
    }

    LaunchedEffect(scrollState, state) {
        snapshotFlow { state.currentLineIndex }
            .filter { it >= 0 }
            .collect(::startItemsAnimation)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .fadingEdges(edges = fadingEdges)
            .onSizeChanged { lyricsHeight = it.height },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(state = scrollState),
        ) {
            Spacer(Modifier.height(topPad))
            val lines = state.lyrics?.lines ?: emptyList()
            for ((index, line) in lines.withIndex()) {
                val isActive = index == state.currentLineIndex
                LyricsViewLine(
                    isActive = isActive,
                    content = line.content,
                    words = line.words,
                    contentColor = if (isActive) activeColor else inactiveColor,
                    activeColor = activeColor,
                    inactiveColor = inactiveColor,
                    positionProvider = { state.position },
                    fontSize = fontSize,
                    fontWeight = fontWeight,
                    lineHeight = lineHeight,
                    activeScale = activeScale,
                    inactiveScale = inactiveScale,
                    activeAlpha = activeAlpha,
                    inactiveAlpha = inactiveAlpha,
                    onClick = onLineClick?.let { click -> { click(index) } },
                    offsetYProvider = { getItemOffsetY(index) },
                    modifier = Modifier.onGloballyPositioned { updateItemInfo(index, it) },
                )
            }
            Spacer(Modifier.height(bottomPad))
        }
    }
}

/** 仅记录行的位置与高度（上游用 packInts 打包，这里用普通数据类，少一个依赖）。 */
private data class ItemInfo(val offsetY: Int, val height: Int)

@Composable
private fun LyricsViewLine(
    isActive: Boolean,
    content: String,
    words: List<Lyrics.Line.Word>,
    contentColor: Color,
    activeColor: Color,
    inactiveColor: Color,
    positionProvider: () -> Long,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    lineHeight: TextUnit,
    onClick: (() -> Unit)?,
    offsetYProvider: () -> Int,
    modifier: Modifier = Modifier,
    activeScale: Float = 1.1f,
    inactiveScale: Float = 1f,
    activeAlpha: Float = 1f,
    inactiveAlpha: Float = 0.35f,
) {
    var scale by remember { mutableStateOf(if (isActive) activeScale else inactiveScale) }
    var alpha by remember { mutableStateOf(if (isActive) activeAlpha else inactiveAlpha) }

    LaunchedEffect(isActive) {
        launch {
            animate(
                initialValue = scale,
                targetValue = if (isActive) activeScale else inactiveScale,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessLow,
                ),
            ) { value, _ ->
                scale = value
            }
        }
        launch {
            // 行刚变成非当前行的那一两帧偶尔会闪一下：先等几帧再开始淡出
            repeat(10) { withFrameNanos { } }
            animate(
                initialValue = alpha,
                targetValue = if (isActive) activeAlpha else inactiveAlpha,
            ) { value, _ ->
                alpha = value
            }
        }
    }

    // 逐字：当前唱到第几片。derivedStateOf 只在行号真的变化时触发重组，
    // 播放位置每 250ms 变一次不会重排这一行。
    val wordIndexState = remember(content, words) {
        derivedStateOf {
            var index = -1
            for (i in words.indices) {
                if (words[i].startAt <= positionProvider()) index = i else break
            }
            index
        }
    }
    val wordMode = isActive && words.isNotEmpty()
    val activeWord = if (wordMode) wordIndexState.value else -1
    val styledText = if (wordMode) {
        remember(content, words, activeWord) {
            buildAnnotatedString {
                append(content)
                // 唱过的字用高亮色，没唱到的压暗：与未激活行同一视觉层级
                val unsung = inactiveColor.copy(alpha = 0.45f)
                words.forEachIndexed { i, w ->
                    if (w.start >= w.end || w.end > content.length) return@forEachIndexed
                    addStyle(SpanStyle(color = if (i <= activeWord) activeColor else unsung), w.start, w.end)
                }
            }
        }
    } else {
        null
    }

    val interactionSource = remember { MutableInteractionSource() }
    val indication = ripple(color = contentColor)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .offset { IntOffset(0, offsetYProvider()) }
            .clip(MaterialTheme.shapes.medium)
            .then(
                if (onClick != null) {
                    Modifier
                        .indication(interactionSource, indication)
                        .pointerInput(interactionSource, onClick) {
                            detectTapGestures(
                                onPress = {
                                    val press = PressInteraction.Press(it)
                                    try {
                                        // 100ms 内的快速点击不显示水波纹：涟漪动画会拖慢换行动画
                                        withTimeout(timeMillis = 100) {
                                            tryAwaitRelease()
                                        }
                                    } catch (e: TimeoutCancellationException) {
                                        interactionSource.emit(press)
                                        tryAwaitRelease()
                                    }
                                    interactionSource.emit(PressInteraction.Release(press))
                                },
                                onTap = { onClick() },
                            )
                        }
                } else {
                    Modifier
                },
            )
            .padding(
                start = 24.dp,
                top = 10.dp,
                end = 24.dp,
                bottom = 14.dp,
            ),
    ) {
        Text(
            text = styledText ?: AnnotatedString(content),
            color = if (wordMode) inactiveColor else contentColor,
            modifier = Modifier.graphicsLayer {
                transformOrigin = TransformOrigin(0f, 1f)
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            },
            fontSize = fontSize,
            fontWeight = fontWeight,
            lineHeight = lineHeight,
        )
    }
}