package app.lumen.player.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 下载记录序列化的体积/耗时基线（org.json 已在 test 依赖里）。
 *
 * P0-4 之前：每次进度 tick 都要把全部 500 条记录整份重新编码并 commit；
 * 之后：进度只写进行中条目的补丁（本例 2 条），完整元数据只在状态跃迁时写。
 */
class DownloadStoreEncodingTest {

    private fun entries(n: Int, active: Int = 0, bytes: Long = 0L): List<DownloadEntry> =
        (0 until n).map { i ->
            DownloadEntry(
                key = DownloadLogic.keyOf("scope", "track-$i"),
                trackId = "track-$i",
                scope = "scope",
                albumId = "album-$i",
                title = "Track $i",
                artist = "Artist",
                album = "Album",
                suffix = "mp3",
                seconds = 240,
                state = if (i < active) DownloadState.DOWNLOADING else DownloadState.COMPLETED,
                bytesTotal = if (i < active) 8_000_000 else 0,
                bytesDownloaded = if (i < active) bytes else 0,
                audioBytes = 8_000_000,
                hasAudio = true,
                hasCover = true,
                createdAt = i.toLong(),
            )
        }

    @Test
    fun fiveHundredEntriesRoundTrip() {
        val list = entries(500, active = 2, bytes = 3_000_000)
        DownloadStore.decode(DownloadStore.encode(list)) // 预热
        val t0 = System.nanoTime()
        val raw = DownloadStore.encode(list)
        val t1 = System.nanoTime()
        val back = DownloadStore.decode(raw)
        val t2 = System.nanoTime()
        assertEquals(500, back.size)
        assertEquals("track-499", back.last().trackId)
        println(
            "BASELINE 500 entries: metadata json=%d B encode=%.2f ms decode=%.2f ms".format(
                raw.length, (t1 - t0) / 1e6, (t2 - t1) / 1e6,
            ),
        )

        // 进度补丁只包含进行中的 2 条
        val patch = DownloadStore.encodeProgress(list)
        assertNotNull(patch)
        val map = DownloadStore.decodeProgress(patch!!)
        assertEquals(2, map.size)
        assertEquals(3_000_000L, map[DownloadLogic.keyOf("scope", "track-0")]?.first)
        println("BASELINE progress patch: 2 active entries json=%d B".format(patch.length))
        assertNull(DownloadStore.encodeProgress(entries(500, active = 0)))
    }
}
