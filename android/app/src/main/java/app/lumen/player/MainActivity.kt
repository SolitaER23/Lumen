package app.lumen.player

import app.lumen.player.util.L10n
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.pager.HorizontalPager
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.firstOrNull
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumen.player.data.Album
import app.lumen.player.data.AlbumCache
import app.lumen.player.data.HomeSort
import app.lumen.player.data.HomeSortStore
import app.lumen.player.data.LyricLine
import app.lumen.player.data.Artist
import app.lumen.player.data.ServerConfig
import app.lumen.player.data.SettingsStore
import app.lumen.player.data.SubsonicClient
import app.lumen.player.data.Track
import app.lumen.player.downloads.Downloads
import app.lumen.player.playback.Playback
import app.lumen.player.playback.MediaCache
import app.lumen.player.playback.PlaybackEngine
import app.lumen.player.playback.PlaybackService
import app.lumen.player.ui.AlbumScreen
import app.lumen.player.ui.ArtistScreen
import app.lumen.player.ui.DownloadsScreen
import app.lumen.player.ui.SearchScreen
import androidx.compose.ui.graphics.toArgb
import app.lumen.player.ui.FallbackScheme
import app.lumen.player.ui.LicensesScreen
import app.lumen.player.ui.YoinBar
import app.lumen.player.ui.HomeScreen
import app.lumen.player.ui.albumSharedElement
import app.lumen.player.ui.coverSharedElement
import app.lumen.player.ui.HomeCache
import app.lumen.player.ui.LoginScreen
import app.lumen.player.ui.lumenTypography
import app.lumen.player.ui.PlayingScreen
import app.lumen.player.ui.QueueScreen
import app.lumen.player.ui.SettingsScreen
import app.lumen.player.ui.schemeFromCover
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.rememberPlayPauseSymbolPainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val LumenColors = darkColorScheme(
    primary = Color(0xFFE04A5F),
    onPrimary = Color(0xFF1C0A0D),
    primaryContainer = Color(0xFF5A1E27),
    onPrimaryContainer = Color(0xFFFFD9DD),
    surface = Color(0xFF0E0F12),
    surfaceContainer = Color(0xFF1A1B1F),
    surfaceContainerHigh = Color(0xFF222327),
    onSurface = Color(0xFFE8E9ED),
    onSurfaceVariant = Color(0xFFA9ABB3),
    outlineVariant = Color(0xFF3A3B40),
)

private fun loginErrorMessage(e: Exception): String {
    if (e is app.lumen.player.data.InsecureBaseException) {
        return if (e.verdict == app.lumen.player.data.CleartextVerdict.PUBLIC_CLEARTEXT) {
            L10n.tf(
                "该地址在公网使用明文 HTTP，已被拒绝。请改用 HTTPS，或在下方勾选风险开关后重试。",
                "Plain HTTP to a public host is blocked. Use HTTPS, or tick the risk switch below and retry.",
            )
        } else {
            L10n.tf("服务器地址格式不正确，请包含 http:// 或 https://", "Invalid server address. Include http:// or https://")
        }
    }
    val message = e.message.orEmpty()
    val lower = message.lowercase()
    return when {
        // 0) 本地网络权限（Android 17）：被拒时表现为"无法连接"，必须优先判定
        lower.contains("access_local_network") || lower.contains("permission denial") ->
            L10n.tf(
                "系统拦截了本地网络访问。请在弹窗中允许「本地网络」权限后重试。",
                "Local network access was blocked. Allow the Local Network permission and retry.",
            )
        lower.contains("invalid url port") || lower.contains("invalid url") ->
            L10n.tf(
                "服务器地址格式不正确。请包含 http:// 或 https://，端口示例：http://192.168.1.2:4533",
                "Invalid server address. Include http:// or https:// and the port, e.g. http://192.168.1.2:4533",
            )
        e is java.net.UnknownHostException ->
            L10n.tf("找不到服务器，请检查地址拼写或网络连接", "Server not found. Check the address and network.")
        e is java.net.ConnectException || lower.contains("failed to connect") ->
            L10n.tf("无法连接服务器，请确认服务已启动且端口正确", "Cannot connect. Check that the server is running and the port is correct.")
        e is java.net.SocketTimeoutException || lower.contains("timeout") ->
            L10n.tf("连接超时，请检查服务器地址与网络后重试", "Connection timed out. Check the server address and network, then retry.")
        e is javax.net.ssl.SSLHandshakeException ->
            L10n.tf("HTTPS 证书校验失败，请检查服务器证书或改用受信任的 HTTPS", "HTTPS certificate check failed. Verify the server certificate.")
        lower.contains("subsonic error 40") || lower.contains("wrong username") || lower.contains("wrong password") ->
            L10n.tf("用户名或密码错误，请修改后重新连接", "Wrong username or password. Edit and retry.")
        lower.contains("subsonic error 41") ->
            L10n.tf("该账号没有访问权限，请检查服务器权限配置", "This account cannot access the library. Check server permissions.")
        // HTTP 层：给出可区分的状态提示
        lower.contains("403") || lower.contains("forbidden") ->
            L10n.tf("服务器拒绝访问（403）。请检查账号权限，或反向代理是否限制了访问来源。", "Forbidden (403). Check account permissions or reverse-proxy rules.")
        lower.contains("401") || lower.contains("unauthorized") ->
            L10n.tf("认证失败（401）。请确认用户名与密码，或服务器是否要求 token 认证。", "Unauthorized (401). Check the credentials or token auth.")
        lower.contains("404") || lower.contains("not found") ->
            L10n.tf("接口不存在（404）。请确认地址指向 Navidrome 的 Subsonic 接口根路径。", "Not found (404). Verify the Subsonic base path.")
        lower.contains("500") || lower.contains("502") || lower.contains("503") ->
            L10n.tf("服务器内部错误（5xx）。请查看 Navidrome 日志，可能正在扫描曲库。", "Server error (5xx). Check the Navidrome logs.")
        else -> message.ifBlank { L10n.tf("连接失败，请检查地址、用户名和密码", "Connection failed. Check the address, username and password.") }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app.lumen.player.util.L10n.init(this)
        // Pixel 10a 是 120Hz 面板：把窗口的帧率投票设为 120，动画/滚动才有 120fps。
        // 不能只写 preferredRefreshRate —— Android 15+ 不认这个旧字段，应用会被默认压到 60Hz。
        app.lumen.player.ui.HighRefreshRate.request(this)

        app.lumen.player.ui.AmbientFx.init(this)

    setContent {
            App()
        }
        // setContent 之后 DecorView 才挂到 WindowManager；post 保证投票落在已 attach 的窗口上。
        window.decorView.post { app.lumen.player.ui.HighRefreshRate.request(this) }
    }

    override fun onResume() {
        super.onResume()
        // 从后台 / 对话框 / 分屏回来时重新投票（窗口重建或系统回收后偏好会丢）。
        app.lumen.player.ui.HighRefreshRate.request(this)
    }

    override fun onPause() {
        super.onPause()
        // 不可见时撤掉 120 投票，避免后台窗口继续把面板顶在高刷。
        app.lumen.player.ui.HighRefreshRate.release(this)
    }
}

/** 页面栈的动画键：屏幕 + 当前专辑，用来判断方向与触发转场 */
private data class NavKey(val screen: Int, val album: Album?, val artistId: String? = null)

/** m4a（ALAC）在 Pixel 上能L10n.t("播")但无声，统一走 320k MP3 转码 */
private fun streamUrl(client: SubsonicClient, t: Track): String =
    if (t.suffix.equals("m4a", ignoreCase = true)) {
        client.streamUrl(t.id) + "&format=mp3&maxBitRate=320"
    } else {
        client.streamUrl(t.id)
    }


@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
@Composable
private fun App() {
    val ctx = LocalContext.current
    var cfg by remember { mutableStateOf(SettingsStore.load(ctx)) }
    var allowPublicCleartext by remember {
        mutableStateOf(app.lumen.player.data.NetworkSettings.allowPublicCleartext(ctx))
    }
    var accounts by remember { mutableStateOf<List<app.lumen.player.data.Account>>(emptyList()) }
    var activeAccountId by remember { mutableStateOf<String?>(null) }
    var albums by remember { mutableStateOf<List<Album>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var loggedIn by remember { mutableStateOf(false) }
    var offline by remember { mutableStateOf(false) }
    var loginNonce by remember { mutableStateOf(0) }
    var openAlbum by remember { mutableStateOf<Album?>(null) }
    // 0 = 首页, 1 = 专辑页, 2 = 播放页
    var screen by remember { mutableStateOf(0) }
    var scheme by remember { mutableStateOf(FallbackScheme) }
    val animatedScheme = app.lumen.player.ui.rememberAnimatedColorScheme(scheme)
    var contrast by remember { mutableFloatStateOf(app.lumen.player.data.Appearance.contrast(ctx)) }
    var themeMode by remember { mutableStateOf(app.lumen.player.data.Appearance.themeMode(ctx)) }
    var paletteStyle by remember { mutableStateOf(app.lumen.player.data.Appearance.paletteStyle(ctx)) }
    var amoledOn by remember { mutableStateOf(app.lumen.player.data.Appearance.amoled(ctx)) }
    var gradientOn by remember { mutableStateOf(app.lumen.player.data.Appearance.gradientTheme(ctx)) }
    var materialYouOn by remember { mutableStateOf(app.lumen.player.data.Appearance.materialYou(ctx)) }
    var pinnedAlbumId by remember { mutableStateOf(app.lumen.player.data.Appearance.pinnedAlbum(ctx)) }
    // 触感反馈总开关：默认开；关掉后所有调用点立刻静音（不需要重启）
    var hapticsOn by remember { mutableStateOf(app.lumen.player.data.Appearance.haptics(ctx)) }
    var paletteStatus by remember { mutableStateOf("") }
    // 省电模式：用系统广播取代「每 5 秒轮询」。轮询会永久占一个协程，且在系统最省电的时候
    // 仍然定时唤醒主线程；广播只在真的切换时回调。
    val powerSave = remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        val pm = ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
        powerSave.value = pm.isPowerSaveMode
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context?, intent: android.content.Intent?) {
                val p = (c ?: ctx).getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
                powerSave.value = p?.isPowerSaveMode ?: false
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(
            ctx,
            receiver,
            android.content.IntentFilter(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { runCatching { ctx.unregisterReceiver(receiver) } }
    }
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val isDarkTheme = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }
    // 浅色模式下把状态栏/导航栏图标切成深色
    val rootView = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.LaunchedEffect(isDarkTheme) {
        val act = rootView.context as? android.app.Activity
        if (act != null) {
            androidx.core.view.WindowCompat.getInsetsController(act.window, rootView).apply {
                isAppearanceLightStatusBars = !isDarkTheme
                isAppearanceLightNavigationBars = !isDarkTheme
            }
        }
    }
    // Android 14 及更早：系统栏是实色，颜色必须跟着应用自己的主题走，
    // 否则「系统浅色 + 应用强制深色」时顶部/底部会留一条白边。
    // Android 15+ 强制 edge-to-edge，这两个属性被系统忽略，无需分支。
    @Suppress("DEPRECATION")
    androidx.compose.runtime.LaunchedEffect(animatedScheme.surface) {
        val act = generateSequence(rootView.context) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<android.app.Activity>()
            .firstOrNull()
        if (act != null && Build.VERSION.SDK_INT < 35) {
            val barColor = animatedScheme.surface.toArgb()
            act.window.statusBarColor = barColor
            act.window.navigationBarColor = barColor
            if (Build.VERSION.SDK_INT >= 29) act.window.isNavigationBarContrastEnforced = false
        }
    }
    val themeOpts = app.lumen.player.ui.ThemeOptions(
        contrast = contrast,
        isDark = isDarkTheme,
        style = app.lumen.player.ui.PaletteStyle.of(paletteStyle),
        amoled = amoledOn,
        gradient = gradientOn,
    )
    var fadeMs by remember { mutableLongStateOf(app.lumen.player.data.Appearance.fadeMs(ctx)) }
    var langMode by remember { mutableStateOf(app.lumen.player.util.L10n.mode(ctx)) }
    var showOnboarding by remember { mutableStateOf(!app.lumen.player.data.Onboarding.completed(ctx)) }
    var legalAccepted by remember { mutableStateOf(app.lumen.player.data.Legal.accepted(ctx)) }
    var legalDoc by remember { mutableStateOf<String?>(null) }
    var termsRead by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var privacyRead by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var selectedArtist by remember { mutableStateOf<Artist?>(null) }
    // 每次从艺人列表/搜索前向进入艺人页时 +1：入场动画按"这一次进入"重放，
    // 但从专辑页/播放页返回时序号不变，因而不会重播（T-017）。
    val artistEntryNonce = rememberSaveable { mutableIntStateOf(0) }
    var homeTab by remember { mutableIntStateOf(0) }
    // 首页排序：状态放在这里（而不是 HomeScreen 内部），页面切换时组件被移出组合也不会丢；
    // 初值从磁盘读回，冷启动 / 进程被杀后仍是上次的选择。真正的写入在 onSortChange。
    var albumSort by remember { mutableIntStateOf(HomeSortStore.album(ctx)) }
    var artistSort by remember { mutableIntStateOf(HomeSortStore.artist(ctx)) }
    // 方向（true = 倒序）与排序方式分开存：方向是用户显式切换的，重复进入页面不能丢
    var albumSortDesc by remember { mutableStateOf(HomeSortStore.albumDescending(ctx)) }
    var artistSortDesc by remember { mutableStateOf(HomeSortStore.artistDescending(ctx)) }
    val homeCache = remember { HomeCache() }
    val albumTracksCache = remember { mutableStateMapOf<String, List<Track>>() }
    val saveableStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()

    fun stateKeyOf(k: NavKey): String = when (k.screen) {
        0 -> "home"
        1 -> "album:${k.album?.id ?: ""}"
        2 -> "player"
        3 -> "settings"
        5 -> "artist:${selectedArtist?.id ?: ""}"
        6 -> "search"
        7 -> "stats"
        11 -> "changelog"
        15 -> "downloads"
        12 -> "privacy"
        13 -> "terms"
        14 -> "lyrics"
        else -> "s${k.screen}"
    }
    var lyrics by remember { mutableStateOf<List<LyricLine>?>(null) }
    var lyricsTrackId by remember { mutableStateOf<String?>(null) }
    var lyricsLoading by remember { mutableStateOf(false) }
    // 歌词 LRU：最多缓存 40 首，避免来回切歌重复请求
    val lyricsCache = remember { LinkedHashMap<String, List<LyricLine>?>() }
    var scrobbledId by remember { mutableStateOf<String?>(null) }
    var nowPlayingId by remember { mutableStateOf<String?>(null) }
    val navStack = remember { androidx.compose.runtime.mutableStateListOf<NavKey>() }
    // 转场方向：true = 返回（performBack）。页面转场用它区分"从入口展开"与"收缩回入口"
    var navBack by remember { mutableStateOf(false) }
    // 播放页封面的共享元素 key：从专辑页进入时用专辑 hero 的 key，页面之间是同一个封面在飞；
    // 从迷你条进入时用迷你条 key。null = 没有可配对元素，播放页只做淡入。
    var playerCoverKey by remember { mutableStateOf<String?>(null) }

    /** 原路返回：回到压栈时的位置（页面 + 专辑上下文），转场按"返回"方向播放 */
    fun performBack() {
        val prev = navStack.removeLastOrNull() ?: return
        navBack = true
        screen = prev.screen
        openAlbum = prev.album
        prev.artistId?.let { id -> selectedArtist = selectedArtist?.takeIf { it.id == id } }
    }


    suspend fun loadAlbums(c: ServerConfig, useCache: Boolean = true) {
        if (useCache && albums.isEmpty()) {
            val cached = withContext(Dispatchers.IO) { AlbumCache.load(ctx) }
            if (cached.isNotEmpty()) albums = cached
        }
        loading = albums.isEmpty()
        error = null
        var attempt = 0
        while (attempt < 3) {
            try {
                albums = withContext(Dispatchers.IO) { SubsonicClient(c).albums() }
                error = null
                withContext(Dispatchers.IO) { AlbumCache.save(ctx, albums) }
                break
            } catch (e: Exception) {
                error = e.message ?: L10n.t("加载失败")
                attempt++
                if (attempt < 3) delay(800L * attempt) // 退避后重试
            }
        }
        loading = false
    }

    // 登录尝试与表单状态解耦：每次提交（loginNonce）都重新认证；
    // 失败后保持登录页并恢复按钮，成功后才进入主界面。
    LaunchedEffect(loginNonce, cfg) {
        if (!loggedIn && cfg.complete) {
            loading = true
            error = null
            try {
                val list = kotlinx.coroutines.withTimeoutOrNull(20_000) {
                    withContext(Dispatchers.IO) { SubsonicClient(cfg).albums() }
                }
                if (list == null) {
                    // 服务器不可达：保留会话，用本地缓存进入离线模式，而不是退回登录页
                    val cached = withContext(Dispatchers.IO) { AlbumCache.load(ctx) }
                    if (cached.isNotEmpty()) {
                        albums = cached
                        offline = true
                        error = null
                        loggedIn = true
                    } else {
                        error = L10n.tf(
                            "连接超时，且本机还没有曲库缓存。请检查网络后重试",
                            "Connection timed out and no local library cache exists. Check your network and retry.",
                        )
                        loggedIn = false
                    }
                } else {
                    albums = list
                    withContext(Dispatchers.IO) { AlbumCache.save(ctx, list) }
                    // 认证已成功，此时才把凭据写盘；写不进去要明确告知（否则下次启动会「丢密码」）
                    if (!SettingsStore.save(ctx, cfg)) {
                        android.widget.Toast.makeText(
                            ctx,
                            L10n.tf(
                                "无法安全保存密码（系统密钥库不可用），下次启动需要重新输入。",
                                "Could not securely store the password (keystore unavailable); you will need to re-enter it next launch.",
                            ),
                            android.widget.Toast.LENGTH_LONG,
                        ).show()
                    }
                    app.lumen.player.data.Accounts.ensure(ctx, cfg)
                    accounts = app.lumen.player.data.Accounts.list(ctx)
                    activeAccountId = app.lumen.player.data.Accounts.activeId(ctx)
                    error = null
                    offline = false
                    loggedIn = true
                    // 仅刷新曲库；端侧分析功能已在 0.90.0 移除
                }
            } catch (e: Exception) {
                val cached = withContext(Dispatchers.IO) { AlbumCache.load(ctx) }
                if (cached.isNotEmpty()) {
                    albums = cached
                    offline = true
                    error = null
                    loggedIn = true
                } else {
                    error = loginErrorMessage(e)
                    loggedIn = false
                }
            } finally {
                loading = false
            }
        }
    }


    // 离线提示：进入离线态时提示一次（本地缓存仍可用）
    val offlineToastCtx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(offline) {
        if (offline) {
            android.widget.Toast.makeText(
                offlineToastCtx,
                L10n.tf("离线模式：使用本地缓存，恢复网络后会自动刷新", "Offline: using local cache; will refresh when reconnected"),
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    // 离线自动重试：网络或服务器恢复后自动刷新曲库并退出离线态
    LaunchedEffect(offline, cfg) {
        if (!offline || !cfg.complete) return@LaunchedEffect
        while (offline && cfg.complete) {
            kotlinx.coroutines.delay(20_000)
            val ok = kotlinx.coroutines.withTimeoutOrNull(8_000) {
                withContext(Dispatchers.IO) { runCatching { SubsonicClient(cfg).albums() }.getOrNull() }
            }
            if (ok != null) {
                albums = ok
                offline = false
                withContext(Dispatchers.IO) { AlbumCache.save(ctx, ok) }
                // 恢复联网只刷新曲库（分析功能已移除）
                break
            }
        }
    }

    if (!legalAccepted) {
        app.lumen.player.ui.LumenTheme(colorScheme = FallbackScheme, hapticsEnabled = hapticsOn) {
            when (legalDoc) {
                "terms" -> app.lumen.player.ui.TermsScreen(
                    onBack = { legalDoc = null },
                    onReachedBottom = { termsRead = true },
                )
                "privacy" -> app.lumen.player.ui.PrivacyScreen(
                    onBack = { legalDoc = null },
                    onReachedBottom = { privacyRead = true },
                )
                else -> app.lumen.player.ui.ConsentScreen(
                    termsRead = termsRead,
                    privacyRead = privacyRead,
                    onOpenTerms = { legalDoc = "terms" },
                    onOpenPrivacy = { legalDoc = "privacy" },
                    onAccept = {
                        if (termsRead && privacyRead) {
                            app.lumen.player.data.Legal.accept(ctx)
                            legalAccepted = true
                        }
                    },
                    onDecline = { (ctx as? android.app.Activity)?.finish() },
                )
            }
        }
        return
    }

    if (showOnboarding) {
        app.lumen.player.ui.LumenTheme(colorScheme = FallbackScheme, hapticsEnabled = hapticsOn) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                app.lumen.player.ui.OnboardingScreen(
                    onDone = {
                        app.lumen.player.data.Onboarding.complete(ctx)
                        showOnboarding = false
                    },
                )
            }
        }
        return
    }

    // 本地网络权限（Android 17）：点「连接并同步」时若未授权，先弹系统授权框，授权后自动重试
    var pendingConfig by remember { mutableStateOf<ServerConfig?>(null) }
    val localNetworkPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val pending = pendingConfig
        pendingConfig = null
        if (granted && pending != null) {
            // 同样先验证后落盘（成功后由下面的认证流程写盘）
            cfg = pending
            error = null
            loginNonce += 1
        } else if (!granted) {
            error = L10n.tf(
                "未授予「本地网络」权限，无法连接局域网服务器。请在设置中允许后重试。",
                "Local Network permission denied; LAN servers are unreachable.",
            )
        }
    }

    // 登录页含密码输入框：禁止截屏与最近任务缩略图，避免锁屏通知/分享截图泄露。
    // Context 可能是 ContextThemeWrapper 链，必须往上解包才能拿到 Activity 的 window。
    // 纯同步、无清理动作 → 用带 key 的 SideEffect（Compose 1.12+ 支持 key），
    // 不要用「空 onDispose 的 DisposableEffect」来当带 key 的同步副作用：
    // DisposableEffect 每次 key 变化都要注册/注销一个 effect 节点，开销比 SideEffect 高一个量级。
    androidx.compose.runtime.SideEffect(loggedIn) {
        // LocalView.current 只能在组合中读取，这里用外层已取好的 rootView
        val window = generateSequence(rootView.context) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<android.app.Activity>()
            .firstOrNull()
            ?.window
        if (window != null) {
            if (!loggedIn) {
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            }
        } else {
            app.lumen.player.util.Logx.w("LumenUi", "未找到 Activity window，无法设置 FLAG_SECURE")
        }
    }

    if (!loggedIn) {
        // 登录页也要套主题，否则用的是 M3 默认浅色 → 深色字压在黑底上看不清
        app.lumen.player.ui.LumenTheme(colorScheme = FallbackScheme, hapticsEnabled = hapticsOn) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                LoginScreen(
                    initial = cfg,
                    loading = loading,
                    error = error,
                    allowPublicCleartext = allowPublicCleartext,
                    onAllowPublicCleartextChange = { enabled ->
                        allowPublicCleartext = enabled
                        // 同时更新数据层闸门，保证开关与拦截逻辑永远一致
                        app.lumen.player.data.NetworkGate.setAllowPublicCleartext(ctx, enabled)
                    },
                    onRequestLocalNetwork = {
                        val target = cfg
                        if (target != null) {
                            pendingConfig = target
                            runCatching {
                                localNetworkPermission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                            }
                        }
                    },
                ) { c ->
                    error = null
                    // Android 17：先确保本地网络权限，再发起连接；授权成功后自动重试
                    val needsLocalNetwork = Build.VERSION.SDK_INT >= 37 &&
                        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_LOCAL_NETWORK) !=
                        PackageManager.PERMISSION_GRANTED
                    if (needsLocalNetwork) {
                        pendingConfig = c
                        SettingsStore.save(ctx, c)
                        runCatching {
                            localNetworkPermission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                        }
                    } else {
                        // 先验证再落盘：连接成功后才写凭据，避免打错的地址/密码被持久化
                        loading = true
                        cfg = c
                        loginNonce += 1
                    }
                }
            }
        }
        return
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {}
    LaunchedEffect(loggedIn) {
        if (loggedIn && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val client = remember(cfg) { SubsonicClient(cfg) }
    val coverOf = remember(client) { { id: String -> client.coverUrl(id) } }
    val scope = rememberCoroutineScope()

    // 下载快照：全应用同一份 StateFlow。这里按当前账号作用域派生三个"结果型"状态，
    // 只有真正影响界面的值变化（某首下载完成/被删除）才让首页与设置页重组；
    // 字节级进度每 250ms 变化，但不会把 HashSet/计数重新发一遍。
    val downloadEntries by Downloads.entries.collectAsState()
    val downloadScope = remember(cfg, activeAccountId) { Downloads.scopeOf(SettingsStore.identity(ctx)) }
    val downloadedTrackIds by remember(downloadScope) {
        androidx.compose.runtime.derivedStateOf {
            downloadEntries.filter { it.scope == downloadScope && it.downloaded }
                .mapTo(HashSet()) { it.trackId }
        }
    }
    val downloadingTrackIds by remember(downloadScope) {
        androidx.compose.runtime.derivedStateOf {
            downloadEntries.filter { it.scope == downloadScope && it.active && !it.waitingForWifi }
                .mapTo(HashSet()) { it.trackId }
        }
    }
    val downloadCount by remember(downloadScope) {
        androidx.compose.runtime.derivedStateOf {
            downloadEntries.count { it.scope == downloadScope && it.downloaded }
        }
    }
    val downloadBytes by remember(downloadScope) {
        androidx.compose.runtime.derivedStateOf {
            downloadEntries.filter { it.scope == downloadScope }.sumOf { it.totalResourceBytes }
        }
    }

    fun reloadForAccount(c: ServerConfig) {
        // 先停播并清空队列，避免旧账号的曲目/进度串到新账号
        app.lumen.player.playback.PlaybackEngine.get(ctx).stopAndClear()
        albums = emptyList()
        albumTracksCache.clear()
        homeCache.artists = emptyList()
        openAlbum = null
        selectedArtist = null
        navStack.clear()
        screen = 0
        homeTab = 0
        scope.launch {
            loadAlbums(c, useCache = false)
        }
    }

    fun switchAccount(account: app.lumen.player.data.Account) {
        val c = app.lumen.player.data.Accounts.activate(ctx, account)
        cfg = c
        accounts = app.lumen.player.data.Accounts.list(ctx)
        activeAccountId = app.lumen.player.data.Accounts.activeId(ctx)
        reloadForAccount(c)
    }

    fun addAccount(base: String, user: String, password: String) {
        val a = app.lumen.player.data.Accounts.add(ctx, base, user, password)
        if (a == null) {
            error = L10n.tf(
                "无法安全保存该账号的密码（系统密钥库不可用）。请解锁设备后重试。",
                "Could not securely store this account's password (keystore unavailable). Unlock the device and retry.",
            )
            return
        }
        switchAccount(a)
    }

    fun removeAccount(account: app.lumen.player.data.Account) {
        app.lumen.player.data.Accounts.remove(ctx, account)
        accounts = app.lumen.player.data.Accounts.list(ctx)
        activeAccountId = app.lumen.player.data.Accounts.activeId(ctx)
        if (accounts.isEmpty()) {
            app.lumen.player.data.Onboarding.reset(ctx)
            app.lumen.player.data.Legal.reset(ctx)
            app.lumen.player.data.SettingsStore.clear(ctx)
            cfg = ServerConfig("", "", "")
        } else {
            cfg = app.lumen.player.data.SettingsStore.load(ctx)
            reloadForAccount(cfg)
        }
    }

    fun clearLocalData() {
        scope.launch {
            val wiped = runCatching { app.lumen.player.local.LocalData.wipe(ctx) }
            wiped.onFailure {
                error = L10n.tf(
                    "清除数据失败：" + (it.message ?: ""),
                    "Failed to wipe data: " + (it.message ?: ""),
                )
            }
            // 排序方式和首页滚动位置一样属于「本机数据」：清盘成功后在内存里也回到默认，
            // 否则重新登录后菜单仍高亮旧排序，而磁盘上已经没有了
            if (wiped.isSuccess) {
                albumSort = HomeSort.DEFAULT
                artistSort = HomeSort.DEFAULT
                albumSortDesc = HomeSort.defaultDescending(HomeSort.TAB_ALBUMS, HomeSort.DEFAULT)
                artistSortDesc = HomeSort.defaultDescending(HomeSort.TAB_ARTISTS, HomeSort.DEFAULT)
            }
            cfg = ServerConfig("", "", "")
            loggedIn = false
            loading = false
            albums = emptyList()
            accounts = emptyList()
            activeAccountId = null
            navStack.clear()
            screen = 0
            openAlbum = null
            lyrics = null
            lyricsTrackId = null
            nowPlayingId = null
            scrobbledId = null
        }
    }

    // 进入动画：以最后一次按下位置为原点展开
    /** 去下一页，并把「来处」压栈，这样返回时必然回到点击的位置。 */
    fun navigate(target: NavKey) {
        if (target.screen == screen && target.album?.id == openAlbum?.id) return
        navBack = false
        navStack.add(NavKey(screen, openAlbum))
        screen = target.screen
        openAlbum = target.album
    }

    /**
     * 返回：不再跟手拖动，直接改变导航状态。
     * 让 AnimatedContent + SharedTransitionLayout 播放与进入完全对称的反向转场
     * （封面从大图缩回卡片、页面淡出），路径和时长与进入一致。
     */
    fun goBack() {
        if (navStack.isEmpty()) return
        performBack()
    }

    // 全进程唯一播放器：Activity 与前台服务（通知/锁屏）共用
    val playback = remember(client) {
        PlaybackEngine.get(ctx).also { p ->
            // 已下载音频直接读本地文件（MediaCache 对 file:// 会绕过流缓存），否则走网络流
            p.urlFor = { t -> Downloads.localAudioUrl(ctx, t.id) ?: streamUrl(client, t) }
            p.transcodeUrl = { t -> client.streamUrl(t.id) + "&format=mp3&maxBitRate=320" }
            // 自动下载入口放在播放器层：锁屏/后台连续播放时 Compose effect 可能已停，
            // 但播放器仍在切歌；唯一键保证重复回调不会重复下载。
            val appCtx = ctx.applicationContext
            p.onTrackStarted = { t -> Downloads.autoDownload(appCtx, t, client) }
        }
    }

    // 跨专辑切歌：按首页专辑列表的顺序找"相邻专辑"（到头循环），取回曲目后整队替换。
    // 用 SideEffect 刷新闭包，协程里读到的 albums / 缓存都是最新值。
    androidx.compose.runtime.SideEffect {
        playback.neighborAlbumProvider = { fromAlbumId, forward, onReady ->
            scope.launch {
                var tracks: List<Track> = emptyList()
                var targetId = ""
                try {
                    // 冷启动/刚登录时曲库可能还没拉完：先补一次，否则跨专辑会"点了没反应"
                    var list = albums
                    if (list.isEmpty()) {
                        val fetched = withContext(Dispatchers.IO) {
                            runCatching { client.albums() }.getOrNull()
                        }
                        if (!fetched.isNullOrEmpty()) {
                            albums = fetched
                            withContext(Dispatchers.IO) {
                                runCatching { app.lumen.player.data.AlbumCache.save(ctx, fetched) }
                            }
                            list = fetched
                        }
                    }
                    if (list.isNotEmpty()) {
                        val idx = list.indexOfFirst { it.id == fromAlbumId }
                        val target = when {
                            idx < 0 -> null
                            forward -> list.getOrNull(idx + 1) ?: list.firstOrNull()
                            else -> list.getOrNull(idx - 1) ?: list.lastOrNull()
                        }
                        if (target != null && target.id != fromAlbumId) {
                            val cached = albumTracksCache[target.id]
                            val loaded = cached ?: withContext(Dispatchers.IO) {
                                runCatching { client.tracks(target.id) }.getOrNull()
                            }
                            if (!loaded.isNullOrEmpty()) {
                                if (cached == null) {
                                    albumTracksCache[target.id] = loaded
                                    withContext(Dispatchers.IO) {
                                        runCatching {
                                            app.lumen.player.data.AlbumTracksCache.save(ctx, target.id, loaded)
                                        }
                                    }
                                }
                                tracks = loaded
                                targetId = target.id
                            }
                        }
                    }
                } finally {
                    // 回调必须调用一次：播放器靠它复位"正在加载相邻专辑"的标记
                    onReady(tracks, targetId)
                }
            }
        }
    }
    // 纯同步赋值：不需要协程，也不需要 effect 节点
    androidx.compose.runtime.SideEffect(fadeMs) {
        playback.fadeMs = fadeMs
    }
    // 冷启动恢复上次队列与进度（保持暂停，不自动播放）
    LaunchedEffect(loggedIn, playback) {
        if (loggedIn && playback.queue.isEmpty()) {
            val saved = withContext(Dispatchers.IO) { app.lumen.player.playback.PlaybackStateStore.load(ctx) }
            if (saved != null && saved.tracks.isNotEmpty()) {
                playback.restore(saved.tracks, saved.index, saved.positionMs, saved.albumId)
                delay(500)
                playback.enforcePaused()
            }
        }
    }
    // 登录后就常驻媒体会话服务：这样它能在开始播放这一刻收到事件并挂出通知/前台服务
    LaunchedEffect(loggedIn) {
        if (loggedIn) {
            runCatching { ctx.startService(android.content.Intent(ctx, PlaybackService::class.java)) }
        }
    }

    // 换歌自动加载歌词（播放页下方常驻显示）
    LaunchedEffect(playback.current?.id) {
        val tr = playback.current
        if (lyricsTrackId != tr?.id) {
            lyrics = null
            lyricsTrackId = tr?.id
            if (tr != null) {
                scrobbledId = null
                // 两级缓存：内存 LRU（40 条）→ 磁盘 LyricsCache（离线可用）
                val inMemory = lyricsCache[tr.id]
                if (lyricsCache.containsKey(tr.id)) {
                    lyrics = inMemory
                    lyricsLoading = false
                } else {
                    lyricsLoading = true
                    val fromDisk = withContext(Dispatchers.IO) {
                        app.lumen.player.data.LyricsCache.get(ctx, tr.id)
                    }
                    if (fromDisk != null) {
                        lyrics = fromDisk
                        lyricsCache[tr.id] = fromDisk
                        lyricsLoading = false
                    } else {
                        runCatching {
                            lyrics = withContext(Dispatchers.IO) { client.lyrics(tr.id, tr.title, tr.artist) }
                        }
                        lyricsCache[tr.id] = lyrics
                        // 只在拿到有效歌词时落盘，避免把"没有歌词"也固化下来
                        lyrics?.takeIf { it.isNotEmpty() }?.let { lines ->
                            withContext(Dispatchers.IO) {
                                app.lumen.player.data.LyricsCache.put(ctx, tr.id, lines)
                            }
                        }
                        if (lyricsCache.size > 40) {
                            lyricsCache.keys.firstOrNull()?.let { lyricsCache.remove(it) }
                        }
                        lyricsLoading = false
                    }
                }
            }
        }
    }

    LaunchedEffect(playback.playing) {
        while (playback.playing) {
            playback.tick()
            delay(250)
        }
    }
    // 播放上报：Now Playing + 达到一半/4 分钟时 submission（Navidrome Stat 靠它记账）
    LaunchedEffect(playback.current?.id, playback.playing) {
        val tr = playback.current
        if (playback.playing && tr != null && nowPlayingId != tr.id) {
            nowPlayingId = tr.id
            withContext(Dispatchers.IO) {
                val r = runCatching { client.scrobble(tr.id, submission = false) }
                app.lumen.player.util.Logx.i("LumenScrobble", "nowPlaying ${tr.id} ok=${r.isSuccess} err=${r.exceptionOrNull()?.message}")
            }
        }
    }
    // positionMs 每 250ms 变一次：把它当 LaunchedEffect 的 key，等于每秒重建 4 次协程 job。
    // 改成 key 只看「哪首歌 / 是否在播」，进度用 snapshotFlow 观察，只在跨过阈值时触发一次。
    LaunchedEffect(playback.playing, playback.current?.id) {
        val tr = playback.current ?: return@LaunchedEffect
        if (!playback.playing || scrobbledId == tr.id) return@LaunchedEffect
        val duration = playback.durationMs.takeIf { it > 0 } ?: (tr.seconds * 1000L)
        val threshold = if (duration > 0) minOf(duration / 2, 240_000L) else 120_000L
        snapshotFlow { playback.positionMs }.firstOrNull { it >= threshold } ?: return@LaunchedEffect
        scrobbledId = tr.id
        withContext(Dispatchers.IO) {
            val r = runCatching { client.scrobble(tr.id, submission = true) }
            app.lumen.player.util.Logx.i("LumenScrobble", "submit ${tr.id} ok=${r.isSuccess} err=${r.exceptionOrNull()?.message}")
        }
    }
    val current = playback.current

    // 登录/切换账号后恢复上次未完成的下载（进程被杀、重启后继续；.part 会续传）
    LaunchedEffect(loggedIn, cfg) {
        if (loggedIn) {
            withContext(Dispatchers.IO) { Downloads.resume(ctx, client) }
        }
    }

    // 封面分档预热：切歌时把播放页要用的 600px 版本放进 Coil 缓存，
    LaunchedEffect(current?.albumId) {
        val t = current ?: return@LaunchedEffect
        runCatching {
            val loader = coil3.SingletonImageLoader.get(ctx)
            loader.enqueue(
                coil3.request.ImageRequest.Builder(ctx)
                    .data(client.coverUrl(t.albumId, 600))
                    .size(600, 600)
                    .build(),
            )
        }
    }

    // 预取：曲库加载完后台把前几首专辑的曲目写进磁盘缓存，首次点开即秒开
    LaunchedEffect(albums.isNotEmpty()) {
        if (albums.isEmpty()) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            albums.take(6).forEach { a ->
                runCatching {
                    if (app.lumen.player.data.AlbumTracksCache.load(ctx, a.id) == null) {
                        val list = client.tracks(a.id)
                        app.lumen.player.data.AlbumTracksCache.save(ctx, a.id, list)
                    }
                }
            }
        }
    }

    // 封面取色：主色跟着正在播的专辑走（可被 Material You / 专辑锁色覆盖）
    LaunchedEffect(
        current?.albumId,
        contrast,
        paletteStyle,
        isDarkTheme,
        amoledOn,
        gradientOn,
        materialYouOn,
        pinnedAlbumId,
    ) {
        if (materialYouOn && android.os.Build.VERSION.SDK_INT >= 31) {
            val you = runCatching {
                if (isDarkTheme) androidx.compose.material3.dynamicDarkColorScheme(ctx)
                else androidx.compose.material3.dynamicLightColorScheme(ctx)
            }.getOrNull()
            if (you != null) {
                scheme = if (amoledOn && isDarkTheme) app.lumen.player.ui.amoledOf(you) else you
                paletteStatus = L10n.tf("系统配色（Material You）", "System color (Material You)")
                return@LaunchedEffect
            }
        }
        val pinned = app.lumen.player.data.Appearance.pinnedSeeds(ctx)
        if (pinnedAlbumId != null && pinned != null) {
            scheme = app.lumen.player.ui.buildScheme(pinned, themeOpts)
            paletteStatus = L10n.tf("已锁定专辑配色", "Album palette locked")
            return@LaunchedEffect
        }
        // 0) 本地网络权限（Android 17）：被拒时表现为"无法连接"，必须优先判定
        val t = current
        if (t == null) {
            scheme = app.lumen.player.ui.fallbackScheme(isDarkTheme, amoledOn, contrast)
            paletteStatus = L10n.tf("默认配色", "Default palette")
            return@LaunchedEffect
        }
        val s = schemeFromCover(
            ctx,
            t.albumId,
            client.coverUrl(t.albumId, 200),
            themeOpts,
        )
        if (s != null) {
            scheme = s
            paletteStatus = L10n.tf("封面取色", "Tinted from cover")
        } else {
            // P1-3：取色失败显式降级，不再沿用上一张封面
            scheme = app.lumen.player.ui.fallbackScheme(isDarkTheme, amoledOn, contrast)
            paletteStatus = L10n.tf("已降级：本张封面取色失败", "Fallback: cover tint failed")
        }
    }

    // 首页再按一次返回才退出，避免误触直接杀掉应用
    var lastBackAt by remember { mutableLongStateOf(0L) }
    androidx.activity.compose.BackHandler(enabled = screen == 0) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastBackAt < 2000L) {
            (ctx as? android.app.Activity)?.finish()
        } else {
            lastBackAt = now
            android.widget.Toast.makeText(ctx, "再按一次退出", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    // 返回手势与返回键统一走 goBack()：与进入同一条共享元素转场，方向相反
    androidx.activity.compose.BackHandler(enabled = screen > 0) {
        when {
            navStack.isNotEmpty() -> goBack()
            // 兜底（正常导航不会走到这里）：回到专辑上下文 / 首页，同样按"返回"方向播放
            screen == 2 && openAlbum != null -> {
                navBack = true
                screen = 1
            }
            else -> {
                navBack = true
                screen = 0
                openAlbum = null
            }
        }
    }

    val onOpenAlbum: (Album) -> Unit = remember {
        { al -> navigate(NavKey(1, al)) }
    }
    val onOpenSettings: () -> Unit = remember { { navigate(NavKey(3, null)) } }
    val onOpenSearch: () -> Unit = remember { { navigate(NavKey(6, null)) } }
    val onOpenArtist: (Artist) -> Unit = remember {
        { a ->
            selectedArtist = a
            artistEntryNonce.intValue += 1
            navigate(NavKey(5, null, a.id))
        }
    }
    val onOpenArtistFromSearch: (Artist) -> Unit = remember {
        { a ->
            selectedArtist = a
            artistEntryNonce.intValue += 1
            navigate(NavKey(5, null))
        }
    }

    val screenContent: @Composable (NavKey) -> Unit = { key ->
                saveableStates.SaveableStateProvider(stateKeyOf(key)) {
                when {
                    key.screen == 9 -> LicensesScreen(onBack = { goBack() })
                    key.screen == 7 -> app.lumen.player.ui.StatsScreen(
                        initial = app.lumen.player.data.StatsStore.load(ctx),
                        onBack = { goBack() },
                    )
                    key.screen == 6 -> SearchScreen(
                        client = client,
                        coverUrl = { client.coverUrl(it) },
                        onBack = { goBack() },
                        onOpenAlbum = { al -> navigate(NavKey(1, al)) },
                        onOpenArtist = onOpenArtistFromSearch,
                        onPlayTrack = { list, idx ->
                            playback.play(list, idx, L10n.tf("搜索", "Search"))
                        },
                    )
                    key.screen == 5 -> selectedArtist?.let { a ->
                        // nonce 变化时重建整页，确保"每次前向进入"都从首屏动画开始；
                        // 返回专辑页/播放页时 nonce 不变，保存的入场状态会恢复。
                        key(a.id, artistEntryNonce.intValue) {
                            ArtistScreen(
                                client = client,
                                artist = a,
                                entryNonce = artistEntryNonce.intValue,
                                coverUrl = { client.coverUrl(it) },
                                onBack = { goBack() },
                                onOpenAlbum = { al -> navigate(NavKey(1, al)) },
                            )
                        }
                    }
                    key.screen == 13 -> app.lumen.player.ui.TermsScreen(
                        onBack = { goBack() },
                    )
                    key.screen == 12 -> app.lumen.player.ui.PrivacyScreen(
                        onBack = { goBack() },
                    )
                    key.screen == 11 -> app.lumen.player.ui.ChangelogScreen(
                        onBack = { goBack() },
                    )
                    key.screen == 3 -> SettingsScreen(
                        cfg = cfg,
                        accounts = accounts,
                        activeAccountId = activeAccountId,
                        onSwitchAccount = { switchAccount(it) },
                        onAddAccount = { base, user, password -> addAccount(base, user, password) },
                        onRemoveAccount = { removeAccount(it) },
                        onOpenLicenses = { navigate(NavKey(9, null)) },
                        versionName = BuildConfig.VERSION_NAME,
                        contrast = contrast,
                        onContrast = { v ->
                            contrast = v
                            app.lumen.player.data.Appearance.setContrast(ctx, v)
                        },
                        themeMode = themeMode,
                        onThemeMode = {
                            themeMode = it
                            app.lumen.player.data.Appearance.setThemeMode(ctx, it)
                        },
                        paletteStyle = paletteStyle,
                        onPaletteStyle = {
                            paletteStyle = it
                            app.lumen.player.data.Appearance.setPaletteStyle(ctx, it)
                        },
                        hapticsOn = hapticsOn,
                        onHaptics = {
                            hapticsOn = it
                            app.lumen.player.data.Appearance.setHaptics(ctx, it)
                        },
                        amoled = amoledOn,
                        onAmoled = {
                            amoledOn = it
                            app.lumen.player.data.Appearance.setAmoled(ctx, it)
                        },
                        gradientTheme = gradientOn,
                        onGradientTheme = {
                            gradientOn = it
                            app.lumen.player.data.Appearance.setGradientTheme(ctx, it)
                        },
                        materialYou = materialYouOn,
                        onMaterialYou = {
                            materialYouOn = it
                            app.lumen.player.data.Appearance.setMaterialYou(ctx, it)
                        },
                        pinned = pinnedAlbumId != null,
                        paletteStatus = paletteStatus,
                        onPinColor = {
                            val t = current
                            if (t != null) {
                                app.lumen.player.data.Appearance.setPinned(
                                    ctx,
                                    t.albumId,
                                    listOf(
                                        scheme.primary.toArgb(),
                                        scheme.secondary.toArgb(),
                                        scheme.tertiary.toArgb(),
                                    ),
                                )
                                pinnedAlbumId = t.albumId
                            }
                        },
                        onUnpinColor = {
                            app.lumen.player.data.Appearance.clearPinned(ctx)
                            pinnedAlbumId = null
                        },
                        fadeMs = fadeMs,
                        langMode = langMode,
                        onLangMode = { mode ->
                            app.lumen.player.util.L10n.setMode(ctx, mode)
                            langMode = mode
                        },
                        onFadeMs = { v ->
                            fadeMs = v
                            app.lumen.player.data.Appearance.setFadeMs(ctx, v)
                        },
                        onClearLocalData = { clearLocalData() },
                        onOpenGuide = { showOnboarding = true },
                        onOpenChangelog = { navigate(NavKey(11, null)) },
                        onOpenPrivacy = { navigate(NavKey(12, null)) },
                        onOpenTerms = { navigate(NavKey(13, null)) },
                        onOpenDownloads = { navigate(NavKey(15, null)) },
                        downloadCount = downloadCount,
                        downloadBytes = downloadBytes,
                        onClearSongCache = {
                            withContext(Dispatchers.IO) { MediaCache.clearAllCache(ctx) }
                        },
                        onClearImageCache = { withContext(Dispatchers.IO) { MediaCache.clearImageCache(ctx) } },
                        onClearLyricsCache = { withContext(Dispatchers.IO) { app.lumen.player.data.LyricsCache.clear(ctx) } },
                        onBack = { goBack() },
                        onLogout = {
                            // 登出 = 断开当前连接：停播、清队列与凭据，但保留账号列表与外观偏好
                            runCatching { playback.stopAndClear() }
                            app.lumen.player.data.SettingsStore.clearCredentials(ctx)
                            albums = emptyList()
                            lyrics = null
                            lyricsTrackId = null
                            nowPlayingId = null
                            scrobbledId = null
                            openAlbum = null
                            navStack.clear()
                            screen = 0
                            cfg = ServerConfig("", "", "")
                            loggedIn = false
                            loading = false
                            error = null
                        },
                    )
                    key.screen == 15 -> DownloadsScreen(
                        onBack = { goBack() },
                        client = client,
                        scope = downloadScope,
                    )
                    key.screen == 14 -> app.lumen.player.ui.LyricsFullscreenScreen(
                        title = current?.title ?: "",
                        artist = current?.artist ?: "",
                        lyrics = lyrics,
                        lyricsLoading = lyricsLoading,
                        positionProvider = { playback.positionMs },
                        durationMs = playback.durationMs.takeIf { it > 0 }
                            ?: ((current?.seconds ?: 0) * 1000L),
                        playing = playback.playIntent,
                        onBack = { goBack() },
                        onToggle = { playback.toggle() },
                        onPrev = { playback.prev() },
                        onNext = { playback.next() },
                        onSeek = { playback.seekTo(it) },
                        onSeekPlay = { ms ->
                            playback.seekTo(ms)
                            // 与播放页一致：缓冲中不要重复 play()，只有确实没在播时才启动
                            if (!playback.playIntent) playback.toggle()
                        },
                    )
                    key.screen == 16 -> QueueScreen(
                        queue = playback.queue,
                        currentIndex = playback.index,
                        playMode = playback.playMode,
                        onBack = { goBack() },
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
                        playMode = playback.playMode,
                        onCyclePlayMode = { playback.cyclePlayMode() },
                        coverDirection = playback.coverDirection,
                        onSeekPlay = { ms ->
                            playback.seekTo(ms)
                            // 缓冲中拖动进度条不要重复 play()；只有确实没在播时才启动
                            if (!playback.playIntent) playback.toggle()
                        },
                        track = current,
                        coverUrl = current?.let { client.coverUrl(it.albumId, 600) } ?: "",
                        positionMsProvider = { playback.positionMs },
                        durationMs = playback.durationMs.takeIf { it > 0 } ?: ((current?.seconds ?: 0) * 1000L),
                        playing = playback.playIntent,
                        onBack = { goBack() },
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
                            onOpen = onOpenAlbum,
                            onSettings = onOpenSettings,
                            onRetry = { scope.launch { loadAlbums(cfg) } },
                            onSearch = onOpenSearch,
                            onOpenArtist = onOpenArtist,
                            // 只传「哪张专辑在播」+ 一个进度 lambda：
                            // 位置每 250ms 推进一次，但读取发生在进度条的绘制阶段，首页不再跟着整页重组。
                            playingAlbumId = current?.albumId,
                            progressProvider = {
                                val total = playback.durationMs.takeIf { d -> d > 0 }
                                    ?: ((current?.seconds ?: 0) * 1000L)
                                if (total > 0) playback.positionMs.toFloat() / total else null
                            },
                            onOpenStats = { navigate(NavKey(7, null)) },
                            tab = homeTab,
                            onTabChange = { homeTab = it },
                            albumSort = albumSort,
                            artistSort = artistSort,
                            albumSortDesc = albumSortDesc,
                            artistSortDesc = artistSortDesc,
                            onSortChange = { whichTab, mode, descending ->
                                // 先落盘再更新状态：写盘返回的是校验过的值（非法值会回退默认），
                                // 避免菜单高亮和列表排序不一致
                                if (whichTab == HomeSort.TAB_ARTISTS) {
                                    artistSort = HomeSortStore.setSort(ctx, HomeSort.TAB_ARTISTS, mode, descending)
                                    artistSortDesc = descending
                                } else {
                                    albumSort = HomeSortStore.setSort(ctx, HomeSort.TAB_ALBUMS, mode, descending)
                                    albumSortDesc = descending
                                }
                            },
                            cache = homeCache,
                        )
                    } else {
                        val album = key.album
                        val isThisAlbumCurrent = current?.albumId == album.id
                        // 专辑页的「继续播放」：只有「不是当前队列」时才需要读存档
                        // （当前专辑的暂停/继续由主按钮负责）。读盘放 IO，不在组合阶段碰磁盘。
                        var albumResume by remember(album.id) {
                            mutableStateOf<app.lumen.player.data.AlbumResumeStore.Resume?>(null)
                        }
                        LaunchedEffect(album.id, isThisAlbumCurrent) {
                            albumResume = if (isThisAlbumCurrent) null
                            else withContext(Dispatchers.IO) {
                                app.lumen.player.data.AlbumResumeStore.get(ctx, album.id)
                            }
                        }
                        val albumTracks = albumTracksCache[album.id]
                        if (albumTracks == null) {
                            LaunchedEffect(album.id) {
                                val cached = withContext(Dispatchers.IO) {
                                    app.lumen.player.data.AlbumTracksCache.load(ctx, album.id)
                                }
                                if (cached != null && albumTracksCache[album.id] == null) {
                                    albumTracksCache[album.id] = cached
                                }
                                val fetched = try {
                                    withContext(Dispatchers.IO) { client.tracks(album.id) }.also {
                                        app.lumen.player.util.Logx.i(
                                            "LumenAlbum",
                                            "album=${album.id} tracks=${it.size} discs=${it.map { t -> t.disc }.distinct()}",
                                        )
                                    }
                                } catch (e: Exception) {
                                    android.util.Log.e("LumenAlbum", "album=${album.id} fetch failed", e)
                                    if (cached == null) error = e.message
                                    emptyList()
                                }
                                // 不要把空结果缓存下来：否则一次网络抖动会让这张专辑一直空白
                                if (fetched.isNotEmpty()) {
                                    albumTracksCache[album.id] = fetched
                                    withContext(Dispatchers.IO) {
                                        app.lumen.player.data.AlbumTracksCache.save(ctx, album.id, fetched)
                                    }
                                }
                            }
                        }
                        AlbumScreen(
                            album = album,
                            tracks = albumTracksCache[album.id].orEmpty(),
                            downloadedTrackIds = downloadedTrackIds,
                            downloadingTrackIds = downloadingTrackIds,
                            coverUrl = client.coverUrl(album.coverId),
                            currentTrackId = current?.id,
                            // 按钮状态完全由播放器推导：playing 来自 ExoPlayer 回调，
                            // 专辑归属用当前曲目的 albumId（搜索队列里播本专辑曲目也算）
                            isPlaying = playback.playIntent,
                            isCurrentAlbum = isThisAlbumCurrent,
                            resumeTrackId = albumResume?.trackId,
                            resumePositionMs = albumResume?.positionMs ?: 0L,
                            onBack = { goBack() },
                            onToggle = { playback.toggle() },
                            onContinue = { start, pos ->
                                val list = albumTracksCache[album.id].orEmpty()
                                if (list.isNotEmpty()) {
                                    playback.play(list, start, album.id, startPositionMs = pos)
                                    playback.tick()
                                }
                            },
                            onShuffle = {
                                val list = albumTracksCache[album.id].orEmpty()
                                if (list.isNotEmpty()) {
                                    playback.playShuffled(list, album.id)
                                    playback.tick()
                                }
                            },
                            // 「一键下载」：整张专辑（所有碟）入队，已下载/已在队列的曲目由集合去重
                            onDownloadAll = { list ->
                                Downloads.downloadTracks(ctx, list, client)
                            },
                            playMode = playback.playMode,
                            // 曲目长按菜单
                            onDownloadTrack = { t -> Downloads.downloadTracks(ctx, listOf(t), client) },
                            onRemoveDownload = { t ->
                                downloadEntries.firstOrNull { it.scope == downloadScope && it.trackId == t.id }
                                    ?.let { Downloads.removeEntry(ctx, it) }
                            },
                            onPlayNext = { t -> playback.playNext(t) },
                            onAddToQueue = { t -> playback.addToQueue(t) },
                            onOpenQueue = { navigate(NavKey(16, null)) },
                            onOpenAlbum = { id ->
                                albums.firstOrNull { it.id == id }?.let { navigate(NavKey(1, it)) }
                            },
                            onPlay = { start ->
                                val list = albumTracksCache[album.id].orEmpty()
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

    app.lumen.player.ui.LumenTheme(colorScheme = animatedScheme, hapticsEnabled = hapticsOn) {
        Surface(Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color.Transparent) {
            // 只在需要时读一次按压位置的老实现已删除：入场方向现在由 NavOriginStore + 共享元素决定
            Box(Modifier.fillMaxSize()) {
                // 全应用唯一背景：页面自己不再画底，转场时背景不会被"重新淡入"
                val sharedMotion = app.lumen.player.ui.rememberBackdropMotion(
                    active = playback.playing && !powerSave.value,
                )
                app.lumen.player.ui.ExpressiveBackdrop(
                    Modifier.matchParentSize(),
                    motion = sharedMotion,
                )
                // 共享元素宿主：页面切换与常驻迷你条必须在同一个 SharedTransitionLayout 里，
                // 否则迷你条封面无法与播放页封面互相 morph（浮层不在页面作用域内）。
                app.lumen.player.ui.SharedElementHost(Modifier.fillMaxSize()) {
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                        // 页面切换：AnimatedContent 只负责页面，共享作用域由外层 SharedElementHost 提供
                        val fadeSpecForPage =
                            androidx.compose.material3.MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
                        val fastEffectsSpec =
                            androidx.compose.material3.MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                        val slowSpatialForPage =
                            androidx.compose.material3.MaterialTheme.motionScheme.slowSpatialSpec<Float>()
                        val spatialSpecForPage =
                            androidx.compose.material3.MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
                        val spatialSpecForOffset =
                            androidx.compose.material3.MaterialTheme.motionScheme
                                .defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
                        val navDensity = androidx.compose.ui.platform.LocalDensity.current
                        val navConfig = androidx.compose.ui.platform.LocalConfiguration.current
                        val screenWidthPx = with(navDensity) { navConfig.screenWidthDp.dp.toPx() }
                        val screenHeightPx = with(navDensity) { navConfig.screenHeightDp.dp.toPx() }
                        app.lumen.player.ui.SharedPageSwitcher(
                            target = NavKey(screen, openAlbum),
                            transitionSpec = {
                                // 容器变换：从被点击的入口展开 / 收回，其余情况用标准淡入淡出
                                val from = initialState as NavKey
                                val to = targetState as NavKey
                                fun originKeyOf(k: NavKey): String? = when (k.screen) {
                                    // 专辑详情：封面用共享元素飞行，页面不再整体缩放
                                    5 -> k.artistId
                                    3 -> "settings"
                                    6 -> "search"
                                    7 -> "stats"
                                    else -> null
                                }
                                // 艺人页统一为水平推入/推出：从艺人列表(0)或搜索结果(6)进入时，
                                // 艺人页从左侧飞入、来源页向右让位；返回时艺人页向左飞出、来源页从右侧回来。
                                // 只覆盖 0/6 与 5 之间，5 ↔ 专辑详情(1) 仍走共享封面转场。
                                val artistEnter = to.screen == 5 && (from.screen == 0 || from.screen == 6)
                                val artistExit = from.screen == 5 && (to.screen == 0 || to.screen == 6)
                                // 全屏歌词：从底部升起、返回时落回，和"展开一层"的语义一致
                                val lyricsEnter = to.screen == 14
                                val lyricsExit = from.screen == 14
                                // 方向由导航动作决定：navigate() 是进入，performBack() 是返回。
                                // 否则专辑页会错误地从首页入口的位置再"长"出来一次。
                                val returning = navBack
                                val key = if (returning) originKeyOf(from) else originKeyOf(to)
                                val origin = app.lumen.player.ui.NavOriginStore
                                    .transformOrigin(key, screenWidthPx, screenHeightPx)
                                val startScale = app.lumen.player.ui.NavOriginStore
                                    .initialScale(key, screenWidthPx)
                                if (lyricsEnter) {
                                    (
                                        androidx.compose.animation.fadeIn(fadeSpecForPage) +
                                            androidx.compose.animation.slideInVertically(spatialSpecForOffset) { it }
                                        ).togetherWith(
                                        androidx.compose.animation.fadeOut(fastEffectsSpec),
                                    ).using(null)
                                } else if (lyricsExit) {
                                    androidx.compose.animation.fadeIn(fadeSpecForPage).togetherWith(
                                        androidx.compose.animation.slideOutVertically(spatialSpecForOffset) { it } +
                                            androidx.compose.animation.fadeOut(fadeSpecForPage),
                                    ).using(null)
                                } else if (artistEnter) {
                                    // 进入：艺人页从左侧 -全宽 推到 0，艺人列表/搜索页从 0 推到 +全宽。
                                    // 两页同一条 spatial token，接缝在同一进度重合，不会露出第三层。
                                    (
                                        androidx.compose.animation.slideInHorizontally(spatialSpecForOffset) { -it }
                                            togetherWith
                                            androidx.compose.animation.slideOutHorizontally(spatialSpecForOffset) { it }
                                        ).using(null)
                                } else if (artistExit) {
                                    // 返回：艺人页从 0 推到 -全宽，来源页从 +全宽 回到 0（T-024 逆向）。
                                    (
                                        androidx.compose.animation.slideInHorizontally(spatialSpecForOffset) { it }
                                            togetherWith
                                            androidx.compose.animation.slideOutHorizontally(spatialSpecForOffset) { -it }
                                        ).using(null)
                                } else if (origin != null) {
                                    if (returning) {
                                        androidx.compose.animation.fadeIn(fadeSpecForPage).togetherWith(
                                            androidx.compose.animation.fadeOut(fadeSpecForPage) +
                                                androidx.compose.animation.scaleOut(
                                                    targetScale = startScale,
                                                    animationSpec = spatialSpecForPage,
                                                    transformOrigin = origin,
                                                ),
                                        ).using(null)
                                    } else {
                                        (
                                            androidx.compose.animation.fadeIn(fadeSpecForPage) +
                                                androidx.compose.animation.scaleIn(
                                                    initialScale = startScale,
                                                    animationSpec = spatialSpecForPage,
                                                    transformOrigin = origin,
                                                )
                                            ).togetherWith(
                                            androidx.compose.animation.fadeOut(fadeSpecForPage),
                                        ).using(null)
                                    }
                                } else {
                                    // 封面共享元素正在飞：页面淡入淡出必须和封面的空间动效同长。
                                    // 否则页面先淡完、共享元素被提前收掉，看起来就是"封面飞到一半消失"。
                                    val coverFlow = from.screen in 0..2 && to.screen in 0..2
                                    if (coverFlow) {
                                        // 封面飞行主导转场：
                                        // - 进入页用 slow spatial 淡入（和封面 bounds 同一套弹簧），
                                        //   页面内容跟着封面落位一起出现，不再"页面已经实心、封面还从
                                        //   下面飞过播放按钮/列表"（视觉切割）；
                                        // - 退出页 fast effects 快速淡出（无双影），再用一个不可见的
                                        //   2% scale 弹簧把旧页保留到封面落位，飞行的最后一段不会拆
                                        //   掉共享元素对端。
                                        androidx.compose.animation.fadeIn(slowSpatialForPage).togetherWith(
                                            androidx.compose.animation.fadeOut(fastEffectsSpec) +
                                                androidx.compose.animation.scaleOut(
                                                    targetScale = 0.98f,
                                                    animationSpec = slowSpatialForPage,
                                                ),
                                        ).using(null)
                                    } else {
                                        androidx.compose.animation.fadeIn(fadeSpecForPage)
                                            .togetherWith(androidx.compose.animation.fadeOut(fadeSpecForPage))
                                            .using(null)
                                    }
                                }
                            },
                        ) { pageKey ->
                            Box(Modifier.fillMaxSize()) {
                                screenContent(pageKey as NavKey)
                            }
                        }

                        // 播放页有自己的控制区，不再显示底栏（用动画隐显，避免"啪"地出现）
                        androidx.compose.animation.AnimatedVisibility(
                            // 播放页有自己的控制区，不再叠加迷你条
                            visible = screen != 2 && screen != 14,
                            // 迷你条进/退必须与封面的空间动效同长：退得太快会把共享元素的对端提前拆掉；
                            // 透明度走 effects（快），位移走 spatial（慢），两者取最长，封面对端不会先消失。
                            enter = androidx.compose.animation.fadeIn(fadeSpecForPage) +
                                androidx.compose.animation.slideInVertically(spatialSpecForOffset) { it / 2 },
                            exit = androidx.compose.animation.fadeOut(fastEffectsSpec) +
                                androidx.compose.animation.slideOutVertically(spatialSpecForOffset) { it / 2 },
                            modifier = Modifier.align(Alignment.BottomCenter),
                        ) {
                            // 迷你条不属于任何页面：显式传它自己的 AnimatedVisibilityScope，
                            // 封面才能与播放页封面成为同一个共享元素
                            val barScope: androidx.compose.animation.AnimatedVisibilityScope = this
                            YoinBar(
                                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = app.lumen.player.ui.LumenSizes.miniBarBottomGap),
                                title = current?.title ?: "",
                                artist = current?.artist ?: "",
                                coverUrl = current?.let { client.coverUrl(it.albumId, 200) } ?: "",
                                coverModifier = current?.let { track ->
                                    Modifier.coverSharedElement(app.lumen.player.ui.miniBarCoverKey(track.albumId), barScope)
                                } ?: Modifier,
                                // 只在「有歌 + 时长已知」时显示进度环（这两个都是低频状态），
                                // 进度本身用 lambda 交给进度环在绘制阶段读。
                                showProgress = current != null &&
                                    (playback.durationMs > 0L || (current?.seconds ?: 0) > 0),
                                progressProvider = {
                                    val total = playback.durationMs.takeIf { d -> d > 0 }
                                        ?: ((current?.seconds ?: 0) * 1000L)
                                    if (total > 0) playback.positionMs.toFloat() / total else null
                                },
                                playing = playback.playIntent,
                                enabled = current != null,
                                onOpenPlayer = {
                                    // 封面连续性的来源判断：
                                    // 从专辑页进入 → 用专辑 hero 的 key（同一个封面继续飞）；
                                    // 其他页面进入 → 用迷你条 key（从迷你条长出来）。
                                    playerCoverKey = when {
                                        screen == 1 && openAlbum != null && current?.albumId == openAlbum?.id ->
                                            app.lumen.player.ui.albumCoverKey(openAlbum!!.id)
                                        else -> current?.albumId?.let { app.lumen.player.ui.miniBarCoverKey(it) }
                                    }
                                    navigate(NavKey(2, openAlbum))
                                },
                                onToggle = { current?.let { playback.toggle() } },
                            )
                        }
                    }
                }

            }
        }
    }
}
