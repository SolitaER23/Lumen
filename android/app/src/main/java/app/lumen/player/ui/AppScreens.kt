package app.lumen.player.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.ui.platform.LocalContext
import app.lumen.player.NavKey
import app.lumen.player.data.Account
import app.lumen.player.data.Album
import app.lumen.player.data.Artist
import app.lumen.player.data.LibraryViewModel
import app.lumen.player.data.ServerConfig
import app.lumen.player.data.SubsonicClient
import app.lumen.player.data.Track
import app.lumen.player.downloads.Downloads
import app.lumen.player.playback.Playback
import app.lumen.player.playback.PlayerUiState
import app.lumen.player.util.L10n
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 页面路由（原 MainActivity.screenContent）：按 NavKey 渲染对应页面。
 * 状态与回调由 MainActivity 注入（ViewModel / 回调），本文件不持有业务状态。
 */
@Composable
fun AppScreenContent(
    key: NavKey,
    saveableStates: SaveableStateHolder,
    stateKeyOf: (NavKey) -> String,
    client: SubsonicClient,
    playback: Playback,
    playerState: PlayerUiState,
    libraryVm: LibraryViewModel,
    cfg: ServerConfig,
    accounts: List<Account>,
    activeAccountId: String?,
    downloadScope: String,
    downloadedTrackIds: Set<String>,
    downloadingTrackIds: Set<String>,
    downloadCount: Int,
    downloadBytes: Long,
    paletteStatus: String,
    langMode: String,
    lyrics: List<app.lumen.player.data.LyricLine>?,
    lyricsLoading: Boolean,
    playerCoverKey: String?,
    openAlbum: Album?,
    albums: List<Album>,
    loading: Boolean,
    error: String?,
    coverOf: (String) -> String,
    selectedArtist: Artist?,
    artistEntryNonce: Int,
    homeTab: Int,
    albumSort: Int,
    artistSort: Int,
    albumSortDesc: Boolean,
    artistSortDesc: Boolean,
    navigate: (NavKey) -> Unit,
    goBack: () -> Unit,
    /** 首页/搜索点艺人：先写 selectedArtist 并递增入场 nonce，再由调用方导航到 5 */
    onOpenArtist: (Artist) -> Unit,
    onOpenArtistFromSearch: (Artist) -> Unit,
    onHomeTabChange: (Int) -> Unit,
    onSortChange: (Int, Int, Boolean) -> Unit,
    onSwitchAccount: (Account) -> Unit,
    onAddAccount: (String, String, String) -> Unit,
    onRemoveAccount: (Account) -> Unit,
    onClearLocalData: () -> Unit,
    onOpenGuide: () -> Unit,
    onLangModeChange: (String) -> Unit,
    onLogout: () -> Unit,
    onRetryAlbums: () -> Unit,
) {
    val ctx = LocalContext.current
    val current = playerState.current
    saveableStates.SaveableStateProvider(stateKeyOf(key)) {
        when {
            key.screen == 9 -> LicensesScreen(onBack = goBack)
            key.screen == 7 -> StatsScreen(
                initial = app.lumen.player.data.StatsStore.load(ctx),
                onBack = goBack,
            )
            key.screen == 6 -> SearchScreen(
                client = client,
                coverUrl = { client.coverUrl(it) },
                onBack = goBack,
                onOpenAlbum = { al -> navigate(NavKey(1, al)) },
                onOpenArtist = onOpenArtistFromSearch,
                onPlayTrack = { list, idx ->
                    playback.play(list, idx, L10n.tf("搜索", "Search"))
                },
            )
            key.screen == 5 -> selectedArtist?.let { a ->
                // nonce 变化时重建整页，确保"每次前向进入"都从首屏动画开始；
                // 返回专辑页/播放页时 nonce 不变，保存的入场状态会恢复。
                key(a.id, artistEntryNonce) {
                    ArtistScreen(
                        client = client,
                        artist = a,
                        entryNonce = artistEntryNonce,
                        coverUrl = { client.coverUrl(it) },
                        onBack = goBack,
                        onOpenAlbum = { al -> navigate(NavKey(1, al)) },
                    )
                }
            }
            key.screen == 13 -> TermsScreen(onBack = goBack)
            key.screen == 12 -> PrivacyScreen(onBack = goBack)
            key.screen == 11 -> ChangelogScreen(onBack = goBack)
            key.screen == 3 -> SettingsRoute(
                cfg = cfg,
                accounts = accounts,
                activeAccountId = activeAccountId,
                downloadCount = downloadCount,
                downloadBytes = downloadBytes,
                paletteStatus = paletteStatus,
                langMode = langMode,
                currentTrack = current,
                onSwitchAccount = onSwitchAccount,
                onAddAccount = onAddAccount,
                onRemoveAccount = onRemoveAccount,
                onOpenLicenses = { navigate(NavKey(9, null)) },
                onClearLocalData = onClearLocalData,
                onOpenGuide = onOpenGuide,
                onOpenChangelog = { navigate(NavKey(11, null)) },
                onOpenPrivacy = { navigate(NavKey(12, null)) },
                onOpenTerms = { navigate(NavKey(13, null)) },
                onOpenDownloads = { navigate(NavKey(15, null)) },
                onLangMode = onLangModeChange,
                onBack = goBack,
                onLogout = onLogout,
            )
            key.screen == 15 -> DownloadsScreen(
                onBack = goBack,
                client = client,
                scope = downloadScope,
            )
            key.screen == 14 -> LyricsFullscreenScreen(
                title = current?.title ?: "",
                artist = current?.artist ?: "",
                lyrics = lyrics,
                lyricsLoading = lyricsLoading,
                positionProvider = { playback.positionMs },
                durationMs = playerState.durationMs.takeIf { it > 0 }
                    ?: ((current?.seconds ?: 0) * 1000L),
                playing = playerState.playIntent,
                onBack = goBack,
                onToggle = { playback.toggle() },
                onPrev = { playback.prev() },
                onNext = { playback.next() },
                onSeek = { playback.seekTo(it) },
                onSeekPlay = { ms ->
                    playback.seekTo(ms)
                    // 与播放页一致：缓冲中不要重复 play()，只有确实没在播时才启动
                    if (!playerState.playIntent) playback.toggle()
                },
            )
            key.screen == 16 -> QueueScreen(
                queue = playerState.queue,
                currentIndex = playerState.index,
                playMode = playerState.playMode,
                onBack = goBack,
                onPlayAt = { playback.playAt(it) },
                onRemove = { playback.removeQueueItem(it) },
                onMove = { from, to -> playback.moveQueueItem(from, to) },
            )
            key.screen == 2 -> PlayingScreen(
                coverKey = playerCoverKey,
                albumName = current?.album?.takeIf { it.isNotBlank() } ?: (key.album?.name ?: ""),
                lyrics = lyrics,
                lyricsLoading = lyricsLoading,
                onOpenLyrics = { navigate(NavKey(14, openAlbum)) },
                onOpenQueue = { navigate(NavKey(16, openAlbum)) },
                playMode = playerState.playMode,
                onCyclePlayMode = { playback.cyclePlayMode() },
                coverDirection = playerState.coverDirection,
                onSeekPlay = { ms ->
                    playback.seekTo(ms)
                    if (!playerState.playIntent) playback.toggle()
                },
                track = current,
                coverUrl = current?.let { client.coverUrl(it.albumId, 600) } ?: "",
                positionMsProvider = { playback.positionMs },
                durationMs = playerState.durationMs.takeIf { it > 0 } ?: ((current?.seconds ?: 0) * 1000L),
                playing = playerState.playIntent,
                onBack = goBack,
                onToggle = { playback.toggle() },
                onPrev = { playback.prev() },
                onNext = { playback.next() },
                onSeek = { playback.seekTo(it) },
            )
            else -> if (key.album == null) {
                HomeScreen(
                    client = client,
                    albums = albums,
                    loading = loading,
                    error = error,
                    coverUrl = coverOf,
                    onOpen = { al -> navigate(NavKey(1, al)) },
                    onSettings = { navigate(NavKey(3, null)) },
                    onRetry = onRetryAlbums,
                    onSearch = { navigate(NavKey(6, null)) },
                    onOpenArtist = onOpenArtist,
                    // 只传「哪张专辑在播」+ 一个进度 lambda（绘制阶段读取）
                    playingAlbumId = current?.albumId,
                    progressProvider = {
                        val total = playback.durationMs.takeIf { d -> d > 0 }
                            ?: ((current?.seconds ?: 0) * 1000L)
                        if (total > 0) playback.positionMs.toFloat() / total else null
                    },
                    onOpenStats = { navigate(NavKey(7, null)) },
                    tab = homeTab,
                    onTabChange = onHomeTabChange,
                    albumSort = albumSort,
                    artistSort = artistSort,
                    albumSortDesc = albumSortDesc,
                    artistSortDesc = artistSortDesc,
                    onSortChange = onSortChange,
                    cache = libraryVm.homeCache,
                )
            } else {
                val album = key.album
                val isThisAlbumCurrent = current?.albumId == album.id
                // 专辑页的「继续播放」：只有「不是当前队列」时才需要读存档
                var albumResume by remember(album.id) {
                    mutableStateOf<app.lumen.player.data.AlbumResumeStore.Resume?>(null)
                }
                LaunchedEffect(album.id, isThisAlbumCurrent) {
                    albumResume = if (isThisAlbumCurrent) null
                    else withContext(Dispatchers.IO) {
                        app.lumen.player.data.AlbumResumeStore.get(ctx, album.id)
                    }
                }
                val albumTracks = libraryVm.albumTracks[album.id]
                if (albumTracks == null) {
                    LaunchedEffect(album.id) {
                        libraryVm.loadAlbumTracks(album.id, client) { e ->
                            android.util.Log.e("LumenAlbum", "album=${album.id} fetch failed", e)
                            libraryVm.setError(e.message)
                        }
                    }
                }
                AlbumScreen(
                    album = album,
                    tracks = libraryVm.albumTracks[album.id].orEmpty(),
                    downloadedTrackIds = downloadedTrackIds,
                    downloadingTrackIds = downloadingTrackIds,
                    coverUrl = client.coverUrl(album.coverId),
                    currentTrackId = current?.id,
                    isPlaying = playerState.playIntent,
                    isCurrentAlbum = isThisAlbumCurrent,
                    resumeTrackId = albumResume?.trackId,
                    resumePositionMs = albumResume?.positionMs ?: 0L,
                    onBack = goBack,
                    onToggle = { playback.toggle() },
                    onContinue = { start, pos ->
                        val list = libraryVm.albumTracks[album.id].orEmpty()
                        if (list.isNotEmpty()) {
                            playback.play(list, start, album.id, startPositionMs = pos)
                            playback.tick()
                        }
                    },
                    onShuffle = {
                        val list = libraryVm.albumTracks[album.id].orEmpty()
                        if (list.isNotEmpty()) {
                            playback.playShuffled(list, album.id)
                            playback.tick()
                        }
                    },
                    onDownloadAll = { list -> Downloads.downloadTracks(ctx, list, client) },
                    playMode = playerState.playMode,
                    onDownloadTrack = { t -> Downloads.downloadTracks(ctx, listOf(t), client) },
                    onRemoveDownload = { t ->
                        Downloads.entries.value.firstOrNull { it.scope == downloadScope && it.trackId == t.id }
                            ?.let { Downloads.removeEntry(ctx, it) }
                    },
                    onPlayNext = { t -> playback.playNext(t) },
                    onAddToQueue = { t -> playback.addToQueue(t) },
                    onOpenQueue = { navigate(NavKey(16, null)) },
                    onOpenAlbum = { id ->
                        albums.firstOrNull { it.id == id }?.let { navigate(NavKey(1, it)) }
                    },
                    onPlay = { start ->
                        val list = libraryVm.albumTracks[album.id].orEmpty()
                        if (list.isNotEmpty()) {
                            playback.play(list, start, album.id)
                            playback.tick()
                        }
                    },
                )
            }
        }
    }
}
