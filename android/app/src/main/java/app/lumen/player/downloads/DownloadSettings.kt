package app.lumen.player.downloads

import android.content.Context

/**
 * 下载偏好。
 *
 * 「仅 Wi-Fi 下载」默认关闭（与旧版下载功能一致），打开后自动下载在计费网络上
 * 会停在「等待 Wi-Fi」，而不是消耗流量；设置单独存盘，不被「清除本机数据」重置
 * （属于本机偏好，而非个人曲库数据）。
 */
object DownloadSettings {
    private const val PREFS = "lumen_download_settings"
    private const val KEY_WIFI_ONLY = "wifi_only"
    private const val KEY_AUTO_CACHE = "auto_cache"
    private const val KEY_QUOTA_BYTES = "quota_bytes"
    private const val KEY_TREE_URI = "download_tree_uri"
    private const val KEY_TREE_LABEL = "download_tree_label"

    fun wifiOnly(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_WIFI_ONLY, false)

    fun setWifiOnly(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_WIFI_ONLY, value)
            .apply()
    }

    /**
     * 播放时自动缓存：默认开（与旧版行为一致）。关闭后播放不再触发自动下载/恢复，
     * 只保留用户显式发起的下载；已有下载与等待中的任务不受影响。
     */
    fun autoCache(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_CACHE, true)

    fun setAutoCache(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_AUTO_CACHE, value)
            .apply()
    }

    /**
     * 下载占用上限（字节）。0 = 不限制（默认，保持旧行为）。
     * 只影响提示与「按最久未听清理」的裁剪规划，不会自动删除用户已下载的曲目。
     */
    fun quotaBytes(ctx: Context): Long =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_QUOTA_BYTES, 0L)

    fun setQuotaBytes(ctx: Context, value: Long) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_QUOTA_BYTES, value.coerceAtLeast(0L))
            .apply()
    }

    /** 用户自定义的下载目录树（SAF URI）；null/空 = 应用内部目录。 */
    fun treeUri(ctx: Context): String? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TREE_URI, null)
            ?.takeIf { it.isNotBlank() }

    /** 给 UI 显示的目录名（选择时记录；provider 可能改名，名称只用于说明）。 */
    fun treeLabel(ctx: Context): String? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TREE_LABEL, null)
            ?.takeIf { it.isNotBlank() }

    fun setTree(ctx: Context, uri: String, label: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_TREE_URI, uri)
            .putString(KEY_TREE_LABEL, label)
            .apply()
    }

    fun clearTree(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_TREE_URI)
            .remove(KEY_TREE_LABEL)
            .apply()
    }

    /** 选过外部目录且当前仍持有写权限；没选过时视为可用（内部目录永远可写）。 */
    fun treeUsable(ctx: Context): Boolean {
        val raw = treeUri(ctx) ?: return true
        return runCatching {
            ctx.contentResolver.persistedUriPermissions.any {
                it.uri.toString() == raw && it.isWritePermission
            }
        }.getOrDefault(false)
    }

    /** 新下载使用的存储根：外部目录可用时返回其 URI，否则回落到内部目录（空串）。 */
    fun newStorage(ctx: Context): String =
        treeUri(ctx)?.takeIf { treeUsable(ctx) } ?: ""
}