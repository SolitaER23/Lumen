package app.lumen.player.downloads

import java.security.MessageDigest

/** 下载任务的状态机：排队 → 下载中 → 成功 / 失败（失败可重试回排队）。 */
enum class DownloadState { QUEUED, DOWNLOADING, COMPLETED, FAILED }

/** 下载阶段：先音频，再封面，最后歌词；比单看百分比更能解释「为什么停在 100%」。 */
enum class DownloadPhase { AUDIO, COVER, LYRICS }

/** 可单独移除的关联资源。 */
enum class DownloadResource { AUDIO, COVER, LYRICS }

/**
 * 一首歌的下载记录。
 *
 * [key] 是唯一标识（账号作用域 + 曲目 id）：同一账号下重复播放只会命中同一条，
 * 不会重复入队；不同服务器上的同名 id 也不会互相覆盖。
 *
 * 资源状态分别用 has* + 字节数记录：管理页需要展示「音频/封面/歌词」各自的占用，
 * 并支持单独移除；只有音频存在时才算「已下载」，因为离线可听的是音频。
 */
data class DownloadEntry(
    val key: String = "",
    val trackId: String = "",
    val scope: String = "",
    /** 存储根：空串 = 应用内部目录；否则是用户通过 SAF 选择的目录树 URI */
    val storage: String = "",
    val albumId: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val suffix: String = "",
    val seconds: Int = 0,
    val state: DownloadState = DownloadState.QUEUED,
    val phase: DownloadPhase = DownloadPhase.AUDIO,
    val bytesTotal: Long = 0L,
    val bytesDownloaded: Long = 0L,
    val audioBytes: Long = 0L,
    val coverBytes: Long = 0L,
    val lyricsBytes: Long = 0L,
    val hasAudio: Boolean = false,
    val hasCover: Boolean = false,
    val hasLyrics: Boolean = false,
    /** 机器可读的错误码；UI 负责本地化，避免把中文状态写进磁盘。 */
    val errorCode: String = "",
    /** 已脱敏的补充信息（例如 HTTP 404），最多 160 字符。 */
    val errorDetail: String = "",
    /** 连续失败次数（手动/自动尝试都计入；成功下载后清零；达到上限标记为「已放弃」）。 */
    val failCount: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    /** 0f–1f；总字节未知时返回 0（UI 显示不确定进度）。 */
    val progress: Float get() = DownloadLogic.progressOf(state, bytesTotal, bytesDownloaded)

    val active: Boolean get() = state == DownloadState.QUEUED || state == DownloadState.DOWNLOADING

    /** 「已下载」标记只认音频：封面/歌词单独删掉后仍然可以离线听。 */
    val downloaded: Boolean get() = state == DownloadState.COMPLETED && hasAudio

    val waitingForWifi: Boolean get() = errorCode == DownloadLogic.ERR_WAITING_WIFI

    /** 连续失败达到上限：状态仍是 FAILED，但不再被「全部重试」/自动流程带起（单条手动重试仍可用）。 */
    val abandoned: Boolean get() = state == DownloadState.FAILED && errorCode == DownloadLogic.ERR_ABANDONED

    /**
     * 实际占用：音频可能还在下载中，此时 audioBytes 为 0，但 bytesDownloaded 已经落盘；
     * 用两者的较大值，设置页/管理页在下载途中也能显示真实占用。
     */
    val totalResourceBytes: Long get() = maxOf(audioBytes, bytesDownloaded) + coverBytes + lyricsBytes

    val hasAnyResource: Boolean get() = hasAudio || hasCover || hasLyrics

    /** 成功但缺封面/歌词：管理页提供「补齐资源」。 */
    val incomplete: Boolean get() = state == DownloadState.COMPLETED && (!hasAudio || !hasCover)

    fun has(resource: DownloadResource): Boolean = when (resource) {
        DownloadResource.AUDIO -> hasAudio
        DownloadResource.COVER -> hasCover
        DownloadResource.LYRICS -> hasLyrics
    }

    fun bytesOf(resource: DownloadResource): Long = when (resource) {
        DownloadResource.AUDIO -> audioBytes
        DownloadResource.COVER -> coverBytes
        DownloadResource.LYRICS -> lyricsBytes
    }

    fun without(resource: DownloadResource): DownloadEntry {
        val (a, c, l) = when (resource) {
            DownloadResource.AUDIO -> Triple(false, hasCover, hasLyrics)
            DownloadResource.COVER -> Triple(hasAudio, false, hasLyrics)
            DownloadResource.LYRICS -> Triple(hasAudio, hasCover, false)
        }
        return copy(
            hasAudio = a,
            hasCover = c,
            hasLyrics = l,
            audioBytes = if (resource == DownloadResource.AUDIO) 0L else audioBytes,
            coverBytes = if (resource == DownloadResource.COVER) 0L else coverBytes,
            lyricsBytes = if (resource == DownloadResource.LYRICS) 0L else lyricsBytes,
            bytesDownloaded = if (resource == DownloadResource.AUDIO) 0L else bytesDownloaded,
            bytesTotal = if (resource == DownloadResource.AUDIO) 0L else bytesTotal,
            state = if (resource == DownloadResource.AUDIO && (c || l)) DownloadState.COMPLETED else state,
            updatedAt = System.currentTimeMillis(),
        )
    }
}

/**
 * 下载逻辑中**不依赖 Android** 的部分：唯一键、目录名、进度、自动下载去重判定。
 * 单独放这里是让单元测试能在 JVM 上锁定这些约束（见 DownloadLogicTest）。
 */
object DownloadLogic {
    const val ERR_WAITING_WIFI = "waiting_wifi"
    const val ERR_NETWORK = "network"
    const val ERR_NO_SPACE = "no_space"
    const val ERR_HTTP = "http"
    const val ERR_IO = "io"
    const val ERR_SERVER = "server"

    /** 连续失败达到 [MAX_FAILURES] 次后的终态错误码（UI 显示「已放弃」）。 */
    const val ERR_ABANDONED = "abandoned"
    const val MAX_FAILURES = 3

    /** 唯一标识：账号作用域 + 曲目 id。作用域本身是哈希，不泄露服务器/用户名。 */
    fun keyOf(scope: String, trackId: String): String = scope + "|" + trackId

    fun scopeOfKey(key: String): String = key.substringBefore('|', "")

    fun trackOfKey(key: String): String = key.substringAfter('|', "")

    /** 目录名用摘要：曲目 id 可能含斜杠/中文/空格，直接拼路径会越界或不可移植。 */
    fun dirName(key: String): String = sha256Hex(key).take(24)

    fun progressOf(state: DownloadState, bytesTotal: Long, bytesDownloaded: Long): Float = when {
        state == DownloadState.COMPLETED -> 1f
        bytesTotal > 0L -> (bytesDownloaded.toDouble() / bytesTotal.toDouble()).toFloat().coerceIn(0f, 1f)
        else -> 0f
    }

    /**
     * 自动下载是否应跳过当前记录。
     *
     * - 进行中：重复点击/切歌不重复入队；
     * - 失败：不自动反复重试（交给用户点「重试」，避免坏服务端每首歌都打一次）；
     * - 已完成且有音频：封面/歌词是否缺失不影响离线可听，不重复下载；
     * - 其余（音频被移除、只有封面歌词）重新补齐音频。
     */
    fun shouldSkipAuto(existing: DownloadEntry?): Boolean = when {
        existing == null -> false
        existing.active -> true
        existing.state == DownloadState.FAILED -> true
        existing.state == DownloadState.COMPLETED && existing.hasAudio -> true
        else -> false
    }

    /**
     * 用户主动点「下载整张专辑」时是否跳过该曲目。
     *
     * 与 [shouldSkipAuto] 的差别只在失败项：自动下载不重试（坏服务端会每首歌都打一次），
     * 主动操作则重试一次并把已写的 .part 续传用上。
     * 「等待 Wi-Fi」不算跳过——重新入队等于让 [Downloads.startDownload] 再查一次网络。
     */
    fun shouldSkipManual(existing: DownloadEntry?): Boolean = when {
        existing == null -> false
        existing.waitingForWifi -> false
        existing.active -> true
        existing.state == DownloadState.COMPLETED && existing.hasAudio -> true
        else -> false
    }

    /** 一条记录发生变化后该写哪一层盘。 */
    enum class PersistKind { NONE, PROGRESS, METADATA }

    /**
     * 判断一次记录变化只需写进度，还是必须写完整元数据。
     *
     * 下载进度每 250ms 发布一次、1.5s 节流落盘；如果每次都把全部记录（几百条）重新序列化，
     * 写放大明显。只有 [DownloadEntry.bytesDownloaded] / [DownloadEntry.bytesTotal] 变化的
     * 写入单独走轻量进度文件，状态、阶段、资源标记等变化才写完整元数据。
     */
    fun persistKind(prev: DownloadEntry?, next: DownloadEntry): PersistKind {
        if (prev == null) return PersistKind.METADATA
        if (prev == next) return PersistKind.NONE
        val progressOnly = prev.copy(
            bytesDownloaded = next.bytesDownloaded,
            bytesTotal = next.bytesTotal,
        ) == next
        return if (progressOnly) PersistKind.PROGRESS else PersistKind.METADATA
    }

    /** 播放触发的自动下载该怎么做。 */
    enum class AutoDecision { SKIP, RESUME, ENQUEUE }

    /**
     * 播放触发的自动下载决策（纯逻辑，单测锁定）：
     * - 自动缓存关闭：一律不自动入队/恢复（即使有等待 Wi-Fi 的记录，也交给用户手动重试）；
     * - 等待 Wi-Fi 的记录：重新检查一次网络（Wi-Fi 回来就继续）；
     * - 其余按 [shouldSkipAuto] 决定跳过还是入队。
     */
    fun autoDecision(autoCache: Boolean, existing: DownloadEntry?): AutoDecision = when {
        !autoCache -> AutoDecision.SKIP
        existing?.waitingForWifi == true -> AutoDecision.RESUME
        shouldSkipAuto(existing) -> AutoDecision.SKIP
        else -> AutoDecision.ENQUEUE
    }

    /**
     * WorkManager 恢复器等待终止的判定：当前账号下是否还有需要继续处理的任务
     * （排队 / 下载中 / 等待 Wi-Fi）。完成、失败、其他账号都不算。
     */
    fun hasPendingWork(entries: List<DownloadEntry>, scope: String): Boolean =
        entries.any { it.scope == scope && (it.active || it.waitingForWifi) }

    /** 状态栏文案的稳定键（UI 再本地化）。 */
    fun statusKey(entry: DownloadEntry): String = when {
        entry.waitingForWifi -> "waiting_wifi"
        entry.state == DownloadState.QUEUED -> "queued"
        entry.state == DownloadState.DOWNLOADING -> when (entry.phase) {
            DownloadPhase.COVER -> "cover"
            DownloadPhase.LYRICS -> "lyrics"
            DownloadPhase.AUDIO -> "downloading"
        }
        entry.state == DownloadState.FAILED && entry.errorCode == ERR_ABANDONED -> "abandoned"
        entry.state == DownloadState.FAILED -> "failed"
        entry.state == DownloadState.COMPLETED && !entry.hasAudio -> "audio_removed"
        entry.state == DownloadState.COMPLETED -> "done"
        else -> "queued"
    }

    /** 一次失败后的 (新 failCount, 是否达到上限并标记「已放弃」)。 */
    fun afterFailure(failCount: Int): Pair<Int, Boolean> {
        val next = failCount + 1
        return next to (next >= MAX_FAILURES)
    }

    /**
     * 下载配额裁剪规划：当前账号占用超过 [quotaBytes] 时，返回要移除的 key。
     *
     * - 只考虑已完成且有音频（离线可听）的条目；排队 / 下载中 / 等待网络 / 音频已移除的不动；
     * - [protect] 里的 key（例如正在播放的队列）不动；
     * - 按「最久未听」优先：专辑级最后一次收听时间（[lastListenedAt]，来自 AlbumResumeStore）最早的先删，
     *   没听过的排最前（视为最久未听），同时间再按下载记录的 updatedAt / key 兜底；
     * - `quotaBytes <= 0` 表示不限制，返回空表。
     */
    fun planTrim(
        entries: List<DownloadEntry>,
        scope: String,
        quotaBytes: Long,
        lastListenedAt: Map<String, Long> = emptyMap(),
        protect: Set<String> = emptySet(),
    ): List<String> {
        if (quotaBytes <= 0L) return emptyList()
        val mine = entries.filter { it.scope == scope }
        var total = mine.sumOf { it.totalResourceBytes }
        if (total <= quotaBytes) return emptyList()
        val candidates = mine
            .filter { it.downloaded && it.key !in protect }
            .sortedWith(
                compareBy<DownloadEntry> { lastListenedAt[it.albumId] ?: Long.MIN_VALUE }
                    .thenBy { it.updatedAt }
                    .thenBy { it.key },
            )
        val out = ArrayList<String>()
        for (e in candidates) {
            if (total <= quotaBytes) break
            out += e.key
            total -= e.totalResourceBytes
        }
        return out
    }

    private fun sha256Hex(raw: String): String = runCatching {
        val d = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        d.joinToString("") { b -> "%02x".format(java.util.Locale.ROOT, b) }
    }.getOrDefault(Integer.toHexString(raw.hashCode()))
}
