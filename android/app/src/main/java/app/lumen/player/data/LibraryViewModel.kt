package app.lumen.player.data

import android.app.Application
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.AndroidViewModel
import app.lumen.player.ui.HomeCache
import app.lumen.player.util.Logx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 曲库的内存缓存与专辑曲目加载（从 MainActivity 抽出）：
 * - [albumTracks]：专辑 id → 曲目，Compose snapshot state，页面同步读取；切换账号时清空；
 * - [homeCache]：首页艺人列表缓存；
 * - [loadAlbumTracks]：内存缓存 → 磁盘缓存 → 网络，只有拿到非空结果才写缓存。
 */
class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val app: Application get() = getApplication()

    val albumTracks = mutableStateMapOf<String, List<Track>>()
    val homeCache = HomeCache()

    fun clearForAccountSwitch() {
        albumTracks.clear()
        homeCache.artists = emptyList()
    }

    /** 冷启动/登录时的曲库磁盘缓存。 */
    suspend fun cachedAlbums(): List<Album> = withContext(Dispatchers.IO) {
        runCatching { AlbumCache.load(app) }.getOrDefault(emptyList())
    }

    suspend fun saveAlbums(albums: List<Album>) {
        withContext(Dispatchers.IO) { runCatching { AlbumCache.save(app, albums) } }
    }

    /**
     * 取某张专辑的曲目：内存缓存命中直接返回；否则读磁盘缓存并尝试网络刷新。
     * 网络失败时保留缓存结果（没有缓存返回 null 并回调 [onNetworkError]）。
     */
    suspend fun loadAlbumTracks(
        albumId: String,
        client: SubsonicClient,
        onNetworkError: (Exception) -> Unit = {},
    ): List<Track>? {
        albumTracks[albumId]?.let { return it }
        val cached = withContext(Dispatchers.IO) {
            runCatching { AlbumTracksCache.load(app, albumId) }.getOrNull()
        }
        if (cached != null && albumTracks[albumId] == null) albumTracks[albumId] = cached
        val fetched = try {
            withContext(Dispatchers.IO) { client.tracks(albumId) }.also {
                Logx.i(
                    "LumenAlbum",
                    "album=$albumId tracks=${it.size} discs=${it.map { t -> t.disc }.distinct()}",
                )
            }
        } catch (e: Exception) {
            onNetworkError(e)
            return cached
        }
        if (fetched.isNotEmpty()) {
            albumTracks[albumId] = fetched
            // 不要把空结果缓存下来：否则一次网络抖动会让这张专辑一直空白
            withContext(Dispatchers.IO) { runCatching { AlbumTracksCache.save(app, albumId, fetched) } }
            return fetched
        }
        return cached
    }
}
