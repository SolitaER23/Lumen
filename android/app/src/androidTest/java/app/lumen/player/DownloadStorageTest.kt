package app.lumen.player

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lumen.player.downloads.DownloadLogic
import app.lumen.player.downloads.DownloadStorage
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 下载存储层的默认目录回归（外部 SAF 目录需要在真机上手动选目录后验证）。
 *
 * 锁定两件事：
 * - 资源名带扩展名（audio.bin / cover.jpg / lyrics.json），写入后可读、可删除；
 * - .part → 正式文件的落盘与新名字一致，旧版无扩展名文件仍能被识别。
 */
@RunWith(AndroidJUnit4::class)
class DownloadStorageTest {

    private val ctx: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun internalStorageRoundTrip() {
        val key = DownloadLogic.keyOf("test-scope", "track-storage")
        DownloadStorage.deleteEntryDir(ctx, "", key)

        val part = DownloadStorage.openOutput(ctx, "", key, DownloadStorage.AUDIO_PART, append = false)
        assertNotNull("应能创建 .part", part)
        part!!.use { it.write(byteArrayOf(1, 2, 3, 4)) }
        assertTrue(
            DownloadStorage.finalizeResource(
                ctx, "", key, DownloadStorage.AUDIO_PART, DownloadStorage.AUDIO,
            ),
        )
        assertEquals(4L, DownloadStorage.length(ctx, "", key, DownloadStorage.AUDIO))
        assertNotNull(DownloadStorage.resourceUri(ctx, "", key, DownloadStorage.AUDIO))

        assertTrue(DownloadStorage.writeText(ctx, "", key, DownloadStorage.LYRICS, "[{\"t\":0,\"s\":\"x\"}]"))
        assertEquals(17L, DownloadStorage.length(ctx, "", key, DownloadStorage.LYRICS))

        DownloadStorage.deleteResource(ctx, "", key, DownloadStorage.LYRICS)
        assertFalse(DownloadStorage.exists(ctx, "", key, DownloadStorage.LYRICS))

        DownloadStorage.deleteEntryDir(ctx, "", key)
        assertFalse(DownloadStorage.internalDir(ctx, key).exists())
    }

    @Test
    fun legacyUnnamedFilesStillReadable() {
        val key = DownloadLogic.keyOf("test-scope", "track-legacy")
        val dir = DownloadStorage.internalDir(ctx, key).apply { mkdirs() }
        File(dir, "audio").writeBytes(ByteArray(7))
        File(dir, "cover").writeBytes(ByteArray(2))

        assertEquals(7L, DownloadStorage.length(ctx, "", key, DownloadStorage.AUDIO))
        assertNotNull(DownloadStorage.resourceUri(ctx, "", key, DownloadStorage.AUDIO))
        assertNotNull(DownloadStorage.coverSource(ctx, "", key))

        DownloadStorage.deleteEntryDir(ctx, "", key)
    }
}
