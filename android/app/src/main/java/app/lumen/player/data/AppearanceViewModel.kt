package app.lumen.player.data

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 外观相关设置的单一来源：对比度 / 主题模式 / 配色风格 / AMOLED / 渐变 / Material You /
 * 触感 / 播放淡入淡出 / 专辑锁色。
 *
 * 每个 setter 同时更新 StateFlow（界面立刻响应）与落盘（[Appearance]），
 * 主题计算与设置页读同一份 StateFlow，不再各自 remember 一份。
 */
class AppearanceViewModel(application: Application) : AndroidViewModel(application) {
    private val app: Application get() = getApplication()

    private val _contrast = MutableStateFlow(Appearance.contrast(app))
    val contrast: StateFlow<Float> = _contrast
    fun setContrast(value: Float) {
        _contrast.value = value
        Appearance.setContrast(app, value)
    }

    private val _themeMode = MutableStateFlow(Appearance.themeMode(app))
    val themeMode: StateFlow<String> = _themeMode
    fun setThemeMode(value: String) {
        _themeMode.value = value
        Appearance.setThemeMode(app, value)
    }

    private val _paletteStyle = MutableStateFlow(Appearance.paletteStyle(app))
    val paletteStyle: StateFlow<String> = _paletteStyle
    fun setPaletteStyle(value: String) {
        _paletteStyle.value = value
        Appearance.setPaletteStyle(app, value)
    }

    private val _amoled = MutableStateFlow(Appearance.amoled(app))
    val amoled: StateFlow<Boolean> = _amoled
    fun setAmoled(value: Boolean) {
        _amoled.value = value
        Appearance.setAmoled(app, value)
    }

    private val _gradientTheme = MutableStateFlow(Appearance.gradientTheme(app))
    val gradientTheme: StateFlow<Boolean> = _gradientTheme
    fun setGradientTheme(value: Boolean) {
        _gradientTheme.value = value
        Appearance.setGradientTheme(app, value)
    }

    private val _materialYou = MutableStateFlow(Appearance.materialYou(app))
    val materialYou: StateFlow<Boolean> = _materialYou
    fun setMaterialYou(value: Boolean) {
        _materialYou.value = value
        Appearance.setMaterialYou(app, value)
    }

    private val _pinnedAlbumId = MutableStateFlow(Appearance.pinnedAlbum(app))
    val pinnedAlbumId: StateFlow<String?> = _pinnedAlbumId

    /** 锁定当前专辑的取色方案（色值由调用方按当前主题取）。 */
    fun pinColor(albumId: String, colors: List<Int>) {
        Appearance.setPinned(app, albumId, colors)
        _pinnedAlbumId.value = albumId
    }

    fun unpinColor() {
        Appearance.clearPinned(app)
        _pinnedAlbumId.value = null
    }

    private val _haptics = MutableStateFlow(Appearance.haptics(app))
    val haptics: StateFlow<Boolean> = _haptics
    fun setHaptics(value: Boolean) {
        _haptics.value = value
        Appearance.setHaptics(app, value)
    }

    private val _fadeMs = MutableStateFlow(Appearance.fadeMs(app))
    val fadeMs: StateFlow<Long> = _fadeMs
    fun setFadeMs(value: Long) {
        _fadeMs.value = value
        Appearance.setFadeMs(app, value)
    }
}
