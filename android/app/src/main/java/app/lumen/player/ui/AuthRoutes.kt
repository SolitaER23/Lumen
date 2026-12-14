package app.lumen.player.ui

import android.Manifest
import android.app.Activity
import android.content.ContextWrapper
import android.os.Build
import android.view.View
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import app.lumen.player.data.Legal
import app.lumen.player.data.NetworkGate
import app.lumen.player.data.Onboarding
import app.lumen.player.data.ServerConfig
import app.lumen.player.data.SettingsStore
import app.lumen.player.util.L10n

/**
 * 首次启动的法律同意门禁（用户协议 / 隐私条款 → 同意）。接受后写入 Legal.accept。
 * 用 FallbackScheme 套主题，避免登录前用 M3 默认浅色。
 */
@Composable
fun LegalGate(
    legalDoc: String?,
    termsRead: Boolean,
    privacyRead: Boolean,
    hapticsOn: Boolean,
    onLegalDoc: (String?) -> Unit,
    onTermsRead: () -> Unit,
    onPrivacyRead: () -> Unit,
    onAccepted: () -> Unit,
) {
    val ctx = LocalContext.current
    LumenTheme(colorScheme = FallbackScheme, hapticsEnabled = hapticsOn) {
        when (legalDoc) {
            "terms" -> TermsScreen(
                onBack = { onLegalDoc(null) },
                onReachedBottom = onTermsRead,
            )
            "privacy" -> PrivacyScreen(
                onBack = { onLegalDoc(null) },
                onReachedBottom = onPrivacyRead,
            )
            else -> ConsentScreen(
                termsRead = termsRead,
                privacyRead = privacyRead,
                onOpenTerms = { onLegalDoc("terms") },
                onOpenPrivacy = { onLegalDoc("privacy") },
                onAccept = {
                    if (termsRead && privacyRead) {
                        Legal.accept(ctx)
                        onAccepted()
                    }
                },
                onDecline = { (ctx as? Activity)?.finish() },
            )
        }
    }
}

/** 功能引导门禁：完成时写入 Onboarding.complete。 */
@Composable
fun OnboardingGate(hapticsOn: Boolean, onDone: () -> Unit) {
    val ctx = LocalContext.current
    LumenTheme(colorScheme = FallbackScheme, hapticsEnabled = hapticsOn) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            OnboardingScreen(
                onDone = {
                    Onboarding.complete(ctx)
                    onDone()
                },
            )
        }
    }
}

/**
 * 登录门禁（从 MainActivity 抽出的登录/权限编排 UI）：
 * - 未登录时渲染 [LoginScreen]（自己套 FallbackScheme）；已登录时不渲染内容；
 * - Android 17 本地网络权限：提交时若未授权先弹系统授权框，授权后以同一配置继续；
 * - 登录页含密码输入框：未登录期间给 Activity 加 FLAG_SECURE，登录后清除。
 *
 * [onError] 更新登录/曲库错误提示；[onSubmit] 收到配置（调用方写 cfg + 触发认证）。
 */
@Composable
fun LoginGate(
    cfg: ServerConfig,
    loading: Boolean,
    error: String?,
    loggedIn: Boolean,
    hapticsOn: Boolean,
    rootView: View,
    onError: (String?) -> Unit,
    onSubmit: (ServerConfig) -> Unit,
) {
    val ctx = LocalContext.current
    var pendingConfig by remember { mutableStateOf<ServerConfig?>(null) }
    val localNetworkPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val pending = pendingConfig
        pendingConfig = null
        if (granted && pending != null) {
            onError(null)
            onSubmit(pending)
        } else if (!granted) {
            onError(
                L10n.tf(
                    "未授予「本地网络」权限，无法连接局域网服务器。请在设置中允许后重试。",
                    "Local Network permission denied; LAN servers are unreachable.",
                ),
            )
        }
    }

    // 登录页含密码输入框：禁止截屏与最近任务缩略图，避免锁屏通知/分享截图泄露。
    // Context 可能是 ContextThemeWrapper 链，必须往上解包才能拿到 Activity 的 window。
    // 纯同步、无清理动作 → 用带 key 的 SideEffect（Compose 1.12+ 支持 key）。
    SideEffect(loggedIn) {
        val window = generateSequence(rootView.context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>()
            .firstOrNull()
            ?.window
        if (window != null) {
            if (!loggedIn) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        } else {
            app.lumen.player.util.Logx.w("LumenUi", "未找到 Activity window，无法设置 FLAG_SECURE")
        }
    }

    if (!loggedIn) {
        // 登录页也要套主题，否则用的是 M3 默认浅色 → 深色字压在黑底上看不清
        LumenTheme(colorScheme = FallbackScheme, hapticsEnabled = hapticsOn) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                LoginScreen(
                    initial = cfg,
                    loading = loading,
                    error = error,
                    onAllowPublicCleartextChange = { enabled ->
                        // 更新数据层闸门，保证登录页的风险确认与拦截逻辑永远一致
                        NetworkGate.setAllowPublicCleartext(ctx, enabled)
                    },
                    onRequestLocalNetwork = {
                        pendingConfig = cfg
                        runCatching {
                            localNetworkPermission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                        }
                    },
                ) { c ->
                    onError(null)
                    // Android 17：先确保本地网络权限，再发起连接；授权成功后自动重试
                    val needsLocalNetwork = Build.VERSION.SDK_INT >= 37 &&
                        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_LOCAL_NETWORK) !=
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                    if (needsLocalNetwork) {
                        pendingConfig = c
                        SettingsStore.save(ctx, c)
                        runCatching {
                            localNetworkPermission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                        }
                    } else {
                        // 先验证再落盘：连接成功后才写凭据，避免打错的地址/密码被持久化
                        onSubmit(c)
                    }
                }
            }
        }
    }
}
