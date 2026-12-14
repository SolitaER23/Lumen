package app.lumen.player.data

/**
 * 跨专辑切歌：按首页专辑列表顺序取相邻专辑（到头循环）。
 * 找不到来源专辑、列表为空、或只有一张专辑时返回 null。
 */
fun neighborAlbum(albums: List<Album>, fromAlbumId: String, forward: Boolean): Album? {
    if (albums.isEmpty()) return null
    val idx = albums.indexOfFirst { it.id == fromAlbumId }
    if (idx < 0) return null
    val target = if (forward) {
        albums.getOrNull(idx + 1) ?: albums.firstOrNull()
    } else {
        albums.getOrNull(idx - 1) ?: albums.lastOrNull()
    }
    return target?.takeIf { it.id != fromAlbumId }
}
