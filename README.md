<div align="center">

<img src="docs/icon.svg" width="96" height="96" alt="素键手机输入法图标" />

# 素键手机输入法（Shurufa）

**86 五笔 + 全拼混输的开源安卓手机输入法**  
100% 纯 Kotlin 原生开发 · 零 C++/NDK 黑盒引擎 · 零第三方统计/广告/推送 SDK

<p>
  <a href="https://github.com/hwebuse/shurufa/releases/latest"><img src="https://img.shields.io/github/v/release/hwebuse/shurufa?style=flat-square&color=4f6ef7&label=Release" alt="Release" /></a>
  <a href="https://github.com/hwebuse/shurufa/actions/workflows/build.yml"><img src="https://img.shields.io/github/actions/workflow/status/hwebuse/shurufa/build.yml?style=flat-square&label=Build" alt="Build Status" /></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3ddc84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Kotlin-100%25%20%E6%97%A0NDK-7f52ff?style=flat-square&logo=kotlin&logoColor=white" alt="Pure Kotlin" />
  <a href="LICENSE"><img src="https://img.shields.io/github/license/hwebuse/shurufa?style=flat-square&color=0ea5e9&label=License" alt="License" /></a>
</p>

</div>

- **桌面显示名**：`素键`（系统输入法列表名：`素键手机输入法`）
- **公有源码仓**：https://github.com/hwebuse/shurufa
- **安装包下载**：前往 [Releases](https://github.com/hwebuse/shurufa/releases) 直接下载正式签名 `.apk`（无需登录 GitHub、无需解压，同私钥签名可覆盖升级保留全部本地词频与设置）
- **数据存储（默认 100% 本地）**：所有词频、自造词、联想学习、自定义短语与键盘设置均**只保存在你自己的手机本地**；普通用户下载 APK 安装即用，**无需配置任何 GitHub 仓库或 Token**。
- **跨设备同步（可选，自带私有仓）**：如需多设备同步，可在 GitHub 新建**你自己的 Private 仓库**（例如 `你的用户名/shurufa_data`），在「设置 → 联网 → GitHub 私有仓同步（可选）」里将仓库框改成你的地址并填入仅授权该仓的 Fine-grained PAT（默认填入的 `hwebuse/shurufa_data` 仅为作者个人默认示例，无授权无法读写）。**不配置只是没有跨设备同步功能，对打字、词库、搜图等没有任何影响。**

---

## 兼容性说明（其他手机能装吗？）

- **能！** 本项目 100% 纯 Kotlin，**不含任何 C++/NDK `.so` 原生库**，不挑 CPU 架构（ARM64 / ARM32 均可安装）。
- **系统要求**：**Android 8.0（API 26）及以上**——小米/红米（MIUI / HyperOS）、OPPO/一加（ColorOS）、vivo/iQOO（OriginOS）、荣耀（MagicOS）、华为（兼容 APK 的 HarmonyOS 2–4）、三星（One UI）、Pixel 等主流安卓手机均可直接安装使用。
- *不支持*：iPhone（iOS）与不兼容 APK 的纯血 HarmonyOS NEXT。
- *提示*：首次安装需开启「允许安装未知来源应用」，并在系统设置中将本输入法省电策略设为「无限制」以防后台被杀。

---

## 当前版本功能总览（`v1.8.0`）

- [x] **阶段 0**：规格定稿（`SPEC.md` 仅本地维护、不上传至 GitHub）、密钥隔离与初始化脚本（`release.jks` 存仓库外部）
- [x] **阶段 1（`v0.1.0`）**：Gradle Kotlin DSL 骨架、GitHub Actions 云端自动签名编译、纯 Canvas 26 键/数字键盘、空格滑移光标、退格左滑快删 + 3 秒撤销、密码框隐私熔断、MIUI 14 底部安全区与高度实时预览
- [x] **阶段 2（`v0.2.0` / `v0.2.1`）**：**86 五笔 + 全拼混输引擎**、动静分离 SQLite 双库（`base_dict.db` + `user_dict.db`）、防冲突四码自动上屏、五码顶字上屏、混输 `z` 键第 2~4 位通配（纯五笔全位置通配）、拼音候选反查五笔编码、动态调频、长按候选置顶/删词、自造词自动记忆、纯 Kotlin OpenCC 词组级简繁切换；修复透明浮层撑满整屏问题
- [x] **阶段 3（`v0.3.0`）**：26 键高频微交互、工具条 `混/五/拼` 一键切换胶囊、Android 12 防刷屏独立离线剪贴板（`clipboard_local.db`）、快捷编辑面板、本地 Unicode Emoji 与分类符号面板
- [x] **阶段 4（`v0.4.0`）**：工具条与 `Shift`/`Backspace` 统一描边矢量几何图标、OkHttp 4.12.1 + Coil 2.7.0（含 `coil-gif`）共享白名单（DNS 前预检 + 重定向校验）与脱敏审计日志（`network_audit.db`）、国内中文表情包源（`ChineseBQB`、`cn.apihz.cn` 三通道、自定义 REST/JSON）、适配微信/QQ 的三级上屏兜底策略、键盘直输中文搜图词
- [x] **阶段 5（`v1.0.0` ~ `v1.8.0`）**：
  - **`v1.0.1` ~ `v1.0.2`**：接入 `ChineseBQB` 官方开放目录 `zhaoolee.com/ChineseBQB/catalog/search.json`（5,887 条表情，动图直载 `.gif`、静图加载 WebP 缩略图，保留 GitHub Trees API 回退）；新增 **「自定义短语 / 手动造词」** 管理界面
  - **`v1.1.0`**：五笔 2~3 码剩余编码后缀提示（如 `wq` → `爷b`、`你们wu`）；**上屏后离线下一词联想 + 本地动态学习重排**（选「你 → 好」后自动跃居首位）；修复 `swipeOverrides` 拉取合并写回
  - **`v1.2.0` ~ `v1.2.1`**：空格两侧改为白色 **`，/！`**（左）与 **`。/？`**（右）合一键（第二排 `～ @ # $ % & * ( )`、第三排 `' 、 - _ ： ； \``）；键帽默认常驻大写；设置页重构为 **「输入 / 外观 / 联网 / 系统」4 标签页**；长按键盘 **`中/En`** 或 **`空格`** 可随时切换其它输入法
  - **`v1.3.0` ~ `v1.3.1`**：`base_dict.db` 新增 `idx_pinyin_word` 覆盖索引（续词查询降至 **0.18 ms**）；`user_dict.db` 开启 WAL 并同步 **`next_word_freq.json`**（第 6 份同步文件）；支持长按联想词单条重置；`stickers/` **30 MB LRU** 限额与单图 **10 MB** 上限；新增 **5 套素雅配色预设**（默认 / 素纸 / 雾灰 / 纯黑 OLED / 莫奈）；设置页拆分为 `ui/settings/` 6 个子模块；开启 **R8 混淆与资源裁剪**（正式 APK 瘦身至 **7.28 MB**）；同步仓库地址改为可编辑输入框（默认 `hwebuse/shurufa_data`）
  - **`v1.4.0`**：正式更名为 **「素键手机输入法」**（桌面显示「素键」），全面更换为 **「暮蓝星幕」** 原生矢量自适应图标（附 Android 13+ 单色主题图标层）；同步更新 `README.md` 与 GitHub 仓库中文简介；保持 `applicationId` 不变确保无缝覆盖升级
  - **`v1.5.0`**：新增纯离线 **动态日期 / 时间 / 星期快捷输入**（拼音/混输：`rq`/`riqi`、`sj`/`shijian`、`xq`/`xingqi`、`jt`/`jintian`、`mt`/`mingtian`、`zt`/`zuotian`；五笔 86 / 混输：`jjad`、`jfuj`、`jtad`、`wygd`、`jegd`、`jtgd`，纯五笔不劫持 2 码简码，不污染词频）；**设置 → 系统** 新增**默认关闭**的「打开设置时自动检查更新」（`关 / 每天 / 7天 / 30天`，ETag 缓存 + 失败退避 6 小时 + 跳过此版本 + 顶部横幅与红点，零后台联网/零系统通知）；**设置 → 联网** 改为防抖+切页自动保存（含仓库格式校验）并细化 PAT 过期/权限/网络异常提醒；清理陈旧代码注释
  - **`v1.5.1`**：**五笔 / 拼音前缀候选接入动态调频与置顶**——打 2~3 码前缀（如 `wqv`）时，常选或置顶的后补全词（如 `爸妈c`、`你好b`）会随使用频次与置顶自动在前缀组内靠前，且不抢占 2/3 码精确命中首选；同时补齐未进基础库前 18 条的用户高频/自造五笔前缀词
  - **`v1.6.0`**：**全面性能优化与输入体验升级**——① 修复 Emoji 肤色/国旗/ZWJ 组合表情退格截断 Bug（`BreakIterator` 完整字素簇删除）；② 过滤无关偏好变更、消除 `applyOneHandLayout()` 重复重建、缓存 OkHttp 白名单配置并修正分块/压缩响应字节展示、热路径零临时分配（`KeyboardRootView` / `QwertyKeyboardView` / `OpenCcConverter`）；③ 新增纯离线 **拼音长句 DP 整句拼打**；④ 新增默认关闭开关：**纯五笔 `z` 键临时拼音反查**、**模糊音（平翘舌 / 前后鼻音）**、**「系统清脆」LRA 触感模式**、**成对中文标点自动补全与同步退格**；⑤ 同步 `BYVoid/OpenCC` 最新 `STPhrases.txt`（修复 10 余处跨词误转）
  - **`v1.7.0`**：新增纯离线 **候选栏 Emoji 与国旗联想**（`日本` → `🇯🇵`、`中国` → `🇨🇳`、`心` → `❤️ 💗`、`苹果` → `🍎` 等 300+ 高频日常词与 40+ 国家/地区国旗，五笔/拼音/混输通用，不顶掉汉字首选、不写入词频，**设置 → 输入** 可随时开关）；全量重新拉取 6 份上游开源词库并重编 `base_dict.db` 与 `opencc/` 资产
  - **`v1.7.1`**：**2~3 码前缀同样即时联想 Emoji 与国旗**（对齐电脑五笔体验：`agj` → `苹果s 🍎`、`pub` → `裤子b 👖 裙子b 👗 袜子b 🧦 被子b 🛏️`、`jjs` → `日本g 🇯🇵`、`khl` → `中国g 🇨🇳`，无需关闭「防冲突四码自动上屏」；单次最多 4 个表情并补齐 `吻 💋 / 裙子 👗 / 袜子 🧦 / 被子 🛏️` 等词条）
  - **`v1.8.0`**：**Emoji 索引全面升级为官方 `unicode-org/cldr-json`**（`Unicode License v3`，经 `scripts/build_dict.py` 编译写入 `base_dict.db` `emoji_map` 表，共 **`5,463` 条**官方中文词与全球国旗，代码内仅保留 32 条常用顺序微调/口语补充）；单次主键查表 `< 0.05 ms` 并带内存 LRU 缓存

---

## 隐私与安全边界

- **打字过程 100% 离线，零静默后台联网**；仅在用户主动操作「搜图」「同步 GitHub」「检查更新」（或显式开启「打开设置时自动检查更新」且仅在前台打开设置页时）才联网。
- **密码框隐私熔断**：禁止预测联想、禁止写入词频库与联想表、禁止缓存退格撤销、禁止读取剪贴板、禁止打开搜图。
- **网络审计透明**：每一次网络请求（含被拦截的域名与重定向目标）均自动脱敏 `id`/`key`/`token` 后记入 `network_audit.db`，设置页可随时逐条自查。

---

## 内置开源词库说明

详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)（全部兼容 Apache-2.0，不含 GPL-3.0 词表）：
- **86 五笔（`65,000` 条）**：`KyleBing/rime-wubi86-jidian`（MIT）
- **单字/词组拼音（`79,820` 条）**：`mozillazg/pinyin-data` + `phrase-pinyin-data`（MIT）
- **词频权重数据（构建期使用）**：`fxsjy/jieba` 的 MIT 开源词频表 `dict.txt`（仅用于 `scripts/build_dict.py` 给拼音候选排序，不打包其 Python 代码）
- **简繁词典**：`BYVoid/OpenCC` 的 `STPhrases.txt` + `STCharacters.txt`（Apache-2.0）
- **Emoji 与国旗中文索引（`5,463` 条）**：`unicode-org/cldr-json`（Unicode License v3）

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
