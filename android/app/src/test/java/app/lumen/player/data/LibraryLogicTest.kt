package app.lumen.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryLogicTest {

    private fun album(id: String) = Album(
        id = id,
        name = "Album $id",
        artist = "Artist",
        year = 2020,
        coverId = "cover-$id",
        songCount = 1,
        created = 0L,
    )

    private val list = listOf(album("a"), album("b"), album("c"))

    @Test
    fun neighborsWalkForwardAndWrapAround() {
        assertEquals("b", neighborAlbum(list, "a", forward = true)?.id)
        assertEquals("c", neighborAlbum(list, "b", forward = true)?.id)
        assertEquals("a", neighborAlbum(list, "c", forward = true)?.id)
    }

    @Test
    fun neighborsWalkBackwardAndWrapAround() {
        assertEquals("b", neighborAlbum(list, "c", forward = false)?.id)
        assertEquals("a", neighborAlbum(list, "b", forward = false)?.id)
        assertEquals("c", neighborAlbum(list, "a", forward = false)?.id)
    }

    @Test
    fun unknownSourceAndSingleAlbumReturnNull() {
        assertNull(neighborAlbum(list, "missing", forward = true))
        assertNull(neighborAlbum(emptyList(), "a", forward = true))
        assertNull(neighborAlbum(listOf(album("only")), "only", forward = true))
        assertNull(neighborAlbum(listOf(album("only")), "only", forward = false))
    }
}
