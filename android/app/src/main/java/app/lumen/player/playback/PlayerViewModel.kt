package app.lumen.player.playback

import android.app.Application
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.lumen.player.data.Track
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * 播放器的低频界面状态：队列、当前曲目、播放/暂停意图、模式、封面方向、时长。
 *
 * 高频的 positionMs 刻意**不**放进来：进度条在绘制阶段直接读 [Playback.positionMs] 这个
 * Compose snapshot state（见各 positionProvider），避免每 250ms 触发整页重组。
 * 本类用 snapshotFlow 把 Playback 的 snapshot state 聚合成 StateFlow 供 UI collectAsState。
 */
data class PlayerUiState(
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
    val current: Track? = null,
    val playing: Boolean = false,
    val playIntent: Boolean = false,
    val playMode: PlayMode = PlayMode.LIST,
    val coverDirection: Int = 1,
    val durationMs: Long = 0L,
)

class PlayerViewModel(application: Application) : AndroidViewModel(application) {
    /** 全进程唯一播放器（Activity 与 PlaybackService 共用同一实例）。 */
    val playback: Playback = PlaybackEngine.get(application)

    val state: StateFlow<PlayerUiState> = snapshotFlow {
        PlayerUiState(
            queue = playback.queue,
            index = playback.index,
            current = playback.current,
            playing = playback.playing,
            playIntent = playback.playIntent,
            playMode = playback.playMode,
            coverDirection = playback.coverDirection,
            durationMs = playback.durationMs,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, PlayerUiState())
}
