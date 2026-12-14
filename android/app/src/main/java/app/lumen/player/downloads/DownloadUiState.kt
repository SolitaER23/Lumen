package app.lumen.player.downloads

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * 当前账号下的下载「结果型」状态：只包含影响 UI 的值（已下载/进行中集合、数量、占用），
 * 字节级进度仍在 [Downloads.entries] 里，不会把这几个值每 250ms 重新发一遍。
 *
 * 纯派生逻辑放在 [from] 里，JVM 单测直接验证（不依赖 Compose runtime / Android）。
 */
data class DownloadUiState(
    val downloadedTrackIds: Set<String> = emptySet(),
    val downloadingTrackIds: Set<String> = emptySet(),
    val downloadCount: Int = 0,
    val downloadBytes: Long = 0L,
) {
    companion object {
        val EMPTY = DownloadUiState()

        fun from(entries: List<DownloadEntry>, scope: String): DownloadUiState {
            val mine = entries.filter { it.scope == scope }
            return DownloadUiState(
                downloadedTrackIds = mine.filter { it.downloaded }.mapTo(HashSet()) { it.trackId },
                downloadingTrackIds = mine.filter { it.active && !it.waitingForWifi }
                    .mapTo(HashSet()) { it.trackId },
                downloadCount = mine.count { it.downloaded },
                downloadBytes = mine.sumOf { it.totalResourceBytes },
            )
        }
    }
}

/**
 * 下载界面状态的单一来源：把 [Downloads.entries] 与当前账号作用域组合成 [DownloadUiState]。
 * MainActivity 只负责在账号切换时 [setScope]；真正的派生逻辑在 [DownloadUiState.from]，可单测。
 */
class DownloadViewModel(application: Application) : AndroidViewModel(application) {
    private val scope = MutableStateFlow("")

    /** 登录/切换账号后更新作用域（来自 SettingsStore.identity 的哈希，不含服务器/用户名明文）。 */
    fun setScope(value: String) {
        if (scope.value != value) scope.value = value
    }

    val state: StateFlow<DownloadUiState> =
        combine(Downloads.entries, scope) { entries, currentScope ->
            DownloadUiState.from(entries, currentScope)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, DownloadUiState.EMPTY)
}
