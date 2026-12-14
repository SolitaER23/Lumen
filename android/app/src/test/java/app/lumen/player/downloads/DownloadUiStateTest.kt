package app.lumen.player.downloads

import org.junit.Assert.assertEquals
import org.junit.Test

/** DownloadViewModel 的派生逻辑（DownloadUiState.from）纯 JVM 单测，不依赖 Android/Compose。 */
class DownloadUiStateTest {

    private fun entry(
        trackId: String,
        scope: String = "scopeA",
        state: DownloadState = DownloadState.COMPLETED,
        hasAudio: Boolean = true,
        audioBytes: Long = 1000,
        coverBytes: Long = 100,
        errorCode: String = "",
        bytesDownloaded: Long = 0,
    ) = DownloadEntry(
        key = DownloadLogic.keyOf(scope, trackId),
        trackId = trackId,
        scope = scope,
        state = state,
        hasAudio = hasAudio,
        audioBytes = audioBytes,
        coverBytes = coverBytes,
        errorCode = errorCode,
        bytesDownloaded = bytesDownloaded,
    )

    @Test
    fun derivesSetsCountAndBytesForCurrentScope() {
        val entries = listOf(
            entry("t1"), // 已下载 1100 B
            entry("t2", state = DownloadState.COMPLETED, hasAudio = false), // 音频被移除：不算已下载，占用仍计入
            entry(
                "t3",
                state = DownloadState.DOWNLOADING,
                hasAudio = false,
                audioBytes = 0,
                coverBytes = 0,
                bytesDownloaded = 500,
            ), // 进行中
            entry(
                "t4",
                state = DownloadState.QUEUED,
                hasAudio = false,
                audioBytes = 0,
                coverBytes = 0,
                errorCode = DownloadLogic.ERR_WAITING_WIFI,
            ), // 等待 Wi-Fi
            entry("t5", scope = "scopeB", state = DownloadState.COMPLETED), // 其他账号
        )
        val s = DownloadUiState.from(entries, "scopeA")
        assertEquals(setOf("t1"), s.downloadedTrackIds)
        assertEquals(setOf("t3"), s.downloadingTrackIds)
        assertEquals(1, s.downloadCount)
        // scopeA：t1 1100 + t2 1100 + t3 500 + t4 0
        assertEquals(2700L, s.downloadBytes)
    }

    @Test
    fun waitingForWifiIsNotDownloading() {
        val s = DownloadUiState.from(
            listOf(entry("t1", state = DownloadState.QUEUED, errorCode = DownloadLogic.ERR_WAITING_WIFI)),
            "scopeA",
        )
        assertEquals(emptySet<String>(), s.downloadingTrackIds)
    }

    @Test
    fun unknownScopeIsEmpty() {
        assertEquals(DownloadUiState.EMPTY, DownloadUiState.from(listOf(entry("t1")), "other"))
    }

    @Test
    fun downloadedRequiresAudio() {
        val s = DownloadUiState.from(
            listOf(entry("t1", state = DownloadState.COMPLETED, hasAudio = false)),
            "scopeA",
        )
        assertEquals(emptySet<String>(), s.downloadedTrackIds)
        assertEquals(0, s.downloadCount)
    }
}
