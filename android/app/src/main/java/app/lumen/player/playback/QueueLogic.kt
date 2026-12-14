package app.lumen.player.playback

/** 队列索引的纯逻辑（不依赖 ExoPlayer，方便单测）。 */
fun nextIndex(size: Int, index: Int): Int {
    if (size <= 0) return 0
    if (index < 0) return 0
    return (index + 1).coerceAtMost(size - 1)
}

/**
 * 上一首：播放超过 3 秒时先回到本曲开头（和主流播放器一致），
 * 否则回上一首；已经在第一首就回到 0。
 */
fun prevIndex(size: Int, index: Int, positionMs: Long, restartAfterMs: Long = 3000L): Int {
    if (index <= 0) return 0
    return if (positionMs > restartAfterMs) index else index - 1
}

/**
 * 队列页拖动排序后，当前曲目（下标 [current]）的新下标。
 * 把第 [from] 首移到第 [to] 首：当前曲目被移走就跟着走，被跨过就顺移一格。
 */
fun indexAfterMove(current: Int, from: Int, to: Int): Int {
    if (from == to || current < 0) return current
    return when {
        current == from -> to
        from < to && current in (from + 1)..to -> current - 1
        from > to && current in to until from -> current + 1
        else -> current
    }
}

/**
 * 队列页移除第 [removed] 首后，当前曲目的新下标；被移除的正是当前曲目时返回它原来的位置
 * （后面的曲目顶上来，播下一首）。队列被清空返回 -1。
 */
fun indexAfterRemove(current: Int, removed: Int, sizeBefore: Int): Int {
    if (sizeBefore <= 1) return -1
    if (current < 0) return current
    return when {
        removed < current -> current - 1
        removed == current -> current.coerceAtMost(sizeBefore - 2)
        else -> current
    }
}