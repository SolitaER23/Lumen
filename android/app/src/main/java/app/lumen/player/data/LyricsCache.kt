package app.lumen.player.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 歌词磁盘缓存：一首歌一个 JSON（行 + 时间轴）。
 * 与歌曲/封面/分析缓存分开，可单独清理，且不影响在线重新获取。
 */
object LyricsCache {
    private const val DIR = "lyrics"

    private fun dir(ctx: Context): File = File(ctx.applicationContext.cacheDir, DIR)

    private fun fileOf(ctx: Context, trackId: String): File =
        File(dir(ctx), trackId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")

    fun get(ctx: Context, trackId: String): List<LyricLine>? = runCatching {
        val f = fileOf(ctx, trackId)
        if (!f.isFile) return null
        val arr = JSONArray(f.readText())
        if (arr.length() == 0) return null
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            // 逐字时间片存成紧凑数组：[startMs, endMs, charStart, charEnd]
            val wordsArr = o.optJSONArray("w")
            val words = if (wordsArr == null) {
                emptyList()
            } else {
                (0 until wordsArr.length()).mapNotNull { k ->
                    val w = wordsArr.optJSONArray(k) ?: return@mapNotNull null
                    if (w.length() < 4) return@mapNotNull null
                    LyricWord(w.optLong(0), w.optLong(1), w.optInt(2), w.optInt(3))
                }
            }
            LyricLine(o.optLong("t"), o.optString("s"), words)
        }
    }.getOrNull()

    fun put(ctx: Context, trackId: String, lines: List<LyricLine>) {
        runCatching {
            if (lines.isEmpty()) return
            val arr = JSONArray()
            lines.forEach { line ->
                val o = JSONObject().put("t", line.startMs).put("s", line.text)
                if (line.words.isNotEmpty()) {
                    val wordsArr = JSONArray()
                    line.words.forEach { w ->
                        wordsArr.put(JSONArray().put(w.startMs).put(w.endMs).put(w.start).put(w.end))
                    }
                    o.put("w", wordsArr)
                }
                arr.put(o)
            }
            dir(ctx).mkdirs()
            fileOf(ctx, trackId).writeText(arr.toString())
        }
    }

    fun remove(ctx: Context, trackId: String) {
        runCatching { fileOf(ctx, trackId).delete() }
    }

    fun bytes(ctx: Context): Long = runCatching {
        dir(ctx).walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }.getOrDefault(0L)

    fun clear(ctx: Context) {
        runCatching { dir(ctx).deleteRecursively() }
    }
}
