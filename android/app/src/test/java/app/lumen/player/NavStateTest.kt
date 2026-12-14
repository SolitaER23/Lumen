package app.lumen.player

import app.lumen.player.data.Album
import app.lumen.player.data.Artist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P1-2 导航状态持久化：快照编解码 + 返回栈入栈/出栈纯逻辑。 */
class NavStateTest {

    private fun album(id: String) = Album(
        id = id,
        name = "Album $id",
        artist = "Artist",
        coverId = "c-$id",
        songCount = 10,
        year = 2020,
        created = 0L,
    )

    @Test
    fun roundTripPreservesCurrentPageAndStack() {
        val artist = Artist("ar1", "Artist One", 3, "cover-ar1")
        val stack = listOf(
            NavKey(0, null),
            NavKey(1, album("a1")),
            NavKey(5, null, "ar1"),
        )
        val raw = encodeNavSnapshot(screen = 2, album = album("a2"), artist = artist, stack = stack)
        val snap = decodeNavSnapshot(raw)
        assertNotNull(snap)
        snap!!
        assertEquals(2, snap.screen)
        assertEquals("a2", snap.album?.id)
        assertEquals("Album a2", snap.album?.name)
        assertEquals(artist, snap.artistOrNull())
        assertEquals(listOf(0, 1, 5), snap.stack.map { it.screen })
        assertEquals("a1", snap.stack[1].album?.id)
        assertEquals("ar1", snap.stack[2].artistId)
    }

    @Test
    fun invalidSnapshotFallsBackToNull() {
        assertNull(decodeNavSnapshot(""))
        assertNull(decodeNavSnapshot("not-json"))
        assertNull(decodeNavSnapshot("{\"screen\":\"bad\"}"))
    }

    @Test
    fun pushAndPopReturnStackBehavior() {
        val a = NavKey(0, null)
        val b = NavKey(1, album("a1"))
        var stack = pushNavStack(emptyList(), a) // 进入下一页前先把当前页压栈
        stack = pushNavStack(stack, b)
        assertEquals(listOf(a, b), stack)
        val (afterPop1, prev1) = popNavStack(stack)
        assertEquals(b, prev1)
        assertEquals(listOf(a), afterPop1)
        val (afterPop2, prev2) = popNavStack(afterPop1)
        assertEquals(a, prev2)
        assertTrue(afterPop2.isEmpty())
        val (empty, none) = popNavStack(emptyList())
        assertTrue(empty.isEmpty())
        assertNull(none)
    }

    @Test
    fun restoredStackCanDriveBack() {
        // 进程死亡后恢复：栈顶应是返回要回到的页面
        val raw = encodeNavSnapshot(
            screen = 2,
            album = album("a1"),
            artist = null,
            stack = listOf(NavKey(0, null), NavKey(1, album("a1"))),
        )
        val snap = decodeNavSnapshot(raw)!!
        val restored = snap.stack.map { NavKey(it.screen, it.album, it.artistId) }
        val (_, prev) = popNavStack(restored)
        assertEquals(1, prev?.screen)
        assertEquals("a1", prev?.album?.id)
    }
}
