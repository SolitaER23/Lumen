package app.lumen.player.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * OpenSubsonic songLyrics v2（enhanced）解析：
 * - cue 的 byteStart/byteEnd 是 UTF-8 字节偏移（中文 1 字 3 字节），要换成字符下标；
 * - enhanced 会同时返回 translation / pronunciation 层，只能取 kind=main；
 * - 没有 end 的 cue 要用下一片补齐，否则渲染时进度恒为 100%。
 */
class SubsonicLyricsTest {

    @Test
    fun `utf8 byte span uses inclusive byteEnd`() {
        // "风把旧唱片吹响"：每字 3 字节，byteEnd 是最后一个字节的下标（闭区间）
        assertEquals(0 to 2, utf8CharSpan("风把旧唱片吹响", 0, 5))
        assertEquals(1 to 4, utf8CharSpan("风把旧唱片吹响", 3, 11))
        // 单字词：byteEnd 落在字内部（2 是"风"的最后一个字节）
        assertEquals(0 to 1, utf8CharSpan("风把旧唱片吹响", 0, 2))
        // 末尾字
        assertEquals(6 to 7, utf8CharSpan("风把旧唱片吹响", 18, 20))
    }

    @Test
    fun `utf8 byte span rejects out of range`() {
        assertNull(utf8CharSpan("歌词", 0, 99))
        assertNull(utf8CharSpan("歌词", 3, 2))   // start > end
        assertNull(utf8CharSpan("", 0, 0))       // 空串
    }

    @Test
    fun `enhanced LRC single char cues keep every word`() {
        // 取一首真实 ELRC 的一行："风 已飘过"
        val text = "风 已飘过"
        val root = JSONObject(
            """
            {
              "lyricsList": {
                "structuredLyrics": [
                  { "lang": "zh", "synced": true, "kind": "main",
                    "line": [ { "start": 28310, "value": "风 已飘过" } ],
                    "cueLine": [ {
                      "index": 0, "start": 28310, "value": "风 已飘过",
                      "cue": [
                        { "start": 28310, "byteStart": 0,  "byteEnd": 3  },
                        { "start": 29560, "byteStart": 4,  "byteEnd": 6  },
                        { "start": 29760, "byteStart": 7,  "byteEnd": 9  },
                        { "start": 29960, "byteStart": 10, "byteEnd": 12 }
                      ]
                    } ]
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val words = parseStructuredLyrics(root)!![0].words
        assertEquals(4, words.size)
        assertEquals(listOf("风 ", "已", "飘", "过"), words.map { text.substring(it.start, it.end) })
        assertEquals(28310L, words[0].startMs)
        assertEquals(29560L, words[1].startMs)
    }

    @Test
    fun `enhanced response keeps main layer and word cues`() {
        val root = JSONObject(
            """
            {
              "lyricsList": {
                "structuredLyrics": [
                  { "lang": "en", "synced": true, "kind": "translation",
                    "line": [ { "start": 1000, "value": "SHOULD NOT SHOW" } ] },
                  { "lang": "zh", "synced": true, "kind": "main", "offset": 0,
                    "line": [ { "start": 1000, "end": 4000, "value": "风把旧唱片吹响" } ],
                    "cueLine": [ {
                      "index": 0, "start": 1000, "end": 4000, "value": "风把旧唱片吹响",
                      "cue": [
                        { "start": 1000, "end": 1900, "byteStart": 0,  "byteEnd": 5  },
                        { "start": 1900, "end": 2800, "byteStart": 6,  "byteEnd": 11 },
                        { "start": 2800, "end": 4000, "byteStart": 12, "byteEnd": 20 }
                      ]
                    } ]
                  }
                ]
              }
            }
            """.trimIndent(),
        )

        val lines = parseStructuredLyrics(root)!!
        assertEquals(1, lines.size)
        assertEquals("风把旧唱片吹响", lines[0].text)
        assertEquals(1000L, lines[0].startMs)
        assertEquals(3, lines[0].words.size)
        assertEquals(LyricWord(1000, 1900, 0, 2), lines[0].words[0])
        assertEquals(LyricWord(2800, 4000, 4, 7), lines[0].words[2])
    }

    @Test
    fun `offset shifts display time`() {
        val root = JSONObject(
            """
            {
              "lyricsList": {
                "structuredLyrics": [
                  { "lang": "zh", "synced": true, "offset": 500,
                    "line": [ { "start": 1000, "value": "第一行" }, { "start": 200, "value": "第二行" } ] }
                ]
              }
            }
            """.trimIndent(),
        )
        val lines = parseStructuredLyrics(root)!!
        // 正值 = 提前出现：1000 - 500 = 500；200 - 500 钳到 0。
        // 解析器会把行按时间重排，所以钳到 0 的那行排到了前面。
        assertEquals(0L, lines[0].startMs)
        assertEquals(500L, lines[1].startMs)
    }

    @Test
    fun `line only response has no words`() {
        val root = JSONObject(
            """
            {
              "lyricsList": {
                "structuredLyrics": [
                  { "lang": "zh", "synced": true,
                    "line": [ { "start": 1000, "value": "只有行级时间" } ] }
                ]
              }
            }
            """.trimIndent(),
        )
        val lines = parseStructuredLyrics(root)!!
        assertEquals(1, lines.size)
        assertTrue(lines[0].words.isEmpty())
    }

    @Test
    fun `missing cue ends are filled from next cue`() {
        val root = JSONObject(
            """
            {
              "lyricsList": {
                "structuredLyrics": [
                  { "lang": "zh", "synced": true, "kind": "main",
                    "line": [ { "start": 1000, "value": "一二" } ],
                    "cueLine": [ {
                      "index": 0, "value": "一二",
                      "cue": [
                        { "start": 1000, "byteStart": 0, "byteEnd": 2 },
                        { "start": 2000, "byteStart": 3, "byteEnd": 5 }
                      ]
                    } ]
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val lines = parseStructuredLyrics(root)!!
        val words = lines[0].words
        assertEquals(2, words.size)
        assertEquals(2000L, words[0].endMs)          // 用下一片开始补齐
        assertTrue(words[1].endMs > words[1].startMs) // 最后一片用行末兜底
    }
}