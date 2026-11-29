package app.lumen.player.data

/**
 * 首页「专辑 / 艺人」排序的纯逻辑。
 *
 * 抽到 data 层的原因：
 * - 排序方式与方向要落盘并在页面切换 / 冷启动后恢复，存档的合法范围必须与这里的
 *   分支一一对应，UI 不能各自再写一份「有几项」；
 * - 排序规则能单测：换排序方式后列表到底按哪个字段排、非法存档是否回退默认，
 *   都可以在 JVM 测试里钉死，不需要起模拟器。
 *
 * 下标含义（按 tab 分开；**新选项只能往后加**，否则旧存档的含义会悄悄变掉）：
 * - 专辑：0 名称、1 发行年份、2 歌曲数量、3 艺人、4 最近添加；
 * - 艺人：0 名称、1 专辑数量。
 *
 * 方向单独存一个 boolean（true = 倒序）。每种排序方式有「自然方向」：
 * 名称 / 艺人升序，年份 / 歌曲数量 / 最近添加 / 专辑数量倒序——
 * 选到某个方式时方向默认回到它的自然方向，用户再手动切换。
 */
object HomeSort {
    const val TAB_ALBUMS = 0
    const val TAB_ARTISTS = 1

    /** 默认排序（名称）。存档缺失或越界时回退到它。 */
    const val DEFAULT = 0

    /** 排序菜单的项数：专辑 5 项、艺人 2 项。 */
    fun optionCount(tab: Int): Int = when (tab) {
        TAB_ARTISTS -> 2
        else -> 5
    }

    /**
     * 把存档 / 调用方给的排序下标收敛到当前 tab 的合法范围。
     *
     * 越界值（旧版本遗留、手改 prefs、以后缩减选项）一律回退默认，而不是 clamp 到
     * 最后一档：clamp 会让「备注里没选过的排序」看起来像用户选过的。
     */
    fun sanitize(tab: Int, mode: Int): Int =
        if (mode in 0 until optionCount(tab)) mode else DEFAULT

    /**
     * 该排序方式的自然方向（true = 倒序）。
     *
     * 选「发行年份」要看到最新的在前、选「歌曲数量」要看到最多的在前；
     * 「名称」「艺人」则是 A→Z 更自然。用户手动切换后以存档为准。
     */
    fun defaultDescending(tab: Int, mode: Int): Boolean = when (tab) {
        TAB_ARTISTS -> sanitize(TAB_ARTISTS, mode) == 1
        // 1 发行年份 / 2 歌曲数量 / 4 最近添加 默认倒序；0 名称 / 3 艺人 默认升序
        else -> sanitize(TAB_ALBUMS, mode).let { it == 1 || it == 2 || it == 4 }
    }

    /**
     * 专辑排序。
     *
     * 方向只作用于**主键**，同主键的项永远按名称升序：同一份曲库每次排出来的顺序
     * 完全一致，翻页 / 刷新 / 重组都不会出现「同年的几张专辑来回换位」。
     *
     * @param descending true = 倒序（名称 Z→A、年份新→旧、歌曲多→少、最近添加 新→旧）
     */
    fun albums(
        list: List<Album>,
        mode: Int,
        // 不给方向时用该方式的自然方向（年份默认最新在前），与升级前的行为一致
        descending: Boolean = defaultDescending(TAB_ALBUMS, mode),
    ): List<Album> =
        when (sanitize(TAB_ALBUMS, mode)) {
            1 -> sortedWithKey(list, descending, { it.name.lowercase() }) { it.year }
            2 -> sortedWithKey(list, descending, { it.name.lowercase() }) { it.songCount }
            3 -> sortedWithKey(list, descending, { it.name.lowercase() }) { it.artist.lowercase() }
            // created 为 0（服务器没给）视为最旧，同时按名称兜底
            4 -> sortedWithKey(list, descending, { it.name.lowercase() }) { it.created }
            else -> if (descending) list.sortedByDescending { it.name.lowercase() }
            else list.sortedBy { it.name.lowercase() }
        }

    fun artists(
        list: List<Artist>,
        mode: Int,
        descending: Boolean = defaultDescending(TAB_ARTISTS, mode),
    ): List<Artist> =
        when (sanitize(TAB_ARTISTS, mode)) {
            1 -> sortedWithKey(list, descending, { it.name.lowercase() }) { it.albumCount }
            else -> if (descending) list.sortedByDescending { it.name.lowercase() }
            else list.sortedBy { it.name.lowercase() }
        }

    /** 主键按方向排，主键相同时按名称升序（[tieBreak]）。 */
    private fun <T> sortedWithKey(
        list: List<T>,
        descending: Boolean,
        tieBreak: (T) -> String,
        key: (T) -> Comparable<*>?,
    ): List<T> {
        val primary = compareBy<T>(key)
        return list.sortedWith((if (descending) primary.reversed() else primary).thenBy(tieBreak))
    }
}
