package app.lumen.player.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** 「继续播放」起播位置的纯逻辑：听完的曲目从头开始，没听完的回到原位置。 */
class AlbumResumeTest {

    @Test
    fun resumesMidTrackAtSavedPosition() {
        assertEquals(61_000L, resumeStartMs(61_000L, 200))
        assertEquals(0L, resumeStartMs(0L, 200))
    }

    @Test
    fun finishedTrackRestartsFromZero() {
        // 200 秒的歌，最后 1 秒内都算听完；留一点余量避免「差 0.5 秒就从结尾起播」的观感
        assertEquals(0L, resumeStartMs(199_500L, 200))
        assertEquals(0L, resumeStartMs(200_000L, 200))
        assertEquals(198_000L, resumeStartMs(198_000L, 200))
    }

    @Test
    fun unknownDurationKeepsPositionUntouched() {
        assertEquals(12_345L, resumeStartMs(12_345L, 0))
    }

    @Test
    fun negativePositionsClampToZero() {
        assertEquals(0L, resumeStartMs(-1_000L, 200))
        assertEquals(0L, resumeStartMs(-1_000L, 0))
    }
}
