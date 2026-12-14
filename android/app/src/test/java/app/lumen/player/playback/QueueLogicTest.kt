package app.lumen.player.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class QueueLogicTest {

    @Test
    fun nextStopsAtEnd() {
        assertEquals(1, nextIndex(3, 0))
        assertEquals(2, nextIndex(3, 1))
        assertEquals(2, nextIndex(3, 2))
        assertEquals(0, nextIndex(3, -1))
        assertEquals(0, nextIndex(0, 0))
    }

    @Test
    fun prevRestartsTrackAfterThreeSeconds() {
        // 播到 5 秒：回本曲开头
        assertEquals(2, prevIndex(4, 2, 5_000L))
        // 播到 1 秒：回上一首
        assertEquals(1, prevIndex(4, 2, 1_000L))
    }

    @Test
    fun prevOnFirstTrackStaysAtZero() {
        assertEquals(0, prevIndex(4, 0, 10_000L))
        assertEquals(0, prevIndex(4, 0, 0L))
    }

    @Test
    fun prevWithEmptyQueueIsSafe() {
        assertEquals(0, prevIndex(0, 0, 0L))
    }

    @Test
    fun movingItemsKeepsCurrentTrackIndex() {
        // 当前在 2；把 0 拖到 3：当前被跨过，新下标 1（0 1 2 3 → 1 2 3 0）
        assertEquals(1, indexAfterMove(current = 2, from = 0, to = 3))
        // 把 4 拖到 1：当前被跨过，新下标 3（0 1 2 3 4 → 0 4 1 2 3）
        assertEquals(3, indexAfterMove(current = 2, from = 4, to = 1))
        // 移动当前曲目自己：下标跟着走
        assertEquals(0, indexAfterMove(current = 2, from = 2, to = 0))
        assertEquals(4, indexAfterMove(current = 2, from = 2, to = 4))
        // 移动不跨过当前曲目：下标不变
        assertEquals(2, indexAfterMove(current = 2, from = 3, to = 4))
        assertEquals(2, indexAfterMove(current = 2, from = 0, to = 1))
        // 非法/无效输入不改变
        assertEquals(2, indexAfterMove(current = 2, from = 1, to = 1))
        assertEquals(-1, indexAfterMove(current = -1, from = 0, to = 2))
    }

    @Test
    fun removingItemsUpdatesCurrentTrackIndex() {
        // 删当前曲目前面的一首 → 当前下标前移
        assertEquals(1, indexAfterRemove(current = 2, removed = 0, sizeBefore = 4))
        // 删当前曲目 → 下一首顶上来，下标就是原位置
        assertEquals(2, indexAfterRemove(current = 2, removed = 2, sizeBefore = 4))
        // 删当前曲目（末尾）→ 下标夹到新的最后一位
        assertEquals(2, indexAfterRemove(current = 3, removed = 3, sizeBefore = 4))
        // 删当前曲目后面的一首 → 下标不变
        assertEquals(2, indexAfterRemove(current = 2, removed = 3, sizeBefore = 4))
        // 只剩一首被删光 → -1
        assertEquals(-1, indexAfterRemove(current = 0, removed = 0, sizeBefore = 1))
        // 本来就无效的当前下标原样返回
        assertEquals(-1, indexAfterRemove(current = -1, removed = 0, sizeBefore = 3))
    }
}