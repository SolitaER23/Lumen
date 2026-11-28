package app.lumen.player.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumen.player.data.Account
import app.lumen.player.data.ServerConfig
import app.lumen.player.util.L10n
import com.gpo.yoin.symbols.YoinSymbols
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.alpha
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.documentfile.provider.DocumentFile

/** 设置页：账号、外观、播放、存储、语言与关于。 */
@Composable
fun SettingsScreen(
    cfg: ServerConfig,
    onBack: () -> Unit,
    onLogout: () -> Unit,
    onClearSongCache: suspend () -> Unit = {},
    onClearImageCache: suspend () -> Unit = {},
    onClearLyricsCache: suspend () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    downloadCount: Int = 0,
    downloadBytes: Long = 0L,
    contrast: Float = 0f,
    onContrast: (Float) -> Unit = {},
    themeMode: String = "system",
    onThemeMode: (String) -> Unit = {},
    paletteStyle: String = "tonal",
    onPaletteStyle: (String) -> Unit = {},
    amoled: Boolean = false,
    onAmoled: (Boolean) -> Unit = {},
    gradientTheme: Boolean = false,
    onGradientTheme: (Boolean) -> Unit = {},
    materialYou: Boolean = false,
    onMaterialYou: (Boolean) -> Unit = {},
    pinned: Boolean = false,
    paletteStatus: String = "",
    onPinColor: () -> Unit = {},
    onUnpinColor: () -> Unit = {},
    fadeMs: Long = 260L,
    onFadeMs: (Long) -> Unit = {},
    langMode: String = "system",
    onLangMode: (String) -> Unit = {},
    accounts: List<Account> = emptyList(),
    activeAccountId: String? = null,
    onSwitchAccount: (Account) -> Unit = {},
    onAddAccount: (String, String, String) -> Unit = { _, _, _ -> },
    onRemoveAccount: (Account) -> Unit = {},
    onOpenLicenses: () -> Unit = {},
    versionName: String = "",
    onClearLocalData: () -> Unit = {},
    onOpenGuide: () -> Unit = {},
    onOpenChangelog: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    onOpenTerms: () -> Unit = {},
    hapticsOn: Boolean = true,
    onHaptics: (Boolean) -> Unit = {},
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val haptics = rememberLumenHaptics()
    var freed by remember { mutableStateOf(false) }
    var downloadTreeLabel by remember { mutableStateOf(app.lumen.player.downloads.DownloadSettings.treeLabel(ctx)) }
    // SAF 目录选择：只取持久化写权限，之后下载按树 URI 写入，不申请存储权限
    val directoryPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            val saved = runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, flags)
                true
            }.getOrDefault(false)
            if (saved) {
                val label = runCatching { DocumentFile.fromTreeUri(ctx, uri)?.name }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: uri.lastPathSegment
                    ?: uri.toString()
                app.lumen.player.downloads.DownloadSettings.setTree(ctx, uri.toString(), label)
                downloadTreeLabel = label
                android.widget.Toast.makeText(
                    ctx,
                    L10n.tf("之后下载的歌曲将保存到该目录", "New downloads will be saved to this folder"),
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            } else {
                android.widget.Toast.makeText(
                    ctx,
                    L10n.tf("无法获取该目录的写入权限，请换一个目录", "Could not obtain write access to this folder"),
                    android.widget.Toast.LENGTH_LONG,
                ).show()
            }
        }
    }
    var showAccounts by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var confirmWipe by remember { mutableStateOf(false) }

    var cacheSongs by remember { mutableStateOf(0L) }
    var cacheImages by remember { mutableStateOf(0L) }
    var cacheLyrics by remember { mutableStateOf(0L) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(freed) {
        withContext(Dispatchers.IO) {
            runCatching {
                cacheSongs = app.lumen.player.playback.MediaCache.streamingBytes(ctx)
                cacheImages = app.lumen.player.playback.MediaCache.imageBytes(ctx)
                cacheLyrics = app.lumen.player.data.LyricsCache.bytes(ctx)
            }
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            LumenTopBar(
                title = L10n.t("设置"),
                onBack = onBack,
                actions = {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text(
                            "v${versionName.ifBlank { "—" }}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                },
            )
        },
    ) { inner ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 148.dp),
        ) {

            // 01 账号
            item {
                ExpressiveSection("01", L10n.t("账号")) {
                    AccountHero(cfg)
                    ExpandRow(
                        label = L10n.t("切换用户"),
                        hint = if (accounts.size > 1) L10n.tf("${accounts.size} 个账号", "${accounts.size} accounts")
                        else L10n.t("仅当前账号"),
                        expanded = showAccounts,
                        onClick = { showAccounts = !showAccounts },
                    )
                    AnimatedVisibility(
                        visible = showAccounts,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Column(Modifier.padding(top = 4.dp)) {
                            accounts.forEach { account ->
                                AccountRow(
                                    account = account,
                                    active = account.id == activeAccountId,
                                    removable = accounts.size > 1,
                                    onSwitch = {
                                        onSwitchAccount(account)
                                        showAccounts = false
                                    },
                                    onRemove = { onRemoveAccount(account) },
                                )
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                                    .clickable {
                                        haptics.tap()
                                        showAdd = true
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(L10n.t("添加账号"), color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                haptics.tap()
                                onLogout()
                            },
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(23.dp),
                        ) { Text(L10n.t("退出登录"), fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = {
                                haptics.tap()
                                confirmWipe = true
                            },
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(23.dp),
                        ) {
                            Text(L10n.t("清除本机数据"), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                        }
                    }
                }
            }

            // 02 下载：独立入口，放在账号之后、外观之前，避免被底部迷你播放条长期遮挡
            item {
                ExpressiveSection("02", L10n.t("下载")) {
                    DownloadManagerEntry(
                        count = downloadCount,
                        bytes = downloadBytes,
                        onClick = {
                            haptics.navigate()
                            onOpenDownloads()
                        },
                    )
                    DownloadLocationRow(
                        custom = app.lumen.player.downloads.DownloadSettings.treeUri(ctx) != null,
                        usable = app.lumen.player.downloads.DownloadSettings.treeUsable(ctx),
                        label = downloadTreeLabel ?: if (app.lumen.player.downloads.DownloadSettings.treeUri(ctx) != null) {
                            L10n.t("外部目录")
                        } else {
                            L10n.t("应用内部存储")
                        },
                        onPick = {
                            haptics.navigate()
                            runCatching { directoryPicker.launch(null) }
                        },
                        onReset = {
                            haptics.tap()
                            app.lumen.player.downloads.DownloadSettings.clearTree(ctx)
                            downloadTreeLabel = null
                            android.widget.Toast.makeText(
                                ctx,
                                L10n.tf("新下载已恢复保存到应用内部存储", "New downloads now use app storage again"),
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        },
                    )
                }
            }

            // 03 外观
            item {
                ExpressiveSection("03", L10n.t("外观")) {
            var showAppearance by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            // 单入口也要有"外观"的样子：左侧一块由当前配色生成的预览块，
            // 右侧标题 + 当前主题摘要，整行占满卡片宽度（旧版是"窄条浮在大卡片里"，上下留白失衡）。
            val appearanceScheme = MaterialTheme.colorScheme
            Surface(
                onClick = {
                    haptics.navigate()
                    showAppearance = true
                },
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 配色预览：直接取当前主题的 primary → tertiary，与"封面取色"的调性一致
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(
                                Brush.linearGradient(
                                    listOf(appearanceScheme.primary, appearanceScheme.tertiary),
                                ),
                            ),
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            L10n.t("外观与主题"),
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            appearanceSummary(themeMode, paletteStyle, contrast),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "\u203A",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (showAppearance) {
                androidx.compose.ui.window.Dialog(
                    onDismissRequest = { showAppearance = false },
                    properties = androidx.compose.ui.window.DialogProperties(
                        usePlatformDefaultWidth = false,
                        decorFitsSystemWindows = false,
                    ),
                ) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                        AppearanceScreen(
                            state = AppearanceUiState(
                                themeMode = themeMode,
                                paletteStyle = paletteStyle,
                                contrast = contrast,
                                gradientTheme = gradientTheme,
                                materialYou = materialYou,
                                amoled = amoled,
                                pinned = pinned,
                                youTakeover = materialYou,
                                colorLocked = pinned,
                                paletteStatus = paletteStatus,
                                darkActive = when (themeMode) {
                                    "dark" -> true
                                    "light" -> false
                                    else -> isSystemInDarkTheme()
                                },
                                hapticsOn = hapticsOn,
                            ),
                            onBack = { showAppearance = false },
                            onThemeMode = onThemeMode,
                            onPaletteStyle = onPaletteStyle,
                            onContrast = onContrast,
                            onGradientTheme = onGradientTheme,
                            onMaterialYou = onMaterialYou,
                            onAmoled = onAmoled,
                            onPinColor = onPinColor,
                            onUnpinColor = onUnpinColor,
                            onHaptics = onHaptics,
                        )
                    }
                }
            }
                }
            }

            // 04 播放（衔接相关设置从「外观」移出）
            item {
                ExpressiveSection("04", L10n.t("播放")) {
                    SettingLabel(L10n.t("切歌淡入淡出"), L10n.t("旧曲淡出，新曲淡入"))
                    SegmentedControl(
                        labels = listOf(L10n.t("关闭"), L10n.t("短"), L10n.t("标准"), L10n.t("长")),
                        selected = listOf(0L, 150L, 260L, 420L).indexOf(fadeMs).coerceAtLeast(0),
                        onSelect = { index -> onFadeMs(listOf(0L, 150L, 260L, 420L)[index]) },
                    )
                }
            }


            // 05 存储：三类缓存分开管理
            item {
                ExpressiveSection("05", L10n.t("存储")) {
                    CacheRow(
                        title = L10n.t("歌曲缓存"),
                        size = cacheSongs,
                        hint = L10n.t("在线播放的流缓存，清理后下次播放重新缓冲"),
                        onClear = { haptics.tap(); scope.launch { onClearSongCache(); freed = !freed } },
                    )
                    CacheRow(
                        title = L10n.t("封面缓存"),
                        size = cacheImages,
                        hint = L10n.t("清理后封面需重新获取"),
                        onClear = { haptics.tap(); scope.launch { onClearImageCache(); freed = !freed } },
                    )
                    CacheRow(
                        title = L10n.t("歌词缓存"),
                        size = cacheLyrics,
                        hint = L10n.t("已保存的歌词文本，清理后需重新获取"),
                        onClear = { haptics.tap(); scope.launch { onClearLyricsCache(); freed = !freed } },
                    )
                }
            }
            // 06 语言
            item {
                ExpressiveSection("06", L10n.tf("语言", "Language")) {
                    SegmentedControl(
                        labels = listOf(
                            L10n.tf("跟随系统", "System"),
                            "中文",
                            "English",
                        ),
                        selected = listOf("system", "zh", "en").indexOf(langMode).coerceAtLeast(0),
                        onSelect = { index -> onLangMode(listOf("system", "zh", "en")[index]) },
                    )
                }
            }

            // 07 关于：检查更新紧跟版本号；隐私条款并入关于；使用引导在问题反馈上方
            item {
                ExpressiveSection("07", L10n.t("关于")) {
                    AboutRow(
                        L10n.t("版本"),
                        "v${versionName.ifBlank { "—" }}",
                        onClick = null,
                        onLongClick = onOpenChangelog,
                    )
                    AboutRow(
                        L10n.tf("检查更新", "Check for updates"),
                        L10n.tf("GitHub · 最新版本", "GitHub · latest release"),
                        onClick = { ExternalLinks.open(ctx, ExternalLinks.UPDATE_URL) },
                        chevron = true,
                        onLongClick = {
                            val clipboard = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager
                            clipboard.setPrimaryClip(
                                android.content.ClipData.newPlainText("Lumen update url", ExternalLinks.UPDATE_URL),
                            )
                            android.widget.Toast.makeText(
                                ctx,
                                L10n.t("更新地址已复制"),
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        },
                    )
                    AboutRow(L10n.t("开源信息"), L10n.t("技术栈与许可"), onClick = onOpenLicenses, chevron = true)
                    AboutRow(L10n.tf("用户协议", "Terms of Service"), L10n.tf("查看", "View"), onClick = onOpenTerms, chevron = true)
                    AboutRow(L10n.tf("隐私条款", "Privacy Policy"), L10n.tf("查看", "View"), onClick = onOpenPrivacy, chevron = true)
                    AboutRow(L10n.tf("使用引导", "Walkthrough"), L10n.tf("重新查看", "View again"), onClick = onOpenGuide)
                    FeedbackBlock()
                    AiCodedBadge(Modifier.padding(top = 14.dp))
                }
            }
        }
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text(L10n.t("清除本机数据？")) },
            text = {
                Text(L10n.t("将删除本机保存的账号、播放历史、统计配置与缓存，并回到登录页。该操作不可撤销。"))
            },
            confirmButton = {
                TextButton(onClick = {
                    haptics.confirm()
                    confirmWipe = false
                    onClearLocalData()
                }) { Text(L10n.t("清除"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = {
                    haptics.tap()
                    confirmWipe = false
                }) { Text(L10n.t("取消")) }
            },
        )
    }

    if (showAdd) {
        AddAccountDialog(
            onDismiss = { showAdd = false },
            onConfirm = { base, user, pass ->
                showAdd = false
                onAddAccount(base, user, pass)
            },
        )
    }
}

@Composable
private fun ExpressiveSection(index: String, title: String, content: @Composable ColumnScope.() -> Unit) {
    var expanded by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(true) }
    // 全部绑定 M3 动效规格：箭头/展开/收起共用同一套 spring 与 effects，不再写私有 damping/stiffness
    val haptics = rememberLumenHaptics()
    val spatialFloat = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val spatialSize = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntSize>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val fastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val arrow by androidx.compose.animation.core.animateFloatAsState(
        if (expanded) 0f else -90f,
        spatialFloat,
        label = "sec-arrow",
    )
    Column(
        Modifier.fillMaxWidth().padding(top = 26.dp).animateContentSize(spatialSize),
    ) {
        Row(
            Modifier.padding(start = 4.dp, bottom = 10.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable {
                    haptics.tap()
                    expanded = !expanded
                }
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    index,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.labelSmallEmphasized,
                )
            }
            Text(
                title,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMediumEmphasized,
                modifier = Modifier.padding(start = 8.dp),
            )
            Spacer(Modifier.weight(1f))
            Icon(
                YoinSymbols.ChevronDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = arrow },
            )
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = expanded,
            enter = androidx.compose.animation.fadeIn(effects) +
                androidx.compose.animation.expandVertically(spatialSize),
            exit = androidx.compose.animation.fadeOut(fastEffects) +
                androidx.compose.animation.shrinkVertically(spatialSize),
        ) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), content = content)
            }
        }
    }
}

/** 「外观」模块的状态摘要：深浅 · 配色风格 · 对比度（全部取自已有设置状态，不新增交互）。 */
private fun appearanceSummary(themeMode: String, paletteStyle: String, contrast: Float): String {
    val mode = when (ThemeMode.of(themeMode)) {
        ThemeMode.DARK -> L10n.tf("深色", "Dark")
        ThemeMode.LIGHT -> L10n.tf("浅色", "Light")
        ThemeMode.SYSTEM -> L10n.tf("跟随系统", "System")
    }
    val style = PaletteStyle.of(paletteStyle).let { if (L10n.lang == "en") it.labelEn else it.label }
    val tone = when (ContrastLevel.nearest(contrast)) {
        ContrastLevel.STANDARD -> L10n.tf("标准对比", "Standard contrast")
        ContrastLevel.MEDIUM -> L10n.tf("中等对比", "Medium contrast")
        ContrastLevel.HIGH -> L10n.tf("最高对比", "Max contrast")
    }
    return "$mode · $style · $tone"
}

@Composable
private fun SettingLabel(title: String, hint: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
    }
}

@Composable
private fun SegmentedControl(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    // 统一走 LumenUi 的 M3 Expressive 分段按钮（与首页「专辑 / 艺人」同一套组件与动效）
    LumenSegmentedTabs(
        labels = labels,
        selected = selected,
        onSelect = onSelect,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun AccountHero(cfg: ServerConfig) {
    val initial = cfg.user.firstOrNull()?.uppercase() ?: "?"
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.26f),
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f),
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                ),
            )
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Text(initial, color = MaterialTheme.colorScheme.onPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                Text(cfg.user, color = MaterialTheme.colorScheme.onSurface, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    cfg.base.removePrefix("https://").removePrefix("http://"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)) {
                Text(
                    L10n.t("当前"),
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }
}

@Composable
private fun ExpandRow(label: String, hint: String, expanded: Boolean, onClick: () -> Unit) {
    val haptics = rememberLumenHaptics()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f))
            .clickable {
                haptics.tap()
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
        Spacer(Modifier.weight(1f))
        Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
        Text(
            if (expanded) "  ▾" else "  ▸",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun AccountRow(
    account: Account,
    active: Boolean,
    removable: Boolean,
    onSwitch: () -> Unit,
    onRemove: () -> Unit,
) {
    val haptics = rememberLumenHaptics()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable {
                haptics.navigate()
                onSwitch()
            }
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        )
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Text(
                account.label.ifBlank { account.user },
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                account.host,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (removable && !active) {
            IconButton(
                onClick = {
                    haptics.tap()
                    onRemove()
                },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    YoinSymbols.Delete,
                    contentDescription = L10n.t("移除账号"),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (active) {
            Text(L10n.t("当前"), color = MaterialTheme.colorScheme.primary, fontSize = 10.sp)
        }
    }
}


@Composable
private fun CacheRow(title: String, size: Long, hint: String, onClear: () -> Unit) {
    StorageRow(
        title = title,
        value = "%.1f".format(size / 1048576.0) + " MB",
        hint = hint,
        action = {
            IconButton(onClick = onClear) {
                Icon(
                    YoinSymbols.Delete,
                    contentDescription = L10n.t("清理"),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

@Composable
private fun StorageRow(
    title: String,
    value: String,
    hint: String,
    action: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            Text(
                value,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 2.dp),
            )
            Text(
                hint,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        action()
    }
}

@Composable
private fun AboutRow(
    title: String,
    value: String,
    onClick: (() -> Unit)? = null,
    chevron: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val haptics = rememberLumenHaptics()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .then(
                when {
                    onClick != null && onLongClick != null -> Modifier.combinedClickable(
                        onClick = {
                            haptics.tap()
                            onClick()
                        },
                        onLongClick = {
                            haptics.longPress()
                            onLongClick()
                        },
                    )
                    onClick != null -> Modifier.clickable {
                        haptics.tap()
                        onClick()
                    }
                    onLongClick != null -> Modifier.pointerInput(onLongClick) {
                        detectTapGestures(
                            onLongPress = {
                                haptics.longPress()
                                onLongClick()
                            },
                        )
                    }
                    else -> Modifier
                },
            )
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
        Spacer(Modifier.weight(1f))
        Text(
            value,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (chevron) Text("  ›", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
    }
}

@Composable
private fun FeedbackBlock() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val haptics = rememberLumenHaptics()
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f))
            .padding(14.dp),
    ) {
        Text(
            L10n.t("问题反馈"),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            ExternalLinks.FEEDBACK_NAME,
            color = MaterialTheme.colorScheme.primary,
            fontSize = 13.sp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .clickable {
                    haptics.navigate()
                    ExternalLinks.open(ctx, ExternalLinks.BILIBILI_URL)
                }
                .padding(vertical = 4.dp),
        )
        Text(
            L10n.tf("点击前往 B 站主页", "Tap to open the Bilibili profile"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp,
        )
        TextButton(
            onClick = {
                haptics.tap()
                val clipboard = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(
                    android.content.ClipData.newPlainText(
                        "Lumen diagnostics",
                        app.lumen.player.data.Diagnostics.summary(ctx),
                    ),
                )
                android.widget.Toast.makeText(ctx, L10n.t("诊断信息已复制"), android.widget.Toast.LENGTH_SHORT).show()
            },
            contentPadding = PaddingValues(0.dp),
        ) {
            Text(L10n.tf("复制诊断信息", "Copy diagnostics"), fontSize = 11.sp)
        }
    }
}

@Composable
private fun AiCodedBadge(modifier: Modifier = Modifier) {
    val outline = MaterialTheme.colorScheme.onSurface
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.5.dp, outline.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                L10n.t("AI 编码"),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp,
            )
            Text(
                L10n.t("非真人生成"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun AddAccountDialog(onDismiss: () -> Unit, onConfirm: (String, String, String) -> Unit) {
    val haptics = rememberLumenHaptics()
    var base by remember { mutableStateOf("http://") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L10n.t("添加账号")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = base,
                    onValueChange = { base = it },
                    label = { Text(L10n.t("服务器地址"), fontSize = 12.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text(L10n.t("用户名"), fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text(L10n.t("密码"), fontSize = 12.sp) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = base.startsWith("http") && user.isNotBlank() && pass.isNotBlank(),
                onClick = {
                    haptics.confirm()
                    onConfirm(base, user, pass)
                },
            ) { Text(L10n.t("添加并切换")) }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    haptics.tap()
                    onDismiss()
                },
            ) { Text(L10n.t("取消")) }
        },
    )
}
/**
 * 设置页的「下载管理」入口：图标 + 标题 + 当前账号的下载数量/占用 + 箭头。
 * 数据由 MainActivity 从 Downloads.entries 计算，下载完成/删除后会实时刷新。
 */
@Composable
private fun DownloadManagerEntry(count: Int, bytes: Long, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = scheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(scheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    YoinSymbols.DownloadDone,
                    contentDescription = null,
                    tint = scheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    L10n.t("下载管理"),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = scheme.onSurface,
                )
                Text(
                    if (count <= 0) {
                        L10n.t("播放歌曲时自动下载音频、封面与歌词")
                    } else {
                        L10n.tf(
                            count.toString() + " 首 · " + formatDownloadSize(bytes),
                            count.toString() + " tracks · " + formatDownloadSize(bytes),
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Text(
                "\u203A",
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatDownloadSize(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    if (bytes < 1024L) return bytes.toString() + " B"
    val kb = bytes / 1024.0
    return if (kb < 1024.0) {
        String.format(java.util.Locale.ROOT, "%.0f KB", kb)
    } else {
        String.format(java.util.Locale.ROOT, "%.1f MB", kb / 1024.0)
    }
}
/**
 * 下载目录入口：默认应用内部目录；点击用 SAF 选择任意可写目录。
 * 只影响**新下载**——已有记录保存了各自的存储根，换目录后仍可继续管理/播放/删除。
 */
@Composable
private fun DownloadLocationRow(
    custom: Boolean,
    usable: Boolean,
    label: String,
    onPick: () -> Unit,
    onReset: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onPick,
        shape = MaterialTheme.shapes.large,
        color = scheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(scheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    YoinSymbols.Folder,
                    contentDescription = null,
                    tint = scheme.onSecondaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    L10n.t("下载目录"),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = scheme.onSurface,
                )
                Text(
                    if (custom && !usable) {
                        label + L10n.tf("（权限已失效）", " (permission lost)")
                    } else {
                        label
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (custom && !usable) scheme.error else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Text(
                L10n.t("更改"),
                style = MaterialTheme.typography.labelLarge,
                color = scheme.primary,
            )
            Icon(
                YoinSymbols.ChevronRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
    Text(
        when {
            custom && !usable -> L10n.tf(
                "该目录的访问权限已失效，请重新选择；新下载暂存到应用内部存储。",
                "This folder's permission was lost. Pick it again; new downloads use app storage meanwhile.",
            )
            custom -> L10n.tf(
                "新下载保存在此目录的 Lumen 文件夹；已有下载仍保留在原位置。",
                "New downloads go to a Lumen folder here; existing downloads stay where they were.",
            )
            else -> L10n.tf(
                "默认保存在应用私有目录，卸载应用时随之删除；可改为任意可写目录。",
                "Saved in app-private storage by default and removed on uninstall; you can pick any writable folder.",
            )
        },
        style = MaterialTheme.typography.bodySmall,
        color = if (custom && !usable) scheme.error else scheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 2.dp),
    )
    if (custom) {
        TextButton(
            onClick = onReset,
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
        ) {
            Text(L10n.t("恢复默认目录"), style = MaterialTheme.typography.labelMedium)
        }
    }
}
