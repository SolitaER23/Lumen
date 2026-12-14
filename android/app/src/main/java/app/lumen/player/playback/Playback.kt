package app.lumen.player.playback

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import app.lumen.player.data.AlbumResumeStore
import app.lumen.player.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 播放控制：ExoPlayer + 512MB 磁盘缓存 + 解码失败自动转码兜底。
 *
 * - 队列是「整张专辑按碟/轨排序后的全部曲目」，多碟分页只影响展示，索引始终是绝对下标；
 * - 缓存走 [SimpleCache]（边下边播，二次播放直接命中）；
 * - 有些格式 ExoPlayer 解不了（旧版是 ALAC 触发），此时把当前曲目换成 Subsonic 的
 *   `stream?format=mp3&maxBitRate=320` 转码流重试一次。
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class Playback(private val ctx: Context) {

    private val debug = app.lumen.player.BuildConfig.DEBUG

    private fun logd(msg: String) { if (debug) android.util.Log.d("Lumen", msg) }
    private fun logi(msg: String) { if (debug) app.lumen.player.util.Logx.i("Lumen", msg) }
    private fun logw(msg: String) { if (debug) android.util.Log.w("Lumen", msg) }
    /** 播放地址提供者：Activity 登录后注入（要区分 m4a 转码） */
    var urlFor: (Track) -> String = { "" }

    /**
     * 曲目真正开始播放时的回调（自动下载入口）。
     *
     * 放在播放器层而不是 Compose 的 LaunchedEffect：后台播放/锁屏切歌时 Activity 可能已停止，
     * 但播放器仍在跑；只有这里能保证「每一首开始播放的歌」都触发一次自动下载。
     * 重复触发由 Downloads 的唯一键去重。
     */
    var onTrackStarted: ((Track) -> Unit)? = null

    /**
     * 跨专辑切歌：队列走到边界时向宿主要「相邻专辑」的曲目。
     *
     * 队列是按专辑建立的，最后/第一首再按下一首/上一首原本无事可做；宿主（MainActivity）
     * 按首页专辑顺序找相邻专辑、异步取回曲目后回调。回调必须调用一次（取不到就给空列表）。
     */
    var neighborAlbumProvider: ((fromAlbumId: String, forward: Boolean, onReady: (List<Track>, String) -> Unit) -> Unit)? = null

    /** 相邻专辑正在加载：避免连点把同一个请求发好几次 */
    private var neighborLoading = false

    /** 切歌音量渐变时长（毫秒，0 = 关闭） */
    var fadeMs: Long = 260L

    private val fadeScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var fadeJob: Job? = null

    /** 强制转码地址（解码失败兜底用），默认退回 urlFor */
    var transcodeUrl: (Track) -> String = { urlFor(it) }


    val player: ExoPlayer = run {
        // 在线播放共用同一个 SimpleCache（MediaCache），听过的段落再次播放直接命中
        ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(MediaCache.playbackDataSourceFactory(ctx)))
            .build()
            .also { p ->
                // 媒体用途 + 自动处理音频焦点（来电/其他应用播放时让路）
                p.setAudioAttributes(
                    androidx.media3.common.AudioAttributes.Builder()
                        .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                        .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    true,
                )
                // 拔耳机 / 断蓝牙自动暂停
                p.setHandleAudioBecomingNoisy(true)
            }
    }

    // 队列也做成 Compose 状态：UI 的「当前曲目」由 queue + index 推导，
    // 只让 index 可观察时，换队列但下标不变（如从专辑 A 第 1 首切到专辑 B 第 1 首）
    // 不会触发重组，专辑页的按钮状态就会停在上一张专辑。队列只在开始播放时整体替换，开销可忽略。
    var queue by mutableStateOf<List<Track>>(emptyList())
        private set
    var albumId: String? = null
        private set
    var index by mutableIntStateOf(-1)
        private set
    var playing by mutableStateOf(false)
        private set
    /**
     * 播放意图：从「点了播放」到「真正出声」之间的缓冲窗口也算在播。
     *
     * [playing] 只在 ExoPlayer 真正出声时为 true，缓冲期间是 false；如果 UI 只看它，
     * 刚点完播放到开声前的一小段时间按钮会退回「播放/继续」，此时再点也无法暂停
     * （toggle 会把它当成"还没播"又 play 一次）。按钮图标、迷你条与专辑页主按钮
     * 用这个状态，scrobble / 背景律动等"确实在出声"的逻辑仍用 [playing]。
     */
    var playIntent by mutableStateOf(false)
        private set
    var positionMs by mutableStateOf(0L)
        private set
    var durationMs by mutableStateOf(0L)
        private set
    /** 播放模式：列表循环 / 单曲循环 / 随机播放 */
    var playMode by mutableStateOf(PlayMode.LIST)
        private set
    /** 切歌方向：1=下一首（封面从左上展开），-1=上一首（从右下展开） */
    var coverDirection by mutableIntStateOf(1)
        private set
    /** 已经为哪一首做过转码兜底（按曲目 id 记，换曲才重置，避免 setMediaItem 触发 transition 后无限重试） */
    /**
     * 已知需要走"转码兜底"的曲目 id 集合。
     *
     * 一条直接流解码失败后就记住它：下次装载同样走转码地址，
     * 避免每次播放都先失败一次（旧实现只记一首，换到同专辑另一首坏文件时会重复抖一下）。
     */
    private val transcodeNeeded = HashSet<String>()

    val current: Track? get() = queue.getOrNull(index)

    init {
        applyPlayMode(PlayMode.LIST)
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                refreshPlayIntent()
                if (isPlaying) {
                    current?.let { track -> runCatching { onTrackStarted?.invoke(track) } }
                } else {
                    // 暂停 / 缓冲中断 / 播完：把「这张专辑听到哪」落一次盘
                    rememberResume(force = true)
                }
                app.lumen.player.util.Logx.i("LumenPlay", "isPlaying=$isPlaying state=${player.playbackState} pwr=${player.playWhenReady}")
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                refreshPlayIntent()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                refreshPlayIntent()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                index = player.currentMediaItemIndex
                // 切歌即记一次：专辑页「继续播放」认的是「上次听的是哪首」
                rememberResume(force = true)
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) {
                    coverDirection = 1
                    val track = queue.getOrNull(index)
                    if (player.isPlaying && track != null) {
                        runCatching { onTrackStarted?.invoke(track) }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val t = current ?: return
                if (t.id in transcodeNeeded) {
                    logw("playback error again for ${t.id} after transcode: ${error.errorCodeName}")
                    return
                }
                transcodeNeeded += t.id
                logw("decode failed (${error.errorCodeName}) for ${t.title} [${t.suffix}] -> transcode fallback")
                val pos = player.currentPosition.coerceAtLeast(0L)
                val itemIndex = player.currentMediaItemIndex
                val transcodeItem = mediaItemOf(t)
                // 必须"原地替换当前条目"而不是 setMediaItem：
                // 后者会把整条队列换成单曲，currentMediaItemIndex 归 0，
                // 于是标题/迷你条跳回第一首（音频其实还是当前这首）。
                if (itemIndex in 0 until player.mediaItemCount) {
                    player.replaceMediaItem(itemIndex, transcodeItem)
                    player.seekTo(itemIndex, pos)
                    player.prepare()
                    player.play()
                } else {
                    // 队列尚未装载（极端情况）才退回单曲播放
                    player.setMediaItem(transcodeItem, pos)
                    player.prepare()
                    player.play()
                }
            }
        })
    }

    /** 统一的 MediaItem 构造：需要转码的曲目直接用转码地址。 */
    private fun mediaItemOf(track: Track): MediaItem {
        val uri = if (track.id in transcodeNeeded) transcodeUrl(track) else urlFor(track)
        return MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(
                androidx.media3.common.MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .build(),
            )
            .build()
    }

    /** 是否处于「请求播放且尚未结束」的状态（含缓冲）。 */
    private fun hasPlayIntent(): Boolean =
        player.playWhenReady &&
            (player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_READY)

    private fun refreshPlayIntent() {
        playIntent = hasPlayIntent()
    }

    private fun cancelFade(restore: Boolean = true) {
        fadeJob?.cancel()
        fadeJob = null
        if (restore) player.volume = 1f
    }

    private suspend fun rampVolume(target: Float, ms: Long) {
        val from = player.volume.coerceIn(0f, 1f)
        val to = target.coerceIn(0f, 1f)
        if (ms <= 0L) {
            player.volume = to
            return
        }
        val frames = (ms / 16L).coerceAtLeast(1L)
        for (i in 1..frames) {
            player.volume = (from + (to - from) * (i.toFloat() / frames)).coerceIn(0f, 1f)
            delay(16L)
        }
    }

    private suspend fun awaitPlaying(maxMs: Long = 400L) {
        var waited = 0L
        while (!player.isPlaying && waited < maxMs) {
            delay(16L)
            waited += 16L
        }
    }

    private fun startFadeIn(duration: Long = fadeMs) {
        fadeJob?.cancel()
        // 关闭淡入淡出（0ms）时不要先把音量压到 0：
        // 否则 awaitPlaying 期间（最长 400ms）首帧是静音的，用户会觉得"开头被吃掉"
        if (duration <= 0L) {
            fadeJob = null
            player.volume = 1f
            return
        }
        player.volume = 0f
        fadeJob = fadeScope.launch {
            awaitPlaying()
            rampVolume(1f, duration)
            player.volume = 1f
            fadeJob = null
        }
    }

    /** 切歌：先淡出、切换、再淡入；快速连切时跳过淡出、切换后快速淡入 */
    private fun switchWithFade(doSwitch: () -> Unit) {
        if (fadeMs <= 0L || !player.isPlaying) {
            cancelFade(true)
            doSwitch()
            return
        }
        val duration = fadeMs
        if (fadeJob?.isActive == true) {
            cancelFade(true)
            doSwitch()
            startFadeIn(minOf(duration, 140L))
            return
        }
        fadeJob = fadeScope.launch {
            rampVolume(0f, duration / 2)
            doSwitch()
            player.volume = 0f
            awaitPlaying()
            rampVolume(1f, duration - duration / 2)
            player.volume = 1f
            fadeJob = null
        }
    }

    /**
     * 播放一张专辑。
     *
     * @param startPositionMs 从这首歌的第几毫秒开始（专辑页「继续播放」用；0 = 从头）
     */
    fun play(tracks: List<Track>, startIndex: Int, album: String, startPositionMs: Long = 0L) {
        if (tracks.isEmpty()) return
        // 换队列前先把「上一张专辑听到哪」记准：tick 每 5 秒才写一次，
        // 直接点另一张专辑时可能差几秒，不补这一下「继续播放」会退回到更早的位置
        rememberResume(force = true)
        queue = tracks
        albumId = album
        neighborLoading = false
        // 已知需要转码的曲目直接给转码地址，避免"先失败再兜底"的那一下
        val items = tracks.map(::mediaItemOf)
        // 注意：流 URL 带 Subsonic 的 u/t/s（可重放凭据），日志必须脱敏
        logi(
            "play album=$album start=$startIndex track=${tracks[startIndex].title} " +
                "suffix=${tracks[startIndex].suffix} " +
                "uri=${app.lumen.player.util.Redact.url(items[startIndex].localConfiguration?.uri?.toString())}",
        )
        // 新队列：先把对外暴露的进度设成起播位置，避免播放页用上一首的 position/duration 算比例
        val startPos = startPositionMs.coerceAtLeast(0L)
        positionMs = startPos
        durationMs = 0L
        player.setMediaItems(items, startIndex.coerceIn(0, items.lastIndex), startPos)
        player.prepare()
        player.play()
        startFadeIn()
        index = startIndex
        refreshPlayIntent()
        rememberResume(force = true)
        runCatching { onTrackStarted?.invoke(tracks[startIndex]) }
    }

    /** 随机播放整张专辑：洗牌后从头播，队列顺序即随机顺序 */
    fun playShuffled(tracks: List<Track>, album: String) {
        if (tracks.isEmpty()) return
        play(tracks.shuffled(), 0, album)
    }

    /**
     * 队列页：把第 [from] 首拖到第 [to] 首。
     *
     * 同时更新内存队列与 ExoPlayer 播放列表（Media3 的 moveMediaItems 在随机模式下会一并维护
     * 随机顺序）。冷启动恢复态播放器还没装载媒体项，只改内存队列，等 toggle() 时按新顺序装载。
     */
    fun moveQueueItem(from: Int, to: Int) {
        if (from == to) return
        if (from !in queue.indices || to !in queue.indices) return
        val loaded = player.mediaItemCount == queue.size
        val list = queue.toMutableList()
        list.add(to, list.removeAt(from))
        queue = list
        if (loaded) {
            player.moveMediaItem(from, to)
            index = player.currentMediaItemIndex
        } else {
            index = indexAfterMove(index, from, to)
        }
        persistQueue()
    }

    /**
     * 队列页：移除第 [at] 首。
     *
     * 移除正在播的那首时交给 ExoPlayer 自己接下一首（删的是最后一首则回上一首/播放结束）；
     * 冷启动恢复态只改内存队列并修正当前下标。
     */
    fun removeQueueItem(at: Int) {
        if (at !in queue.indices) return
        val loaded = player.mediaItemCount == queue.size
        val sizeBefore = queue.size
        val wasCurrent = at == index
        val list = queue.toMutableList()
        list.removeAt(at)
        queue = list
        if (loaded) {
            player.removeMediaItem(at)
            index = if (queue.isEmpty()) -1 else player.currentMediaItemIndex
        } else {
            index = indexAfterRemove(index, at, sizeBefore)
        }
        if (queue.isEmpty()) {
            albumId = null
            positionMs = 0L
            durationMs = 0L
            resumePosition = 0L
            savedQueueSignature = null
            runCatching { PlaybackStateStore.clear(ctx) }
            return
        }
        if (wasCurrent) {
            // 当前曲目被删：进度归零（已装载时 ExoPlayer 已切到新的当前曲目，位置同样从 0 开始）
            positionMs = if (loaded) player.currentPosition.coerceAtLeast(0L) else 0L
            durationMs = 0L
            resumePosition = 0L
        }
        persistQueue()
    }

    /** 曲目菜单：「下一首播放」——插到当前曲目之后；已在队列则移动过来。正在播的这首返回 false。 */
    fun playNext(track: Track): Boolean = insertTrack(track, nextAfterCurrent = true)

    /** 曲目菜单：「加入队列末尾」——已在队列则移到末尾。正在播的这首返回 false。 */
    fun addToQueue(track: Track): Boolean = insertTrack(track, nextAfterCurrent = false)

    /**
     * 把 [track] 插入队列（去重：同 id 先移除再插到目标位置）。
     * 返回 false = 没有变化（要插入的正是当前曲目，或曲目无效）。
     */
    private fun insertTrack(track: Track, nextAfterCurrent: Boolean): Boolean {
        if (track.id.isBlank()) return false
        val existing = queue.indexOfFirst { it.id == track.id }
        val plan = planInsert(queue.size, existing, index, nextAfterCurrent) ?: return false
        val loaded = player.mediaItemCount == queue.size
        if (plan.removeAt >= 0) {
            if (loaded) player.removeMediaItem(plan.removeAt)
            val list = queue.toMutableList()
            list.removeAt(plan.removeAt)
            queue = list
            index = if (loaded) player.currentMediaItemIndex else indexAfterRemove(index, plan.removeAt, list.size + 1)
        }
        val list = queue.toMutableList()
        list.add(plan.insertAt, track)
        queue = list
        if (loaded) {
            player.addMediaItem(plan.insertAt, mediaItemOf(track))
            index = player.currentMediaItemIndex
        } else if (plan.insertAt <= index) {
            index += 1
        }
        persistQueue()
        return true
    }

    /** 队列页：直接跳到第 [at] 首并开始播放。 */
    fun playAt(at: Int) {
        if (at !in queue.indices) return
        if (player.mediaItemCount != queue.size) {
            // 冷启动恢复态：播放器还没装载队列，走完整装载流程
            play(queue, at, albumId ?: "")
            return
        }
        switchWithFade {
            coverDirection = if (at >= index) 1 else -1
            player.seekTo(at, 0L)
            player.play()
            index = at
            positionMs = 0L
            durationMs = 0L
        }
    }

    fun toggle() {
        // 用 hasPlayIntent 而不是 player.isPlaying：缓冲中再点也要暂停，
        // 否则会重复调用 play()，用户看到的是「暂停键点不动」。
        if (hasPlayIntent()) {
            cancelFade(true)
            player.pause()
            // 暂停时 tick 不再跑，必须显式落一次进度，否则冷启动会回到 0:00
            savePositionOnly()
            saveState()
            rememberResume(force = true)
        } else {
            if (player.mediaItemCount == 0 && queue.isNotEmpty()) {
                // 冷启动后第一次播放：按上次的曲目与进度装载
                val target = index.coerceIn(0, queue.lastIndex)
                play(queue, target, albumId ?: "")
                player.seekTo(resumePosition)
                return
            }
            if (player.playbackState == Player.STATE_IDLE && queue.isNotEmpty()) {
                player.prepare()
                player.seekTo(index.coerceAtLeast(0), resumePosition)
            }
            // 播放到末尾后再次点播放：从当前曲目开头重新开始
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(index.coerceAtLeast(0), 0L)
                positionMs = 0L
            }
            player.play()
        }
    }

    fun cyclePlayMode(): PlayMode {
        val next = when (playMode) {
            PlayMode.LIST -> PlayMode.ONE
            PlayMode.ONE -> PlayMode.SHUFFLE
            PlayMode.SHUFFLE -> PlayMode.LIST
        }
        applyPlayMode(next)
        return next
    }

    private fun applyPlayMode(mode: PlayMode) {
        playMode = mode
        player.repeatMode = when (mode) {
            PlayMode.ONE -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_ALL
        }
        player.shuffleModeEnabled = mode == PlayMode.SHUFFLE
    }

    /** 切换账号等场景：停止播放并清空队列，避免旧账号的曲目/进度串到新账号。 */
    fun stopAndClear() {
        cancelFade(true)
        runCatching {
            player.stop()
            player.clearMediaItems()
        }
        queue = emptyList()
        index = -1
        albumId = null
        neighborLoading = false
        // 曲目 id 属于某个服务器账号：换账号/清数据后旧的"需转码"结论不再可信
        transcodeNeeded.clear()
        positionMs = 0L
        durationMs = 0L
        playing = false
        playIntent = false
        savedQueueSignature = null
        runCatching { PlaybackStateStore.clear(ctx) }
    }

    /** 队列签名：队列或索引变化才重写 JSON，避免每 3 秒序列化上千首曲目。 */
    private var savedQueueSignature: Int? = null

    /** 专辑级「上次听到哪」的节流：tick 每 250ms 调一次，没必要每次都落盘。 */
    private var resumeSavedAt = 0L

    /** 记录「这张专辑上次听到哪首、听到哪」，供专辑页的「继续播放」。 */
    private fun rememberResume(force: Boolean = false) {
        val album = albumId ?: return
        val track = current ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - resumeSavedAt < RESUME_SAVE_INTERVAL_MS) return
        // 冷启动恢复态曲目还没装进播放器：保留 restore() 给的进度，别用 0 覆盖
        val position = if (player.mediaItemCount > 0) player.currentPosition else positionMs
        resumeSavedAt = now
        runCatching { AlbumResumeStore.save(ctx, album, track.id, position.coerceAtLeast(0L)) }
    }

    private fun queueSignature(): Int =
        queue.size * 31 + (albumId?.hashCode() ?: 0) + index

    fun saveState() {
        val sig = queueSignature()
        if (sig == savedQueueSignature) return
        savedQueueSignature = sig
        runCatching { PlaybackStateStore.saveQueue(ctx, queue, index, albumId) }
        runCatching { PlaybackStateStore.savePosition(ctx, positionMs) }
    }

    /**
     * 队列结构变化（排序 / 移除）后立即落盘。
     * saveState() 的签名只看「长度 + 专辑 + 当前下标」，同长度的排序变化会被当成"没变"跳过，
     * 所以这里先清掉签名强制写一次。
     */
    private fun persistQueue() {
        savedQueueSignature = null
        saveState()
        rememberResume(force = true)
    }

    /** 只写进度（播放中每 3 秒一次）。 */
    private fun savePositionOnly() {
        runCatching { PlaybackStateStore.savePosition(ctx, positionMs) }
    }

    /**
     * 从最近任务移除应用时的收尾：暂停并落盘进度。
     *
     * 之后无论是重新打开应用（同一个进程里播放器保持暂停），还是进程已被回收
     * 后冷启动走 [restore]，都会停在刚才听的位置，而不会在通知消失后继续出声。
     * 只 pause 不 stop：stop() 会回到 IDLE，下次点播放要重新 prepare 并从
     * resumePosition 起播，进度容易丢。
     */
    fun stopForTaskRemoval() {
        cancelFade(true)
        runCatching {
            // 冷启动恢复后曲目还没装进播放器（媒体项数 = 0），这时读 currentPosition 只有 0，
            // 会把「上次听到哪」抹掉；只有真的装载过才以播放器为准，否则保留 restore() 给的进度。
            if (player.mediaItemCount > 0 && player.playbackState != Player.STATE_IDLE) {
                positionMs = player.currentPosition.coerceAtLeast(0L)
            }
            player.pause()
        }
        // saveState() 在「队列签名没变」时会提前返回，所以进度必须单独写一次
        savePositionOnly()
        saveState()
        rememberResume(force = true)
    }

    fun enforcePaused() {
        runCatching {
            player.pause()
            player.playWhenReady = false
        }
    }

    /** 冷启动恢复：载入队列与进度，保持暂停。 */
    fun restore(tracks: List<Track>, startIndex: Int, progressMs: Long, album: String?) {
        if (tracks.isEmpty()) return
        queue = tracks
        albumId = album
        val items = tracks.map(::mediaItemOf)
        val idx = startIndex.coerceIn(0, items.lastIndex)
        // 不往播放器装载：保持完全静默，UI 用 queue/index/position 显示“上次播放”，点播放时才真正装载
        index = idx
        positionMs = progressMs.coerceAtLeast(0L)
        resumePosition = progressMs.coerceAtLeast(0L)
        app.lumen.player.util.Logx.i("LumenPlay", "restore hint idx=$idx pos=$progressMs state=${player.playbackState}")
    }

    fun next() {
        // 队列末尾按下一首：跨到相邻专辑的第一首（列表循环语义）
        if (queue.isNotEmpty() && player.currentMediaItemIndex >= queue.lastIndex && playMode == PlayMode.LIST) {
            if (requestNeighborAlbum(forward = true)) return
        }
        switchWithFade {
            coverDirection = 1
            if (player.shuffleModeEnabled) {
                player.seekToNextMediaItem()
                player.play()
                return@switchWithFade
            }
            val target = nextIndex(queue.size, player.currentMediaItemIndex)
            if (target != player.currentMediaItemIndex) {
                player.seekTo(target, 0L)
                player.play()
                index = target
            }
        }
    }

    fun prev() {
        // 队列开头（且没播多久）按上一首：跨到相邻专辑的最后一首
        if (
            queue.isNotEmpty() &&
            player.currentMediaItemIndex <= 0 &&
            player.currentPosition <= 3_000L &&
            playMode == PlayMode.LIST
        ) {
            if (requestNeighborAlbum(forward = false)) return
        }
        switchWithFade {
            coverDirection = -1
            if (player.shuffleModeEnabled) {
                player.seekToPreviousMediaItem()
                player.play()
                return@switchWithFade
            }
            val target = prevIndex(queue.size, player.currentMediaItemIndex, player.currentPosition)
            player.seekTo(target, 0L)
            player.play()
            index = target
        }
    }

    /** 请求相邻专辑；有 provider 且没在加载时返回 true（调用方直接返回，等回调）。 */
    private fun requestNeighborAlbum(forward: Boolean): Boolean {
        val provider = neighborAlbumProvider ?: return false
        if (neighborLoading) return true
        neighborLoading = true
        provider(albumId.orEmpty(), forward) { tracks, album ->
            neighborLoading = false
            if (tracks.isEmpty()) return@provider
            play(tracks, if (forward) 0 else tracks.lastIndex, album)
            // setMediaItems 会同步回调 onMediaItemTransition 并把方向重置成 1，
            // 所以方向要在 play() 之后再写一次，否则"上一张专辑"的封面会从右边进来。
            coverDirection = if (forward) 1 else -1
        }
        return true
    }

    fun seekTo(ms: Long) {
        player.seekTo(ms.coerceAtLeast(0L))
        positionMs = ms.coerceAtLeast(0L)
        // 拖动进度后马上离开页面：专辑页的「继续播放」也要反映新位置
        rememberResume(force = true)
    }

    private var lastSaveAt = 0L
    private var resumePosition = 0L

    fun tick() {
        if (player.playbackState != Player.STATE_IDLE) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            durationMs = player.duration.coerceAtLeast(0L)
            index = player.currentMediaItemIndex
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastSaveAt > 3000L) {
            lastSaveAt = now
            // 队列变了就写队列，否则只写一个小 Long
            if (queueSignature() != savedQueueSignature) saveState() else savePositionOnly()
        }
        rememberResume()
        logd(
            "tick state=${player.playbackState} playing=${player.isPlaying} pos=$positionMs dur=$durationMs " +
                "buf=${player.bufferedPercentage} err=${player.playerError?.errorCodeName}",
        )
    }

    fun release() {
        player.release()
    }

    private companion object {
        /** 播放中「专辑进度」落盘间隔：切歌 / 暂停 / 拖动会立即写，其余按这个节流。 */
        const val RESUME_SAVE_INTERVAL_MS = 5_000L
    }
}

/** 播放模式：列表循环、单曲循环、随机播放。 */
enum class PlayMode { LIST, ONE, SHUFFLE }