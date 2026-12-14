package app.lumen.player.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.ServiceCompat
import app.lumen.player.util.L10n
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * 下载前台服务：自动下载在后台进行时挂一条可点的进度通知。
 *
 * 为什么用前台服务而不是 WorkManager：下载由「播放」这一用户动作立即触发，
 * 是用户可感知的短任务（单曲），用 FGS + dataSync 类型即可满足 Android 14+
 * 对前台下载的类型声明要求，也不需要额外引入依赖。
 *
 * 下载本身由 [Downloads] 的协程执行；这里只负责订阅 StateFlow 并更新通知，
 * 没有任务时立刻退出，不会常驻。
 */
class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observer: Job? = null
    private var lastRenderAt = 0L

    override fun onCreate() {
        super.onCreate()
        Downloads.init(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (observer == null) {
            observer = scope.launch {
                Downloads.entries.collect { list -> render(list) }
            }
        }
        render(Downloads.entries.value, force = true)
        // 不在系统重启后凭空"复活"一条没有协程在跑的下载通知；下次播放/登录时 resume
        return START_NOT_STICKY
    }

    private fun render(list: List<DownloadEntry>, force: Boolean = false) {
        val active = list.filter {
            it.state == DownloadState.DOWNLOADING ||
                (it.state == DownloadState.QUEUED && !it.waitingForWifi)
        }
        if (active.isEmpty()) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - lastRenderAt < 400L) return
        lastRenderAt = now
        val notification = buildNotification(active)
        runCatching {
            // 直接走平台 API：4 参数版本会同时写入 dataSync 类型，系统任务管理器/超时策略才认得出
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure {
            app.lumen.player.util.Logx.w("LumenDownloads", "startForeground 失败: " + it.message)
            stopSelf()
        }
    }

    private fun buildNotification(active: List<DownloadEntry>): Notification {
        val known = active.all { it.bytesTotal > 0L }
        val total = active.sumOf { if (it.bytesTotal > 0L) it.bytesTotal else 0L }
        val done = active.sumOf {
            if (it.bytesTotal > 0L) it.bytesDownloaded.coerceAtMost(it.bytesTotal) else 0L
        }
        val percent = if (known && total > 0L) ((done * 100L) / total).toInt().coerceIn(0, 100) else 0
        val text = if (known) {
            L10n.tf(
                active.size.toString() + " 首 · " + percent + "%",
                active.size.toString() + " tracks · " + percent + "%",
            )
        } else {
            L10n.tf(active.size.toString() + " 首", active.size.toString() + " tracks")
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent().setClassName(this, "app.lumen.player.MainActivity").apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(L10n.t("正在下载歌曲"))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setProgress(100, percent, !known)
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }

    override fun onBind(intent: Intent?): android.os.IBinder? = null

    private fun createChannel() = ensureChannel(this)

    override fun onDestroy() {
        observer?.cancel()
        observer = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        internal const val CHANNEL = "lumen_downloads"
        private const val NOTIFICATION_ID = 1002

        /** 下载通知渠道（服务与 WorkManager 恢复 worker 共用）。 */
        internal fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, L10n.t("下载"), NotificationManager.IMPORTANCE_LOW).apply {
                        description = L10n.tf("显示歌曲下载进度", "Shows song download progress")
                        setShowBadge(false)
                        enableVibration(false)
                    },
                )
            }
        }

        fun start(ctx: Context) {
            runCatching { ctx.startService(Intent(ctx, DownloadService::class.java)) }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, DownloadService::class.java)) }
        }
    }
}
