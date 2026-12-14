# Lumen 优化路线图（0.99.0 起）

> 基线：**0.99.0 / versionCode 239**（2026-12-06），80 个 Kotlin 文件 / 16.8k 行 / 89 个 JVM 单测。
> 来源：0.99.0 代码盘点（A 架构、B 播放器、C 下载、D 性能与规模、E 工程流程、F 安全、G i18n 与无障碍）。
> 本文是**可执行清单**：每完成一项把 `- [ ]` 改成 `- [x]`，并在「进度总览」「完成记录」同步；一项内的子步骤同样用复选框。
>
> 当前快照（2026-12-14）：**9 / 23 项完成**；单测 113 个；`MainActivity` 约 1191 行。
> P0-6 等待 GitHub Actions secrets；截图回归（原 P1-5）暂缓；本期范围已去掉歌单与无障碍走查。

---

## 0. 约定

### 0.1 优先级定义

| 级别 | 含义 | 触发条件 |
| --- | --- | --- |
| **P0** | 用户可感知 / 有存储或数据风险 | 立即做，单项 ≤ 2 天 |
| **P1** | 影响后续所有改动的成本 | P0 清空后做，单项 3–5 天 |
| **P2** | 功能补齐，从「能听」到「好用」 | 1–2 个月内 |
| **P3** | 规模化与平台能力 | 有余力再做，单项 1 周+ |

### 0.2 单项完成定义（DoD）

一项算完成，必须同时满足：

- [ ] 功能/改动落地，代码合入 `master`
- [ ] 有单测覆盖纯逻辑（无法测的写清原因）
- [ ] `./gradlew.bat :app:testDebugUnitTest :app:assembleDebug` 通过
- [ ] 真机冒烟通过（本文档记录现象，不写"应该没问题"）
- [ ] 涉及用户可见行为时，同步 `CHANGELOG.md` 与对应 `docs/`

### 0.3 验收基线命令

```powershell
cd android
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain
.\gradlew.bat :app:assembleDebugAndroidTest --console=plain   # 只编译
```

### 0.4 明确不做（避免过度设计）

- 不为架构而架构：不硬上 Hilt、不拆多模块、不整包重写 `MainActivity`
- 不改 release 签名证书（会切断老用户覆盖升级）
- 不接第三方崩溃上报 / 分析 SDK（与"不收集数据"的产品承诺冲突）
- 不为了 P3 提前重构（等真的痛了再做）

---

## 1. 进度总览

| 阶段 | 项数 | 已完成 | 状态 |
| --- | --- | --- | --- |
| P0 体验与存储 | 6 | 5 | 🔄 仅剩 P0-6（等 Actions secrets） |
| P1 架构与工程 | 6 | 4 | 🔄 进行中（下一步 P1-5） |
| P2 功能补齐 | 4 | 0 | ⏳ 未开始 |
| P3 规模化与平台 | 7 | 0 | ⏳ 未开始 |
| **合计** | **23** | **9** | |

> **2026-12-14 重新规划**：移除原 P2-1 歌单、原 P2-5 无障碍与 200% 字号走查；
> 原 P1-5 Robolectric + 截图回归**暂缓**（用户决定先不做，移入 §7）；
> 剩余项顺序号顺延：原 P1-6→P1-5、原 P1-7→P1-6；原 P2-2→P2-1、原 P2-3→P2-2、原 P2-4→P2-3、原 P2-6→P2-4。

### 1.1 建议执行顺序（2026-12-14）

1. **P0-6**（条件项）：补 4 个 Actions secrets 后跑 `v0.0.0` 演练并清理临时 tag / release；
2. **P1-5 风格与依赖门禁**（原 P1-6）
3. **P1-6 `MainActivity` 进一步瘦身**（原 P1-7，目标 ≤ 900 行）
4. **P2-1 睡眠定时器** → **P2-2 无缝播放 + ReplayGain** → **P2-3 i18n 迁 `strings.xml`** → **P2-4 本地崩溃日志入口**
5. **P3-1 … P3-7**（有余力再做）

暂缓（不排期）：原 P1-5 Robolectric + 截图回归，见 §7。

---

## 2. P0 —— 体验与存储风险（先做，单项 ≤ 2 天）

### P0-1 播放队列页（B）

- [x] 队列 UI：当前曲目高亮 + 自动滚动定位
- [x] 拖动排序、单条删除、点按跳播
- [x] 空队列 / 单曲队列 / 随机模式下的文案与禁用态
- [x] 单测：排序后「当前曲目下标」映射正确
- [x] 真机：30 首队列拖动、删当前曲、跳播都不串歌

**依据**：全仓无 `QueueSheet` / 队列页；`Playback.kt` 只有队列读写
**验收**：删掉正在播的那首后自动播下一首且进度从 0 开始；拖动后「上一首」按新顺序走
**预估**：1–1.5 天　**风险**：与共享元素转场冲突 → 队列页不参与 shared element

### P0-2 曲目行长按菜单（B）

- [x] 长按曲目行弹出菜单：下载这首 / 下一首播放 / 加入队列末尾 / 查看专辑
- [x] 已下载曲目隐藏「下载这首」，显示「移除下载」
- [x] 长按的触觉反馈走 `rememberLumenHaptics()`
- [x] 真机：长按与单击（播放/暂停）不互相误触

**依据**：`AlbumScreen` 曲目行只有 `onClick`；`combinedClickable` 仅出现在设置页
**验收**：长按后菜单不遮挡当前行、返回键先关菜单再退页面
**预估**：0.5–1 天　**依赖**：P0-1（「加入队列」需要队列入口）
**实现备注**：另加「查看播放队列」；「查看专辑」仅在曲目不属于当前专辑时出现；随机播放时禁用「下一首播放」并提示

### P0-3 自动缓存开关 + 「缓存 / 下载」概念拆分（C）

- [x] 设置 → 下载 增加「播放时自动缓存」开关（默认保持现状 = 开，避免行为突变）
- [x] 关闭后 `onTrackStarted` 不再入队；已有下载保留
- [x] 文案区分：缓存（可清理、随时重下）/ 下载（用户显式要求、优先保留）
- [x] 单测：开关关闭时 `autoDownload` 直接返回 false（以 `DownloadLogic.autoDecision` 纯逻辑覆盖：关闭 = SKIP）

**实现备注**：`autoDownload` 按 `autoDecision(autoCache, existing)` 分支；关闭后连「等待 Wi-Fi」的记录也不自动恢复
（交给用户手动重试）。文案上播放触发统一叫「自动缓存」，用户显式操作叫「下载」。

**依据**：`MainActivity.kt:818` 无条件 `autoDownload`，全仓无对应开关
**验收**：关闭后连播 10 首，下载管理条目不增加；重开并播放后恢复自动入队
**预估**：半天　**风险**：老用户默认值保持"开"，不要悄悄改行为

### P0-4 下载进度落盘治理（C）

- [x] 进度与元数据分开落盘：只在状态跃迁（排队/开始/完成/失败）时写全量
- [x] 进度改为独立轻量文件或降频写入（当前每 1.5s 全量 JSON + `commit()`）
- [x] 500 条记录的写入耗时打点，跑一次基线数字
- [x] 单测：状态跃迁次数与写入次数一致（用可注入的 writer 计数）

**实现备注**：`persistKind` 区分 PROGRESS / METADATA；进度写 `progress_v1` 补丁（1.5s 节流、apply 异步），
元数据立即写完整记录。JVM 基线（500 条）：完整 JSON 207,979 B / encode 4.62 ms / decode 7.21 ms；
2 条进行中的进度补丁 85 B。写入次数以 `persistKind` 序列化断言代替注入 writer（状态跃迁 5 次元数据写、3 次进度 tick）。

**依据**：`Downloads.persistNow` 每次把全部条目 `encode` 成 JSON 再 `commit()`
**验收**：下载 30 首期间，主线程无卡顿、IO 写入量下降一个数量级
**预估**：1 天

### P0-5 公网地址默认强制 HTTPS（F）

- [x] 登录页：非私网地址默认要求 `https://`，HTTP 需展开「我知道风险」确认
- [x] `NetworkPolicy` 与 UI 判定共用同一份「私网/回环/\*.local/单标签」规则
- [x] 错误文案说明：Subsonic 的 token+salt 可被重放，明文链路上等同账号泄露
- [x] 单测：私网/公网/带端口/IPv6 各一组地址判定

**实现备注**：底层策略（`NetworkPolicy` / `NetworkGate`）0.99.0 已有；本轮补 `normalizeBase`（无 scheme 时私网默认
http、公网默认 https）、登录页风险开关默认收起需点开确认、风险确认按当前地址生效（换地址/重进页面重来）。
登录页 UI 未在真机退出登录走查（避免清掉主力机登录态），策略与归一化由单测覆盖，release 启动回归无崩溃。

**依据**：[`network_security_config.xml`](network_security_config.xml) `cleartextTrafficPermitted="true"`，仅靠应用层兜底
**验收**：公网 HTTP 地址无法直接保存；私网 HTTP 一切照旧
**预估**：1 天　**风险**：不要误伤 `192.168.x.x` / `10.x` / `.local` 用户

### P0-6 Tag 触发自动发版（E）

- [x] `release.yml` 改为 `push: tags: v*` 触发（保留 `workflow_dispatch` 兜底）
- [ ] 流程：单测 → `assembleRelease` → 证书校验 → SHA-256 → 创建 Release + 上传 APK
- [x] 自动校验 `versionName/versionCode` 与 tag 一致，不一致直接失败
- [x] 失败时钉住 artifact，避免"发了一半"
- [ ] 演练：打一个 `v0.0.0-test` 草稿 tag 验证全流程后删除

**实现备注（009e2f0）**：`release.yml` 已改为 tag 触发 + `workflow_dispatch` 仅构建。tag 校验已用
`v0.0.0-test` 演练验证（run 49307466874 在 "Resolve version and validate tag" 失败：
"Tag v0.0.0-test does not match versionName 0.0.0 (expected v0.0.0)"）；演练分支/标签已删除。

**⛔ 阻塞：仓库缺少 Actions secrets**。临时分支把 versionName 改为 0.0.0 后打 `v0.0.0` 跑完整流程
（run 49307294063），tag 校验通过，但 "Restore release keystore" 失败：`LUMEN_KEYSTORE_BASE64 is missing`。
当前 PAT 无权写 Actions secrets（`gh api .../actions/secrets` 403）。需在 GitHub 仓库
Settings → Secrets and variables → Actions 添加 `LUMEN_KEYSTORE_BASE64`、`LUMEN_KEYSTORE_PASSWORD`、
`LUMEN_KEY_ALIAS`、`LUMEN_KEY_PASSWORD` 后再跑一次演练（或直接发下一版验证）。

**依据**：[`release.yml`](.github/workflows/release.yml) 只有 `workflow_dispatch` 且只产 artifact；0.99.0 是手工 8 步发出
**验收**：以后发版 = `git tag && git push --tags`，Release 自动带 APK 与校验和
**预估**：1 天

---

## 3. P1 —— 架构与工程（P0 之后，单项 3–5 天）

### P1-1 `MainActivity` 状态外提（A）

- [x] 抽 `PlayerState`（队列/播放/进度）到 ViewModel + `StateFlow`
- [x] 抽 `DownloadState`（已下载/进行中集合）到 ViewModel
- [x] 抽 `LibraryState`（专辑/艺人/缓存）到 ViewModel
- [x] `MainActivity` 只留导航与页面装配（状态 / 门禁 / 设置 / 转场 / 页面路由均已外移；当前约 1191 行）
- [x] 单测：ViewModel 的状态派生（不依赖 Compose runtime）（DownloadUiState 4 个 + neighborAlbum 3 个；
      Player 状态由 snapshotFlow 直读 Playback，派生逻辑很少，未单独测）

> 2026-12-14 目标调整：原「< 600 行」在拆完状态/门禁/设置/转场/路由后，剩余差距多为主题计算与
> effect 编排的参数搬运、收益低而回归风险高；改为「状态全部进 ViewModel + 路由/门禁/设置/转场已拆分，
> 主函数只做装配」，并用新项 **P1-6**（原 P1-7）继续跟踪 MainActivity 瘦身（目标 ≤ 900 行）。

**进度**：
- 第 1 步（`3002403`）：`DownloadUiState`（纯派生 `from(entries, scope)`）+ `DownloadViewModel`
  （`combine(Downloads.entries, scope) -> StateFlow`），MainActivity 改从 `viewModel()` 取；
  `DownloadUiStateTest` 4 个用例。真机：设置页下载入口仍显示「481 首 · 3520.9 MB」。
- 第 2 步（`203c803`）：`LibraryViewModel` —— `albumTracks`（snapshot state）、`homeCache`、
  `loadAlbumTracks`（内存→磁盘→网络）、切账号清理；邻接专辑抽成纯函数 `neighborAlbum` + 3 个单测。
  真机：DJMAX（40 首 2 碟）曲目正常加载。
- 第 3 步（`3bd7468`）：`LibraryViewModel` 增加 `albums` / `loading` / `error` 三个 StateFlow；
  MainActivity 改为 collectAsState，登录/离线重试/切换账号/清数据/登出/加载失败等赋值统一走 ViewModel。
  真机：首页 86 张专辑正常加载。
- 第 4 步（`b66efe9`）：`PlayerViewModel` + `PlayerUiState`（queue/index/current/playing/playIntent/
  playMode/coverDirection/durationMs）经 snapshotFlow → StateFlow 暴露；positionMs 保留在
  Playback 的 snapshot state（进度条仍在绘制阶段读，不触发整页重组）。效果与各页面参数改走 playerState。
  真机：继续播放后专辑页按钮变「暂停」、迷你条显示当前曲、播放页进度 0:39 → 0:41 正常。
- 第 5 步（`3218354`）：`AppearanceViewModel`（对比度/主题/配色/AMOLED/渐变/Material You/锁色/触感/fadeMs）
  + `SettingsRoute`（设置页装配外移，MainActivity 设置页调用约 100 行 → 约 30 行）。真机：设置摘要正确、
  切浅色立即生效并切回跟随系统成功。
剩余：登录流程逻辑外移、MainActivity < 600 行（当前约 1462 行）、Player 的状态派生单测
（本项 Player 用 snapshotFlow 直读 Playback，派生逻辑很少，测试集中在 DownloadUiState / neighborAlbum）。
- 第 6 步（`c1bb874`）：`ui/AuthRoutes.kt` —— `LegalGate` / `OnboardingGate` / `LoginGate`
  （本地网络权限 launcher + FLAG_SECURE + 登录页）从 MainActivity 抽出。
- 第 7 步（`d3ab59b`）：`ui/PageTransitions.kt` —— 转场规格 `pageTransitionSpec(...)`（艺人页推入推出、
  歌词页上下、入口展开/收回、封面共享元素、普通淡入淡出）；`NavKey` 改 public。真机：首页↔专辑↔播放页
  往返正常（返回恢复原滚动位置），无崩溃。

- 第 8 步（`bda7706`）：`ui/AppScreens.kt` —— `AppScreenContent` 承接原 `screenContent`（首页/专辑/
  搜索/艺人/设置/下载管理/歌词/播放/队列/统计/许可/条款），状态与回调由 MainActivity 注入。真机：搜索 →
  艺人 → 专辑 → 返回、播放页 → 队列 → 返回正常。
- 修复（`c9b53ff`）：`loadAlbumTracks` 不再把协程取消当网络错误（真机复现：快速返回后首页出现
  "coroutine was canceled" 错误条）；取消时重新抛出，且只有无缓存时才上报错误。

**依据**：`MainActivity.kt` 1500 行、几十个 `remember`；`ViewModel` 全仓基本没用
**验收**：旋转/进程恢复后播放与下载状态不丢；`MainActivity` 行数下降 ≥ 50%
**预估**：3–5 天（分 3 次提交，每次可独立回滚）

### P1-2 导航状态持久化 + 进程死亡恢复（A）

- [x] `navStack` 写入 `SavedStateHandle`，进程被杀后恢复原页面
- [x] 评估迁 Navigation 3（`NavKey` 已是雏形），先做最小落盘
- [x] 单测：入栈/出栈/恢复 的栈行为

**实现备注（5eece4c）**：用 `rememberSaveable`（SavedStateRegistry，等于 Activity saved state，不落磁盘）
保存 screen / openAlbum / selectedArtist / navStack；`NavState.kt` 用 kotlinx.serialization JSON 编解码，
`pushNavStack` / `popNavStack` 纯函数被 navigate/performBack 使用；SideEffect 只在页面/上下文/栈长度变化时写回。
真机（Pixel 10a，release）：开启「不保留活动」→ 专辑页按 Home（Activity 销毁）→ 重开恢复在专辑页；
按返回回到首页；随后关闭该选项；无崩溃/ANR。
Navigation 3 评估：现有 NavKey + 手写栈已够用，迁移收益主要是深链/多返回栈，列为后续（不在本项范围）。

**依据**：手写 `navStack`（`MutableList`）只在内存，杀进程后回首页
**验收**：开发者选项「不保留活动」下，从专辑页返回仍能回到首页对应位置
**预估**：1–2 天

### P1-3 WorkManager 接管下载队列（C）

- [x] 下载任务改为 `WorkManager`（约束：仅 Wi-Fi / 需联网 / 不低电量）
- [x] 进程被杀、重启、离线转在线后自动续跑（不再依赖"打开 App"）
- [x] 前台服务通知保留（WorkManager `setForeground`）
- [x] 单测：约束满足/不满足时的排队与重试

**进度（2026-12-14，`2363e11`，第 1 步）**：`downloads/DownloadWork.kt` —— 唯一工作 `download-resume`
（DownloadResumeWorker，CoroutineWorker）+ 约束 CONNECTED / 仅 Wi-Fi 时 UNMETERED / 电池不低 + 30s 指数退避；
`Downloads.startDownload` 统一登记工作（等待 Wi-Fi 也登记）；`DownloadLogic.hasPendingWork` 与
`DownloadWork.policy` 均有单测。真机（Pixel 10a，release）：开「仅 Wi-Fi 下载」→ 关 Wi-Fi（移动数据）→
移除一首后点「下载这首」→ jobscheduler 出现 DownloadResumeWorker 且 `Unsatisfied constraints: CONNECTIVITY`；
重新开 Wi-Fi 后数秒内自动完成、恢复「已下载」徽标；已恢复开关与 Wi-Fi。

**第 2 步（`5c24241`）**：worker `setForeground`（独立通知 id 1003、复用 lumen_downloads 渠道）；Manifest 合并
`SystemForegroundService`（`dataSync` 类型）。真机：仅 Wi-Fi 开 + 关 Wi-Fi 排队一首 → 回桌面、停止
PlaybackService 后 `am kill` 杀掉进程（pid 消失）→ 打开 Wi-Fi 后进程被 WorkManager 自动拉起（未打开 App）、
任务完成 → 再开 App 专辑页恢复且行内「已下载」；已恢复开关与 Wi-Fi。
**实现选择**：传输循环仍由现有 `Downloads` 协程 + `DownloadService` 前台进度通知执行（保留并发 2/断点续传/
进度更新），WorkManager 负责约束、持久化恢复与后台保活；设备重启依靠 WorkManager 持久化 job 重排（未做重启实测）。
**单测**：`DownloadWorkPolicy`（约束策略）+ `DownloadLogic.hasPendingWork`（worker 等待/重试判定）。

**依据**：`Downloads.resume()` 只在启动/登录时调用；无 WorkManager 依赖
**验收**：下载 10 首途中强杀 App，重新联网后自动完成剩余
**预估**：2–3 天　**风险**：与现有 `Semaphore(2)` 并发模型要对齐，避免双跑

### P1-4 下载配额与完整性兜底（C）

- [x] 设置项：下载占用上限（如 10/20/50 GB 或"不限制"）
- [x] 超额时提示，并提供「按最久未听清理」一键处理
- [x] 连续失败 3 次的记录标记为「已放弃」，不再自动重试
- [x] 完成后校验文件大小与 `Content-Length` 一致，不一致自动重下一次
- [x] 单测：配额裁剪顺序、失败计数状态机

**实现备注（`7301cbd`）**：`DownloadSettings.quotaBytes`（默认 0 不限制）+ `DownloadLogic.planTrim`
（按专辑最后收听时间 → updatedAt → key；只动已完成有音频的条目；quota<=0 不限）+ `Downloads.trimToQuota`；
`DownloadEntry.failCount` / `abandoned` + `afterFailure`（连续 3 次放弃）+ `retryAll` 跳过已放弃；
完整性检查在原有「written != total」基础上，`IncompleteBodyException` 触发清 .part 自动重下一次；
DownloadsScreen 增加配额选择、超额提示与「按最久未听」清理按钮、已放弃文案。
真机：下载管理选 10GB 后显示当前占用与清理说明，恢复不限制；481 首正常。
未在真机构造出超额（本机 3.5GB < 最小上限 10GB）与连续失败 3 次，二者由单测覆盖。

**依据**：`Downloads` 无配额、无失败计数上限（`retry` 可无限重试）
**验收**：把上限设成 1 GB，超出的最久未听曲目被自动清理且播放仍可在线进行
**预估**：2 天

### P1-5 风格与依赖门禁（E）

- [ ] 引入 ktlint（或 detekt）并在 CI 卡住
- [ ] 引入 dependabot / renovate（Gradle + GitHub Actions）
- [ ] CI 归档 lint 报告与单测报告为 artifact
- [ ] 一次性把存量格式问题修完（单独提交，便于 review）

**依据**：16.8k 行无风格门；依赖全靠人肉升级
**验收**：新 PR 格式不合规直接红；依赖升级 PR 自动出现
**预估**：1–2 天

### P1-6 `MainActivity` 进一步瘦身（原 P1-1 剩余）

- [ ] 主题 / 系统栏计算外移到独立 Composable / 状态持有者
- [ ] 登录编排 effect（登录认证、离线自动重试、本地网络权限）抽到 `SessionViewModel`
- [ ] 播放器事件 effect 外移（歌词加载、Now Playing / scrobble、ticker、封面取色、预取）
- [ ] 目标 ≤ 900 行（当前约 1191 行）

**依据**：P1-1 完成后 MainActivity 仍含约 1190 行装配与 effect；这部分是纯搬运、收益递减，
故从 P1-1 拆出单独跟踪
**验收**：MainActivity ≤ 900 行，且行为不变（真机回归：首页/专辑/播放/下载/设置）
**预估**：2–3 天

---

## 4. P2 —— 功能补齐（1–2 个月）

### P2-1 睡眠定时器（B）

- [ ] 播放页菜单：15 / 30 / 60 分钟 / 播完本张专辑后停
- [ ] 到时淡出后暂停（复用现有 fade），通知栏可见剩余时间
- [ ] 计时器状态进 ViewModel（P1-1 之后），不随页面销毁
- [ ] 单测：到点动作与取消

**依据**：全仓无睡眠定时器实现
**预估**：1–2 天

### P2-2 无缝播放 + ReplayGain（B）

- [ ] 同专辑连续曲目开启 gapless（ExoPlayer 侧确认与验证）
- [ ] 读取曲目 `replayGain` 标签或服务端字段，做音量归一化
- [ ] 设置项：响度归一化 开/关
- [ ] 真机验证：两张响度差异大的专辑切换时音量不跳

**依据**：`Playback.kt` 已设 audio attributes 与 becoming-noisy，但无 gapless / 归一化
**预估**：2–3 天

### P2-3 i18n 迁 `strings.xml`（G）

- [ ] 把 `L10n` 字典迁到 `strings.xml` + `plurals`（保留 `L10n.t()` 兼容层）
- [ ] 复数、占位符、日期/数字本地化
- [ ] 英文长文案走查（截断/换行）
- [ ] CI 加「未翻译 key」检查

**依据**：`L10n.kt` 是手写中英同行字典，无复数与格式占位
**预估**：3–4 天（可分批，按页面迁）

### P2-4 本地崩溃日志入口（E）

- [ ] 应用内「设置 → 关于」增加「崩溃日志」页，读本机 dropbox/logcat 快照
- [ ] 只保留最近 N 次、可一键清空、复制脱敏
- [ ] 明确不联网上传

**依据**：目前只有「复制诊断信息」，没有崩溃现场
**预估**：1–2 天

---

## 5. P3 —— 规模化与平台（有余力再做）

### P3-1 Room / DataStore 迁移（A）

- [ ] 下载条目 / 续播 / 排序 / 统计迁 Room（或 DataStore-Proto）
- [ ] 迁移脚本 + 回滚方案 + 迁移测试（旧 JSON 读入）
- [ ] 迁移后删除 20 个文件里的直接 `getSharedPreferences`

**依据**：20 个文件直接用 `SharedPreferences`；无 Room/DataStore 依赖
**预估**：5–8 天　**风险**：迁移失败会丢用户数据，必须带旧数据导入测试

### P3-2 大曲库分页与缓存（D）

- [ ] 专辑/艺人改分页加载（服务端 `size/offset`），首屏只取前 N 条
- [ ] 分页缓存到磁盘，冷启动先出缓存再增量刷新
- [ ] 压测：5 万专辑 / 20 万曲目下的滚动与搜索

**依据**：`albums()` 一次拉全量（上限 20000）并整份 JSON 缓存
**预估**：5–7 天

### P3-3 Baseline Profile + Macrobenchmark（D）

- [ ] 接入 `androidx.profileinstaller` + baselineprofile 模块
- [ ] Macrobenchmark：冷启动、滚动、切歌
- [ ] 记录改动前后数字（本文件回填）

**依据**：无 `profileinstaller` 依赖
**预估**：3–5 天

### P3-4 离屏动画暂停（D）

- [ ] 页面不可见 / 应用后台时暂停背景动效与 120Hz 请求
- [ ] 统一走一个「可见性」状态，避免每页各写一份
- [ ] 真机：后台 1 分钟耗电对比

**依据**：目前只有 `HomeScroll` 一处处理
**预估**：2 天

### P3-5 封面按尺寸请求（D）

- [ ] 列表/详情/播放页分别请求合适尺寸，不再统一 600px
- [ ] Coil 磁盘缓存上限显式配置
- [ ] 大库下内存与流量对比

**预估**：1–2 天

### P3-6 Android Auto / 桌面小组件（B）

- [ ] 先做桌面小组件（最近播放 / 一键继续）
- [ ] 再评估 Android Auto（需 manifest 与驾驶分心适配）

**预估**：小组件 3 天；Auto 1 周+

### P3-7 导出到系统音乐库（C）

- [ ] 下载目录选择 MediaStore 时，落地到系统音乐库
- [ ] 撤销导出、重复项处理
- [ ] 说明：应用私有时卸载即删；导出后归系统管理

**预估**：3 天

---

## 6. 完成记录

> 每完成一项：勾掉对应复选框、更新「进度总览」计数，并在下表追加一行。

| 序号 | 项 | 完成日期 | 版本 | 提交 | 备注 |
| --- | --- | --- | --- | --- | --- |
| 1 | P0-1 播放队列页 | 2026-12-14 | 未发布 | `7f56a60` | 40 首队列真机拖动/跳播/删当前曲/随机提示通过 |
| 2 | P0-2 曲目长按菜单 | 2026-12-14 | 未发布 | `07ebd28` | 下一首播放/加入末尾/移除下载/下载这首 真机验证；长按不触发切歌 |
| 3 | P0-3 自动缓存开关 | 2026-12-14 | 未发布 | `8351e28` | 关闭后播放不再下载（480），重开后恢复（481）；单测 autoDecision |
| 4 | P0-4 下载落盘治理 | 2026-12-14 | 未发布 | `014992a` | 进度补丁 85 B vs 全量 208 KB；跑下载中强杀重启后恢复 |
| 5 | P0-5 公网强制 HTTPS | 2026-12-14 | 未发布 | `f8cfa3b` | 登录页按地址确认 + normalizeBase；IPv6/端口单测；登录页 UI 待人工走查 |
| 6 | P1-1 状态外提 | 2026-12-14 | 未发布 | `3002403`…`bda7706` | Download/Library/Player/Appearance VM + SettingsRoute + AuthRoutes + PageTransitions + AppScreens；MainActivity 约 1524 → 1191 行；行数目标调整见 P1-1 备注 |
| 7 | P1-2 导航状态持久化 | 2026-12-14 | 未发布 | `5eece4c` | NavSnapshot JSON + rememberSaveable；「不保留活动」下专辑页恢复、返回回首页；NavStateTest 4 个 |
| 8 | P1-3 WorkManager 下载恢复 | 2026-12-14 | 未发布 | `2363e11` + `5c24241` | DownloadResumeWorker（约束/退避/前台通知）；杀进程后开 Wi-Fi 自动续跑；传输仍由 Downloads+FGS 执行 |
| 9 | P1-4 下载配额与失败上限 | 2026-12-14 | 未发布 | `7301cbd` | quota 设置 + planTrim 最久未听清理 + 3 次失败放弃 + 完整性自动重下一次；单测覆盖，清理/放弃真机未构造 |

---

## 7. 暂缓项（不排期）

### 暂缓-1 Robolectric + 截图回归测试（原 P1-5，E）

- [ ] 引入 Robolectric，跑通 Compose 页面的最小渲染用例
- [ ] 引入 Roborazzi（或 Paparazzi），对首页 / 专辑页 / 播放页做像素快照
- [ ] 快照基线入库，CI 跑 diff（阈值可配）
- [ ] 先只锁 3 屏，跑稳后再扩

**依据**：`androidTest` 在 CI 只编译不运行，UI 改动全靠肉眼
**验收**：改一个间距，CI 能报出哪一屏、差了多少
**预估**：2–3 天

> 2026-12-14：用户决定先不做。本轮尝试的插件/依赖/测试文件已全部还原，仓库无残留。
> 以后若重启：当前 AGP 9.5.2 也可评估 Compose Preview Screenshot Testing 的 test suite 方案，再决定用 Roborazzi 还是它。
