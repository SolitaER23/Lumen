package app.lumen.player.downloads

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.lumen.player.data.SettingsStore
import app.lumen.player.data.SubsonicClient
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
        Downloads.resume(ctx, SubsonicClient(cfg))
        val done = withTimeoutOrNull(MAX_WAIT_MS) {
            Downloads.entries.first { !DownloadLogic.hasPendingWork(it, scope) }
            true
        } ?: false
        // 仍未跑完（下载超过单次上限 / 网络抖动）：交给 WorkManager 退避重试
        return if (done) Result.success() else Result.retry()
    }

    private companion object {
        const val MAX_WAIT_MS = 8 * 60 * 1000L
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
