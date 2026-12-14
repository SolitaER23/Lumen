package app.lumen.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumen.player.data.SubsonicClient
import app.lumen.player.downloads.DownloadEntry
import app.lumen.player.downloads.DownloadLogic
import app.lumen.player.downloads.DownloadResource
import app.lumen.player.downloads.DownloadSettings
import app.lumen.player.downloads.DownloadState
import app.lumen.player.downloads.Downloads
import app.lumen.player.util.L10n
import coil3.compose.AsyncImage
import com.gpo.yoin.symbols.YoinSymbols
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 下载管理（M3 Expressive）。
 *
 * 结构：概览卡（数量/占用/整体进度/仅 Wi-Fi）→ 状态分段筛选 → 曲目列表。
 * 每首可展开查看「音频 / 封面 / 歌词」三个关联资源，并分别移除；
 * 进行中显示字节级进度，失败显示脱敏原因与重试，等待 Wi-Fi 单独呈现。
 *
 * 数据直接订阅 [Downloads.entries]：播放触发自动下载、完成后、删除资源后，
 * 这一页、专辑页的「已下载」标记与设置页入口的数量/占用会同时更新。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DownloadsScreen(
    onBack: () -> Unit,
    client: SubsonicClient,
    scope: String,
) {
    val ctx = LocalContext.current
    val haptics = rememberLumenHaptics()
    val all by Downloads.entries.collectAsState()
    val entries = remember(all, scope) { all.filter { it.scope == scope } }

    var filter by rememberSaveable { mutableIntStateOf(0) }
    // 0 = 按曲目；1 = 按专辑；2 = 按艺人
    var groupBy by rememberSaveable { mutableIntStateOf(0) }
    var expandedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var expandedGroupKey by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingRemove by remember { mutableStateOf<DownloadEntry?>(null) }
    var pendingRemoveGroup by remember { mutableStateOf<DownloadGroup?>(null) }
    var wifiOnly by remember { mutableStateOf(DownloadSettings.wifiOnly(ctx)) }
    var autoCache by remember { mutableStateOf(DownloadSettings.autoCache(ctx)) }
    var quotaBytes by remember { mutableStateOf(DownloadSettings.quotaBytes(ctx)) }
    var quotaDialog by remember { mutableStateOf(false) }
    val scopeRunner = androidx.compose.runtime.rememberCoroutineScope()

    val active = entries.filter { it.active }
    val failed = entries.filter { it.state == DownloadState.FAILED }
    val done = entries.filter { it.downloaded }
    val waiting = entries.count { it.waitingForWifi }
    val incomplete = entries.count { it.incomplete }
    val totalBytes = entries.sumOf { it.totalResourceBytes }

    // 打开页面时顺带恢复上次排队/等待网络的任务（例如 App 被系统杀掉过）
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { Downloads.resume(ctx, client) }
    }

    val filtered = when (filter) {
        1 -> entries.filter { it.active }
        2 -> entries.filter { it.state == DownloadState.COMPLETED }
        3 -> entries.filter { it.state == DownloadState.FAILED }
        else -> entries
    }
    // 分类视图：曲目是平铺；专辑/艺人按唯一键聚合成可展开的分组
    val groups = remember(filtered, groupBy) {
        when (groupBy) {
            1 -> buildDownloadGroups(filtered, byAlbum = true)
            2 -> buildDownloadGroups(filtered, byAlbum = false)
            else -> emptyList()
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            LumenTopBar(
                title = L10n.t("下载管理"),
                onBack = onBack,
                actions = {
                    if (entries.isNotEmpty()) {
                        LumenPill(
                            L10n.tf(entries.size.toString() + " 首", entries.size.toString() + " tracks"),
                        )
                    }
                },
            )
        },
    ) { inner ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(
                start = LumenSizes.screenH,
                end = LumenSizes.screenH,
                top = LumenSizes.xs,
                bottom = LumenSizes.contentBottom,
            ),
            verticalArrangement = Arrangement.spacedBy(LumenSizes.xs),
        ) {
            item { DownloadSummaryCard(active, done, failed, waiting, totalBytes) }
            item {
                Column(Modifier.padding(top = LumenSizes.xs)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = LumenSizes.xxs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            L10n.t("仅 Wi-Fi 下载"),
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = wifiOnly,
                            onCheckedChange = { enabled ->
                                haptics.tap()
                                wifiOnly = enabled
                                DownloadSettings.setWifiOnly(ctx, enabled)
                                if (!enabled) {
                                    scopeRunner.launch(Dispatchers.IO) { Downloads.resume(ctx, client) }
                                }
                            },
                        )
                    }
                    Text(
                        L10n.tf(
                            "开启后在计费网络（移动数据）上暂停，等待 Wi-Fi 自动继续",
                            "When on, downloads wait for Wi-Fi instead of using mobile data",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = LumenSizes.xxs, end = LumenSizes.xxl),
                    )
                }
            }
            item {
                Column(Modifier.padding(top = LumenSizes.xs)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = LumenSizes.xxs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            L10n.t("播放时自动缓存"),
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = autoCache,
                            onCheckedChange = { enabled ->
                                haptics.tap()
                                autoCache = enabled
                                DownloadSettings.setAutoCache(ctx, enabled)
                            },
                        )
                    }
                    Text(
                        L10n.tf(
                            "播放歌曲时自动下载音频、封面与歌词；关闭后只保留手动下载（专辑页下载按钮、曲目长按），已有下载不受影响",
                            "Automatically download audio, cover and lyrics when a track plays. " +
                                "When off, only manual downloads remain (album download button, track long-press); " +
                                "existing downloads are kept",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = LumenSizes.xxs, end = LumenSizes.xxl),
                    )
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = LumenSizes.xxs, vertical = LumenSizes.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            L10n.t("下载占用上限"),
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            if (quotaBytes <= 0L) {
                                L10n.t("不限制")
                            } else {
                                L10n.tf(
                                    "当前占用 " + formatBytes(totalBytes) + "；超出后可按「最久未听」一键清理",
                                    "Using " + formatBytes(totalBytes) + "; over the limit can be cleaned oldest-listened first",
                                )
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = {
                        haptics.tap()
                        quotaDialog = true
                    }) {
                        Text(if (quotaBytes <= 0L) L10n.t("不限制") else gbText(quotaBytes))
                    }
                }
            }
            if (quotaBytes > 0L && totalBytes > quotaBytes) {
                item {
                    Column(Modifier.fillMaxWidth().padding(top = LumenSizes.xs)) {
                        Text(
                            L10n.tf(
                                "已超出下载上限 " + formatBytes(totalBytes - quotaBytes) +
                                    "（上限 " + gbText(quotaBytes) + "）",
                                "Over the download limit by " + formatBytes(totalBytes - quotaBytes) +
                                    " (limit " + gbText(quotaBytes) + ")",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        FilledTonalButton(
                            onClick = {
                                haptics.confirm()
                                scopeRunner.launch(Dispatchers.IO) { Downloads.trimToQuota(ctx) }
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp).padding(top = LumenSizes.xs),
                        ) {
                            Text(L10n.t("按「最久未听」清理"), style = MaterialTheme.typography.labelLargeEmphasized)
                        }
                    }
                }
            }
            item {
                LumenSegmentedTabs(
                    labels = listOf(
                        L10n.t("全部"),
                        L10n.t("进行中"),
                        L10n.t("已下载"),
                        L10n.t("失败"),
                    ),
                    selected = filter,
                    onSelect = { filter = it },
                    modifier = Modifier.padding(top = LumenSizes.xs),
                )
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(top = LumenSizes.xxs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        L10n.t("分类"),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = LumenSizes.xs, end = LumenSizes.s),
                    )
                    Box(Modifier.weight(1f)) {
                        LumenSegmentedTabs(
                            labels = listOf(L10n.t("曲目"), L10n.t("专辑"), L10n.t("艺人")),
                            selected = groupBy,
                            onSelect = {
                                if (it != groupBy) haptics.segment()
                                groupBy = it
                                expandedGroupKey = null
                            },
                        )
                    }
                }
            }
            if ((failed.isNotEmpty() || waiting > 0 || incomplete > 0) && filter != 2) {
                item {
                    FilledTonalButton(
                        onClick = {
                            haptics.confirm()
                            Downloads.retryAll(ctx, client)
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Icon(YoinSymbols.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(LumenSizes.xs))
                        Text(
                            if (waiting > 0) L10n.t("全部重试 / 继续等待")
                            else L10n.t("全部重试"),
                            style = MaterialTheme.typography.labelLargeEmphasized,
                        )
                    }
                }
            }
            if (filtered.isEmpty()) {
                item {
                    LumenEmptyState(
                        title = when (filter) {
                            1 -> L10n.t("没有进行中的下载")
                            2 -> L10n.t("还没有下载完成的歌曲")
                            3 -> L10n.t("没有失败的下载")
                            else -> L10n.t("还没有下载")
                        },
                        hint = L10n.t("播放歌曲时会自动下载音频、封面与歌词"),
                        modifier = Modifier.padding(top = LumenSizes.xl),
                    )
                }
            } else if (groupBy == 0) {
                items(filtered, key = { it.key }) { entry ->
                    DownloadRow(
                        entry = entry,
                        client = client,
                        expanded = expandedKey == entry.key,
                        onToggle = {
                            haptics.tap()
                            expandedKey = if (expandedKey == entry.key) null else entry.key
                        },
                        onRetry = {
                            haptics.confirm()
                            Downloads.retry(ctx, entry, client)
                        },
                        onRemove = { pendingRemove = entry },
                        onRemoveResource = { resource ->
                            haptics.tap()
                            Downloads.removeResource(ctx, entry, resource)
                        },
                    )
                }
            } else {
                items(groups, key = { it.key }) { group ->
                    DownloadGroupCard(
                        group = group,
                        client = client,
                        expanded = expandedGroupKey == group.key,
                        onToggle = {
                            haptics.tap()
                            expandedGroupKey = if (expandedGroupKey == group.key) null else group.key
                        },
                        // 分类删除应作用于该专辑/艺人的全部下载，而不是当前状态筛选后的子集
                        onRemove = { pendingRemoveGroup = fullGroupForRemoval(group, entries) },
                        trackExpandedKey = expandedKey,
                        onToggleTrack = { entry ->
                            haptics.tap()
                            expandedKey = if (expandedKey == entry.key) null else entry.key
                        },
                        onRetryTrack = { entry ->
                            haptics.confirm()
                            Downloads.retry(ctx, entry, client)
                        },
                        onRemoveTrack = { entry -> pendingRemove = entry },
                        onRemoveResource = { entry, resource ->
                            haptics.tap()
                            Downloads.removeResource(ctx, entry, resource)
                        },
                    )
                }
            }
        }
    }

    val toRemove = pendingRemove
    if (toRemove != null) {
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text(L10n.t("移除下载？")) },
            text = {
                Text(
                    L10n.tf(
                        "将删除「" + toRemove.title + "」的音频、封面和歌词，并从下载管理中移除。",
                        "This removes the audio, cover and lyrics of \"" + toRemove.title +
                            "\" from downloads.",
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    haptics.confirm()
                    Downloads.removeEntry(ctx, toRemove)
                    pendingRemove = null
                }) {
                    Text(L10n.t("移除"), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    haptics.tap()
                    pendingRemove = null
                }) { Text(L10n.t("取消")) }
            },
        )
    }

    val groupToRemove = pendingRemoveGroup
    if (groupToRemove != null) {
        val count = groupToRemove.entries.size
        AlertDialog(
            onDismissRequest = { pendingRemoveGroup = null },
            title = {
                Text(
                    if (groupToRemove.byAlbum) L10n.t("移除专辑下载？")
                    else L10n.t("移除艺人下载？"),
                )
            },
            text = {
                Text(
                    L10n.tf(
                        "将删除「" + groupToRemove.title + "」的 " + count + " 首歌及其封面、歌词。",
                        "This removes " + count + " track(s) of \"" + groupToRemove.title +
                            "\" with their covers and lyrics.",
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    haptics.confirm()
                    Downloads.removeEntries(ctx, groupToRemove.entries)
                    if (expandedGroupKey == groupToRemove.key) expandedGroupKey = null
                    pendingRemoveGroup = null
                }) {
                    Text(L10n.t("移除"), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    haptics.tap()
                    pendingRemoveGroup = null
                }) { Text(L10n.t("取消")) }
            },
        )
    }

    if (quotaDialog) {
        AlertDialog(
            onDismissRequest = { quotaDialog = false },
            title = { Text(L10n.t("下载占用上限")) },
            text = {
                Column {
                    listOf(0L, 10L, 20L, 50L).forEach { gb ->
                        val value = gb * 1024L * 1024L * 1024L
                        TextButton(
                            onClick = {
                                haptics.tap()
                                quotaBytes = value
                                DownloadSettings.setQuotaBytes(ctx, value)
                                quotaDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (gb == 0L) L10n.t("不限制") else gbText(value))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { quotaDialog = false }) { Text(L10n.t("取消")) }
            },
        )
    }
}

@Composable
private fun DownloadSummaryCard(
    active: List<DownloadEntry>,
    done: List<DownloadEntry>,
    failed: List<DownloadEntry>,
    waiting: Int,
    totalBytes: Long,
) {
    val scheme = MaterialTheme.colorScheme
    val total = active.sumOf { if (it.bytesTotal > 0L) it.bytesTotal else 0L }
    val downloaded = active.sumOf { if (it.bytesTotal > 0L) it.bytesDownloaded.coerceAtMost(it.bytesTotal) else 0L }
    val overall = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f

    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = scheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(LumenSizes.m)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(46.dp)
                        .clip(MaterialTheme.shapes.large)
                        .background(scheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        YoinSymbols.DownloadDone,
                        contentDescription = null,
                        tint = scheme.onPrimaryContainer,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(LumenSizes.s))
                Column(Modifier.weight(1f)) {
                    Text(
                        L10n.tf("已下载 " + done.size + " 首", done.size.toString() + " downloaded"),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = scheme.onSurface,
                    )
                    Text(
                        L10n.tf("占用 " + formatBytes(totalBytes), "Using " + formatBytes(totalBytes)),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                if (active.isNotEmpty()) {
                    Text(
                        L10n.tf("下载中", "Downloading"),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.primary,
                    )
                }
            }
            if (active.isNotEmpty()) {
                Spacer(Modifier.height(LumenSizes.s))
                LinearProgressIndicator(
                    progress = { overall },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = scheme.primary,
                    trackColor = scheme.surfaceContainerHighest,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
                Spacer(Modifier.height(LumenSizes.xxs))
                Text(
                    if (total > 0L) {
                        val pct = (overall * 100).toInt()
                        L10n.tf(
                            "整体进度 " + pct + "% · " + formatBytes(downloaded) + " / " + formatBytes(total),
                            pct.toString() + "% · " + formatBytes(downloaded) + " / " + formatBytes(total),
                        )
                    } else {
                        L10n.tf("正在获取下载信息…", "Preparing download…")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(LumenSizes.m))
            Row(horizontalArrangement = Arrangement.spacedBy(LumenSizes.xs)) {
                SummaryStat(
                    L10n.t("进行中"),
                    (active.size - waiting).coerceAtLeast(0).toString(),
                    if (waiting > 0) L10n.tf(waiting.toString() + " 个等待 Wi-Fi", waiting.toString() + " waiting for Wi-Fi") else null,
                    Modifier.weight(1f),
                )
                SummaryStat(L10n.t("已下载"), done.size.toString(), null, Modifier.weight(1f))
                SummaryStat(
                    L10n.t("失败"),
                    failed.size.toString(),
                    null,
                    Modifier.weight(1f),
                    warn = failed.isNotEmpty(),
                )
            }
        }
    }
}

@Composable
private fun SummaryStat(
    label: String,
    value: String,
    hint: String?,
    modifier: Modifier = Modifier,
    warn: Boolean = false,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Column(Modifier.padding(horizontal = LumenSizes.s, vertical = LumenSizes.xs)) {
            Text(
                value,
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hint != null) {
                Text(
                    hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DownloadRow(
    entry: DownloadEntry,
    client: SubsonicClient,
    expanded: Boolean,
    onToggle: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    onRemoveResource: (DownloadResource) -> Unit,
) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberLumenHaptics()
    val coverModel: Any = Downloads.coverModel(ctx, entry)
        ?: client.coverUrl(entry.albumId.ifBlank { entry.trackId }, 300)
    val status = statusText(entry)
    val statusColor = when {
        entry.state == DownloadState.FAILED -> scheme.error
        entry.waitingForWifi -> scheme.tertiary
        entry.downloaded -> scheme.primary
        else -> scheme.onSurfaceVariant
    }
    val error = errorText(entry)

    Surface(
        onClick = onToggle,
        shape = MaterialTheme.shapes.large,
        color = if (entry.downloaded) scheme.surfaceContainerLow else scheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(LumenSizes.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(scheme.surfaceContainerHighest),
                ) {
                    AsyncImage(
                        model = coverModel,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (entry.downloaded) {
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(2.dp)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(scheme.primary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                YoinSymbols.DownloadDone,
                                contentDescription = L10n.t("已下载"),
                                tint = scheme.onPrimary,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.width(LumenSizes.s))
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.title.ifBlank { L10n.t("未知曲目") },
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOf(entry.artist, entry.album).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            status,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                        )
                        if (entry.bytesTotal > 0L && entry.state == DownloadState.DOWNLOADING) {
                            Text(
                                "  ·  " + formatBytes(entry.bytesDownloaded) + " / " + formatBytes(entry.bytesTotal),
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (error != null) {
                            Text(
                                "  ·  " + error,
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (entry.state == DownloadState.FAILED || entry.incomplete) {
                    TextButton(onClick = {
                        haptics.confirm()
                        onRetry()
                    }) {
                        Text(L10n.t("重试"), style = MaterialTheme.typography.labelMedium)
                    }
                }
                Icon(
                    if (expanded) YoinSymbols.ChevronUp else YoinSymbols.ChevronDown,
                    contentDescription = if (expanded) L10n.t("收起") else L10n.t("展开"),
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            if (entry.state == DownloadState.DOWNLOADING) {
                if (entry.bytesTotal > 0L) {
                    LinearProgressIndicator(
                        progress = { entry.progress },
                        modifier = Modifier.fillMaxWidth().height(4.dp).padding(horizontal = LumenSizes.s).clip(CircleShape),
                        color = scheme.primary,
                        trackColor = scheme.surfaceContainerHighest,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                } else {
                    // 总字节未知时用官方的 indeterminate 进度条（该重载没有 gap/stop 参数）
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(4.dp).padding(horizontal = LumenSizes.s).clip(CircleShape),
                        color = scheme.primary,
                        trackColor = scheme.surfaceContainerHighest,
                    )
                }
                Spacer(Modifier.height(LumenSizes.xs))
            }
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(Modifier.fillMaxWidth().padding(start = LumenSizes.s, end = LumenSizes.s, bottom = LumenSizes.s)) {
                    ResourceRow(
                        label = L10n.t("音频"),
                        present = entry.hasAudio,
                        bytes = entry.audioBytes,
                        onRemove = if (!entry.active && entry.hasAudio) {
                            { onRemoveResource(DownloadResource.AUDIO) }
                        } else {
                            null
                        },
                    )
                    ResourceRow(
                        label = L10n.t("封面"),
                        present = entry.hasCover,
                        bytes = entry.coverBytes,
                        onRemove = if (!entry.active && entry.hasCover) {
                            { onRemoveResource(DownloadResource.COVER) }
                        } else {
                            null
                        },
                    )
                    ResourceRow(
                        label = L10n.t("歌词"),
                        present = entry.hasLyrics,
                        bytes = entry.lyricsBytes,
                        onRemove = if (!entry.active && entry.hasLyrics) {
                            { onRemoveResource(DownloadResource.LYRICS) }
                        } else {
                            null
                        },
                        emptyLabel = if (entry.state == DownloadState.COMPLETED) L10n.t("无歌词") else L10n.t("未下载"),
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = LumenSizes.xs),
                        horizontalArrangement = Arrangement.spacedBy(LumenSizes.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (entry.state == DownloadState.FAILED || entry.incomplete) {
                            FilledTonalButton(
                                onClick = {
                                    haptics.confirm()
                                    onRetry()
                                },
                                modifier = Modifier.height(40.dp),
                            ) {
                                Icon(YoinSymbols.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(LumenSizes.xxs))
                                Text(L10n.t("重试"))
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        OutlinedButton(
                            onClick = {
                                haptics.tap()
                                onRemove()
                            },
                            modifier = Modifier.height(40.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = scheme.error,
                            ),
                        ) {
                            Icon(YoinSymbols.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(LumenSizes.xxs))
                            Text(L10n.t("移除歌曲"))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResourceRow(
    label: String,
    present: Boolean,
    bytes: Long,
    onRemove: (() -> Unit)?,
    emptyLabel: String = L10n.t("未下载"),
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(vertical = LumenSizes.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (present) YoinSymbols.Check else YoinSymbols.CloudOffline,
            contentDescription = null,
            tint = if (present) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(LumenSizes.xs))
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            if (present) formatBytes(bytes) else emptyLabel,
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
        )
        if (onRemove != null) {
            IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
                Icon(
                    YoinSymbols.Delete,
                    contentDescription = L10n.tf("移除" + label, "Remove " + label),
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        } else {
            Spacer(Modifier.width(36.dp))
        }
    }
}

private fun statusText(entry: DownloadEntry): String {
    val percent = (entry.progress * 100).toInt().coerceIn(0, 100)
    return when (DownloadLogic.statusKey(entry)) {
        "waiting_wifi" -> L10n.t("等待 Wi-Fi")
        "queued" -> L10n.t("排队中")
        "downloading" -> if (entry.bytesTotal > 0L) {
            L10n.tf("下载中 " + percent + "%", "Downloading " + percent + "%")
        } else {
            L10n.t("下载中")
        }
        "cover" -> L10n.t("正在保存封面")
        "lyrics" -> L10n.t("正在保存歌词")
        "abandoned" -> L10n.tf(
            "已放弃（连续失败 " + entry.failCount + " 次）",
            "Gave up after " + entry.failCount + " failures",
        )
        "failed" -> L10n.t("下载失败")
        "audio_removed" -> L10n.t("音频已移除")
        else -> L10n.t("已下载")
    }
}

private fun errorText(entry: DownloadEntry): String? = when (entry.errorCode) {
    "" -> null
    DownloadLogic.ERR_WAITING_WIFI -> L10n.tf("已暂停，连上 Wi-Fi 后自动继续", "Paused until Wi-Fi is available")
    DownloadLogic.ERR_NO_SPACE -> L10n.t("存储空间不足")
    DownloadLogic.ERR_NETWORK -> L10n.t("网络中断")
    DownloadLogic.ERR_HTTP -> L10n.tf(
        "服务器返回 " + entry.errorDetail,
        "Server returned " + entry.errorDetail,
    )
    DownloadLogic.ERR_SERVER -> entry.errorDetail.ifBlank { L10n.t("下载失败") }
    DownloadLogic.ERR_ABANDONED -> L10n.t("连续失败 " + entry.failCount + " 次，已不再自动重试")
    else -> entry.errorDetail.ifBlank { L10n.t("下载失败") }
}

private fun gbText(bytes: Long): String =
    String.format(java.util.Locale.ROOT, "%.1f GB", bytes / 1024.0 / 1024.0 / 1024.0)

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    if (bytes < 1024L) return bytes.toString() + " B"
    val kb = bytes / 1024.0
    return if (kb < 1024.0) {
        String.format(Locale.ROOT, "%.0f KB", kb)
    } else {
        String.format(Locale.ROOT, "%.1f MB", kb / 1024.0)
    }
}
/** 按专辑/艺人聚合后的下载分组（管理页的分类视图）。 */
private data class DownloadGroup(
    val key: String,
    val byAlbum: Boolean,
    val title: String,
    val subtitle: String,
    val entries: List<DownloadEntry>,
)

private fun buildDownloadGroups(entries: List<DownloadEntry>, byAlbum: Boolean): List<DownloadGroup> {
    if (entries.isEmpty()) return emptyList()
    val buckets = entries.groupBy { entry ->
        if (byAlbum) {
            "album:" + entry.albumId.ifBlank { entry.album }
        } else {
            "artist:" + entry.artist
        }
    }
    return buckets.map { (rawKey, list) ->
        val sorted = list.sortedByDescending { it.createdAt }
        val first = sorted.first()
        if (byAlbum) {
            val artists = sorted.map { it.artist }.filter { it.isNotBlank() }.distinct()
            DownloadGroup(
                key = "album-group:" + rawKey,
                byAlbum = true,
                title = first.album.ifBlank { L10n.t("未知专辑") },
                subtitle = if (artists.isEmpty()) L10n.t("未知艺人") else artists.joinToString(" / "),
                entries = sorted,
            )
        } else {
            val albums = sorted.map { it.album }.filter { it.isNotBlank() }.distinct()
            DownloadGroup(
                key = "artist-group:" + rawKey,
                byAlbum = false,
                title = first.artist.ifBlank { L10n.t("未知艺人") },
                subtitle = L10n.tf(albums.size.toString() + " 张专辑", albums.size.toString() + " albums"),
                entries = sorted,
            )
        }
    }.sortedByDescending { group -> group.entries.maxOfOrNull { it.updatedAt } ?: 0L }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DownloadGroupCard(
    group: DownloadGroup,
    client: SubsonicClient,
    expanded: Boolean,
    onToggle: () -> Unit,
    onRemove: () -> Unit,
    trackExpandedKey: String?,
    onToggleTrack: (DownloadEntry) -> Unit,
    onRetryTrack: (DownloadEntry) -> Unit,
    onRemoveTrack: (DownloadEntry) -> Unit,
    onRemoveResource: (DownloadEntry, DownloadResource) -> Unit,
) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val first = group.entries.firstOrNull()
    val coverModel: Any? = first?.let { Downloads.coverModel(ctx, it) }
        ?: first?.let { client.coverUrl(it.albumId.ifBlank { it.trackId }, 300) }
    val activeCount = group.entries.count { it.active }
    val failedCount = group.entries.count { it.state == DownloadState.FAILED }
    val total = group.entries.sumOf { if (it.bytesTotal > 0L) it.bytesTotal else 0L }
    val downloaded = group.entries.sumOf {
        if (it.bytesTotal > 0L) it.bytesDownloaded.coerceAtMost(it.bytesTotal) else 0L
    }
    val progress = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val allDownloaded = group.entries.isNotEmpty() && group.entries.all { it.downloaded }

    Surface(
        onClick = onToggle,
        shape = MaterialTheme.shapes.extraLarge,
        color = scheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(LumenSizes.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(scheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    if (coverModel != null) {
                        AsyncImage(
                            model = coverModel,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            if (group.byAlbum) YoinSymbols.Album else YoinSymbols.Person,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(Modifier.width(LumenSizes.s))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            group.title,
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (allDownloaded) {
                            Icon(
                                YoinSymbols.DownloadDone,
                                contentDescription = L10n.t("已下载"),
                                tint = scheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Text(
                        group.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        groupSummary(group),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (failedCount > 0) scheme.error else scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (activeCount > 0 && total > 0L) {
                        Spacer(Modifier.height(LumenSizes.xxs))
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                            color = scheme.primary,
                            trackColor = scheme.surfaceContainerHighest,
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                        )
                    }
                }
                IconButton(onClick = onRemove, modifier = Modifier.size(40.dp)) {
                    Icon(
                        YoinSymbols.Delete,
                        contentDescription = if (group.byAlbum) L10n.t("移除专辑下载") else L10n.t("移除艺人下载"),
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Icon(
                    if (expanded) YoinSymbols.ChevronUp else YoinSymbols.ChevronDown,
                    contentDescription = if (expanded) L10n.t("收起") else L10n.t("展开"),
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = LumenSizes.xs, end = LumenSizes.xs, bottom = LumenSizes.s),
                    verticalArrangement = Arrangement.spacedBy(LumenSizes.xxs),
                ) {
                    group.entries.forEach { entry ->
                        DownloadRow(
                            entry = entry,
                            client = client,
                            expanded = trackExpandedKey == entry.key,
                            onToggle = { onToggleTrack(entry) },
                            onRetry = { onRetryTrack(entry) },
                            onRemove = { onRemoveTrack(entry) },
                            onRemoveResource = { resource -> onRemoveResource(entry, resource) },
                        )
                    }
                }
            }
        }
    }
}

private fun groupSummary(group: DownloadGroup): String {
    val count = group.entries.size
    val size = formatBytes(group.entries.sumOf { it.totalResourceBytes })
    val active = group.entries.count { it.active }
    val failed = group.entries.count { it.state == DownloadState.FAILED }
    val available = group.entries.count { it.downloaded }
    val base = count.toString() + " 首 · " + size
    return when {
        active > 0 -> base + " · " + L10n.tf(
            "下载中 " + active,
            active.toString() + " downloading",
        )
        failed > 0 -> base + " · " + L10n.tf(
            failed.toString() + " 首失败",
            failed.toString() + " failed",
        )
        available == count -> base + " · " + L10n.t("已下载")
        else -> base + " · " + L10n.tf(
            available.toString() + " 首可用",
            available.toString() + " available",
        )
    }
}
/** 把分类组补全为「该专辑/艺人的全部下载」，供删除确认使用。 */
private fun fullGroupForRemoval(group: DownloadGroup, all: List<DownloadEntry>): DownloadGroup {
    val first = group.entries.firstOrNull() ?: return group
    val members = all.filter { entry ->
        if (group.byAlbum) {
            entry.albumId == first.albumId && entry.album == first.album
        } else {
            entry.artist == first.artist
        }
    }
    return group.copy(entries = members.ifEmpty { group.entries })
}
