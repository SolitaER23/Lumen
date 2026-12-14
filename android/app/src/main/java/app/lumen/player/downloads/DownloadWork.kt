package app.lumen.player.downloads

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.lumen.player.data.SettingsStore
import app.lumen.player.data.SubsonicClient
import app.lumen.player.util.L10n
import app.lumen.player.util.Logx
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * WorkManager 下载恢复器（P1-3）：
 * - 下载本身仍由 [Downloads] 的协程执行、[DownloadService] 挂前台进度通知（用户可感知的立即下载）；
 * - WorkManager 负责「进程被杀 / 设备重启 / 离线转在线」后把排队任务重新拉起来，并在这段等待期间
 *   以 JobService 保活进程；网络约束由 WorkManager 承载（仅 Wi-Fi 下载时要求 UNMETERED）。
 * - 单次运行最多等 8 分钟；仍有未完成任务就让 WorkManager 指数退避重试（.part 续传照常）。
 */
class DownloadResumeWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        Downloads.init(ctx)
        val cfg = SettingsStore.load(ctx)
        if (!cfg.complete) return Result.success()
        val scope = Downloads.scope(ctx)
        // 没有待处理任务就安静结束（不无谓占用一次后台运行机会）
        if (!DownloadLogic.hasPendingWork(Downloads.entries.value, scope)) return Result.success()
        // 作为前台任务运行：被 WorkManager 从后台拉起时也显示通知，并避免后台启动前台服务受限
        runCatching { setForeground(foregroundInfo(ctx, scope)) }
            .onFailure { Logx.w("LumenDownloads", "WorkManager setForeground 失败: " + it.message) }
        Downloads.resume(ctx, SubsonicClient(cfg))
        val done = withTimeoutOrNull(MAX_WAIT_MS) {
            Downloads.entries.first { !DownloadLogic.hasPendingWork(it, scope) }
            true
        } ?: false
        // 仍未跑完（下载超过单次上限 / 网络抖动）：交给 WorkManager 退避重试
        return if (done) Result.success() else Result.retry()
    }

    /**
     * WorkManager 前台通知：与 DownloadService 共用 lumen_downloads 渠道，但用独立通知 id，
     * 避免与 DownloadService 的进度通知相互覆盖/提前移除。
     */
    private fun foregroundInfo(ctx: Context, scope: String): ForegroundInfo {
        DownloadService.ensureChannel(ctx)
        val pending = Downloads.entries.value.count { it.scope == scope && (it.active || it.waitingForWifi) }
        val open = PendingIntent.getActivity(
            ctx,
            0,
            Intent().setClassName(ctx, "app.lumen.player.MainActivity").apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(ctx, DownloadService.CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(L10n.t("正在下载歌曲"))
            .setContentText(L10n.tf(pending.toString() + " 首（后台恢复）", pending.toString() + " tracks (background resume)"))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setProgress(0, 0, true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private companion object {
        const val MAX_WAIT_MS = 8 * 60 * 1000L
        /** 独立于 DownloadService(1002) 的通知 id */
        const val NOTIFICATION_ID = 1003
    }
}

/** WorkManager 约束策略与入队（唯一工作名 download-resume）。 */
object DownloadWork {
    private const val UNIQUE = "download-resume"
    const val TAG = "download"

    /** 约束策略（纯数据，可单测）：必须有网；仅 Wi-Fi 模式下要求非计费网络；不低电量。 */
    data class Policy(val requiresNetwork: Boolean, val unmeteredOnly: Boolean, val requiresBatteryNotLow: Boolean)

    fun policy(wifiOnly: Boolean): Policy = Policy(
        requiresNetwork = true,
        unmeteredOnly = wifiOnly,
        requiresBatteryNotLow = true,
    )

    /** 有下载任务时登记恢复工作；已有未完成的同名工作则保持（KEEP）。 */
    fun enqueue(ctx: Context) {
        val app = ctx.applicationContext
        val p = policy(DownloadSettings.wifiOnly(app))
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (p.unmeteredOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(p.requiresBatteryNotLow)
            .build()
        val request = OneTimeWorkRequestBuilder<DownloadResumeWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        runCatching {
            WorkManager.getInstance(app).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.KEEP, request)
        }
    }
}
