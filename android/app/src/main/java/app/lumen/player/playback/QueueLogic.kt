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

/**
 * 曲目菜单「下一首播放 / 加入队列末尾」的规划结果。
 *
 * [removeAt] = -1 表示队列里没有同一首（直接插入）；否则先移除这个下标（去重，保证队列页的
 * key 唯一），再在 [insertAt] 插入。
 */
data class QueueInsert(val removeAt: Int, val insertAt: Int)

/**
 * 计算插入位置。[existing] 是同一首歌在队列中的下标（没有为 -1），[current] 是当前曲目下标。
 *
 * 返回 null 表示无需变更——要插入的正是正在播放的那首。
 * 随机播放时「下一首播放」没有确定语义，调用方（UI）应禁用该项，这里不区分播放模式。
 */
fun planInsert(size: Int, existing: Int, current: Int, nextAfterCurrent: Boolean): QueueInsert? {
    if (existing >= 0 && existing == current) return null
    val afterRemoveCurrent = if (existing in 0 until current) current - 1 else current
    val afterRemoveSize = if (existing >= 0) size - 1 else size
    val insertAt = if (nextAfterCurrent) {
        if (afterRemoveCurrent < 0) 0 else (afterRemoveCurrent + 1).coerceAtMost(afterRemoveSize)
    } else {
        afterRemoveSize
    }
    return QueueInsert(removeAt = existing, insertAt = insertAt)
}