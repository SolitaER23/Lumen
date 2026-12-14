# Lumen

Android 上的自托管音乐播放器：**Kotlin + Jetpack Compose**，通过 Subsonic / OpenSubsonic 协议连接 Navidrome。

- 参考设备：Pixel 10a（120Hz），`minSdk 26` / `compileSdk 37` / `targetSdk 37`（Android 17），只构建 `arm64-v8a`
- 应用不收集分析数据，曲库、账号与播放记录都保存在设备本地

## 特别提示

**本项目完全由 AI 开发**：DeepSeek Harness + DeepSeek-V4.1-Flash，**0 行人工手写代码、0 次人工代码审查**。
项目作者本人不会编程——需求由作者提出，编码、调试、重构与文档全部由模型完成，作者只负责试用成品与反馈问题。

因此请把这里的代码当作**未经人工复核的 AI 产物**看待：架构取舍、边界条件与安全性都来自模型输出。
欢迎按 MIT 许可自行审计、fork 与修正。

## 功能

- **首页**：专辑 / 艺人两个分区；专辑多碟分页
- **播放页**：歌词（逐行滚动、可点按跳转）、播放模式（列表 / 单曲 / 随机）；
  点歌词按钮进入**全屏歌词**（Apple Music 风格：当前行放大高亮、换行整块平滑上移、上下边缘渐隐，点行跳转）；
  服务端支持 OpenSubsonic songLyrics v2 时自动按 **逐字** 显示（enhanced=true 的 cueLine）
- **多账号**：设置里保存多个 Navidrome 账号并切换，密码与令牌使用 Android Keystore 加密
- **Navidrome Stat**：可选接入，展示播放统计
- **交互**：封面是贯穿首页卡片 → 专辑页 hero → 播放页的同一个共享元素，返回时原路飞回（对称、无闪跳）；
  全应用只有一层背景，页面不再各自绘制底色；从入口展开、切歌淡入淡出、首页二次返回确认
- **120Hz**：Android 15+ 上通过 `View.setRequestedFrameRate` 向系统投 120 票，
  页面转场、共享封面、滚动、全屏歌词与背景动效按 120fps 渲染（受系统「流畅画面」开关约束，
  旧系统自动回退 `preferredRefreshRate`）
- **缓存**：在线播放的流缓存、封面缓存与歌词缓存，可在设置里分别清理

## 已移除的端侧模型功能

2026-11-26 起，端侧 CLAP 音频模型、心情分析、氛围电台、情绪配色与音色搜索已从应用移除，应用只保留听歌相关功能。
被移除的代码、模型权重、测试与文档已从 Git 仓库移出，保存在项目目录之外的本地归档中（未纳入版本控制）。

## 技术栈

| 层 | 选型 |
| --- | --- |
| UI | Jetpack Compose（BOM 2026.11.01）+ Material 3 Expressive（`MaterialExpressiveTheme` + `MotionScheme.expressive()`） |
| 图标 | `io.github.p2o51:yoin-symbols` 0.2.0 |
| 音频 | Media3 ExoPlayer 1.11.1（磁盘缓存 + 解码失败自动转码兜底） |
| 网络 | OkHttp 5.5.1 + Retrofit 3.0.0 + Gson 2.15.0（Subsonic token + salt 认证） |
| 图片 | Coil 3.6.3（coil-compose + coil-network-okhttp）+ Material Color Utilities 封面取色 |
| 构建 | Gradle 9.9.2（Wrapper）+ AGP 9.5.2 + Kotlin 2.4.21 |

## 首次启动

首次打开会先显示用户协议与隐私条款确认，同意后进入 5 页功能引导（连接曲库、查找内容、播放控制、个性化、本机隐私），可跳过或逐步查看；完成后可在「设置 → 关于 → 使用引导」重新查看。

不同意条款时可直接退出，应用不会进入登录或处理账号数据。

## 语言

设置 → 语言 可切换「跟随系统 / 中文 / English」；文案集中在 `util/L10n.kt`，英文缺失时回退中文。

## 安装与更新（终端用户）

- 支持 Android 8.0+、**arm64-v8a**；32 位设备无法安装；
- 从 [GitHub Releases](https://github.com/SolitaER23/Lumen/releases) 下载 APK，需允许“安装未知应用”；
- 新版本必须使用同一签名证书覆盖安装；正式证书与早期 debug 测试版不能互相覆盖；
- 卸载会删除本机账号、播放历史、统计与缓存（应用不启用云备份）；
- 详细步骤、校验方式与故障排查见 [docs/user-guide.md](docs/user-guide.md) 与 [docs/distribution.md](docs/distribution.md)。

## 隐私与支持

- [隐私条款](docs/privacy-policy.md)
- [用户协议](docs/terms-of-service.md)
- 条款与协议的**在线版本尚未上线**：目前无法上线，也不计划上线；以仓库内 `docs/` 的文本与应用内条款页为准
- 问题反馈：**bilibili@晓月枫**，[B 站主页](https://space.bilibili.com/20567705)
- 设置 → 问题反馈 →「复制诊断信息」可生成脱敏信息

## 关键附件

当前正式直发版本：**0.99.0 / versionCode 239**

- [分发包与校验说明](docs/distribution.md)
- [用户指南](docs/user-guide.md)
- [隐私条款](docs/privacy-policy.md)
- [用户协议](docs/terms-of-service.md)
- [优化路线图](docs/roadmap.md)（P0–P3 可执行清单，完成一项打勾）
- [兼容性说明](docs/compatibility.md)
- [Release CI](.github/workflows/release.yml)
- 官方更新渠道：[GitHub Releases](https://github.com/SolitaER23/Lumen/releases)（应用内「设置 → 关于 → 检查更新」直达）
- 分发包：`dist/Lumen-0.99.0.apk`、`dist/SHA256SUMS.txt`
- 发布后同步元数据：`python scripts/update-release-metadata.py`

## 构建

需要 JDK 17 与 Android SDK 37（platform **37.2**，Compose 1.13 要求 compileSdk ≥ 37.1）：

```bash
cd android
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Windows 下把 `./gradlew` 换成 `gradlew.bat`。

> Release 构建只接受正式证书；缺少密钥时生成的是 **unsigned APK**，不再回退 debug 签名。
> 签名材料**不在仓库内**：默认读取 `~/.lumen/keystore.properties`（同目录放 `.jks`），CI 用环境变量
> `LUMEN_KEYSTORE_FILE`、`LUMEN_KEYSTORE_PASSWORD`、`LUMEN_KEY_ALIAS`、`LUMEN_KEY_PASSWORD`。
> 仓库内残留的 `keystore.properties` 仅作兼容回退并会打印告警；`scripts/check-secrets.ps1` 可校验。

## 测试

```bash
cd android
./gradlew :app:testDebugUnitTest
```

目前覆盖 URL 构造、专辑排序、队列索引等纯逻辑。

## 目录

```
android/app/src/main/java/app/lumen/player/
  MainActivity.kt        应用壳、导航与页面装配
  data/                  配置/账号、Subsonic、缓存、统计
  playback/              ExoPlayer、在线播放缓存与播放状态
  ui/                    各页面与主题/背景组件
android/app/src/main/assets/
  licenses/              第三方许可全文
```

## 贡献与安全

- 提交前请阅读 [CONTRIBUTING.md](CONTRIBUTING.md)
- 安全问题请按 [SECURITY.md](SECURITY.md) 私下报告
- 用户安装/更新/卸载与常见问题见 [docs/user-guide.md](docs/user-guide.md)
- 直发版本、签名指纹与 SHA-256 见 [docs/distribution.md](docs/distribution.md)
- 第三方组件与许可见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)

## 许可

Lumen 以 **MIT License** 发布，见 [LICENSE](LICENSE)。

Navidrome（GPL-3.0）与 Navidrome Stat（MIT）仅通过网络协议对接，代码未打包进本应用。
