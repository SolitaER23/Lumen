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
