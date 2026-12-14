package app.lumen.player.data

import android.app.Application
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.AndroidViewModel
import app.lumen.player.ui.HomeCache
import app.lumen.player.util.Logx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

    private val _albums = MutableStateFlow<List<Album>>(emptyList())

    /** 曲库专辑列表（登录/刷新/切换账号由 MainActivity 通过 [setAlbums] 更新）。 */
    val albums: StateFlow<List<Album>> = _albums

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading

    private val _error = MutableStateFlow<String?>(null)

    /** 登录 / 曲库加载的错误提示。 */
    val error: StateFlow<String?> = _error

    fun setAlbums(albums: List<Album>) {
        _albums.value = albums
    }

    fun setLoading(value: Boolean) {
        _loading.value = value
    }

    fun setError(message: String?) {
        _error.value = message
    }

    fun clearForAccountSwitch() {
        albumTracks.clear()
        homeCache.artists = emptyList()
        setAlbums(emptyList())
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
        } catch (c: kotlinx.coroutines.CancellationException) {
            // 离开页面导致协程取消：不是网络错误，不能报错到首页/全局错误提示
            throw c
        } catch (e: Exception) {
            // 与原实现一致：有缓存就静默回退缓存，只有完全没有缓存时才上报错误
            if (cached == null) onNetworkError(e)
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
