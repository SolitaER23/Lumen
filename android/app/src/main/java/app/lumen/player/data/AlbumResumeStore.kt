package app.lumen.player.data

import android.content.Context
import org.json.JSONObject

/**
 * 专辑级「上次听到哪」：专辑页的「继续播放」用它。
 *
 * 为什么不能复用 `PlaybackStateStore`：全局存档只记**当前**队列，切到别的专辑
 * 就被整条覆盖。这里按专辑各存一份——A 专辑听到第 3 首 1:20，去 B 专辑转一圈再回来，
 * 仍然能接着 A 的第 3 首 1:20 继续。
 *
 * 存储：SharedPreferences 里一个 JSON 对象，key = 专辑 id，值 = `{t: 曲目 id, p: 毫秒, u: 更新时间}`。
 * 上限 [MAX_ENTRIES] 条，超出后按更新时间淘汰最久没听的，长期使用也不会无限增长。
 *
 * 读到的曲目 id 必须由调用方在本专辑曲目里校验后才使用：换服务器 / 曲库重建后
 * 旧 id 可能已经不存在，此时当作没有记录，绝不拿旧 id 去播放。
 */
object AlbumResumeStore {
    private const val PREFS = "lumen_album_resume"
    private const val KEY_ENTRIES = "entries"
    private const val MAX_ENTRIES = 200

    /** 一条继续播放记录：[trackId] 属于该专辑，[positionMs] 是上次听到的位置。 */
    data class Resume(val trackId: String, val positionMs: Long)

    fun get(ctx: Context, albumId: String): Resume? {
        if (albumId.isBlank()) return null
        val entry = synchronized(this) { read(ctx).optJSONObject(albumId) } ?: return null
        val trackId = entry.optString("t")
        if (trackId.isBlank()) return null
        return Resume(
            trackId = trackId,
            positionMs = entry.optLong("p").coerceAtLeast(0L),
        )
    }

    fun save(ctx: Context, albumId: String, trackId: String, positionMs: Long) {
        if (albumId.isBlank() || trackId.isBlank()) return
        synchronized(this) {
            val map = read(ctx)
            map.put(
                albumId,
                JSONObject().apply {
                    put("t", trackId)
                    put("p", positionMs.coerceAtLeast(0L))
                    put("u", System.currentTimeMillis())
                },
            )
            prune(map)
            write(ctx, map)
        }
    }

    private fun read(ctx: Context): JSONObject = runCatching {
        val raw = ctx.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ENTRIES, null)
        if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
    }.getOrDefault(JSONObject())

    /**
     * 各专辑最后一次收听时间（epoch 毫秒）。下载配额「按最久未听清理」用它排序；
     * 没有记录的专辑（从没听过）不会出现在结果里。
     */
    fun lastListenedAt(ctx: Context): Map<String, Long> {
        val obj = read(ctx)
        val out = HashMap<String, Long>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val u = obj.optJSONObject(k)?.optLong("u") ?: 0L
            if (u > 0L) out[k] = u
        }
        return out
    }

    private fun write(ctx: Context, map: JSONObject) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_ENTRIES, map.toString())
            .apply()
    }

    /** 超出上限时丢掉最久没听的那些（更新时间升序取前 N 个）。 */
    private fun prune(map: JSONObject) {
        val overflow = map.length() - MAX_ENTRIES
        if (overflow <= 0) return
        map.keys().asSequence()
            .sortedBy { map.optJSONObject(it)?.optLong("u") ?: 0L }
            .take(overflow)
            .forEach { map.remove(it) }
    }
}

/**
 * 「继续播放」的起播位置：上次已经播到这首最后 1 秒内，视为听完，从 0 开始；
 * 否则回到上次的位置。
 *
 * 抽成纯函数是为了单测（不依赖 Context）：专辑页、未来的其它入口都从这里取，
 * 不会出现「一处从 0 播、一处从末尾播」。
 */
fun resumeStartMs(positionMs: Long, trackSeconds: Int): Long {
    val pos = positionMs.coerceAtLeast(0L)
    if (trackSeconds <= 0) return pos
    return if (pos >= trackSeconds * 1000L - 1_000L) 0L else pos
}
