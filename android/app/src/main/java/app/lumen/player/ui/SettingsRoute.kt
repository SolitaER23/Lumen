package app.lumen.player.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import app.lumen.player.BuildConfig
import app.lumen.player.data.Account
import app.lumen.player.data.AppearanceViewModel
import app.lumen.player.data.LyricsCache
import app.lumen.player.data.ServerConfig
import app.lumen.player.data.Track
import app.lumen.player.playback.MediaCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 设置页（screen == 3）的装配入口：外观状态来自 [AppearanceViewModel]，缓存清理用 LocalContext，
 * MainActivity 只传账号/登录态与导航回调。从 MainActivity 抽出，减少其 100+ 行内联参数。
 */
@Composable
fun SettingsRoute(
    cfg: ServerConfig,
    accounts: List<Account>,
    activeAccountId: String?,
    downloadCount: Int,
    downloadBytes: Long,
    paletteStatus: String,
    langMode: String,
    currentTrack: Track?,
    onSwitchAccount: (Account) -> Unit,
    onAddAccount: (String, String, String) -> Unit,
    onRemoveAccount: (Account) -> Unit,
    onOpenLicenses: () -> Unit,
    onClearLocalData: () -> Unit,
    onOpenGuide: () -> Unit,
    onOpenChangelog: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenTerms: () -> Unit,
    onOpenDownloads: () -> Unit,
    onLangMode: (String) -> Unit,
    onBack: () -> Unit,
    onLogout: () -> Unit,
    appearanceVm: AppearanceViewModel = androidx.lifecycle.viewmodel.compose.viewModel(),
) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val contrast by appearanceVm.contrast.collectAsState()
    val themeMode by appearanceVm.themeMode.collectAsState()
    val paletteStyle by appearanceVm.paletteStyle.collectAsState()
    val hapticsOn by appearanceVm.haptics.collectAsState()
    val amoledOn by appearanceVm.amoled.collectAsState()
    val gradientOn by appearanceVm.gradientTheme.collectAsState()
    val materialYouOn by appearanceVm.materialYou.collectAsState()
    val pinnedAlbumId by appearanceVm.pinnedAlbumId.collectAsState()
    val fadeMs by appearanceVm.fadeMs.collectAsState()

    SettingsScreen(
        cfg = cfg,
        accounts = accounts,
        activeAccountId = activeAccountId,
        onSwitchAccount = onSwitchAccount,
        onAddAccount = onAddAccount,
        onRemoveAccount = onRemoveAccount,
        onOpenLicenses = onOpenLicenses,
        versionName = BuildConfig.VERSION_NAME,
        contrast = contrast,
        onContrast = appearanceVm::setContrast,
        themeMode = themeMode,
        onThemeMode = appearanceVm::setThemeMode,
        paletteStyle = paletteStyle,
        onPaletteStyle = appearanceVm::setPaletteStyle,
        hapticsOn = hapticsOn,
        onHaptics = appearanceVm::setHaptics,
        amoled = amoledOn,
        onAmoled = appearanceVm::setAmoled,
        gradientTheme = gradientOn,
        onGradientTheme = appearanceVm::setGradientTheme,
        materialYou = materialYouOn,
        onMaterialYou = appearanceVm::setMaterialYou,
        pinned = pinnedAlbumId != null,
        paletteStatus = paletteStatus,
        onPinColor = {
            val t = currentTrack
            if (t != null) {
                appearanceVm.pinColor(
                    t.albumId,
                    listOf(
                        scheme.primary.toArgb(),
                        scheme.secondary.toArgb(),
                        scheme.tertiary.toArgb(),
                    ),
                )
            }
        },
        onUnpinColor = { appearanceVm.unpinColor() },
        fadeMs = fadeMs,
        langMode = langMode,
        onLangMode = onLangMode,
        onFadeMs = appearanceVm::setFadeMs,
        onClearLocalData = onClearLocalData,
        onOpenGuide = onOpenGuide,
        onOpenChangelog = onOpenChangelog,
        onOpenPrivacy = onOpenPrivacy,
        onOpenTerms = onOpenTerms,
        onOpenDownloads = onOpenDownloads,
        downloadCount = downloadCount,
        downloadBytes = downloadBytes,
        onClearSongCache = { withContext(Dispatchers.IO) { MediaCache.clearAllCache(ctx) } },
        onClearImageCache = { withContext(Dispatchers.IO) { MediaCache.clearImageCache(ctx) } },
        onClearLyricsCache = { withContext(Dispatchers.IO) { LyricsCache.clear(ctx) } },
        onBack = onBack,
        onLogout = onLogout,
    )
}
