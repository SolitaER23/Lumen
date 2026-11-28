package app.lumen.player.ui.lyrics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * 歌词视图状态（源自 utpal-barman/music-lyrics-android 的 LyricsViewState，Apache-2.0）。
 *
 * 与上游的差别：上游自带一个 50ms 定时器推进 position；Lumen 已经有唯一播放器
 * （ExoPlayer 的 250ms tick），两套时钟必然漂移，所以这里去掉定时器，改由
 * sync() 用播放器的位置驱动。动画仍由 LyricsView 内部按行号变化触发，观感不变。
 */
@Stable
class LyricsViewState(lyrics: Lyrics?) {

    val lyrics: Lyrics? = lyrics?.let { model ->
        // 保证行按时间升序：Apple Music 风格的滚动/高亮依赖这个前提
        if (model.lines.size > 1 && model.lines.zipWithNext().any { (a, b) -> a.startAt > b.startAt }) {
            model.copy(lines = model.lines.sortedBy { it.startAt })
        } else {
            model
        }
    }

    /** 当前播放位置（毫秒）。由播放器驱动，只用于内部推导高亮行。 */
    var position by mutableStateOf(0L)
        private set

    /** 当前高亮行；-1 表示还没开始或有间隙。 */
    internal var currentLineIndex by mutableStateOf(-1)
        private set

    /** 用播放器位置刷新时间轴。 */
    fun sync(positionMs: Long) {
        val pos = positionMs.coerceAtLeast(0L)
        if (position != pos) position = pos
        val idx = findLineIndexAt(pos)
        if (idx != currentLineIndex) currentLineIndex = idx
    }

    /** 行下标 → 该行开始时间；越界返回 null。 */
    fun seekToLine(index: Int): Long? = lyrics?.lines?.getOrNull(index)?.startAt

    /** 二分查当前行（歌词按 startAt 升序）。 */
    private fun findLineIndexAt(positionMs: Long): Int {
        val lines = lyrics?.lines ?: return -1
        var lo = 0
        var hi = lines.lastIndex
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startAt <= positionMs) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }
}

/**
 * @param initialPositionMs 首次组合时的时间轴位置：中途进入全屏时直接定位到当前行，
 *   而不是从第一行开始（LyricsView 会据此做一次无动画的初始滚动）。
 *   **传 null 表示没有时间轴**（纯文本歌词）：不做首次 sync，currentLineIndex 保持 -1，
 *   否则所有行 startAt 都是 0 时会被算成"最后一行"，纯文本歌词也会被高亮并滚动。
 */
@Composable
fun rememberLyricsViewState(lyrics: Lyrics?, initialPositionMs: (() -> Long)? = null): LyricsViewState {
    // 初值只在 remember 内部读一次：播放位置每 250ms 变一次，不希望在组合期订阅它
    return remember(lyrics) {
        LyricsViewState(lyrics).also { state ->
            initialPositionMs?.let { state.sync(it()) }
        }
    }
}