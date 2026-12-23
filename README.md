# Shurufa（自建透明隐私安卓输入法）

纯 Kotlin 原生开发的开源安卓输入法（`InputMethodService` + 本地 SQLite），零 C++/NDK 黑盒引擎，零第三方统计/埋点/广告/推送 SDK。

## 当前进度：阶段 1（工程骨架 + 云端编译 + 键盘 UI + MIUI 14 适配）

- 纯 Kotlin Gradle Kotlin DSL 工程（`compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`）
- GitHub Actions 云端自动签名编译（推送 `main` 出包，打 `v*` 标签自动发 Release）
- 原生 `Canvas` 轻量 26 键主键盘：
  - 第一排上滑数字 `1-0`，第二排上滑 `@ # $ % & * ( ) -`，第三排参考百度手机输入法上滑中文 `？ ~ ： ； ！ ， 。`（英文模式自动半角，可自定义映射）
  - 空格键左右滑移光标、退格键左滑快删 + 3 秒撤销（密码框熔断不缓存）
  - 密码框隐私熔断（强制无联想、禁写词频/历史）
  - 多点触控与按键悬浮气泡预览（无 `WindowManager` 额外窗口泄漏）
- 专用数字键盘（左侧双列运算符 `+ - * / = : @ %`，中间 3×4 大号数字，右侧退格/空格/回车/返回）
- 顶部 40dp 工具条 + MIUI 14 / HyperOS 适配（底部手势安全区额外抬高 `0~48dp`、键盘总高度缩放 `80%~130%`、线性马达震感 `5~30ms`、横屏禁用全屏模式、单手左右贴边模式）
- Jetpack Compose (Material 3) 设置页（含实时高度/安全区预览、上滑符号自定义、启用与测试框）
- **本阶段 APK 不声明 `INTERNET` 权限，100% 离线可验证。**

## 密钥与 CI 初始化

在仓库根目录外部执行初始化脚本（切勿将密钥放入仓库）：

```powershell
powershell -ExecutionPolicy Bypass -File ".\scripts\init_keys_and_secrets.ps1"
```

或在 macOS / Linux 下运行 `./scripts/init_keys_and_secrets.sh`。

## 许可证

[Apache-2.0](LICENSE)
