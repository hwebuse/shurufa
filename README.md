# Shurufa（自建透明隐私安卓输入法）

纯 Kotlin 原生开发的开源安卓输入法（`InputMethodService` + 本地 SQLite），**零 C++/NDK 黑盒引擎，零第三方统计 / 埋点 / 广告 / 推送 SDK**。

- **公有源码仓**：https://github.com/hwebuse/shurufa
- **安装包下载**：前往 [Releases](https://github.com/hwebuse/shurufa/releases) 直接下载正式签名 `.apk`（无需登录 GitHub、无需解压，同私钥签名可覆盖升级保留全部本地词频与设置）
- **数据存储（默认 100% 本地）**：所有词频、自造词、联想学习、自定义短语与键盘设置均**只保存在你自己的手机本地**；普通用户下载 APK 安装即用，**无需配置任何 GitHub 仓库或 Token**。
- **跨设备同步（可选，自带私有仓）**：如需多设备同步，可在 GitHub 新建**你自己的 Private 仓库**（例如 `你的用户名/shurufa_data`），在「设置 → 联网 → GitHub 私有仓同步（可选）」里将仓库框改成你的地址并填入仅授权该仓的 Fine-grained PAT（默认填入的 `hwebuse/shurufa_data` 仅为作者个人默认示例，无授权无法读写）。**不配置只是没有跨设备同步功能，对打字、词库、搜图等没有任何影响。**

---

## 全部开发阶段已完成（`v1.3.1`）

- [x] **阶段 0**：需求规格确认（`SPEC.md` 仅本地维护、不上传至 GitHub）、密钥隔离与初始化脚本（`release.jks` 存仓库外部）、私有同步仓创建
- [x] **阶段 1（`v0.1.0`）**：Gradle Kotlin DSL 骨架、GitHub Actions 云端自动签名编译、纯 Canvas 26 键/数字键盘、空格滑移光标、退格左滑快删 + 3 秒撤销、密码框隐私熔断、MIUI 14 底部安全区与高度实时预览
- [x] **阶段 2（`v0.2.0` / `v0.2.1`）**：86 五笔 + 全拼混输引擎、动静分离 SQLite 双库（`base_dict.db` + `user_dict.db`）、防冲突四码自动上屏、五码顶字上屏、混输 `z` 键第 2~4 位通配（纯五笔全位置通配）、拼音候选反查五笔编码、动态调频、长按候选置顶/删词、自造词自动记忆、纯 Kotlin OpenCC 词组级简繁切换；修复透明浮层撑满整屏问题
- [x] **阶段 3（`v0.3.0`）**：对齐百度手机输入法 26 键布局（`! @ # $ % & * ( )` + `' 、 - _ ： ； ？` + 底部白色 `，/。` 合一键 + 工具条 `混/五/拼` 胶囊）、Android 12 防刷屏独立离线剪贴板（`clipboard_local.db`）、快捷编辑面板、本地 Unicode Emoji 与分类符号面板
- [x] **阶段 4（`v0.4.0`）**：工具条与 `Shift`/`Backspace` 统一描边矢量几何图标、OkHttp 4.12.1 + Coil 2.7.0（含 `coil-gif`）共享白名单（DNS 前预检 + 重定向校验）与脱敏审计日志（`network_audit.db`）、国内中文表情包源（`ChineseBQB`、`cn.apihz.cn` 三通道、自定义 REST/JSON）、适配微信/QQ 的三级上屏兜底策略、键盘直输中文搜图词
- [x] **阶段 5（`v1.0.0` ~ `v1.2.0`）**：
  - 接入 `ChineseBQB` 官方自动更新开放目录索引 `https://zhaoolee.com/ChineseBQB/catalog/search.json`（5,887 条表情，动图预览直接加载原 `.gif` 保证正常播放、静图优先加载 WebP 缩略图，绕开 GitHub API 匿名限流，并保留 GitHub Trees API 自动兜底；搜索词仍 100% 本地匹配不上传）
  - 新增设置页 **「管理自定义短语（手动造词）」** 入口，并说明自动连选造词规则（支持增删并随 `custom_phrases.json` 软删除同步）
  - **`v1.1.0` 输入体验升级（100% 离线）**：
    - **五笔 2~3 码剩余后缀提示**：输入 `wq` 等编码时在候选字右侧淡色显示剩余编码后缀（如 `爷b`、`你们wu`、`你好vb`），助记更直观
    - **上屏后离线下一词联想 + 动态学习重排**：融合内置高频起手字、`base_dict.db` 前缀续词与本地 `next_word_freq` 二元搭配学习（选「你 → 好」后自动跃居首位，支持右侧 `×` 关闭与设置页开关，密码框严禁联想或记录）
    - 修复 `settings.json` 拉取合并时未写回 `swipeOverrides`（自定义上滑符号映射）的细节问题
  - **`v1.2.0` 百度布局精细对齐与设置页重构**：
    - 空格两侧改为白色 **`，/！`**（左）与 **`。/？`**（右）合一键；第二排 `A–L` 调整为 `～ @ # $ % & * ( )`、第三排 `Z–M` 调整为 `' 、 - _ ： ； \``（保留高频 `-` 与 `_`）
    - 26 键键帽默认常驻**大写字母**显示（百度风格，Shift 高亮指示实际大小写状态，设置页可切换）
    - 设置页重构为 **「输入 / 外观 / 联网 / 系统」4 标签页**，已启用并默认时首屏引导条自动折叠为单行状态栏
  - **`v1.2.1` 输入法快速切换与设置页紧凑化**：
    - 键盘端支持**长按「中/En」或「空格」（不滑动）随时唤起系统输入法选择器**，方便直接切回其它输入法
    - 设置页「输入」标签页保留紧凑版 **「切换输入法」** 与 **「省电」** 按钮，收紧卡片与按钮上下间距并把造词/清空合并为并排小按钮
  - **`v1.3.0` 性能、缓存、主题与工程化全面升级**：
    - **索引与内存优化**：`base_dict.db` 新增 `idx_pinyin_word` 覆盖索引（联想前缀查询从全表 ~12.5ms 降至 **0.18ms**，并增加 64 词热点内存缓存）；`user_dict.db` 开启 SQLite WAL 降低并发锁冲突；审计日志每 20 次写入批量修剪
    - **缓存治理与 R8 瘦身**：`stickers/` 增加 **30 MB LRU 自动淘汰** 与单图 **10 MB 流式上限**；切图/关面板主动释放 Coil `Disposable`；应用内更新残留 APK 自动清理且下载支持**随时取消**；Release 开启 **R8 代码混淆与资源裁剪**
    - **联想同步与单条重置**：`next_word_freq` 升级软删除墓碑列（`DB_VERSION = 3`），新增第 6 份同步文件 **`next_word_freq.json`**；支持**长按联想词单独重置**误点搭配
    - **素雅配色预设 & 设置页模块化**：新增 5 套素雅主题（`默认 / 素纸 / 雾灰 / 纯黑 OLED / 莫奈动态取色`），并随 `settings.json` 同步；`SettingsActivity.kt` 拆分为 `ui/settings/` 6 个清晰子模块；切回设置页自动刷新词频/联想/缓存统计
  - **`v1.3.1` 可自定义私有同步仓地址与用户说明优化**：
    - 设置页「联网 → GitHub 私有仓同步（可选）」新增**可编辑同步仓库输入框**（默认保留 `hwebuse/shurufa_data`，支持粘贴完整 GitHub URL 自动提取，校验 `用户名/仓库名` 格式；其他用户改为自己的 Private 仓库即可）
    - 明确说明所有配置默认存于本地，不配同步仓和 PAT 仅不能跨设备同步，不影响正常使用
  - **GitHub 私有仓双向同步**（`hwebuse/shurufa_data`）：Android Keystore 加密保存 Fine-grained PAT、可选 **PBKDF2WithHmacSHA256 (100,000 次) + AES-256-GCM** 端到端加密、软删除防回弹智能合并；**严禁同步普通剪贴板历史、基础大词库与任何密钥**
  - **应用内手动检查更新**：调用 GitHub Releases API 对比语义化版本、下载并校验 **SHA-256** 后唤起系统安装器覆盖升级（保留全部本地词频与设置）
  - **MIUI 14 / HyperOS 首次引导页**：实时检测启用/默认状态，一键跳转 MIUI 省电策略页（优雅回退应用详情页）
  - CI 升级至 `actions/setup-java@v5`

---

## 隐私与安全边界

- **打字过程 100% 离线，零静默后台联网**；仅在用户主动操作「搜图」「同步 GitHub」「检查更新」时联网。
- **密码框隐私熔断**：禁止预测联想、禁止写入词频库、禁止缓存退格撤销、禁止读取剪贴板、禁止打开搜图。
- **网络审计透明**：每一次网络请求（含被拦截的域名与重定向目标）均自动脱敏 `id`/`key`/`token` 后记入 `network_audit.db`，设置页可随时逐条自查。

---

## 内置开源词库说明

详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)（全部兼容 Apache-2.0，不含 GPL-3.0 词表）：
- **86 五笔（`65,000` 条）**：`KyleBing/rime-wubi86-jidian`（MIT）
- **单字/词组拼音（`79,820` 条）**：`mozillazg/pinyin-data` + `phrase-pinyin-data`（MIT）
- **词频权重数据（构建期使用）**：`fxsjy/jieba` 的 MIT 开源词频表 `dict.txt`（仅用于 `scripts/build_dict.py` 给拼音候选排序，不打包其 Python 代码）
- **简繁词典**：`BYVoid/OpenCC` 的 `STPhrases.txt` + `STCharacters.txt`（Apache-2.0）

```bash
python scripts/build_dict.py              # 默认 Apache-2.0 兼容精简构建
python scripts/build_dict.py --full       # 完整无上限词库
python scripts/build_dict.py --wubi-yaml /path/to/wubi.dict.yaml --pinyin-yaml /path/to/pinyin.dict.yaml
```

---

## 密钥与 CI 初始化

切勿将 `.jks` / `.keystore` / 密码 / Token 提交至本仓库。首次初始化请在仓库外部执行：

```powershell
powershell -ExecutionPolicy Bypass -File ".\scripts\init_keys_and_secrets.ps1"
```

（macOS / Linux 下运行 `./scripts/init_keys_and_secrets.sh`。）

## 许可证

- 项目源码：[Apache-2.0](LICENSE)
- 内置开源词库与转换表许可说明：[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)
