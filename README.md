# 崩铁住校生救星（M7AutoTimer）

「崩铁住校生救星」是一款轻量、零第三方依赖、完全离线的安卓自动化小工具：每天在你设定的时间，自动唤醒手机屏幕、打开「三月七小助手」（包名 `top.m7a`），并通过安卓**无障碍服务**自动点击首页的「开始日常 / 开始每日实训」按钮。

> A tiny, offline Android app that opens March7th Assistant (`top.m7a`) on a daily schedule and taps its start button via AccessibilityService.

- 包名：`com.m7auto.timer`
- 最低系统：Android 8.0（API 26），兼容 Android 14 / 15 / 16
- 安装包体积：约 80 KB（纯原生 Java 实现，无任何第三方依赖、无联网权限、无广告）
- 开源协议：MIT（与上游 `moesnow/March7thAssistant` 互不隶属，详见文末声明）

---

## 为什么需要它

《三月七小助手》安卓版（[m7a.top](https://m7a.top/)）本身不包含手机端定时唤醒功能。它的首页底部大按钮文字取决于「首页任务」的选择，通常是 `开始日常` 或 `开始每日实训`，点击开始运行后按钮会变成 `停止`。

本项目针对这个界面特征做了专门的适配和安全保护：

- **准点触发**：Android 12+ 优先使用 `AlarmManager.setExactAndAllowWhileIdle`；未授予精确闹钟权限时自动降级为 `setAlarmClock` 系统闹钟模式（同样精确到分钟，代价是状态栏多一个闹钟图标）。开机、修改时间/时区后自动重新排定。
- **拉起目标应用（多路兜底对抗国产 ROM 后台限制）**：
  1. `RunForegroundService`（`specialUse` 类型）持有 `WakeLock` 点亮屏幕；
  2. 有悬浮窗权限时挂一个 `1x1px` 的不可见触摸穿透浮层（满足 Android 15+ 可见浮层豁免条件），直接发起目标应用 `startActivity`；
  3. 同时发送高优先级全屏意图通知（Full-Screen Intent）并尝试拉起透明 `TrampolineActivity`（`showWhenLocked` / `turnScreenOn` / `requestDismissKeyguard`），一旦目标窗口在前台出现立即撤销兜底通知。
- **智能找按钮与安全防误停**（`AutoClickService`）：
  - 主动轮询 `getWindows()` 与 `rootInActiveWindow` 中属于 `top.m7a` 的窗口树，不依赖事件时序。
  - 先精确匹配关键词，再前缀匹配；同优先级下优先选择**屏幕位置最靠底部**的可点击按钮（首页大按钮固定在滚动区外底部）。
  - 任何包含 `停止 / 暂停 / 取消` 的节点永远排除，绝不会误点停止键；按钮处于 disabled（检查权限中）时不会强行点击，而是继续等待。
  - 若底部大按钮已经是 `停止`，判定「小助手已在运行」并直接视为成功返回，绝不乱点。
  - 若配置了「自动点首页标签」，长时间找不到开始按钮时会点击底部 `首页` 标签返回首页再重试（最多 2 次）。
  - 找不到目标按钮时给出可操作的诊断：识别 `去打开要做的事`（未选首页任务）或 `去完成授权`（Shizuku/权限未就绪）等典型文案，并记录当前页面可见文字到日志。
- **防重复执行**：内置 `START_NOT_STICKY` 防进程重建重跑、运行中互斥锁、点击后验证界面变化再决定是否补点，以及 5 分钟成功冷却期。

---

## 下载安装

前往本仓库的 **[Releases](../../releases/latest)** 页面下载最新的 APK 安装即可（GitHub 附件名不支持中文，Release 下载名为 `BengtieRescue.apk`，下载后可自行改名为 `崩铁住校生救星.apk`；安装到手机后桌面显示名称均为「崩铁住校生救星」）。

> 正式 Release 中的 APK 由维护者使用本地私钥签名（私钥不公开）。请认准 Releases 页面下载的 APK，以便后续版本直接覆盖更新而无需卸载。

---

## 第一次使用配置指南

### 1. 准备三月七小助手
1. 安装官方安卓版小助手（包名 `top.m7a`，要求 Android 10+ 64 位设备）。
2. 手动打开小助手，选好运行模式（免授权「网页版」或 Shizuku/Root「后台虚拟屏」），完成授权和云游戏登录。
3. 在首页选好「首页任务」（如 `日常` 或 `每日实训`），确认底部大按钮显示 `开始日常` 或 `开始每日实训`（如果显示 `去打开要做的事`，说明尚未选定任务）。

### 2. 开启本应用权限
在本应用首页「运行所需权限自检」卡片中逐项开启：
- **无障碍自动点击服务**：在系统无障碍列表中找到「崩铁住校生救星自动点击」并开启。
- **精确闹钟**（可选但推荐）：Android 12+ 允许精确闹钟。
- **悬浮窗权限**：防止安卓后台 Activity 启动限制（BAL）拦截小助手弹出。
- **通知权限**与**全屏通知权限**（Android 14+）：用于执行结果推送和息屏兜底拉起。
- **忽略电池优化**：避免 Doze 模式和省电策略延迟闹钟或杀掉服务。

### 3. 国产机额外注意（非常重要）
点击应用内的「打开自启动 / 后台运行设置」按钮跳转到对应厂商页面：
- **小米 / Redmi（MIUI / HyperOS）**：省电策略设为「无限制」、允许自启动；并在 `应用信息 → 权限管理 → 其他权限` 中允许 **「后台弹出界面」**。不开启「后台弹出界面」，系统可能静默拦截拉起小助手的请求。
- **OPPO / 一加 / 真我（ColorOS）**：开启自启动、允许后台活动；如点击被拦截，可在开发者选项开启「禁止权限监控 / 禁用系统优化」。
- **vivo / iQOO（OriginOS）**：允许后台高耗电、自启动与后台弹出。
- **荣耀 / 华为**：手动管理启动，全部允许（自启动、关联启动、后台活动）。

### 4. 保存并立即测试
- 打开「启用每日自动执行」开关，选择时间（默认 `04:10`），点「保存设置并更新定时」。
- 点击「**立即测试一次（打开小助手并点击）**」立刻跑一遍完整流程，观察日志与通知结果。

---

## 已知限制与注意事项

1. **锁屏密码**：如果手机处于密码/指纹锁屏界面，安卓安全机制可能阻止无障碍点击或应用切换。建议定时时段内使用无密码滑动解锁，或保持屏幕处于解锁状态。
2. **小助手的运行模式限制**（由上游小助手决定）：
   - 「网页版」模式运行时要求小助手停留在前台且亮屏，锁屏或切后台会暂停任务。
   - 「后台虚拟屏」模式（Shizuku/Root）在后台虚拟屏跑任务；但 Shizuku 重启手机后通常需要重新激活，且上游小助手未就绪时会显示「去完成授权」。
3. **不要在最近任务里划掉小助手或本应用**：国产 ROM 划卡清理有时会连带杀掉服务和闹钟监听（重启或点一次定时助手即可恢复排程）。

---

## 从源码构建

本工程不依赖任何第三方运行时库（连 AndroidX / Kotlin 都不需要），提供两种构建方式：

### 方式 A：Android Studio / Gradle Wrapper（标准方式）
需要 JDK 17 和 Android SDK Platform 36。
```bash
./gradlew assembleDebug
# 产物在 app/build/outputs/apk/debug/
```
- 若存在 `keystore/keystore.properties`（格式参考 `keystore/keystore.properties.example`），`assembleRelease` 会自动使用你的正式签名；没有该文件时回退到 debug 签名以便直接运行。

### 方式 B：一键直编译脚本（无需下载 Gradle，秒级出包）
本机安装 JDK（11+）与 Android SDK（Platform 36、Build-Tools 36.x）并设置 `ANDROID_HOME` 后：
```bash
python build_apk.py
```
- 脚本直接调用 `aapt2`、`javac`、`d8`、`zipalign`、`apksigner` 编译签名，输出到 `dist/崩铁住校生救星.apk`。
- 首次运行会在 `keystore/` 下自动生成随机密码的自签名密钥库和 `keystore.properties`（已被 `.gitignore` 忽略，**不会上传到 GitHub**）。
- 若修改了版本号，请同步调整 `build_apk.py` 中的 `--version-code` / `--version-name` 和输出文件名。

---

## GitHub Actions 自动构建（可选启用）

仓库在 `.github/workflows-disabled/build.yml` 附带了一份现成的 GitHub Actions 工作流模板（因为默认 `repo` 权限的 OAuth 令牌不允许直接推送激活状态的 workflow 文件）。如果你想启用每次提交自动编译 APK 并上传到 Actions Artifacts，只需两步：

1. 给本地 GitHub CLI 令牌补上 `workflow` 权限：
   ```bash
   gh auth refresh -h github.com -s workflow
   ```
2. 把模板移到正式目录并提交推送：
   ```bash
   mv .github/workflows-disabled/build.yml .github/workflows/build.yml
   git add -A && git commit -m "Enable GitHub Actions build" && git push
   ```

> 注意：Actions 里生成的 APK 使用 CI 临时密钥签名，仅用于测试验证；正式对外发布的安装包请用你自己本地保管的私钥签名后上传到 Releases。

---

## 隐私与开源声明

- **零联网权限**：Manifest 中未声明 `android.permission.INTERNET`，所有配置和运行日志仅保存在手机本地 `SharedPreferences` 中。
- 本应用仅在你设定的任务执行期间读取屏幕窗口文字以定位按钮，不截屏、不上传、不收集任何个人数据。
- 本项目为个人开源工具，与米哈游 / HoYoverse 及 `moesnow/March7thAssistant` 官方项目**均无隶属或授权关系**。「三月七」及《崩坏：星穹铁道》相关权利归其权利人所有，请合理使用，勿用于违反游戏服务条款的用途（尤其是小助手游戏自动化本身的风险请自行评估）。
- 本项目代码采用 [MIT License](./LICENSE) 授权。
