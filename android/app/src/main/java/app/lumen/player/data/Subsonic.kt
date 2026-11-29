package app.lumen.player.data

import app.lumen.player.util.L10n
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import com.google.gson.JsonObject
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.HttpException
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@kotlinx.serialization.Serializable
data class Album(
    val id: String,
    val name: String,
    val artist: String,
    val coverId: String,
    val songCount: Int,
    val year: Int,
    /**
     * 加入曲库的时间（epoch 毫秒，Subsonic 的 `created`）。
     *
     * 0 表示服务器没给这个字段（旧存档、部分实现）：排序时按名称兜底，
     * 不会因为全是 0 而把列表顺序打乱。
     */
    val created: Long = 0L,
)

/**
 * 一段逐字 / 逐音节时间片（OpenSubsonic songLyrics v2 enhanced 的 cue）。
 *
 * start/end 是 [LyricLine.text] 内的字符下标（含头不含尾）：
 * 响应里的 byteStart/byteEnd 是 UTF-8 字节偏移，解析时已经换算成字符，
 * 渲染时可以直接拿去给 AnnotatedString 打样式。
 */
data class LyricWord(val startMs: Long, val endMs: Long, val start: Int, val end: Int)

/** 一行歌词：startMs 为 0 表示无时间轴（纯文本歌词）；words 非空表示有逐字时间片 */
data class LyricLine(
    val startMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
)

data class Artist(
    val id: String,
    val name: String,
    val albumCount: Int,
    val coverId: String,
)

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val albumId: String,
    val album: String = "",
    val disc: Int = 1,
    val track: Int = 0,
    val seconds: Int = 0,
    val suffix: String = "",
)

// ---------------------------------------------------------------------------
// 纯函数：URL 构造与响应解析（可在 JVM 单元测试里直接验证）
// ---------------------------------------------------------------------------

internal fun md5Hex(s: String): String {
    val d = MessageDigest.getInstance("MD5").digest(s.toByteArray())
    return d.joinToString("") { "%02x".format(it) }
}

internal fun restUrl(
    base: String,
    path: String,
    user: String,
    token: String,
    salt: String,
    version: String = "1.16.1",
    client: String = "Lumen",
    extra: Map<String, String> = emptyMap(),
): HttpUrl {
    val b = "${base.trimEnd('/')}/rest/$path".toHttpUrl().newBuilder()
        .addQueryParameter("u", user)
        .addQueryParameter("t", token)
        .addQueryParameter("s", salt)
        .addQueryParameter("v", version)
        .addQueryParameter("c", client)
        .addQueryParameter("f", "json")
    extra.forEach { (k, v) -> b.addQueryParameter(k, v) }
    return b.build()
}

/** `getAlbumList2` 的 `subsonic-response` 根节点 → 专辑列表 */
internal fun parseAlbumList(root: JSONObject): List<Album> {
    val arr = root.optJSONObject("albumList2")?.optJSONArray("album") ?: return emptyList()
    return (0 until arr.length()).map { i ->
        val a = arr.getJSONObject(i)
        Album(
            id = a.optString("id"),
            name = a.optString("name"),
            artist = a.optString("artist"),
            coverId = a.optString("coverArt"),
            songCount = a.optInt("songCount"),
            year = a.optInt("year"),
            created = parseCreatedMs(a.optString("created")),
        )
    }
}

/**
 * Subsonic / OpenSubsonic 的 `created` 是 ISO-8601（Navidrome 返回 `2016-06-20T00:00:00Z`）。
 *
 * 解析失败一律返回 0，不抛异常：一张专辑的日期格式不对不能把整个曲库列表打掉，
 * 排序端会把 0 当作「最旧」并用名称兜底。
 */
internal fun parseCreatedMs(raw: String): Long {
    if (raw.isBlank()) return 0L
    return runCatching { java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
        .recoverCatching {
            java.time.LocalDateTime.parse(raw).toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
        }
        .getOrDefault(0L)
}

/** `getAlbum` 的 `subsonic-response` 根节点 → 曲目（按碟号、轨号排序） */
internal fun parseAlbumDetail(root: JSONObject, albumId: String): List<Track> {
    val arr = root.optJSONObject("album")?.optJSONArray("song") ?: return emptyList()
    return (0 until arr.length()).map { i ->
        val s = arr.getJSONObject(i)
        Track(
            id = s.optString("id"),
            title = s.optString("title"),
            artist = s.optString("artist"),
            albumId = albumId,
            album = s.optString("album"),
            disc = s.optInt("discNumber", 1).coerceAtLeast(1),
            track = s.optInt("track", i + 1),
            seconds = s.optInt("duration"),
            suffix = s.optString("suffix"),
        )
    }.sortedWith(compareBy({ it.disc }, { it.track }))
}

/** `getArtists` 的 `subsonic-response` 根节点 → 艺人列表（按名字排序） */
internal fun parseArtists(root: JSONObject): List<Artist> {
    val indexes = root.optJSONObject("artists")?.optJSONArray("index") ?: return emptyList()
    val out = mutableListOf<Artist>()
    for (i in 0 until indexes.length()) {
        val arr = indexes.getJSONObject(i).optJSONArray("artist") ?: continue
        for (j in 0 until arr.length()) {
            val a = arr.getJSONObject(j)
            val name = a.optString("name")
            if (name.isBlank()) continue
            out += Artist(
                id = a.optString("id"),
                name = name,
                albumCount = a.optInt("albumCount"),
                coverId = a.optString("coverArt").ifBlank { a.optString("id") },
            )
        }
    }
    return out.sortedBy { it.name.lowercase() }
}

/** `getArtist` → 该艺人的专辑（同时带回艺人信息） */
internal fun parseArtistDetail(root: JSONObject): Pair<Artist, List<Album>>? {
    val a = root.optJSONObject("artist") ?: return null
    val name = a.optString("name")
    val artist = Artist(
        id = a.optString("id"),
        name = name,
        albumCount = a.optInt("albumCount"),
        coverId = a.optString("coverArt").ifBlank { a.optString("id") },
    )
    val arr = a.optJSONArray("album") ?: return artist to emptyList()
    val albums = (0 until arr.length()).map { i ->
        val al = arr.getJSONObject(i)
        Album(
            id = al.optString("id"),
            name = al.optString("name"),
            artist = al.optString("artist").ifBlank { name },
            coverId = al.optString("coverArt"),
            songCount = al.optInt("songCount"),
            year = al.optInt("year"),
            created = parseCreatedMs(al.optString("created")),
        )
    }.sortedByDescending { it.year }
    return artist to albums
}


// ---------------------------------------------------------------------------
// 歌词：OpenSubsonic songLyrics（含 v2 enhanced 的逐字 cueLine）
// ---------------------------------------------------------------------------

/**
 * UTF-8 字节区间 → 字符下标区间（含头不含尾）。
 *
 * 规范（openapi cue.byteStart/byteEnd）与 Navidrome 的实现都是**闭区间**：
 * Navidrome 里 byteEnd = end - 1（最后一个字节的下标）。所以 byteEnd 经常落在
 * 多字节字符的中间（中文一字 3 字节），不能按"exclusive 边界"去取起始字符，
 * 否则每个词都会少一个字；单字 CJK 词更会直接对不上而整片丢弃。
 */
internal fun utf8CharSpan(value: String, byteStart: Int, byteEnd: Int): Pair<Int, Int>? {
    if (byteStart < 0 || byteEnd < byteStart) return null
    val bytes = value.toByteArray(Charsets.UTF_8)
    if (byteEnd >= bytes.size) return null

    var bi = 0
    var ci = 0
    var startChar = -1
    var endChar = -1
    while (bi < bytes.size) {
        val b = bytes[bi].toInt() and 0xFF
        val len = when {
            b < 0x80 -> 1
            b and 0xE0 == 0xC0 -> 2
            b and 0xF0 == 0xE0 -> 3
            b and 0xF8 == 0xF0 -> 4
            else -> return null
        }
        if (bi + len > bytes.size) return null
        val lastByteOfChar = bi + len - 1
        if (startChar < 0 && byteStart in bi..lastByteOfChar) startChar = ci
        if (byteEnd in bi..lastByteOfChar) {
            endChar = ci + 1
            break
        }
        bi += len
        ci++
    }
    if (startChar < 0 || endChar <= startChar) return null
    return startChar to endChar
}

/**
 * getLyricsBySongId 的响应根节点 → 歌词行。
 *
 * - 只取 kind=main：enhanced=true 时服务端还会返回 translation / pronunciation 层，
 *   不能因为它们在前面就把翻译当正文；
 * - 有 cueLine 时按 index 合成逐字时间片，没有就退回 line 的行级时间轴；
 * - offset 为正值表示歌词提前出现，所以显示时间 = start - offset。
 */
internal fun parseStructuredLyrics(root: JSONObject): List<LyricLine>? {
    val entries = root.optJSONObject("lyricsList")?.optJSONArray("structuredLyrics") ?: return null
    var main: JSONObject? = null
    for (i in 0 until entries.length()) {
        val o = entries.optJSONObject(i) ?: continue
        if (o.optString("kind").ifBlank { "main" } == "main") {
            main = o
            break
        }
    }
    // 老服务端（songLyrics v1）不返回 kind，取第一个有条目的
    val structured = main ?: run {
        for (i in 0 until entries.length()) {
            val o = entries.optJSONObject(i) ?: continue
            if (o.optJSONArray("line") != null || o.optJSONArray("cueLine") != null) return@run o
        }
        null
    } ?: return null

    val offset = structured.optLong("offset", 0L)
    fun displayTime(ms: Long): Long = (ms - offset).coerceAtLeast(0L)

    val lineArr = structured.optJSONArray("line")
    val cueArr = structured.optJSONArray("cueLine")
    val out = ArrayList<LyricLine>(lineArr?.length() ?: 0)

    // 多声部（对唱 / 和声）：agents 里 role=main 是主唱层，cueLine / cue 的 agentId 指向它。
    // 只渲染主唱层，否则同一行会出现两次、或和声的字插进主唱行里。
    val agents = structured.optJSONArray("agents")
    val mainAgentId = agents?.let { arr ->
        (0 until arr.length())
            .mapNotNull { arr.optJSONObject(it) }
            .firstOrNull { it.optString("role") == "main" }
            ?.optString("id")
    }?.takeIf { it.isNotBlank() }

    if (cueArr != null && cueArr.length() > 0) {
        val seenIndexes = HashSet<Int>()
        for (i in 0 until cueArr.length()) {
            val cueLine = cueArr.optJSONObject(i) ?: continue
            val lineAgent = cueLine.optString("agentId")
            if (mainAgentId != null && lineAgent.isNotBlank() && lineAgent != mainAgentId) continue
            val text = cueLine.optString("value")
            if (text.isBlank()) continue
            val index = cueLine.optInt("index", i)
            // 同一行可能有多个 agent 的 cueLine：主唱层只取第一条
            if (!seenIndexes.add(index)) continue
            val parent = lineArr?.optJSONObject(index)
            val rawStart = if (cueLine.has("start")) {
                cueLine.optLong("start", 0L)
            } else {
                parent?.optLong("start", 0L) ?: 0L
            }
            out.add(
                LyricLine(
                    displayTime(rawStart),
                    text,
                    parseCues(cueLine.optJSONArray("cue"), text, ::displayTime, mainAgentId),
                ),
            )
        }
    } else if (lineArr != null) {
        for (i in 0 until lineArr.length()) {
            val o = lineArr.optJSONObject(i) ?: continue
            val text = o.optString("value")
            if (text.isBlank()) continue
            out.add(LyricLine(displayTime(o.optLong("start", 0L)), text))
        }
    }
    if (out.isEmpty()) return null
    out.sortBy { it.startMs }
    return fillWordEnds(out)
}

/** cueLine.cue → 逐字时间片；byte 偏移（闭区间）换成字符偏移，换不出来就跳过。 */
private fun parseCues(
    cues: JSONArray?,
    text: String,
    displayTime: (Long) -> Long,
    mainAgentId: String?,
): List<LyricWord> {
    if (cues == null || cues.length() == 0) return emptyList()
    val out = ArrayList<LyricWord>(cues.length())
    for (i in 0 until cues.length()) {
        val c = cues.optJSONObject(i) ?: continue
        val cueAgent = c.optString("agentId")
        if (mainAgentId != null && cueAgent.isNotBlank() && cueAgent != mainAgentId) continue
        val span = utf8CharSpan(text, c.optInt("byteStart", -1), c.optInt("byteEnd", -1)) ?: continue
        val start = displayTime(c.optLong("start", 0L))
        val end = if (c.has("end")) displayTime(c.optLong("end", start)) else start
        out.add(LyricWord(startMs = start, endMs = end.coerceAtLeast(start), start = span.first, end = span.second))
    }
    return out
}

/**
 * 没有 end 的逐字片（Enhanced LRC 只有开始时间那类）：
 * 用下一片的开始补齐，最后一片用下一行的开始（末行再加 4 秒），保证每片都有正时长。
 */
private fun fillWordEnds(lines: List<LyricLine>): List<LyricLine> = lines.mapIndexed { index, line ->
    if (line.words.isEmpty()) return@mapIndexed line
    val lineEnd = lines.getOrNull(index + 1)?.startMs ?: (line.startMs + 4_000L)
    val words = line.words.mapIndexed { wi, w ->
        if (w.endMs > w.startMs) return@mapIndexed w
        val next = line.words.getOrNull(wi + 1)?.startMs ?: lineEnd
        w.copy(endMs = next.coerceAtLeast(w.startMs + 1L))
    }
    line.copy(words = words)
}
/** `search3` → (艺人, 专辑) */
internal fun parseSearch(root: JSONObject): Pair<List<Artist>, List<Album>> {
    val r = root.optJSONObject("searchResult3") ?: return emptyList<Artist>() to emptyList()
    val artists = r.optJSONArray("artist")?.let { arr ->
        (0 until arr.length()).map { i ->
            val a = arr.getJSONObject(i)
            Artist(
                id = a.optString("id"),
                name = a.optString("name"),
                albumCount = a.optInt("albumCount"),
                coverId = a.optString("coverArt").ifBlank { a.optString("id") },
            )
        }
    } ?: emptyList()
    val albums = r.optJSONArray("album")?.let { arr ->
        (0 until arr.length()).map { i ->
            val a = arr.getJSONObject(i)
            Album(
                id = a.optString("id"),
                name = a.optString("name"),
                artist = a.optString("artist"),
                coverId = a.optString("coverArt"),
                songCount = a.optInt("songCount"),
                year = a.optInt("year"),
            )
        }
    } ?: emptyList()
    return artists to albums
}
/** search3 全量解析：艺人 + 专辑 + 曲目。 */
internal fun parseSearchFull(root: JSONObject): Triple<List<Artist>, List<Album>, List<Track>> {
    val (artists, albums) = parseSearch(root)
    val songs = ArrayList<Track>()
    root.optJSONObject("searchResult3")?.optJSONArray("song")?.let { arr ->
        for (k in 0 until arr.length()) {
            val o = arr.optJSONObject(k) ?: continue
            val id = o.optString("id")
            if (id.isBlank()) continue
            songs.add(
                Track(
                    id = id,
                    title = o.optString("title", ""),
                    artist = o.optString("artist", ""),
                    albumId = o.optString("albumId", ""),
                    album = o.optString("album", ""),
                    disc = o.optInt("discNumber", 1).coerceAtLeast(1),
                    track = o.optInt("track", 0),
                    seconds = o.optInt("duration", 0),
                    suffix = o.optString("suffix", ""),
                ),
            )
        }
    }
    return Triple(artists, albums, songs)
}


/** 服务端返回 `status=ok` 才算成功，否则抛出带服务端消息的异常 */
internal fun checkStatus(root: JSONObject) {
    if (root.optString("status") != "ok") {
        val err = root.optJSONObject("error")
        error(err?.optString("message")?.takeIf { it.isNotBlank() } ?: "Subsonic error")
    }
}

/** 把响应 body 解成 `subsonic-response` 根节点 */
internal fun parseRoot(body: String): JSONObject {
    val root = JSONObject(body).getJSONObject("subsonic-response")
    checkStatus(root)
    return root
}

/** Retrofit 接口：所有 Subsonic 方法都是 `rest/<method>` + query 参数。 */
private interface SubsonicApi {
    @retrofit2.http.GET("rest/{method}")
    fun call(
        @retrofit2.http.Path("method") method: String,
        @retrofit2.http.QueryMap params: Map<String, String>,
    ): retrofit2.Call<JsonObject>
}

/** OpenSubsonic 客户端：token + salt 认证。 */
class SubsonicClient(cfg: ServerConfig, saltOverride: String? = null) {
    private val base = cfg.base.trimEnd('/')

    init {
        // 策略必须在数据层兜底：登录页只是"第一道门"
        NetworkGate.check(base)
    }
    private val user = cfg.user
    private val password = cfg.password
    // 注意：构造参数不能与属性同名，否则属性初始化时会被参数（null）遮蔽，token 会算成 md5(pw + "null")
    private val salt = saltOverride ?: Integer.toHexString((System.nanoTime() and 0xFFFFFFFF).toInt())
    private val token = md5Hex(password + salt)


    private val http = app.lumen.player.util.Http.client

    // Retrofit + Gson 负责请求/解析，Gson 的 JsonObject 再转成 org.json 供现有解析器复用
    private val api: SubsonicApi by lazy {
        Retrofit.Builder()
            .baseUrl("$base/")
            .client(http)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(SubsonicApi::class.java)
    }

    private fun get(path: String, extra: Map<String, String> = emptyMap()): JSONObject {
        val params = HashMap<String, String>(extra)
        params["u"] = user
        params["t"] = token
        params["s"] = salt
        params["v"] = "1.16.1"
        params["c"] = "Lumen"
        params["f"] = "json"
        val response = try {
            api.call(path, params).execute()
        } catch (e: Exception) {
            error(e.message ?: L10n.t("网络错误"))
        }
        if (!response.isSuccessful) error("HTTP ${response.code()}")
        val json = response.body() ?: error("empty body")
        return parseRoot(json.toString())
    }

    fun ping(): Boolean = get("ping.view").optString("status") == "ok"

    /** 分页拉取全部专辑（服务端单页上限通常为 500）。 */
    fun albums(pageSize: Int = 500): List<Album> {
        val out = ArrayList<Album>()
        var offset = 0
        while (offset < 20000) {
            val page = parseAlbumList(
                get(
                    "getAlbumList2.view",
                    mapOf(
                        "type" to "alphabeticalByName",
                        "size" to "$pageSize",
                        "offset" to "$offset",
                    ),
                ),
            )
            out += page
            if (page.size < pageSize) break
            offset += pageSize
        }
        return out
    }

    fun tracks(albumId: String): List<Track> =
        parseAlbumDetail(get("getAlbum.view", mapOf("id" to albumId)), albumId)

    fun streamUrl(id: String): String = restUrl(base, "stream.view", user, token, salt, extra = mapOf("id" to id)).toString()

    fun artists(): List<Artist> = parseArtists(get("getArtists.view"))

    fun artistDetail(id: String): Pair<Artist, List<Album>>? =
        parseArtistDetail(get("getArtist.view", mapOf("id" to id)))

    fun search(query: String): Triple<List<Artist>, List<Album>, List<Track>> =
        parseSearchFull(
            get(
                "search3.view",
                mapOf("query" to query, "artistCount" to "20", "albumCount" to "30", "songCount" to "60"),
            ),
        )

    /** 播放上报：submission=false 为 Now Playing，true 才计入播放次数（Navidrome 统计依赖它）。 */
    fun scrobble(trackId: String, submission: Boolean) {
        get(
            "scrobble.view",
            mapOf(
                "id" to trackId,
                "submission" to submission.toString(),
                "time" to System.currentTimeMillis().toString(),
            ),
        )
    }

    /** songLyrics 扩展是否支持 v2（enhanced=true）；每个客户端只探测一次。 */
    private var enhancedLyricsSupported: Boolean? = null

    private fun supportsEnhancedLyrics(): Boolean {
        enhancedLyricsSupported?.let { return it }
        val supported = runCatching {
            val root = get("getOpenSubsonicExtensions.view")
            val arr = root.optJSONArray("openSubsonicExtensions") ?: return@runCatching false
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("name") != "songLyrics") continue
                val versions = o.optJSONArray("versions") ?: return@runCatching false
                return@runCatching (0 until versions.length()).any { versions.optInt(it) >= 2 }
            }
            false
        }.getOrDefault(false)
        enhancedLyricsSupported = supported
        return supported
    }

    /**
     * 歌词：优先 OpenSubsonic 的 getLyricsBySongId。
     *
     * 服务端声明 songLyrics v2 时带 `enhanced=true`：只有 enhanced 才会返回 cueLine
     * （逐字/逐音节时间片）与 kind=main/translation/pronunciation 的完整列表。
     * 不支持就退回行级时间轴的老响应，再退回 getLyrics 纯文本。
     */
    fun lyrics(trackId: String, title: String, artist: String): List<LyricLine>? {
        val enhanced = supportsEnhancedLyrics()
        var byId = runCatching {
            if (enhanced) {
                get("getLyricsBySongId.view", mapOf("id" to trackId, "enhanced" to "true"))
            } else {
                get("getLyricsBySongId.view", mapOf("id" to trackId))
            }
        }.getOrNull()
        if (byId == null && enhanced) {
            // 个别服务端对不认识的参数可能直接报错：退回不带 enhanced 的同类请求
            byId = runCatching { get("getLyricsBySongId.view", mapOf("id" to trackId)) }.getOrNull()
        }
        byId?.let { root ->
            parseStructuredLyrics(root)?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        val legacy = runCatching {
            get("getLyrics.view", mapOf("artist" to artist, "title" to title))
        }.getOrNull() ?: return null
        val value = legacy.optJSONObject("lyrics")?.optString("value").orEmpty()
        if (value.isBlank()) return null
        return value.split("\n").filter { it.isNotBlank() }.map { LyricLine(0L, it.trim()) }
    }

    fun coverUrl(id: String, size: Int = 400): String =
        restUrl(base, "getCoverArt.view", user, token, salt, extra = mapOf("id" to id, "size" to "$size")).toString()
}
