package app.lumen.player.ui

import app.lumen.player.util.L10n
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import app.lumen.player.data.Album
import app.lumen.player.data.Track
import app.lumen.player.data.absoluteStart
import app.lumen.player.data.discsOf
import app.lumen.player.data.resumeStartMs
import app.lumen.player.data.tracksOfDisc
import app.lumen.player.playback.PlayMode
import com.gpo.yoin.symbols.YoinSymbols

/**
 * 专辑页（M3 Expressive）：
 * - `MediumFlexibleTopAppBar`：专辑名 + 艺人，滚动时收起成大标题的小字；
 * - hero 封面用共享元素 key，和首页卡片、播放页封面同一条动画；
 * - 主操作是 filled Button：本专辑正在播放时显示「暂停」，暂停时显示「继续播放」，
 *   其余情况才是「播放」（语义见 [albumPlayAction]）；次操作 FilledTonalButton「随机」；
 * - 这张专辑**不是**当前队列、但以前听过时，多一个「继续播放」：回到上次的曲目与位置
 *   （记录由播放器写入 [app.lumen.player.data.AlbumResumeStore]，曲目 id 已在本页校验）；
 * - 多碟用 FilterChip 切换，曲目行用 Surface + M3 字阶，当前曲目用 primaryContainer。
 */
@OptIn(
    ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalFoundationApi::class,
)
@Composable
fun AlbumScreen(
    album: Album,
    tracks: List<Track>,
    /** 当前账号下已下载（音频完成）的曲目 id：在序号前显示 M3E「已下载」胶囊 */
    downloadedTrackIds: Set<String> = emptySet(),
    /** 正在下载/排队中的曲目 id：显示进度胶囊，状态与下载管理实时同步 */
    downloadingTrackIds: Set<String> = emptySet(),
    coverUrl: String,
    currentTrackId: String?,
    /** 是否处于播放/缓冲中（含刚点播放、还没出声的窗口；由播放器回调驱动，不是页面自己猜的） */
    isPlaying: Boolean,
    /** 当前曲目是否属于这张专辑：决定主按钮是「播放本专辑」还是「暂停/继续」 */
    isCurrentAlbum: Boolean,
    /** 上次听到的曲目 id（来自 [app.lumen.player.data.AlbumResumeStore]；不在本专辑里就忽略） */
    resumeTrackId: String? = null,
    /** 上次听到的位置（毫秒） */
    resumePositionMs: Long = 0L,
    onBack: () -> Unit,
    /** 从某首开始播（本专辑不是当前队列时，或点了非当前曲目） */
    onPlay: (startIndex: Int) -> Unit,
    /** 暂停 / 继续当前播放（不重建队列，保留进度） */
    onToggle: () -> Unit,
    onShuffle: () -> Unit,
    /** 「继续播放」：从本专辑第 [startIndex] 首、第 [positionMs] 毫秒起播 */
    onContinue: (startIndex: Int, positionMs: Long) -> Unit = { _, _ -> },
    /**
     * 「一键下载」：把本专辑**全部**曲目（所有碟，不只是当前碟）加入下载队列。
     * 已在下载/已下载的曲目由调用方去重。
     *
     * @return 本次真正新建或重新排队的曲目数；0 表示没有需要下载的曲目。
     */
    onDownloadAll: (List<Track>) -> Int = { _ -> 0 },
    /** 当前播放模式：随机播放时「下一首播放」没有确定语义，菜单里禁用并提示 */
    playMode: PlayMode = PlayMode.LIST,
    /** 曲目长按菜单「下载这首」：返回本次入队数（0 = 已在队列或已下载） */
    onDownloadTrack: (Track) -> Int = { 0 },
    /** 曲目长按菜单「移除下载」 */
    onRemoveDownload: (Track) -> Unit = {},
    /** 曲目长按菜单「下一首播放」：返回是否真的改动了队列 */
    onPlayNext: (Track) -> Boolean = { false },
    /** 曲目长按菜单「加入队列末尾」：返回是否真的改动了队列 */
    onAddToQueue: (Track) -> Boolean = { false },
    /** 曲目长按菜单「查看播放队列」 */
    onOpenQueue: () -> Unit = {},
    /** 曲目长按菜单「查看专辑」（曲目不属于当前专辑时出现） */
    onOpenAlbum: (String) -> Unit = {},
) {
    androidx.activity.compose.BackHandler { onBack() }
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberLumenHaptics()

    var showList by rememberSaveable(album.id) { mutableStateOf(false) }
    LaunchedEffect(album.id) {
        withFrameNanos { }
        showList = true
    }
    val discKeys = remember(tracks) { discsOf(tracks) }
    var discIndex by rememberSaveable(album.id) { mutableIntStateOf(0) }
    val discKey = discKeys.getOrNull(discIndex.coerceIn(0, (discKeys.size - 1).coerceAtLeast(0))) ?: 1
    val list = remember(tracks, discKey) { tracksOfDisc(tracks, discKey) }
    val startIndex = remember(tracks, discKey) { absoluteStart(tracks, discKey) }

    // 主按钮的唯一状态来源：由「当前曲目是否属于本专辑 + 播放器是否在播」推导。
    // 不再用页面内 boolean 缓存，离开页面/切歌/在播放页暂停后回到这里都能立即对齐。
    val playAction = albumPlayAction(isCurrentAlbum = isCurrentAlbum, isPlaying = isPlaying)

    // 「继续播放」只对「不是当前队列」的专辑出现：当前专辑的继续/暂停由主按钮负责。
    // 存档里的曲目 id 必须还在本专辑曲目里（换服务器 / 曲库重建后旧 id 可能已不存在）。
    val resumeIndex = if (isCurrentAlbum) -1 else tracks.indexOfFirst { it.id == resumeTrackId }
    val resumeAt = resumeIndex.takeIf { it >= 0 }
        ?.let { resumeStartMs(resumePositionMs, tracks[it].seconds) }
        ?: 0L

    // 「一键下载」的状态完全由下载快照推导，页面自己不缓存进度：
    // - 全部曲目都有音频 → 顶栏按钮变成「已全部下载」并禁用；
    // - 有曲目在下载/排队 → 按钮内换成环形进度，但仍可点（补齐还没入队的曲目）；
    // - 其余情况 → 普通下载图标。
    val allDownloaded = tracks.isNotEmpty() && tracks.all { it.id in downloadedTrackIds }
    val albumDownloading = tracks.any { it.id in downloadingTrackIds }
    var downloadHint by rememberSaveable(album.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(downloadHint) {
        if (downloadHint != null) {
            delay(3200)
            downloadHint = null
        }
    }

    // 列表增删/移动统一走 M3 动效规格（效果 = 淡入淡出；位置 = 空间 spring）
    val fastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()

    // 固定高度顶栏：此前用 MediumFlexibleTopAppBar + 折叠滚动，
    // 顶栏高度随滚动连续变化，封面（列表首项）会在"展开的标题区"和播放按钮之间来回跳。
    // 现在顶栏高度恒定，列表视口不随滚动变化，封面只随滚动位移，快速上下拖也不再抖。
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            LumenTopBar(
                title = album.name,
                onBack = onBack,
                actions = {
                    // 曲目还没拉到时不给入口：否则「下载 0 首」会让人以为功能坏了
                    if (tracks.isNotEmpty()) {
                        IconButton(
                            enabled = !allDownloaded,
                            onClick = {
                                haptics.confirm()
                                val added = onDownloadAll(tracks)
                                downloadHint = if (added > 0) {
                                    L10n.tf(
                                        "已加入下载队列 · ${added} 首",
                                        "Added to download queue · ${added} tracks",
                                    )
                                } else {
                                    L10n.t("没有需要下载的曲目")
                                }
                            },
                        ) {
                            when {
                                allDownloaded -> Icon(
                                    YoinSymbols.DownloadDone,
                                    contentDescription = L10n.t("已全部下载"),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                albumDownloading -> CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                else -> Icon(
                                    YoinSymbols.Download,
                                    contentDescription = L10n.t("下载整张专辑"),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { inner ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner),
            contentPadding = PaddingValues(bottom = LumenSizes.contentBottom),
        ) {
            item {
                Box(
                    Modifier.fillMaxWidth().padding(top = LumenSizes.xs),
                    contentAlignment = Alignment.Center,
                ) {
                    AlbumArt(
                        url = coverUrl,
                        contentDescription = album.name,
                        modifier = Modifier.size(220.dp),
                        shape = MaterialTheme.shapes.extraLarge,
                        sharedKey = albumCoverKey(album.id),
                    )
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = LumenSizes.l, vertical = LumenSizes.s),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        L10n.tf(
                            "${album.artist} · ${album.year} · ${album.songCount} 首 · ${discKeys.size} 碟",
                            "${album.artist} · ${album.year} · ${album.songCount} tracks · ${discKeys.size} disc",
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = LumenSizes.l),
                    horizontalArrangement = Arrangement.spacedBy(LumenSizes.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            haptics.confirm()
                            when (playAction) {
                                AlbumPlayAction.START_ALBUM -> onPlay(startIndex)
                                // 暂停与继续都走同一个 toggle：不重建队列，
                                // 所以播放中再点是暂停、暂停后再点是从原进度继续
                                AlbumPlayAction.PAUSE, AlbumPlayAction.RESUME -> onToggle()
                            }
                        },
                        modifier = Modifier.weight(1f).height(56.dp),
                        shape = ButtonDefaults.shape,
                    ) {
                        Icon(
                            if (playAction == AlbumPlayAction.PAUSE) YoinSymbols.PauseFilled
                            else YoinSymbols.PlayFilled,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(LumenSizes.xs))
                        Text(
                            when (playAction) {
                                AlbumPlayAction.START_ALBUM -> L10n.t("播放")
                                AlbumPlayAction.PAUSE -> L10n.t("暂停")
                                AlbumPlayAction.RESUME -> L10n.t("继续播放")
                            },
                            style = MaterialTheme.typography.titleMediumEmphasized,
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            haptics.confirm()
                            onShuffle()
                        },
                        modifier = Modifier.height(56.dp),
                        shape = ButtonDefaults.shape,
                    ) {
                        Icon(YoinSymbols.Shuffle, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(LumenSizes.xs))
                        Text(L10n.t("随机"), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
            item {
                // 只在点了「下载整张专辑」后短暂出现，3.2 秒自动收起；
                // 常驻时高度为 0，不影响播放/随机这一行与列表的对齐
                AnimatedVisibility(
                    visible = downloadHint != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Text(
                        downloadHint.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = LumenSizes.l, vertical = LumenSizes.xxs),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
            if (resumeIndex >= 0) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = LumenSizes.l, vertical = LumenSizes.xxs),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                haptics.confirm()
                                onContinue(resumeIndex, resumeAt)
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = ButtonDefaults.shape,
                        ) {
                            Icon(YoinSymbols.PlayFilled, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(LumenSizes.xs))
                            Text(L10n.t("继续播放"), style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.weight(1f))
                            Text(
                                L10n.tf(
                                    "第 ${resumeIndex + 1} 首 · ${clockText(resumeAt)}",
                                    "Track ${resumeIndex + 1} · ${clockText(resumeAt)}",
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSecondaryContainer.copy(alpha = 0.72f),
                            )
                        }
                    }
                }
            }
            if (showList && discKeys.size > 1) {
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = LumenSizes.l, vertical = LumenSizes.m),
                        horizontalArrangement = Arrangement.spacedBy(LumenSizes.xs),
                    ) {
                        discKeys.forEachIndexed { i, d ->
                            FilterChip(
                                selected = i == discIndex,
                                onClick = {
                                    if (i != discIndex) haptics.segment()
                                    discIndex = i
                                },
                                label = { Text("DISC $d") },
                            )
                        }
                    }
                }
            }
            if (showList && tracks.isEmpty()) {
                items(count = 6, contentType = { "skeleton" }) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = LumenSizes.l, vertical = LumenSizes.xxs)
                            .height(56.dp)
                            .background(scheme.surfaceContainerHigh, MaterialTheme.shapes.large),
                    )
                }
            }
            if (showList) {
                itemsIndexed(list, key = { _, t -> t.id }, contentType = { _, _ -> "track" }) { i, track ->
                    val active = track.id == currentTrackId
                    val downloaded = track.id in downloadedTrackIds
                    var menuOpen by remember(track.id) { mutableStateOf(false) }
                    Box {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = if (active) scheme.primaryContainer else Color.Transparent,
                            contentColor = if (active) scheme.onPrimaryContainer else scheme.onSurface,
                            modifier = Modifier
                                .animateItem(
                                    fadeInSpec = fastEffects,
                                    placementSpec = placementSpec,
                                    fadeOutSpec = fastEffects,
                                )
                                .fillMaxWidth()
                                .padding(horizontal = LumenSizes.s, vertical = 1.dp)
                                .combinedClickable(
                                    // 点当前这首等价于按播放/暂停：播放中暂停、暂停中继续，
                                    // 不重建队列也就不会从头重播；点其他曲目才切歌
                                    onClick = {
                                        haptics.confirm()
                                        if (active) onToggle() else onPlay(startIndex + i)
                                    },
                                    onLongClick = {
                                        haptics.longPress()
                                        menuOpen = true
                                    },
                                ),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = LumenSizes.s),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TrackDownloadBadge(
                                    downloaded = downloaded,
                                    downloading = track.id in downloadingTrackIds,
                                )
                                Text(
                                    "%02d".format(i + 1),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (active) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                                    modifier = Modifier.width(32.dp),
                                )
                                Text(
                                    track.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(LumenSizes.xs))
                                Text(
                                    "%d:%02d".format(track.seconds / 60, track.seconds % 60),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (active) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                                )
                            }
                        }
                        // 长按菜单（Popup，不会撑开列表行也不会被行裁剪）
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(if (downloaded) L10n.t("移除下载") else L10n.t("下载这首")) },
                                leadingIcon = {
                                    Icon(
                                        if (downloaded) YoinSymbols.Delete else YoinSymbols.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    if (downloaded) {
                                        onRemoveDownload(track)
                                        downloadHint = L10n.t("已移除下载")
                                    } else {
                                        val added = onDownloadTrack(track)
                                        downloadHint = if (added > 0) {
                                            L10n.t("已加入下载队列")
                                        } else {
                                            L10n.t("已在下载队列或已下载")
                                        }
                                    }
                                },
                            )
                            if (playMode == PlayMode.SHUFFLE) {
                                // 随机播放下没有确定的「下一首」，只保留加入末尾
                                DropdownMenuItem(
                                    text = { Text(L10n.t("随机播放中：仅支持加入队列末尾")) },
                                    enabled = false,
                                    onClick = {},
                                )
                            } else {
                                DropdownMenuItem(
                                    text = { Text(L10n.t("下一首播放")) },
                                    leadingIcon = {
                                        Icon(
                                            YoinSymbols.PlayArrow,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    },
                                    onClick = {
                                        menuOpen = false
                                        val changed = onPlayNext(track)
                                        downloadHint = if (changed) {
                                            L10n.tf("已设为下一首播放：${track.title}", "Up next: ${track.title}")
                                        } else {
                                            L10n.t("正在播放中")
                                        }
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(L10n.t("加入队列末尾")) },
                                leadingIcon = {
                                    Icon(
                                        YoinSymbols.Playlist,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    val changed = onAddToQueue(track)
                                    downloadHint = if (changed) {
                                        L10n.tf("已加入队列末尾：${track.title}", "Added to queue: ${track.title}")
                                    } else {
                                        L10n.t("正在播放中")
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(L10n.t("查看播放队列")) },
                                leadingIcon = {
                                    Icon(
                                        YoinSymbols.Queue,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    onOpenQueue()
                                },
                            )
                            if (track.albumId.isNotBlank() && track.albumId != album.id) {
                                DropdownMenuItem(
                                    text = { Text(L10n.t("查看专辑")) },
                                    leadingIcon = {
                                        Icon(
                                            YoinSymbols.Library,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    },
                                    onClick = {
                                        menuOpen = false
                                        onOpenAlbum(track.albumId)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
/** 毫秒 → `m:ss`（「继续播放」右侧的进度提示）。 */
private fun clockText(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0L)
    return "%d:%02d".format(total / 60, total % 60)
}

/**
 * 曲目序号前的下载状态标记（M3 Expressive）。
 *
 * 只用一个 Material Symbols 图标，不加文字：
 * - 已下载：Download Done 符号，primary 着色；
 * - 进行中：M3 的小型 CircularProgressIndicator，位置与图标一致。
 * 未下载的曲目留同宽空白，保证同一张专辑的序号纵向对齐。
 */
@Composable
private fun TrackDownloadBadge(downloaded: Boolean, downloading: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.width(26.dp), contentAlignment = Alignment.Center) {
        when {
            downloading -> CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = scheme.primary,
            )
            downloaded -> Icon(
                YoinSymbols.DownloadDone,
                contentDescription = L10n.t("已下载"),
                tint = scheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
