package app.lumen.player

import app.lumen.player.data.Album
import app.lumen.player.data.Artist
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 导航状态的可序列化快照（P1-2）：当前页 + 专辑/艺人上下文 + 返回栈。
 * 只写进 rememberSaveable（SavedStateRegistry / Bundle）用于进程被杀后的恢复，不落磁盘；
 * 冷启动或从最近任务划掉后重新打开仍从首页开始，保持原有行为。
 */
@Serializable
data class NavArtist(val id: String, val name: String = "", val albumCount: Int = 0, val coverId: String = "")

@Serializable
data class NavStackEntry(val screen: Int, val album: Album? = null, val artistId: String? = null)

@Serializable
data class NavSnapshot(
    val screen: Int = 0,
    val album: Album? = null,
    val artist: NavArtist? = null,
    val stack: List<NavStackEntry> = emptyList(),
) {
    fun artistOrNull(): Artist? = artist?.let { Artist(it.id, it.name, it.albumCount, it.coverId) }
}

private val navJson = Json { ignoreUnknownKeys = true }

fun encodeNavSnapshot(screen: Int, album: Album?, artist: Artist?, stack: List<NavKey>): String =
    navJson.encodeToString(
        NavSnapshot.serializer(),
        NavSnapshot(
            screen = screen,
            album = album,
            artist = artist?.let { NavArtist(it.id, it.name, it.albumCount, it.coverId) },
            stack = stack.map { NavStackEntry(it.screen, it.album, it.artistId) },
        ),
    )

/** 解码失败（旧版/损坏的 Bundle）返回 null，由调用方退回首页。 */
fun decodeNavSnapshot(raw: String): NavSnapshot? = runCatching {
    navJson.decodeFromString(NavSnapshot.serializer(), raw)
}.getOrNull()

/** 入栈：把当前页压入返回栈，返回新栈（纯函数，便于单测）。 */
fun pushNavStack(stack: List<NavKey>, current: NavKey): List<NavKey> = stack + current

/** 出栈：返回 (新栈, 上一页)；栈空返回 (原栈, null)。 */
fun popNavStack(stack: List<NavKey>): Pair<List<NavKey>, NavKey?> =
    if (stack.isEmpty()) stack to null else stack.dropLast(1) to stack.last()
