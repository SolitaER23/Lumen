package app.lumen.player.downloads

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 下载记录的唯一落盘入口。
 *
 * 只存**元数据**（JSON 一列），音频/封面/歌词是独立文件：删除资源时不会因为
 * 写半截 JSON 而把整条记录写坏；进程被杀后也能从记录 + 残留 .part 继续下载。
 *
 * 复用旧版下载功能的 prefs 文件 lumen_downloads，保证「清除本机数据」的既有
 * 白名单（LocalData.wipe）继续覆盖它。
 */
object DownloadStore {
    private const val PREFS = "lumen_downloads"
    private const val KEY = "entries_v2"

    fun load(ctx: Context): List<DownloadEntry> = runCatching {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return emptyList()
        decode(raw)
    }.getOrDefault(emptyList())

    fun save(ctx: Context, entries: List<DownloadEntry>) {
        runCatching {
            val edit = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            if (entries.isEmpty()) {
                edit.remove(KEY)
            } else {
                edit.putString(KEY, encode(entries))
            }
            // 进度更新频率较高：这里在 IO 线程调用，commit 能保证进程被杀后状态不丢
            edit.commit()
        }
    }

    fun clear(ctx: Context) {
        runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    internal fun encode(entries: List<DownloadEntry>): String {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("key", e.key)
                    put("trackId", e.trackId)
                    put("scope", e.scope)
                    put("storage", e.storage)
                    put("albumId", e.albumId)
                    put("title", e.title)
                    put("artist", e.artist)
                    put("album", e.album)
                    put("suffix", e.suffix)
                    put("seconds", e.seconds)
                    put("state", e.state.name)
                    put("phase", e.phase.name)
                    put("bytesTotal", e.bytesTotal)
                    put("bytesDownloaded", e.bytesDownloaded)
                    put("audioBytes", e.audioBytes)
                    put("coverBytes", e.coverBytes)
                    put("lyricsBytes", e.lyricsBytes)
                    put("hasAudio", e.hasAudio)
                    put("hasCover", e.hasCover)
                    put("hasLyrics", e.hasLyrics)
                    put("errorCode", e.errorCode)
                    put("errorDetail", e.errorDetail)
                    put("createdAt", e.createdAt)
                    put("updatedAt", e.updatedAt)
                },
            )
        }
        return arr.toString()
    }

    internal fun decode(raw: String): List<DownloadEntry> = runCatching {
        val arr = JSONArray(raw)
        val out = ArrayList<DownloadEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val key = o.optString("key")
            val trackId = o.optString("trackId")
            if (key.isBlank() || trackId.isBlank()) continue
            out += DownloadEntry(
                key = key,
                trackId = trackId,
                scope = o.optString("scope"),
                storage = o.optString("storage"),
                albumId = o.optString("albumId"),
                title = o.optString("title"),
                artist = o.optString("artist"),
                album = o.optString("album"),
                suffix = o.optString("suffix"),
                seconds = o.optInt("seconds"),
                state = enumOr(o.optString("state"), DownloadState.QUEUED),
                phase = enumOr(o.optString("phase"), DownloadPhase.AUDIO),
                bytesTotal = o.optLong("bytesTotal"),
                bytesDownloaded = o.optLong("bytesDownloaded"),
                audioBytes = o.optLong("audioBytes"),
                coverBytes = o.optLong("coverBytes"),
                lyricsBytes = o.optLong("lyricsBytes"),
                hasAudio = o.optBoolean("hasAudio"),
                hasCover = o.optBoolean("hasCover"),
                hasLyrics = o.optBoolean("hasLyrics"),
                errorCode = o.optString("errorCode"),
                errorDetail = o.optString("errorDetail").take(160),
                createdAt = o.optLong("createdAt"),
                updatedAt = o.optLong("updatedAt"),
            )
        }
        out
    }.getOrDefault(emptyList())

    private inline fun <reified T : Enum<T>> enumOr(name: String, fallback: T): T =
        runCatching { enumValueOf<T>(name) }.getOrDefault(fallback)
}
