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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.isActive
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

    // 逐字：只有当前行才扫光；只要这一行带时间片就用按词排版（非激活行也用它，保证高度一致）
    val wordMode = isActive && words.isNotEmpty()
    val wordRender = words.isNotEmpty() && wordsCoverContent(content, words)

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
        Box(
            modifier = Modifier.graphicsLayer {
                transformOrigin = TransformOrigin(0f, 1f)
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            },
        ) {
            if (wordRender) {
                // 逐字片正好拼成整行：按词排版，做"浪"（逐片抬起 + 连续填色）。
                // 非激活行也用同一套排版，避免切行时 FlowRow/Text 换行点不同导致高度跳一下。
                WordSweepLine(
                    content = content,
                    words = words,
                    active = isActive,
                    positionProvider = positionProvider,
                    activeColor = activeColor,
                    inactiveColor = inactiveColor,
                    fontSize = fontSize,
                    fontWeight = fontWeight,
                    lineHeight = lineHeight,
                )
            } else if (wordMode) {
                // 有 cue 但覆盖不完整（中间有空隙）：退回整行扫光，避免丢字
                WordSweepText(
                    content = content,
                    words = words,
                    active = isActive,
                    positionProvider = positionProvider,
                    activeColor = activeColor,
                    inactiveColor = inactiveColor,
                    fontSize = fontSize,
                    fontWeight = fontWeight,
                    lineHeight = lineHeight,
                )
            } else {
                Text(
                    text = content,
                    color = contentColor,
                    fontSize = fontSize,
                    fontWeight = fontWeight,
                    lineHeight = lineHeight,
                )
            }
        }
    }
}

/**
 * 逐字扫光：整行铺一层暗色，上面再叠一层高亮色，按"已唱到第几个字"裁剪。
 *
 * 为什么要插值：播放位置每 250ms 才更新一次，直接用会看到一格一格地跳。
 * 这里在每个位置 tick 之后逐帧外推（最多 400ms，暂停就不再外推），
 * 扫光因此是逐帧连续的移动（设备 120Hz 时即 120fps），而不是按词跳变。
 * 裁剪只发生在绘制阶段（读 sweep 这个 State），不会触发文本重排。
 */
@Composable
private fun WordSweepText(
    content: String,
    words: List<Lyrics.Line.Word>,
    active: Boolean,
    positionProvider: () -> Long,
    activeColor: Color,
    inactiveColor: Color,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    lineHeight: TextUnit,
) {
    var layout by remember(content) { mutableStateOf<TextLayoutResult?>(null) }
    var sweep by remember(content, words) { mutableFloatStateOf(0f) }

    LaunchedEffect(content, words, active) {
        if (!active) {
            sweep = 0f
            return@LaunchedEffect
        }
        snapshotFlow { positionProvider() }.collectLatest { pos ->
            var startNs = 0L
            while (isActive) {
                var done = false
                withFrameNanos { now ->
                    if (startNs == 0L) startNs = now
                    val elapsedMs = (now - startNs) / 1_000_000f
                    if (elapsedMs > PAUSE_HORIZON_MS) {
                        // 位置很久没更新：按暂停处理，停在准确位置
                        done = true
                        sweep = sweepCharAt(words, pos)
                    } else {
                        sweep = sweepCharAt(words, (pos + elapsedMs).toLong())
                    }
                }
                if (done) break
            }
        }
    }

    val unsung = if (active) inactiveColor.copy(alpha = 0.45f) else inactiveColor
    Box {
        Text(
            text = content,
            color = unsung,
            modifier = Modifier.fillMaxWidth(),
            fontSize = fontSize,
            fontWeight = fontWeight,
            lineHeight = lineHeight,
            onTextLayout = { layout = it },
        )
        Text(
            text = content,
            color = activeColor,
            modifier = Modifier
                .fillMaxWidth()
                .drawWithContent {
                    val l = layout ?: return@drawWithContent
                    clipPath(sweepClipPath(l, sweep, content.length)) {
                        this@drawWithContent.drawContent()
                    }
                },
            fontSize = fontSize,
            fontWeight = fontWeight,
            lineHeight = lineHeight,
        )
    }
}

/**
 * 逐字"浪"：**按词排版**（FlowRow），正在唱的那一片抬起并轻微放大，
 * 前后按高斯衰减，于是随着扫光移动，文字上像有一道浪经过；
 * 同时每个词内部按已唱比例裁剪高亮层 —— 填色是连续的，不是按词跳变。
 *
 * 排版只在行/词变化时发生；每帧只改绘制（clip / translationY），文本不重排。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WordSweepLine(
    content: String,
    words: List<Lyrics.Line.Word>,
    active: Boolean,
    positionProvider: () -> Long,
    activeColor: Color,
    inactiveColor: Color,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    lineHeight: TextUnit,
) {
    var beat by remember(content, words) { mutableFloatStateOf(0f) }

    LaunchedEffect(content, words, active) {
        if (!active) {
            beat = 0f
            return@LaunchedEffect
        }
        snapshotFlow { positionProvider() }.collectLatest { pos ->
            var startNs = 0L
            while (isActive) {
                var done = false
                withFrameNanos { now ->
                    if (startNs == 0L) startNs = now
                    val elapsedMs = (now - startNs) / 1_000_000f
                    if (elapsedMs > PAUSE_HORIZON_MS) {
                        // 位置很久没更新：按暂停处理，停在准确位置
                        done = true
                        beat = wordBeatAt(words, pos)
                    } else {
                        beat = wordBeatAt(words, (pos + elapsedMs).toLong())
                    }
                }
                if (done) break
            }
        }
    }

    val unsung = if (active) inactiveColor.copy(alpha = 0.45f) else inactiveColor
    androidx.compose.foundation.layout.FlowRow(modifier = Modifier.fillMaxWidth()) {
        words.forEachIndexed { index, word ->
            WordSpan(
                text = content.substring(word.start, word.end),
                index = index,
                beatProvider = { beat },
                wave = active,
                activeColor = activeColor,
                unsungColor = unsung,
                fontSize = fontSize,
                fontWeight = fontWeight,
                lineHeight = lineHeight,
            )
        }
    }
}

/** 一个词片：暗色底 + 高亮层按 fill 裁剪；浪的抬升/放大只改 graphicsLayer。 */
@Composable
private fun WordSpan(
    text: String,
    index: Int,
    beatProvider: () -> Float,
    wave: Boolean,
    activeColor: Color,
    unsungColor: Color,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    lineHeight: TextUnit,
) {
    Box(
        modifier = Modifier.graphicsLayer {
            if (wave) {
                // 高斯波峰跟着演唱位置走：正在唱的片最高，前后迅速衰减
                val d = index - beatProvider()
                val crest = kotlin.math.exp(-(d * d) / 1.3f).toFloat()
                translationY = -crest * WAVE_LIFT.toPx()
                val s = 1f + 0.06f * crest
                scaleX = s
                scaleY = s
            }
        },
    ) {
        Text(
            text = text,
            color = unsungColor,
            fontSize = fontSize,
            fontWeight = fontWeight,
            lineHeight = lineHeight,
        )
        Text(
            text = text,
            color = activeColor,
            fontSize = fontSize,
            fontWeight = fontWeight,
            lineHeight = lineHeight,
            modifier = Modifier.drawWithContent {
                val fill = (beatProvider() - index).coerceIn(0f, 1f)
                if (fill >= 1f) {
                    this@drawWithContent.drawContent()
                } else if (fill > 0f) {
                    clipRect(right = size.width * fill) { this@drawWithContent.drawContent() }
                }
            },
        )
    }
}

private val WAVE_LIFT = 9.dp

/** 逐字片是否正好拼回整行（中间有空隙时不能按词渲染，否则会丢字）。 */
private fun wordsCoverContent(content: String, words: List<Lyrics.Line.Word>): Boolean {
    var last = 0
    for (w in words) {
        if (w.start != last || w.end > content.length || w.end <= w.start) return false
        last = w.end
    }
    return last == content.length
}

/** 当前位置"唱到第几个词"（带小数，便于连续填色与浪的插值）。 */
private fun wordBeatAt(words: List<Lyrics.Line.Word>, positionMs: Long): Float {
    if (words.isEmpty()) return 0f
    for (i in words.indices) {
        val w = words[i]
        if (positionMs < w.startAt) return i.toFloat()
        if (positionMs < w.endAt) {
            val span = (w.endAt - w.startAt).coerceAtLeast(1L)
            return i + ((positionMs - w.startAt).toFloat() / span).coerceIn(0f, 1f)
        }
    }
    return words.size.toFloat()
}

private const val PAUSE_HORIZON_MS = 400f

/** 当前位置"唱到第几个字符"（带小数，便于扫光连续）。 */
private fun sweepCharAt(words: List<Lyrics.Line.Word>, positionMs: Long): Float {
    if (words.isEmpty()) return 0f
    if (positionMs <= words.first().startAt) return 0f
    for (i in words.indices) {
        val w = words[i]
        if (positionMs < w.startAt) return w.start.toFloat()
        if (positionMs < w.endAt) {
            val span = (w.endAt - w.startAt).coerceAtLeast(1L)
            val f = ((positionMs - w.startAt).toFloat() / span).coerceIn(0f, 1f)
            return w.start + (w.end - w.start) * f
        }
    }
    return words.last().end.toFloat()
}

/** 已唱部分的裁剪路径：整行之前按整行宽，当前行按字符 x，后面的行不画。 */
private fun sweepClipPath(layout: TextLayoutResult, sweep: Float, textLength: Int): Path {
    val path = Path()
    if (sweep <= 0f || textLength <= 0) return path
    val width = layout.size.width.toFloat()
    if (sweep >= textLength) {
        for (line in 0 until layout.lineCount) {
            path.addRect(Rect(0f, layout.getLineTop(line), width, layout.getLineBottom(line)))
        }
        return path
    }
    val offset = sweep.toInt().coerceIn(0, textLength - 1)
    val currentLine = layout.getLineForOffset(offset)
    val currentX = layout.getHorizontalPosition(offset, usePrimaryDirection = true)
    for (line in 0 until layout.lineCount) {
        val right = when {
            line < currentLine -> width
            line == currentLine -> currentX
            else -> 0f
        }
        if (right > 0f) {
            path.addRect(Rect(0f, layout.getLineTop(line), right, layout.getLineBottom(line)))
        }
    }
    return path
}