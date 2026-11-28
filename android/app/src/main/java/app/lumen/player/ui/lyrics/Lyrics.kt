package app.lumen.player.ui.lyrics

import androidx.compose.runtime.Immutable

/**
 * 歌词模型（源自 utpal-barman/music-lyrics-android，Apache-2.0，见 THIRD_PARTY_NOTICES.md）。
 *
 * 保留上游的不可变数据类形状：startAt 是行开始时间（毫秒），durationMillis 是该行
 * 持续时长。Lumen 的时间轴由播放器驱动，这两个字段仍会被 Apple Music 风格视图用来
 * 计算可见行序与滚动锚点。
 */
@Immutable
data class Lyrics(
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMillis: Long?,
    val lines: List<Line>,
) {
    val optimalDurationMillis: Long = durationMillis ?: (lines.maxOfOrNull { it.startAt + it.durationMillis } ?: 0L)

    init {
        for (line in lines) {
            require(line.startAt >= 0) { "startAt in the LyricsLine must >= 0" }
            require(line.durationMillis >= 0) { "durationMillis in the LyricsLine >= 0" }
        }
    }

    @Immutable
    data class Line(
        val content: String,
        val startAt: Long,
        val durationMillis: Long,
        /** 逐字/逐音节时间片；为空表示只有行级时间轴 */
        val words: List<Word> = emptyList(),
    ) {
        @Immutable
        data class Word(
            val startAt: Long,
            val endAt: Long,
            /** 行内字符下标（含头不含尾） */
            val start: Int,
            val end: Int,
        )
    }
}
