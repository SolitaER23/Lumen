package app.lumen.player.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 背景相位（全局唯一）：缓慢漂移 + 呼吸。
 *
 * 关键点：**整个应用只有这一层背景**。页面自己不再画背景，所以页面切换时
 * 背景不会重新淡入、不会出现"两层不同亮度的底"这种视觉切割。
 */
class BackdropMotion(
    val drift: State<Float>,
    val breathe: State<Float>,
)

private class PhaseClock {
    private var elapsedMs = 0.0
    private var lastFrameNs = 0L

    var drift = 0f
        private set
    var breathe = BREATHE_MIN
        private set

    fun resume() {
        lastFrameNs = 0L
    }

    fun advance(frameNs: Long) {
        if (lastFrameNs != 0L) {
            elapsedMs += ((frameNs - lastFrameNs) / 1_000_000.0).coerceIn(0.0, MAX_STEP_MS)
        }
        lastFrameNs = frameNs
        drift = ((elapsedMs % DRIFT_PERIOD_MS) / DRIFT_PERIOD_MS * TWO_PI).toFloat()
        breathe = triangle(elapsedMs, BREATHE_PERIOD_MS, BREATHE_MIN, BREATHE_MAX)
    }

    private fun triangle(t: Double, periodMs: Double, from: Float, to: Float): Float {
        val half = ((t % (periodMs * 2)) / periodMs).toFloat()
        return if (half <= 1f) from + (to - from) * half else to - (to - from) * (half - 1f)
    }

    companion object {
        const val DRIFT_PERIOD_MS = 42_000.0
        const val BREATHE_PERIOD_MS = 13_000.0
        const val BREATHE_MIN = 0.85f
        const val BREATHE_MAX = 1.15f
        const val TWO_PI = 2 * Math.PI
        private const val MAX_STEP_MS = 64.0
    }
}

/**
 * 背景相位。
 *
 * @param active 是否推进。false 时连帧都不再申请（暂停 / 省电 / 关闭氛围动效），
 *   画面停在最后一帧，恢复时接着走，不会跳。
 */
@Composable
fun rememberBackdropMotion(active: Boolean = true): BackdropMotion {
    val drift = remember { mutableFloatStateOf(0f) }
    val breathe = remember { mutableFloatStateOf(PhaseClock.BREATHE_MIN) }
    val clock = remember { PhaseClock() }
    val running = active && AmbientFx.enabled

    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        clock.resume()
        while (true) {
            withFrameNanos { frameNs ->
                clock.advance(frameNs)
                drift.floatValue = clock.drift
                breathe.floatValue = clock.breathe
            }
        }
    }
    return BackdropMotion(drift, breathe)
}

/**
 * M3 Expressive 背景：以 `surface` 为底，叠一层封面主色的柔和环境光。
 *
 * 比旧版更克制（旧版 5 团光斑 + 高光呼吸，过曝且和内容抢注意力）：
 * 1 条竖向渐变（顶部来自封面色、向下淡出到 surface）+ 2 团极淡的径向光。
 * 文字对比度仍由 surface 保证，光斑只做"氛围"。
 *
 * 性能：这是一层**每一帧都在动**的全屏绘制，所以
 * - 用 [drawWithCache] 而不是 Canvas：尺寸/配色不变时，渐变与光团上色只建一次；
 * - 两团光用「一张共享的白色径向遮罩 + ColorFilter.tint」绘制：遮罩只烘焙一次，
 *   逐帧只改绘制矩形与 tint，避开了逐帧重算径向渐变（Pixel 10a 上实测掉到 ~95fps）；
 * - 相位只在绘制阶段读取（onDrawBehind 里），不会引起任何重组。
 */
@Composable
fun ExpressiveBackdrop(
    modifier: Modifier = Modifier,
    motion: BackdropMotion = rememberBackdropMotion(),
) {
    val scheme = MaterialTheme.colorScheme
    val base = scheme.surface
    val tint = scheme.primary
    val tint2 = scheme.tertiary

    Box(
        modifier
            .fillMaxSize()
            .drawWithCache {
                val topGradient = Brush.verticalGradient(
                    0f to tint.copy(alpha = 0.20f),
                    0.34f to tint.copy(alpha = 0.06f),
                    0.62f to Color.Transparent,
                    1f to Color.Transparent,
                )
                // 光团只烘焙一次「白色 → 透明」的遮罩，绘制时用 ColorFilter 上色：
                // 径向渐变每帧重算在 120Hz 下是实打实的成本（实测掉 ~15fps），
                // 而每个主题档位都新建一张位图会在切歌配色过渡时制造几十 MB 分配。
                // 一张共享遮罩 + 逐帧 tint，绘制成本接近一次纯色圆，且零位图分配。
                val blobTint = ColorFilter.tint(tint.copy(alpha = 0.10f))
                val blobTint2 = ColorFilter.tint(tint2.copy(alpha = 0.07f))
                onDrawBehind {
                    val w = size.width
                    val h = size.height
                    if (w <= 0f || h <= 0f) return@onDrawBehind
                    drawRect(base)
                    drawRect(topGradient)

                    val drift = motion.drift.value
                    val breathe = motion.breathe.value

                    fun blob(cx: Float, cy: Float, radius: Float, tintFilter: ColorFilter) {
                        if (radius <= 0f) return
                        val side = (radius * 2f).roundToInt()
                        if (side <= 0) return
                        drawImage(
                            image = BlobMask,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(BlobMask.width, BlobMask.height),
                            dstOffset = IntOffset((cx - radius).roundToInt(), (cy - radius).roundToInt()),
                            dstSize = IntSize(side, side),
                            colorFilter = tintFilter,
                            filterQuality = FilterQuality.Low,
                        )
                    }

                    blob(
                        cx = w * (0.16f + 0.06f * cos(drift)),
                        cy = h * (0.10f + 0.03f * sin(drift)),
                        radius = w * 1.15f * breathe,
                        tintFilter = blobTint,
                    )
                    blob(
                        cx = w * (0.92f + 0.05f * sin(drift * 0.8f)),
                        cy = h * (0.86f + 0.04f * cos(drift * 0.7f)),
                        radius = w * 1.05f * (1.6f - breathe * 0.6f),
                        tintFilter = blobTint2,
                    )
                }
            },
    )
}

/**
 * 光团遮罩：白色不透明圆心 → 透明边缘，全局只建一次（512²，约 1 MB）。
 *
 * 每个光团绘制时用 [ColorFilter.tint] 上色，因此换配色不需要重新烘焙位图。
 */
private val BlobMask: ImageBitmap by lazy { createBlobMask(512) }

private fun createBlobMask(size: Int): ImageBitmap {
    val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    val radius = size / 2f
    paint.shader = android.graphics.RadialGradient(
        radius,
        radius,
        radius,
        android.graphics.Color.WHITE,
        android.graphics.Color.TRANSPARENT,
        android.graphics.Shader.TileMode.CLAMP,
    )
    canvas.drawCircle(radius, radius, radius, paint)
    return bitmap.asImageBitmap()
}
