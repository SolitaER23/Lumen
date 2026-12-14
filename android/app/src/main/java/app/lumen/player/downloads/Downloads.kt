package app.lumen.player.downloads

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.StatFs
import android.os.SystemClock
import app.lumen.player.data.LyricsCache
import app.lumen.player.data.SubsonicClient
import app.lumen.player.data.Track
import app.lumen.player.playback.MediaCache
import app.lumen.player.util.Http
import app.lumen.player.util.Logx
import app.lumen.player.util.Redact
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * 自动下载与下载管理。
 *
 * 设计要点：
 * - **应用私有目录** `filesDir/downloads/<hash>/`：不申请任何存储权限、不进 MediaStore，
 *   卸载即清理，符合 Android 对应用私有文件的预期；
 * - 一首歌一个唯一键（账号作用域 + 曲目 id），音频/封面/歌词作为同一条记录的三个资源；
 * - 音频先写 `.part` 再原子改名，失败后保留 `.part` 用 HTTP Range 续传；
 * - 状态用 [StateFlow] 暴露，播放页/专辑列表/设置页共享同一份快照，删除与完成会实时同步；
 * - 最多两路并发，避免和播放抢带宽；失败可重试，重试不会清掉已下载部分；
 * - 下载过程由前台服务挂进度通知（[DownloadService]），离开应用也能看到进度。
 */
object Downloads {
    private const val MAX_PARALLEL = 2
    private const val STORAGE_MARGIN = 24L * 1024 * 1024
    private const val UNKNOWN_SIZE_RESERVE = 64L * 1024 * 1024
    private const val PROGRESS_PUBLISH_MS = 250L
    /** 进度单独落盘的节流间隔（完整元数据只在状态跃迁时写） */
    private const val PERSIST_PROGRESS_EVERY_MS = 1500L

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(MAX_PARALLEL)
    private val lock = Any()
    private val map = LinkedHashMap<String, DownloadEntry>()
    private val jobs = HashMap<String, Job>()

    private val _entries = MutableStateFlow<List<DownloadEntry>>(emptyList())
    /** 全部账号的下载记录；UI 按当前 [scope] 过滤。 */
    val entries: StateFlow<List<DownloadEntry>> = _entries.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var initialized = false

    @Volatile
    private var lastProgressPersistAt = 0L

    /** 当前账号的命名空间（与流缓存同一套哈希，不含服务器/用户名明文）。 */
    fun scope(ctx: Context): String = MediaCache.accountScope(ctx)

    fun scopeOf(identity: String): String = MediaCache.scopeOf(identity)

    fun init(ctx: Context) {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            val app = ctx.applicationContext
            appContext = app
            val loaded = DownloadStore.load(app)
            // 进度是单独的小文件：进程被杀前最后一次元数据落盘可能比进度旧，
            // 用进度补丁把进行中条目的字节数补回最新（只增不减，避免倒退）
            val progress = DownloadStore.loadProgress(app)
            loaded.forEach { raw ->
                // 进程被杀时留下的「下载中」没有协程在跑，恢复为排队；.part 仍在，重试会续传
                val value = if (raw.state == DownloadState.DOWNLOADING) {
                    raw.copy(state = DownloadState.QUEUED, updatedAt = System.currentTimeMillis())
                } else {
                    raw
                }
                val patch = progress[value.key]
                val merged = if (patch != null && value.active) {
                    value.copy(
                        bytesDownloaded = maxOf(value.bytesDownloaded, patch.first),
                        bytesTotal = maxOf(value.bytesTotal, patch.second),
                    )
                } else {
                    value
                }
                map[merged.key] = merged
            }
            initialized = true
            publishLocked()
        }
        // 修正过「下载中→排队」时要落盘，否则下次启动还是旧状态
        persistAsync()
    }

    /**
     * 播放时自动下载音频、封面与（若存在）歌词。
     *
     * @return 是否新建/恢复了下载（false 表示已有进行中或已完成的记录，按唯一键去重）。
     */
    fun autoDownload(ctx: Context, track: Track, client: SubsonicClient): Boolean {
        init(ctx)
        if (track.id.isBlank()) return false
        val key = DownloadLogic.keyOf(scope(ctx), track.id)
        // 新记录记录当时的存储根；已有记录保留原根，换目录不会让旧下载失联
        val newStorage = DownloadSettings.newStorage(ctx)
        var created = false
        var waiting = false
        synchronized(lock) {
            val existing = map[key]
            when (DownloadLogic.autoDecision(DownloadSettings.autoCache(ctx), existing)) {
                DownloadLogic.AutoDecision.SKIP -> return false
                // 上次因「仅 Wi-Fi」暂停：每次播放都重新检查网络，Wi-Fi 回来就继续
                DownloadLogic.AutoDecision.RESUME -> waiting = true
                DownloadLogic.AutoDecision.ENQUEUE -> {
                    val now = System.currentTimeMillis()
                    val next = (existing ?: DownloadEntry(
                        key = key,
                        trackId = track.id,
                        storage = newStorage,
                        createdAt = now,
                    )).copy(
                        scope = scope(ctx),
                        albumId = track.albumId,
                        title = track.title,
                        artist = track.artist,
                        album = track.album,
                        suffix = track.suffix,
                        seconds = track.seconds,
                        state = DownloadState.QUEUED,
                        phase = if (existing?.hasAudio == true) DownloadPhase.COVER else DownloadPhase.AUDIO,
                        errorCode = "",
                        errorDetail = "",
                        updatedAt = now,
                    )
                    map[key] = next
                    created = true
                    publishLocked()
                }
            }
        }
        if (waiting) {
            startDownload(ctx, key, client)
            return true
        }
        if (created) {
            persistAsync()
            startDownload(ctx, key, client)
        }
        return created
    }
    /**
     * 用户主动「下载整张专辑」：把 [tracks] 里还没有音频的曲目全部入队。
     *
     * 与 [autoDownload] 的差别只有跳过规则（见 [DownloadLogic.shouldSkipManual]）：
     * 失败过的曲目会重试一次，等待 Wi-Fi 的曲目会重新查一次网络。
     * 已下载 / 正在下载的曲目跳过，所以重复点击是幂等的。
     *
     * 入队是同步完成的（持锁改内存 + 一次落盘），真正的下载仍由 [MAX_PARALLEL] 路并发跑，
     * 不会因为专辑有 20 首就同时开 20 个连接。
     *
     * @return 本次新建或重新排队的曲目数；0 表示没有需要下载的曲目。
     */
    fun downloadTracks(ctx: Context, tracks: List<Track>, client: SubsonicClient): Int {
        init(ctx)
        if (tracks.isEmpty()) return 0
        val currentScope = scope(ctx)
        // 与自动下载一致：新记录记下当时的存储根，换目录不会让旧下载失联
        val newStorage = DownloadSettings.newStorage(ctx)
        val now = System.currentTimeMillis()
        val toStart = ArrayList<String>(tracks.size)
        synchronized(lock) {
            tracks.forEach { track ->
                if (track.id.isBlank()) return@forEach
                val key = DownloadLogic.keyOf(currentScope, track.id)
                val existing = map[key]
                if (DownloadLogic.shouldSkipManual(existing)) return@forEach
                map[key] = (existing ?: DownloadEntry(
                    key = key,
                    trackId = track.id,
                    storage = newStorage,
                    createdAt = now,
                )).copy(
                    scope = currentScope,
                    albumId = track.albumId.ifBlank { existing?.albumId.orEmpty() },
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    suffix = track.suffix,
                    seconds = track.seconds,
                    state = DownloadState.QUEUED,
                    phase = if (existing?.hasAudio == true) DownloadPhase.COVER else DownloadPhase.AUDIO,
                    errorCode = "",
                    errorDetail = "",
                    updatedAt = now,
                )
                toStart += key
            }
            if (toStart.isNotEmpty()) publishLocked()
        }
        if (toStart.isEmpty()) return 0
        persistAsync()
        // 先全部入队再启动：中途失败也会保留「排在后面的还没开始」这个状态
        toStart.forEach { startDownload(ctx, it, client) }
        return toStart.size
    }

    /** 用户点「重试」：失败/缺资源的记录重新排队，已下载的字节继续复用。 */
    fun retry(ctx: Context, entry: DownloadEntry, client: SubsonicClient) {
        init(ctx)
        val current = synchronized(lock) { map[entry.key] } ?: return
        if (current.active) return
        mutate(entry.key) {
            it.copy(
                state = DownloadState.QUEUED,
                phase = if (it.hasAudio) DownloadPhase.COVER else DownloadPhase.AUDIO,
                errorCode = "",
                errorDetail = "",
                updatedAt = System.currentTimeMillis(),
            )
        }
        persistAsync()
        startDownload(ctx, entry.key, client)
    }

    /** 重试全部失败/等待网络的任务（管理页顶部按钮）。 */
    fun retryAll(ctx: Context, client: SubsonicClient) {
        init(ctx)
        val currentScope = scope(ctx)
        val targets = synchronized(lock) {
            map.values.filter {
                it.scope == currentScope &&
                    (
                        (it.state == DownloadState.FAILED && !it.abandoned) ||
                            it.waitingForWifi || it.incomplete
                        )
            }.map { it.key }
        }
        targets.forEach { key ->
            mutate(key) {
                it.copy(
                    state = DownloadState.QUEUED,
                    errorCode = "",
                    errorDetail = "",
                    updatedAt = System.currentTimeMillis(),
                )
            }
            startDownload(ctx, key, client)
        }
        if (targets.isNotEmpty()) persistAsync()
    }

    /**
     * 按下载配额清理：当前账号占用超过 [DownloadSettings.quotaBytes] 时，按「最久未听」移除下载。
     * 只删除已完成且有音频的条目；正在下载/等待网络/音频已移除的不动；不会自动调用（由界面按钮触发）。
     *
     * @return 被移除的条目数；0 表示未超限或无内容可删。
     */
    fun trimToQuota(ctx: Context): Int {
        init(ctx)
        val quota = DownloadSettings.quotaBytes(ctx)
        if (quota <= 0L) return 0
        val currentScope = scope(ctx)
        val heard = app.lumen.player.data.AlbumResumeStore.lastListenedAt(ctx)
        val snapshot = synchronized(lock) { map.values.toList() }
        val keys = DownloadLogic.planTrim(snapshot, currentScope, quota, heard)
        var removed = 0
        keys.forEach { key ->
            val entry = synchronized(lock) { map[key] } ?: return@forEach
            removeEntry(ctx, entry)
            removed++
        }
        return removed
    }

    /** 冷启动/登录后恢复排队中的任务。 */
    fun resume(ctx: Context, client: SubsonicClient) {
        init(ctx)
        val currentScope = scope(ctx)
        val queued = synchronized(lock) {
            map.values.filter { it.scope == currentScope && it.state == DownloadState.QUEUED }.map { it.key }
        }
        queued.forEach { startDownload(ctx, it, client) }
    }

    /** 删除整首：取消进行中的任务，并清掉目录里的音频/封面/歌词。 */
    fun removeEntry(ctx: Context, entry: DownloadEntry) {
        init(ctx)
        val job = synchronized(lock) {
            map.remove(entry.key)
            publishLocked()
            jobs.remove(entry.key)
        }
        job?.cancel()
        persistAsync()
        val app = ctx.applicationContext
        io.launch {
            runCatching { job?.join() }
            // 删除期间用户可能又播放同一首并重新入队：有新记录时不要删新文件
            val stillRemoved = synchronized(lock) { map[entry.key] == null }
            if (stillRemoved) DownloadStorage.deleteEntryDir(app, entry.storage, entry.key)
        }
    }

    /** 批量移除（下载管理按专辑/艺人分类时的「移除全部」）。 */
    fun removeEntries(ctx: Context, entries: List<DownloadEntry>) {
        init(ctx)
        if (entries.isEmpty()) return
        val byKey = entries.associateBy { it.key }
        val keys = byKey.keys
        val cancelled = synchronized(lock) {
            keys.forEach { key -> map.remove(key) }
            val jobsToCancel = keys.mapNotNull { key -> jobs.remove(key) }
            publishLocked()
            jobsToCancel
        }
        cancelled.forEach { it.cancel() }
        persistAsync()
        val app = ctx.applicationContext
        io.launch {
            cancelled.forEach { runCatching { it.join() } }
            keys.forEach { key ->
                // 删除期间用户可能又播放同一首并重新入队：有新记录时不要删新文件
                val stillRemoved = synchronized(lock) { map[key] == null }
                val storage = byKey[key]?.storage.orEmpty()
                if (stillRemoved) DownloadStorage.deleteEntryDir(app, storage, key)
            }
        }
    }

    /**
     * 移除单个关联资源。音频被移除但封面/歌词还在时保留记录（管理页仍可查看/清理），
     * 三者都移除后整条记录消失。
     */
    fun removeResource(ctx: Context, entry: DownloadEntry, resource: DownloadResource) {
        init(ctx)
        if (entry.active) return
        val next = entry.without(resource)
        synchronized(lock) {
            if (!next.hasAnyResource) {
                map.remove(entry.key)
                jobs.remove(entry.key)?.cancel()
            } else {
                map[entry.key] = next
            }
            publishLocked()
        }
        persistAsync()
        val app = ctx.applicationContext
        io.launch {
            // 删除期间同一首可能重新下载：新记录已持有该资源时不要删新文件
            val latest = synchronized(lock) { map[entry.key] }
            if (latest != null && latest.has(resource)) return@launch
            when (resource) {
                DownloadResource.AUDIO -> {
                    DownloadStorage.deleteResource(app, entry.storage, entry.key, DownloadStorage.AUDIO)
                    DownloadStorage.deleteResource(app, entry.storage, entry.key, DownloadStorage.AUDIO_PART)
                }
                DownloadResource.COVER -> {
                    DownloadStorage.deleteResource(app, entry.storage, entry.key, DownloadStorage.COVER)
                    DownloadStorage.deleteResource(app, entry.storage, entry.key, DownloadStorage.COVER_PART)
                }
                DownloadResource.LYRICS -> {
                    DownloadStorage.deleteResource(app, entry.storage, entry.key, DownloadStorage.LYRICS)
                    runCatching { LyricsCache.remove(app, entry.trackId) }
                }
            }
            if (!next.hasAnyResource) DownloadStorage.deleteEntryDir(app, entry.storage, entry.key)
        }
    }

    /** 离线播放地址：已下载音频返回本地 file:// 或 SAF content:// URI，否则 null。 */
    fun localAudioUrl(ctx: Context, trackId: String): String? {
        init(ctx)
        val key = DownloadLogic.keyOf(scope(ctx), trackId)
        val entry = synchronized(lock) { map[key] } ?: return null
        if (!entry.hasAudio) return null
        return DownloadStorage.resourceUri(ctx.applicationContext, entry.storage, entry.key, DownloadStorage.AUDIO)?.toString()
    }

    /** 管理页封面：内部目录给 File、外部目录给 content URI，Coil 都能读。 */
    fun coverModel(ctx: Context, entry: DownloadEntry): Any? {
        if (!entry.hasCover) return null
        return DownloadStorage.coverSource(ctx.applicationContext, entry.storage, entry.key)
    }

    /** 「清除本机数据」/切换账号清理时调用：取消任务、删目录与元数据。 */
    suspend fun clearAll(ctx: Context) {
        val snapshot = synchronized(lock) {
            val allJobs = jobs.values.toList()
            val allEntries = map.values.toList()
            jobs.clear()
            map.clear()
            publishLocked()
            allJobs to allEntries
        }
        val (toCancel, toDelete) = snapshot
        toCancel.forEach { it.cancel() }
        // 等正在写的协程退出后再删目录，避免 wipe 完成后又被写回半截文件
        toCancel.forEach { runCatching { it.join() } }
        val app = ctx.applicationContext
        toDelete.forEach { DownloadStorage.deleteEntryDir(app, it.storage, it.key) }
        runCatching { DownloadStorage.internalRoot(app).deleteRecursively() }
        synchronized(lock) { DownloadStore.clear(app) }
        DownloadService.stop(app)
    }

    // ---------------------------------------------------------------- internals

    private fun current(key: String): DownloadEntry? = synchronized(lock) { map[key] }

    private fun startDownload(ctx: Context, key: String, client: SubsonicClient) {
        val app = ctx.applicationContext
        if (current(key) == null) return
        // 登记 WorkManager 恢复：进程被杀 / 重启 / 离线转在线后自动续跑（约束由 WorkManager 承载）。
        // 即使当前因「仅 Wi-Fi」被暂停也要登记，网络条件满足时 worker 会重新恢复。
        DownloadWork.enqueue(app)
        if (!networkAllowed(app)) {
            markWaitingForWifi(key)
            return
        }
        val job = io.launch(start = CoroutineStart.LAZY) {
            gate.withPermit { runDownload(app, key, client) }
        }
        synchronized(lock) {
            jobs[key]?.let { if (it.isActive) { job.cancel(); return } }
            jobs[key] = job
        }
        job.invokeOnCompletion {
            synchronized(lock) { if (jobs[key] === job) jobs.remove(key) }
        }
        job.start()
        runCatching { DownloadService.start(app) }
    }

    private fun markWaitingForWifi(key: String) {
        mutate(key) {
            it.copy(
                state = DownloadState.QUEUED,
                errorCode = DownloadLogic.ERR_WAITING_WIFI,
                errorDetail = "",
                updatedAt = System.currentTimeMillis(),
            )
        }
        persistAsync()
    }

    private suspend fun runDownload(ctx: Context, key: String, client: SubsonicClient) {
        val start = current(key) ?: return
        if (!networkAllowed(ctx)) {
            markWaitingForWifi(key)
            return
        }
        mutate(key) {
            it.copy(
                state = DownloadState.DOWNLOADING,
                phase = if (it.hasAudio) DownloadPhase.COVER else DownloadPhase.AUDIO,
                errorCode = "",
                errorDetail = "",
                updatedAt = System.currentTimeMillis(),
            )
        }
        try {
            var entry = current(key) ?: return
            if (!entry.hasAudio) {
                // SAF 落盘是"复制 .part → 正式文件"：若进程在复制中被杀，正式文件可能是半截。
                // 记录仍是 hasAudio=false，这里先清掉残留再重下，避免把半截音频当成完整文件。
                DownloadStorage.deleteResource(ctx, entry.storage, key, DownloadStorage.AUDIO)
                try {
                    downloadAudio(ctx, key, client, entry)
                } catch (e: IncompleteBodyException) {
                    // 大小校验不一致（Content-Length/Content-Range 与实际写入不符）：丢掉半成品自动重下一次
                    DownloadStorage.deleteResource(ctx, entry.storage, key, DownloadStorage.AUDIO_PART)
                    downloadAudio(ctx, key, client, entry)
                }
            }
            entry = current(key) ?: return
            if (!entry.hasCover) {
                runCatching { downloadCover(ctx, key, client, entry) }
                    .onFailure { Logx.w("LumenDownloads", "cover failed key=" + DownloadLogic.dirName(key)) }
            }
            entry = current(key) ?: return
            if (!entry.hasLyrics) {
                runCatching { downloadLyrics(ctx, key, client, entry) }
                    .onFailure { Logx.w("LumenDownloads", "lyrics failed key=" + DownloadLogic.dirName(key)) }
            }
            entry = current(key) ?: return
            if (!entry.hasAudio) throw IOException("audio missing")
            val done = mutate(key) {
                val total = if (it.bytesTotal > 0L) it.bytesTotal else it.audioBytes
                it.copy(
                    state = DownloadState.COMPLETED,
                    phase = DownloadPhase.AUDIO,
                    bytesTotal = total,
                    bytesDownloaded = total,
                    errorCode = "",
                    errorDetail = "",
                    failCount = 0,
                    updatedAt = System.currentTimeMillis(),
                )
            }
            if (done == null) return
            persistNow(ctx)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            fail(key, e)
            persistNow(ctx)
        }
    }

    private suspend fun downloadAudio(
        ctx: Context,
        key: String,
        client: SubsonicClient,
        entry: DownloadEntry,
    ) {
        val storage = entry.storage
        val existing = DownloadStorage.length(ctx, storage, key, DownloadStorage.AUDIO)
        if (existing > 0L) {
            mutate(key) {
                it.copy(
                    hasAudio = true,
                    audioBytes = existing,
                    bytesTotal = it.bytesTotal.takeIf { total -> total > 0L } ?: existing,
                    bytesDownloaded = it.bytesTotal.takeIf { total -> total > 0L } ?: existing,
                    phase = DownloadPhase.COVER,
                    updatedAt = System.currentTimeMillis(),
                )
            }
            return
        }
        var offset = DownloadStorage.length(ctx, storage, key, DownloadStorage.AUDIO_PART)
        val request = Request.Builder()
            .url(audioUrlFor(client, entry))
            // identity：避免 OkHttp 透明 gzip 让 Content-Length 与实际写入字节不一致，
            // 否则断点续传的 Range 偏移和完成校验都会错位
            .header("Accept-Encoding", "identity")
            .apply { if (offset > 0L) header("Range", "bytes=" + offset + "-") }
            .get()
            .build()
        Http.slowClient().newCall(request).execute().use { response ->
            val code = response.code
            if (code == 416) {
                // .part 比远端还大（换服务器/文件被替换）：丢掉断点，重试从头开始
                DownloadStorage.deleteResource(ctx, storage, key, DownloadStorage.AUDIO_PART)
                throw IOException("range not satisfiable")
            }
            if (code != 200 && code != 206) throw HttpStatusException(code)
            if (code == 200 && offset > 0L) {
                // 服务器不支持断点续传：丢弃残缺部分，从头开始
                DownloadStorage.deleteResource(ctx, storage, key, DownloadStorage.AUDIO_PART)
                offset = 0L
            }
            val total = totalBytesOf(response, offset)
            val remaining = if (total > 0L) (total - offset).coerceAtLeast(0L) else UNKNOWN_SIZE_RESERVE
            if (!hasEnoughSpace(ctx, remaining)) throw NoSpaceException()
            mutate(key) {
                it.copy(
                    phase = DownloadPhase.AUDIO,
                    bytesTotal = total.takeIf { v -> v > 0L } ?: it.bytesTotal,
                    bytesDownloaded = offset,
                    updatedAt = System.currentTimeMillis(),
                )
            }
            var written = offset
            var lastPublish = 0L
            val body = response.body
            body.byteStream().use { input ->
                val output = DownloadStorage.openOutput(
                    ctx,
                    storage,
                    key,
                    DownloadStorage.AUDIO_PART,
                    append = offset > 0L,
                ) ?: throw IOException("cannot open download target")
                output.use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        written += read
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastPublish >= PROGRESS_PUBLISH_MS) {
                            lastPublish = now
                            mutate(key) {
                                it.copy(
                                    bytesDownloaded = written,
                                    bytesTotal = if (total > 0L) total else it.bytesTotal,
                                )
                            }
                        }
                    }
                }
            }
            if (total > 0L && written != total) throw IncompleteBodyException()
            if (!DownloadStorage.finalizeResource(
                    ctx,
                    storage,
                    key,
                    DownloadStorage.AUDIO_PART,
                    DownloadStorage.AUDIO,
                    "application/octet-stream",
                )
            ) {
                throw IOException("cannot finalize audio")
            }
            val size = DownloadStorage.length(ctx, storage, key, DownloadStorage.AUDIO)
            mutate(key) {
                it.copy(
                    hasAudio = true,
                    audioBytes = size,
                    bytesTotal = total.takeIf { v -> v > 0L } ?: size,
                    bytesDownloaded = total.takeIf { v -> v > 0L } ?: size,
                    phase = DownloadPhase.COVER,
                    updatedAt = System.currentTimeMillis(),
                )
            }
            persistAsync()
        }
    }

    private suspend fun downloadCover(
        ctx: Context,
        key: String,
        client: SubsonicClient,
        entry: DownloadEntry,
    ) {
        mutate(key) { it.copy(phase = DownloadPhase.COVER, updatedAt = System.currentTimeMillis()) }
        val coverId = entry.albumId.ifBlank { entry.trackId }
        val url = client.coverUrl(coverId, 600)
        val bytes = fetchSmall(ctx, url, entry, DownloadStorage.COVER, "image/jpeg", 12L * 1024 * 1024)
        mutate(key) {
            it.copy(
                hasCover = true,
                coverBytes = bytes,
                phase = DownloadPhase.LYRICS,
                updatedAt = System.currentTimeMillis(),
            )
        }
        persistAsync()
    }

    private suspend fun downloadLyrics(
        ctx: Context,
        key: String,
        client: SubsonicClient,
        entry: DownloadEntry,
    ) {
        mutate(key) { it.copy(phase = DownloadPhase.LYRICS, updatedAt = System.currentTimeMillis()) }
        val lines = runCatching { client.lyrics(entry.trackId, entry.title, entry.artist) }.getOrNull()
        if (lines.isNullOrEmpty()) return
        val arr = JSONArray()
        lines.forEach { line -> arr.put(JSONObject().put("t", line.startMs).put("s", line.text)) }
        if (!DownloadStorage.writeText(ctx, entry.storage, key, DownloadStorage.LYRICS, arr.toString())) {
            throw IOException("cannot write lyrics")
        }
        // 同步写入播放页的歌词缓存：离线打开播放页也能直接看到
        runCatching { LyricsCache.put(ctx, entry.trackId, lines) }
        val size = DownloadStorage.length(ctx, entry.storage, key, DownloadStorage.LYRICS)
        mutate(key) {
            it.copy(
                hasLyrics = true,
                lyricsBytes = size,
                updatedAt = System.currentTimeMillis(),
            )
        }
        persistAsync()
    }

    private suspend fun fetchSmall(
        ctx: Context,
        url: String,
        entry: DownloadEntry,
        resourceName: String,
        mimeType: String,
        maxBytes: Long,
    ): Long {
        val partName = resourceName + ".part"
        if (!hasEnoughSpace(ctx, 8L * 1024 * 1024)) throw NoSpaceException()
        DownloadStorage.deleteResource(ctx, entry.storage, entry.key, partName)
        val response = Http.slowClient().newCall(
            Request.Builder().url(url).header("Accept-Encoding", "identity").get().build(),
        ).execute()
        response.use { resp ->
            if (resp.code != 200) throw HttpStatusException(resp.code)
            var total = 0L
            val body = resp.body
            body.byteStream().use { input ->
                val output = DownloadStorage.openOutput(
                    ctx,
                    entry.storage,
                    entry.key,
                    partName,
                    append = false,
                ) ?: throw IOException("cannot open resource target")
                output.use { out ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > maxBytes) throw IOException("resource too large")
                        out.write(buffer, 0, read)
                    }
                }
            }
            if (total <= 0L) throw IOException("empty resource")
            if (!DownloadStorage.finalizeResource(
                    ctx,
                    entry.storage,
                    entry.key,
                    partName,
                    resourceName,
                    mimeType,
                )
            ) {
                throw IOException("cannot finalize resource")
            }
        }
        return DownloadStorage.length(ctx, entry.storage, entry.key, resourceName)
    }


    private fun fail(key: String, e: Exception) {
        val (code, detail) = classify(e)
        var attempts = 0
        mutate(key) {
            val (next, abandon) = DownloadLogic.afterFailure(it.failCount)
            attempts = next
            it.copy(
                state = DownloadState.FAILED,
                // 连续失败达到上限：标记「已放弃」（errorCode=abandoned），不再被自动/全部重试带起
                errorCode = if (abandon) DownloadLogic.ERR_ABANDONED else code,
                errorDetail = detail,
                failCount = next,
                updatedAt = System.currentTimeMillis(),
            )
        }
        Logx.w(
            "LumenDownloads",
            "download failed key=" + DownloadLogic.dirName(key) + " code=" + code + " attempts=" + attempts,
        )
    }

    private fun classify(e: Exception): Pair<String, String> = when (e) {
        is NoSpaceException -> DownloadLogic.ERR_NO_SPACE to ""
        is HttpStatusException -> DownloadLogic.ERR_HTTP to ("HTTP " + e.status)
        is IOException -> {
            val message = Redact.url(e.message).take(160)
            if (message.contains("timeout", ignoreCase = true) || message.contains("failed to connect", ignoreCase = true)) {
                DownloadLogic.ERR_NETWORK to message
            } else {
                DownloadLogic.ERR_IO to message
            }
        }
        else -> DownloadLogic.ERR_SERVER to Redact.url(e.message).take(160)
    }

    private fun mutate(key: String, block: (DownloadEntry) -> DownloadEntry): DownloadEntry? {
        var result: DownloadEntry? = null
        var kind = DownloadLogic.PersistKind.NONE
        synchronized(lock) {
            val current = map[key] ?: return null
            val next = block(current)
            result = next
            if (next != current) {
                kind = DownloadLogic.persistKind(current, next)
                map[key] = next
                publishLocked()
            }
        }
        when (kind) {
            // 进度：只写进行中条目的字节数小文件，按 1.5s 节流
            DownloadLogic.PersistKind.PROGRESS -> persistProgressThrottled()
            // 元数据（排队/开始/完成/失败/资源标记…）：立即写完整记录，不再被进度节流拖住
            DownloadLogic.PersistKind.METADATA -> persistAsync()
            DownloadLogic.PersistKind.NONE -> Unit
        }
        return result
    }

    private fun publishLocked() {
        _entries.value = map.values.sortedWith(
            compareByDescending<DownloadEntry> { it.createdAt }.thenByDescending { it.updatedAt },
        )
    }

    private fun persistProgressThrottled() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastProgressPersistAt < PERSIST_PROGRESS_EVERY_MS) return
        lastProgressPersistAt = now
        persistProgressAsync()
    }

    private fun persistProgressAsync() {
        val ctx = appContext ?: return
        io.launch {
            val snapshot = synchronized(lock) { map.values.toList() }
            DownloadStore.saveProgress(ctx, snapshot)
        }
    }

    private fun persistAsync() {
        val ctx = appContext ?: return
        io.launch { persistNow(ctx) }
    }

    private fun persistNow(ctx: Context) {
        // 快照与写入放在同一把锁里：删除/完成与排队中的进度写不会互相覆盖，
        // 避免"删掉的记录被一次迟到的进度写入又写回磁盘"。
        synchronized(lock) { DownloadStore.save(ctx, map.values.toList()) }
    }

    private fun audioUrlFor(client: SubsonicClient, entry: DownloadEntry): String {
        val base = client.streamUrl(entry.trackId)
        // 与播放页一致：ALAC/m4a 在 Pixel 上能播但无声，下载时直接取 320k MP3 转码流
        return if (entry.suffix.equals("m4a", ignoreCase = true)) {
            base + "&format=mp3&maxBitRate=320"
        } else {
            base
        }
    }

    private fun totalBytesOf(response: okhttp3.Response, offset: Long): Long {
        val contentRange = response.header("Content-Range")
        if (contentRange != null) {
            val slash = contentRange.lastIndexOf('/')
            if (slash >= 0) {
                val value = contentRange.substring(slash + 1).trim().toLongOrNull()
                if (value != null && value > 0L) return value
            }
        }
        val length = response.body.contentLength()
        return if (length > 0L) offset + length else 0L
    }

    private fun hasEnoughSpace(ctx: Context, bytes: Long): Boolean = runCatching {
        val required = if (bytes > 0L) bytes + STORAGE_MARGIN else UNKNOWN_SIZE_RESERVE
        val stat = StatFs(ctx.filesDir.absolutePath)
        stat.availableBytes >= required
    }.getOrDefault(true)

    private fun networkAllowed(ctx: Context): Boolean {
        if (!DownloadSettings.wifiOnly(ctx)) return true
        return runCatching {
            val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                !cm.isActiveNetworkMetered
        }.getOrDefault(true)
    }

    private class IncompleteBodyException : IOException("incomplete body")

    private class NoSpaceException : IOException("not enough space")

    private class HttpStatusException(val status: Int) : IOException("HTTP " + status)

}