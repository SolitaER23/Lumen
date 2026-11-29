package app.lumen.player.ui

import android.app.Activity
import android.os.Build
import android.view.View

/**
 * 120 Hz 窗口帧率请求。
 *
 * Android 15（API 35）起，`WindowManager.LayoutParams.preferredRefreshRate` 只是一个
 * 历史遗留字段；决定整屏刷新率的是窗口的 frame-rate vote。系统默认给普通应用投
 * NORMAL（60），只写旧字段的结果是：SurfaceFlinger 里图层确实写着 120，但
 * `DisplayModeSpecs.appRequest` 仍是 60，面板停在 60Hz —— 应用里所有动画都只有 60fps。
 *
 * API 35+ 用 `View.setRequestedFrameRate`（推荐 API）把窗口投票改成 120；
 * API 21–34 继续用 `preferredRefreshRate`，那边它仍然有效。
 */
internal object HighRefreshRate {
    const val TARGET_HZ = 120f

    /** 窗口可见时调用：把应用自己的帧率投票设为目标刷新率。 */
    fun request(activity: Activity) {
        val window = activity.window
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            // DecorView 是窗口根，帧率偏好对整棵 View 树生效。
            window.decorView.setRequestedFrameRate(TARGET_HZ)
            // 触摸 / 滑动一开始就升到最高刷新率，不等系统先判断"内容在动"。
            window.setFrameRateBoostOnTouchEnabled(true)
        } else {
            window.attributes = window.attributes.apply { preferredRefreshRate = TARGET_HZ }
        }
    }

    /** 窗口不可见时调用：撤掉 120 投票，避免后台窗口继续把面板顶在高刷。 */
    fun release(activity: Activity) {
        val window = activity.window
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            window.decorView.setRequestedFrameRate(
                View.REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE,
            )
        } else {
            window.attributes = window.attributes.apply { preferredRefreshRate = 0f }
        }
    }
}
