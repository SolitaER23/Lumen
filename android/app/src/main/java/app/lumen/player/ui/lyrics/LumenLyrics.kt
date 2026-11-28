package app.lumen.player.ui.lyrics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import app.lumen.player.data.LyricLine

/**
 * Lumen 的歌词数据 → AMLV 歌词模型的适配层。
 *
 * 上游库面向 .lrc 文本（自带 LrcLyricsParser）；Lumen 的歌词来自 OpenSubsonic 的
 * getLyricsBySongId / getLyrics，已经是结构化的 (startMs, text)，无需再解析 LRC。
 */

/** 是否有可用时间轴：至少两行有不同且大于 0 的起始时间。 */
fun List<LyricLine>.hasLyricsTimeline(): Boolean {
    if (size < 2) return false
    var distinct = 0
    var last = Long.MIN_VALUE
    for (line in this) {
        if (line.startMs > 0 && line.startMs != last) {
            distinct++
            last = line.startMs
            if (distinct >= 2) return true
        }
    }
    return false
}

/**
 * 把 Lumen 的歌词行转成上游 Lyrics 模型。
 *
 * 每行的 durationMillis 用"下一行开始时间 - 本行开始时间"，最后一行记 0：
 * 动画由行号驱动，时长只影响 optimalDurationMillis，不需要为最后一行编造长度。
 */
fun lyricsFrom(lines: List<LyricLine>, durationMs: Long = 0L): Lyrics? {
    if (lines.isEmpty()) return null
    val sorted = lines.sortedBy { it.startMs }
    val model = ArrayList<Lyrics.Line>(sorted.size)
    for (i in sorted.indices) {
        val start = sorted[i].startMs.coerceAtLeast(0L)
        val duration = if (i < sorted.lastIndex) {
            (sorted[i + 1].startMs - start).coerceAtLeast(0L)
        } else {
            0L
        }
        model += Lyrics.Line(
            content = sorted[i].text,
            startAt = start,
            durationMillis = duration,
            words = sorted[i].words.map { w ->
                Lyrics.Line.Word(startAt = w.startMs, endAt = w.endMs, start = w.start, end = w.end)
            },
        )
    }
    return Lyrics(
        title = "",
        artist = null,
        album = null,
        durationMillis = durationMs.takeIf { it > 0L },
        lines = model,
    )
}

/** 记住模型（同一个歌词列表只转换一次）。 */
@Composable
fun rememberLyricsModel(lines: List<LyricLine>?, durationMs: Long = 0L): Lyrics? {
    return remember(lines, durationMs) { lines?.let { lyricsFrom(it, durationMs) } }
}