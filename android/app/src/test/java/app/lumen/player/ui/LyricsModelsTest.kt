package app.lumen.player.ui

import app.lumen.player.data.LyricLine
import app.lumen.player.ui.lyrics.hasLyricsTimeline
import app.lumen.player.ui.lyrics.lyricsFrom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 歌词数据适配层：Lumen 的 LyricLine → AMLV 的 Lyrics 模型。
 *
 * 这些断言守着两个容易坏的边界：
 * - 行时长由"下一行 - 本行"推导，最后一行不能是巨大值（会溢出/撑爆滚动范围）；
 * - 纯文本歌词（所有 startMs = 0）不能被判定为"有时间轴"，否则会被高亮 + 自动滚动。
 */
class LyricsModelsTest {

    @Test
    fun `plain lyrics have no timeline`() {
        val lines = listOf(
            LyricLine(0L, "第一行"),
            LyricLine(0L, "第二行"),
            LyricLine(0L, "第三行"),
        )
        assertFalse(lines.hasLyricsTimeline())
    }

    @Test
    fun `synced lyrics have timeline`() {
        val lines = listOf(
            LyricLine(1_000L, "第一行"),
            LyricLine(5_000L, "第二行"),
        )
        assertTrue(lines.hasLyricsTimeline())
    }

    @Test
    fun `single line never counts as timeline`() {
        val lines = listOf(LyricLine(3_000L, "只有一行"))
        assertFalse(lines.hasLyricsTimeline())
    }

    @Test
    fun `durations follow next line start`() {
        val model = lyricsFrom(
            listOf(
                LyricLine(0L, "a"),
                LyricLine(2_000L, "b"),
                LyricLine(5_500L, "c"),
            ),
        )
        assertNotNull(model)
        val lines = model!!.lines
        assertEquals(3, lines.size)
        assertEquals(2_000L, lines[0].durationMillis)
        assertEquals(3_500L, lines[1].durationMillis)
        assertEquals(0L, lines[2].durationMillis)
    }

    @Test
    fun `lines are sorted and negative starts clamped`() {
        val model = lyricsFrom(
            listOf(
                LyricLine(4_000L, "late"),
                LyricLine(-500L, "early"),
            ),
        )
        assertNotNull(model)
        val lines = model!!.lines
        assertEquals("early", lines[0].content)
        assertEquals(0L, lines[0].startAt)
        assertEquals("late", lines[1].content)
        assertEquals(0L, lines[1].durationMillis)
    }

    @Test
    fun `empty lines produce no model`() {
        assertNull(lyricsFrom(emptyList()))
    }
}
