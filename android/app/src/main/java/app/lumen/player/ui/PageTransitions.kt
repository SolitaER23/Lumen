package app.lumen.player.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.ui.unit.IntOffset
import app.lumen.player.NavKey

/**
 * 页面切换转场（从 MainActivity 的 transitionSpec lambda 抽出）：
 * - 全屏歌词：上下滑动；艺人页：水平推入/推出；
 * - 从被点击的入口展开/收回（NavOriginStore 记录的原点与初始缩放）；
 * - 封面共享元素飞行（0..2 页）用 slow spatial 同长的淡入淡出；其余页面淡入淡出。
 *
 * 方向由导航动作决定的 navBack 传入（navigate = 进入，performBack = 返回）。
 */
fun pageTransitionSpec(
    from: NavKey,
    to: NavKey,
    navBack: Boolean,
    screenWidthPx: Float,
    screenHeightPx: Float,
    fadeSpec: FiniteAnimationSpec<Float>,
    fastEffectsSpec: FiniteAnimationSpec<Float>,
    slowSpatialSpec: FiniteAnimationSpec<Float>,
    spatialSpec: FiniteAnimationSpec<Float>,
    spatialSpecOffset: FiniteAnimationSpec<IntOffset>,
): ContentTransform {
    fun originKeyOf(k: NavKey): String? = when (k.screen) {
        // 专辑详情：封面用共享元素飞行，页面不再整体缩放
        5 -> k.artistId
        3 -> "settings"
        6 -> "search"
        7 -> "stats"
        else -> null
    }
    // 艺人页统一为水平推入/推出：从艺人列表(0)或搜索结果(6)进入时，
    // 艺人页从左侧飞入、来源页向右让位；返回时艺人页向左飞出、来源页从右侧回来。
    // 只覆盖 0/6 与 5 之间，5 ↔ 专辑详情(1) 仍走共享封面转场。
    val artistEnter = to.screen == 5 && (from.screen == 0 || from.screen == 6)
    val artistExit = from.screen == 5 && (to.screen == 0 || to.screen == 6)
    // 全屏歌词：从底部升起、返回时落回，和"展开一层"的语义一致
    val lyricsEnter = to.screen == 14
    val lyricsExit = from.screen == 14
    // 方向由导航动作决定：navigate() 是进入，performBack() 是返回。
    // 否则专辑页会错误地从首页入口的位置再"长"出来一次。
    val returning = navBack
    val key = if (returning) originKeyOf(from) else originKeyOf(to)
    val origin = NavOriginStore.transformOrigin(key, screenWidthPx, screenHeightPx)
    val startScale = NavOriginStore.initialScale(key, screenWidthPx)
    return if (lyricsEnter) {
        (
            fadeIn(fadeSpec) +
                slideInVertically(spatialSpecOffset) { it }
            ).togetherWith(
            fadeOut(fastEffectsSpec),
        )
    } else if (lyricsExit) {
        fadeIn(fadeSpec).togetherWith(
            slideOutVertically(spatialSpecOffset) { it } +
                fadeOut(fadeSpec),
        )
    } else if (artistEnter) {
        // 进入：艺人页从左侧 -全宽 推到 0，艺人列表/搜索页从 0 推到 +全宽。
        // 两页同一条 spatial token，接缝在同一进度重合，不会露出第三层。
        (
            slideInHorizontally(spatialSpecOffset) { -it }
                togetherWith
                slideOutHorizontally(spatialSpecOffset) { it }
            )
    } else if (artistExit) {
        // 返回：艺人页从 0 推到 -全宽，来源页从 +全宽 回到 0（T-024 逆向）。
        (
            slideInHorizontally(spatialSpecOffset) { it }
                togetherWith
                slideOutHorizontally(spatialSpecOffset) { -it }
            )
    } else if (origin != null) {
        if (returning) {
            fadeIn(fadeSpec).togetherWith(
                fadeOut(fadeSpec) +
                    scaleOut(
                        targetScale = startScale,
                        animationSpec = spatialSpec,
                        transformOrigin = origin,
                    ),
            )
        } else {
            (
                fadeIn(fadeSpec) +
                    scaleIn(
                        initialScale = startScale,
                        animationSpec = spatialSpec,
                        transformOrigin = origin,
                    )
                ).togetherWith(
                fadeOut(fadeSpec),
            )
        }
    } else {
        // 封面共享元素正在飞：页面淡入淡出必须和封面的空间动效同长。
        // 否则页面先淡完、共享元素被提前收掉，看起来就是"封面飞到一半消失"。
        val coverFlow = from.screen in 0..2 && to.screen in 0..2
        if (coverFlow) {
            // 封面飞行主导转场：
            // - 进入页用 slow spatial 淡入（和封面 bounds 同一套弹簧），
            //   页面内容跟着封面落位一起出现，不再"页面已经实心、封面还从
            //   下面飞过播放按钮/列表"（视觉切割）；
            // - 退出页 fast effects 快速淡出（无双影），再用一个不可见的
            //   2% scale 弹簧把旧页保留到封面落位，飞行的最后一段不会拆
            //   掉共享元素对端。
            fadeIn(slowSpatialSpec).togetherWith(
                fadeOut(fastEffectsSpec) +
                    scaleOut(
                        targetScale = 0.98f,
                        animationSpec = slowSpatialSpec,
                    ),
            )
        } else {
            fadeIn(fadeSpec).togetherWith(fadeOut(fadeSpec))
        }
    }
}
