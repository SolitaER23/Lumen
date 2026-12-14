package app.lumen.player.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 下载功能的纯逻辑回归。
 *
 * 约束：
 * - 唯一键必须按「账号作用域 + 曲目 id」隔离，重复播放不会重复下载；
 * - 失败不自动重试（交给用户），音频存在才算已下载；
 * - 目录名不能直接拼曲目 id（可能含斜杠/空格）；
 * - 移除音频后记录仍可保留封面/歌词，三者都删掉才彻底消失。
 */
class DownloadLogicTest {

    @Test
    fun keyIsUniquePerScopeAndTrack() {
        val a = DownloadLogic.keyOf("scopeA", "42")
        val b = DownloadLogic.keyOf("scopeA", "42")
        val otherTrack = DownloadLogic.keyOf("scopeA", "43")
        val otherAccount = DownloadLogic.keyOf("scopeB", "42")
        assertEquals(a, b)
        assertNotEquals(a, otherTrack)
        assertNotEquals(a, otherAccount)
        assertEquals("scopeA", DownloadLogic.scopeOfKey(a))
        assertEquals("42", DownloadLogic.trackOfKey(a))
    }

    @Test
    fun dirNameIsStableAndHidesRawId() {
        val key = DownloadLogic.keyOf("scopeA", "album/track with spaces")
        val name = DownloadLogic.dirName(key)
        assertEquals(name, DownloadLogic.dirName(key))
        assertEquals(24, name.length)
        assertFalse(name.contains("/"))
        assertFalse(name.contains(" "))
        assertNotEquals(name, DownloadLogic.dirName(DownloadLogic.keyOf("scopeA", "other")))
    }

    @Test
    fun progressCoversUnknownAndKnownTotals() {
        assertEquals(0f, DownloadLogic.progressOf(DownloadState.DOWNLOADING, 0L, 0L), 0.001f)
        assertEquals(0.5f, DownloadLogic.progressOf(DownloadState.DOWNLOADING, 200L, 100L), 0.001f)
        assertEquals(1f, DownloadLogic.progressOf(DownloadState.DOWNLOADING, 200L, 999L), 0.001f)
        assertEquals(1f, DownloadLogic.progressOf(DownloadState.COMPLETED, 0L, 0L), 0.001f)
        // 失败时保留已写入的字节比例：UI 显示"失败"，但下载管理里仍能看出断点位置
        assertEquals(0.5f, DownloadLogic.progressOf(DownloadState.FAILED, 200L, 100L), 0.001f)
    }

    @Test
    fun autoDownloadDeduplicates() {
        assertFalse("没有记录 → 下载", DownloadLogic.shouldSkipAuto(null))
        assertTrue(
            "进行中 → 跳过",
            DownloadLogic.shouldSkipAuto(entry(state = DownloadState.QUEUED)),
        )
        assertTrue(
            "失败 → 不自动重试",
            DownloadLogic.shouldSkipAuto(entry(state = DownloadState.FAILED)),
        )
        assertTrue(
            "已完成且有音频 → 跳过",
            DownloadLogic.shouldSkipAuto(
                entry(state = DownloadState.COMPLETED, hasAudio = true, hasCover = true),
            ),
        )
        assertFalse(
            "音频被移除 → 重新补齐",
            DownloadLogic.shouldSkipAuto(
                entry(state = DownloadState.COMPLETED, hasAudio = false, hasCover = true),
            ),
        )
    }

    @Test
    fun downloadedOnlyNeedsAudio() {
        assertTrue(entry(state = DownloadState.COMPLETED, hasAudio = true).downloaded)
        assertFalse(entry(state = DownloadState.COMPLETED, hasAudio = false, hasCover = true).downloaded)
        assertFalse(entry(state = DownloadState.DOWNLOADING, hasAudio = true).downloaded)
    }

    @Test
    fun removingResourcesKeepsOnlyWhatRemains() {
        val full = entry(
            state = DownloadState.COMPLETED,
            hasAudio = true,
            hasCover = true,
            hasLyrics = true,
            audioBytes = 1000,
            coverBytes = 100,
            lyricsBytes = 50,
        )
        assertEquals(1150L, full.totalResourceBytes)

        val noAudio = full.without(DownloadResource.AUDIO)
        assertFalse(noAudio.hasAudio)
        assertTrue(noAudio.hasCover)
        assertTrue(noAudio.hasLyrics)
        assertEquals(150L, noAudio.totalResourceBytes)
        assertTrue(noAudio.hasAnyResource)

        val onlyCover = full.without(DownloadResource.AUDIO).without(DownloadResource.LYRICS)
        assertTrue(onlyCover.hasAnyResource)
        assertEquals(100L, onlyCover.totalResourceBytes)
    }

    @Test
    fun statusKeyExplainsPhases() {
        assertEquals(
            "waiting_wifi",
            DownloadLogic.statusKey(entry(state = DownloadState.QUEUED, errorCode = DownloadLogic.ERR_WAITING_WIFI)),
        )
        assertEquals("queued", DownloadLogic.statusKey(entry(state = DownloadState.QUEUED)))
        assertEquals(
            "downloading",
            DownloadLogic.statusKey(entry(state = DownloadState.DOWNLOADING, phase = DownloadPhase.AUDIO)),
        )
        assertEquals(
            "cover",
            DownloadLogic.statusKey(entry(state = DownloadState.DOWNLOADING, phase = DownloadPhase.COVER)),
        )
        assertEquals(
            "lyrics",
            DownloadLogic.statusKey(entry(state = DownloadState.DOWNLOADING, phase = DownloadPhase.LYRICS)),
        )
        assertEquals("failed", DownloadLogic.statusKey(entry(state = DownloadState.FAILED)))
        assertEquals("done", DownloadLogic.statusKey(entry(state = DownloadState.COMPLETED, hasAudio = true)))
        assertEquals(
            "audio_removed",
            DownloadLogic.statusKey(entry(state = DownloadState.COMPLETED, hasAudio = false, hasCover = true)),
        )
    }

    @Test
    fun manualDownloadIsIdempotentButRetriesFailures() {
        assertFalse("没有记录 → 入队", DownloadLogic.shouldSkipManual(null))
        assertTrue(
            "正在下载 → 跳过（重复点「下载整张专辑」不会重复入队）",
            DownloadLogic.shouldSkipManual(entry(state = DownloadState.DOWNLOADING)),
        )
        assertTrue(
            "已完成且有音频 → 跳过",
            DownloadLogic.shouldSkipManual(entry(state = DownloadState.COMPLETED, hasAudio = true)),
        )
        assertFalse(
            "失败 → 主动操作时重试（自动下载才不重试）",
            DownloadLogic.shouldSkipManual(entry(state = DownloadState.FAILED)),
        )
        assertFalse(
            "等待 Wi-Fi → 重新查一次网络",
            DownloadLogic.shouldSkipManual(
                entry(state = DownloadState.QUEUED, errorCode = DownloadLogic.ERR_WAITING_WIFI),
            ),
        )
        assertFalse(
            "完成但音频被移除 → 补回音频",
            DownloadLogic.shouldSkipManual(
                entry(state = DownloadState.COMPLETED, hasAudio = false, hasCover = true),
            ),
        )
    }

    @Test
    fun persistKindSeparatesProgressFromMetadata() {
        val base = entry(state = DownloadState.DOWNLOADING).copy(bytesDownloaded = 100, bytesTotal = 1000)
        assertEquals(DownloadLogic.PersistKind.NONE, DownloadLogic.persistKind(base, base))
        // 只改字节数（下载 tick）：只写进度补丁
        assertEquals(
            DownloadLogic.PersistKind.PROGRESS,
            DownloadLogic.persistKind(base, base.copy(bytesDownloaded = 200)),
        )
        assertEquals(
            DownloadLogic.PersistKind.PROGRESS,
            DownloadLogic.persistKind(base, base.copy(bytesTotal = 2000)),
        )
        // 状态机 / 资源标记 / 错误信息：写完整元数据
        assertEquals(
            DownloadLogic.PersistKind.METADATA,
            DownloadLogic.persistKind(base, base.copy(state = DownloadState.COMPLETED)),
        )
        assertEquals(
            DownloadLogic.PersistKind.METADATA,
            DownloadLogic.persistKind(base, base.copy(phase = DownloadPhase.COVER)),
        )
        assertEquals(
            DownloadLogic.PersistKind.METADATA,
            DownloadLogic.persistKind(base, base.copy(hasAudio = true)),
        )
        assertEquals(
            DownloadLogic.PersistKind.METADATA,
            DownloadLogic.persistKind(base, base.copy(errorCode = DownloadLogic.ERR_NETWORK)),
        )
        assertEquals(DownloadLogic.PersistKind.METADATA, DownloadLogic.persistKind(null, base))
    }

    @Test
    fun stateTransitionsWriteMetadataProgressTicksWritePatch() {
        // 一场下载：新建 → 开始 → 3 次进度 tick → 封面阶段 → 歌词阶段 → 完成
        val queued = entry(state = DownloadState.QUEUED)
        val started = entry(state = DownloadState.DOWNLOADING)
        val tick1 = started.copy(bytesDownloaded = 100, bytesTotal = 1000)
        val tick2 = started.copy(bytesDownloaded = 200, bytesTotal = 1000)
        val tick3 = started.copy(bytesDownloaded = 300, bytesTotal = 1000)
        val cover = started.copy(phase = DownloadPhase.COVER, bytesDownloaded = 300, bytesTotal = 1000)
        val lyrics = started.copy(phase = DownloadPhase.LYRICS, bytesDownloaded = 300, bytesTotal = 1000)
        val done = entry(
            state = DownloadState.COMPLETED,
            hasAudio = true,
            hasCover = true,
            hasLyrics = true,
        )
        val seq = listOf(
            null to queued,
            queued to started,
            started to tick1,
            tick1 to tick2,
            tick2 to tick3,
            tick3 to cover,
            cover to lyrics,
            lyrics to done,
        )
        val kinds = seq.map { (prev, next) -> DownloadLogic.persistKind(prev, next) }
        // 5 次状态/阶段跃迁 = 5 次完整元数据写；3 次进度 tick = 3 次进度补丁写
        assertEquals(5, kinds.count { it == DownloadLogic.PersistKind.METADATA })
        assertEquals(3, kinds.count { it == DownloadLogic.PersistKind.PROGRESS })
        assertEquals(0, kinds.count { it == DownloadLogic.PersistKind.NONE })
    }

    @Test
    fun abandonAfterThreeConsecutiveFailures() {
        assertEquals(1 to false, DownloadLogic.afterFailure(0))
        assertEquals(2 to false, DownloadLogic.afterFailure(1))
        assertEquals(3 to true, DownloadLogic.afterFailure(2))
        assertEquals(4 to true, DownloadLogic.afterFailure(3))
        val abandoned = entry(state = DownloadState.FAILED, errorCode = DownloadLogic.ERR_ABANDONED)
        assertTrue(abandoned.abandoned)
        assertEquals("abandoned", DownloadLogic.statusKey(abandoned))
        val failed = entry(state = DownloadState.FAILED)
        assertFalse(failed.abandoned)
        assertEquals("failed", DownloadLogic.statusKey(failed))
        // 已放弃不再被「全部重试」/自动流程带起；进行中的条目仍算待处理
        assertFalse(DownloadLogic.hasPendingWork(listOf(abandoned), "scope"))
    }

    @Test
    fun quotaTrimPrefersOldestListenedThenOldestUpdated() {
        fun downloaded(id: String, album: String, updated: Long, audio: Long = 1000L) = DownloadEntry(
            key = DownloadLogic.keyOf("scope", id),
            trackId = id,
            scope = "scope",
            albumId = album,
            state = DownloadState.COMPLETED,
            hasAudio = true,
            audioBytes = audio,
            bytesTotal = audio,
            bytesDownloaded = audio,
            updatedAt = updated,
        )

        val a = downloaded("t1", "albA", 100) // 最近收听 100
        val b = downloaded("t2", "albB", 300) // 最近收听 300
        val c = downloaded("t3", "albC", 200) // 从没听过 → 视为最久未听
        val active = entry(state = DownloadState.DOWNLOADING).copy(
            key = DownloadLogic.keyOf("scope", "t4"),
            trackId = "t4",
            bytesDownloaded = 500,
            audioBytes = 500,
        )
        val entries = listOf(a, b, c, active)
        // 占用 3500；上限 2500 → 先删没听过的 c 即可回到 2500
        assertEquals(
            listOf(c.key),
            DownloadLogic.planTrim(entries, "scope", 2500, mapOf("albA" to 100L, "albB" to 300L)),
        )
        // 上限 1500 → 再删收听时间最早的 a（100）→ 剩 1500
        assertEquals(
            listOf(c.key, a.key),
            DownloadLogic.planTrim(entries, "scope", 1500, mapOf("albA" to 100L, "albB" to 300L)),
        )
        // 保护 c：上限 2500 → 删收听最早的 a
        assertEquals(
            listOf(a.key),
            DownloadLogic.planTrim(
                entries,
                "scope",
                2500,
                mapOf("albA" to 100L, "albB" to 300L),
                protect = setOf(c.key),
            ),
        )
        // 0 = 不限制；未超限；其他账号 → 空
        assertTrue(DownloadLogic.planTrim(entries, "scope", 0L).isEmpty())
        assertTrue(DownloadLogic.planTrim(entries, "scope", 5000L).isEmpty())
        assertTrue(DownloadLogic.planTrim(entries, "other", 2500L).isEmpty())
    }

    @Test
    fun workerPendingWorkDetection() {
        // 排队 / 下载中 / 等待 Wi-Fi 都算「还有待处理任务」
        assertTrue(DownloadLogic.hasPendingWork(listOf(entry(state = DownloadState.QUEUED)), "scope"))
        assertTrue(DownloadLogic.hasPendingWork(listOf(entry(state = DownloadState.DOWNLOADING)), "scope"))
        assertTrue(
            DownloadLogic.hasPendingWork(
                listOf(entry(state = DownloadState.QUEUED, errorCode = DownloadLogic.ERR_WAITING_WIFI)),
                "scope",
            ),
        )
        // 完成 / 失败 / 其他账号都不算
        assertFalse(
            DownloadLogic.hasPendingWork(
                listOf(
                    entry(state = DownloadState.COMPLETED, hasAudio = true),
                    entry(state = DownloadState.FAILED),
                ),
                "scope",
            ),
        )
        assertFalse(
            DownloadLogic.hasPendingWork(
                listOf(entry(state = DownloadState.QUEUED).copy(scope = "scopeB")),
                "scope",
            ),
        )
        assertFalse(DownloadLogic.hasPendingWork(emptyList(), "scope"))
    }

    @Test
    fun autoCacheOffNeverAutoDownloads() {
        // 关闭自动缓存：没有记录 / 失败 / 等待 Wi-Fi / 音频被移除，都不自动入队或恢复
        assertEquals(DownloadLogic.AutoDecision.SKIP, DownloadLogic.autoDecision(false, null))
        assertEquals(
            DownloadLogic.AutoDecision.SKIP,
            DownloadLogic.autoDecision(false, entry(state = DownloadState.FAILED)),
        )
        assertEquals(
            DownloadLogic.AutoDecision.SKIP,
            DownloadLogic.autoDecision(
                false,
                entry(state = DownloadState.QUEUED, errorCode = DownloadLogic.ERR_WAITING_WIFI),
            ),
        )
        assertEquals(
            DownloadLogic.AutoDecision.SKIP,
            DownloadLogic.autoDecision(false, entry(state = DownloadState.COMPLETED, hasAudio = false)),
        )
        // 开启自动缓存：等待 Wi-Fi 的恢复、失败的不自动重试、其余入队
        assertEquals(DownloadLogic.AutoDecision.ENQUEUE, DownloadLogic.autoDecision(true, null))
        assertEquals(
            DownloadLogic.AutoDecision.RESUME,
            DownloadLogic.autoDecision(
                true,
                entry(state = DownloadState.QUEUED, errorCode = DownloadLogic.ERR_WAITING_WIFI),
            ),
        )
        assertEquals(
            DownloadLogic.AutoDecision.SKIP,
            DownloadLogic.autoDecision(true, entry(state = DownloadState.FAILED)),
        )
        assertEquals(
            DownloadLogic.AutoDecision.SKIP,
            DownloadLogic.autoDecision(true, entry(state = DownloadState.QUEUED)),
        )
    }

    private fun entry(
        state: DownloadState = DownloadState.QUEUED,
        phase: DownloadPhase = DownloadPhase.AUDIO,
        hasAudio: Boolean = false,
        hasCover: Boolean = false,
        hasLyrics: Boolean = false,
        audioBytes: Long = 0L,
        coverBytes: Long = 0L,
        lyricsBytes: Long = 0L,
        errorCode: String = "",
    ) = DownloadEntry(
        key = DownloadLogic.keyOf("scope", "t1"),
        trackId = "t1",
        scope = "scope",
        title = "Track",
        state = state,
        phase = phase,
        hasAudio = hasAudio,
        hasCover = hasCover,
        hasLyrics = hasLyrics,
        audioBytes = audioBytes,
        coverBytes = coverBytes,
        lyricsBytes = lyricsBytes,
        errorCode = errorCode,
    )
}
