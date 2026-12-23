# Shurufa（自建透明隐私安卓输入法）

纯 Kotlin 原生开发的开源安卓输入法（`InputMethodService` + 本地 SQLite），**零 C++/NDK 黑盒引擎，零第三方统计 / 埋点 / 广告 / 推送 SDK**。

- **公有源码仓**：https://github.com/hwebuse/shurufa
- **安装包下载**：前往 [Releases](https://github.com/hwebuse/shurufa/releases) 直接下载正式签名 `.apk`（无需登录 GitHub、无需解压，同私钥签名可覆盖升级保留本地词频）
- **个人私有同步仓**：`hwebuse/shurufa_data`（Private；阶段 5 启用同步功能并手动点击上传后才会写入加密同步数据）

---

## 开发进度

- [x] **阶段 0**：规格定稿（[SPEC.md](SPEC.md)）、密钥隔离与初始化脚本、私有同步仓创建
- [x] **阶段 1（`v0.1.0`）**：Gradle 工程骨架、GitHub Actions 云端签名编译、纯 Canvas 26 键/数字键盘、上滑直出数字标点（参考百度手机输入法）、空格滑移光标、退格左滑快删撤销、密码框隐私熔断、MIUI 14 底部安全区与高度实时预览
- [x] **阶段 2（`v0.2.1`）**：86 五笔 + 全拼混输引擎、动静分离 SQLite 双库（`base_dict.db` + `user_dict.db`）、防冲突四码自动上屏、五码顶字上屏、混输 `z` 键第 2~4 位通配（纯五笔全位置通配）、拼音候选反查五笔编码、动态调频、长按候选置顶/删词、自造词自动记忆、纯 Kotlin OpenCC 词组级简繁切换；并修复 MIUI 14 下透明浮层 `MATCH_PARENT` 导致键盘撑满整屏、被顶到顶部的问题
- [ ] **阶段 3**：Android 12 防刷屏离线剪贴板、快捷编辑面板、本地 Unicode Emoji 与分类符号面板
- [ ] **阶段 4**：OkHttp 域名白名单 + 网络审计日志页、国内中文图源搜图/动图/表情包及微信/QQ 三级上屏兜底
- [ ] **阶段 5**：`hwebuse/shurufa_data` 双向端到端加密同步、应用内手动检查 GitHub Releases 更新与覆盖安装、MIUI 14 引导页

> **当前版本隐私状态**：`v0.1.0` ~ `v0.2.1` 均**未声明 `INTERNET` 权限**，打字、词库查询、动态调频与简繁转换 100% 离线可验证。

---

## 内置离线词库与自定义重建

内置精简开箱词库（MIT / Apache-2.0 开源词源，详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)）：
- 86 五笔：`65,000` 条（`KyleBing/rime-wubi86-jidian`，完整保留 25 个一级简码首选与原始同码排序）
- 全拼：`79,820` 条（`mozillazg/pinyin-data` + `phrase-pinyin-data` + `jieba` 词频，支持多音字词组消歧与声母简拼）
- 五笔反查：`60,081` 条（含简码提示与 4 码全码用于自造词合成）
- OpenCC 简繁词典：`STPhrases.txt` + `STCharacters.txt`（`BYVoid/OpenCC`）

如需本地重建完整词库或导入自定义 Rime `.dict.yaml`（如个人本地自用的雾凇拼音词表）：

```bash
# 默认 Apache-2.0 兼容精简构建
python scripts/build_dict.py

# 构建完整无上限词库
python scripts/build_dict.py --full

# 导入自定义 Rime 词表
python scripts/build_dict.py --wubi-yaml /path/to/wubi.dict.yaml --pinyin-yaml /path/to/pinyin.dict.yaml
```

---

## 阶段 1~2 主要特性一览

- **26 键主键盘**（纯 `Canvas` + 多点触控）：
  - 第一排 `Q~P` 上滑直出 `1~0`
  - 第二排 `A~L` 上滑直出 `@ # $ % & * ( ) -`
  - 第三排 `Z~M` 参考百度手机输入法习惯，中文上滑 `？ ~ ： ； ！ ， 。`（英文模式自动转半角；长按 `C`/`V` 输出中文引号 `“ ”`；支持设置页逐键自定义）
  - 空格左右滑移光标、退格左滑快删 + 3 秒撤销（密码框熔断禁缓存）
- **专用数字键盘**：左侧双列运算符 `+ - * / = : @ %`，中间 3×4 大号数字，右侧退格/空格/返回/动态回车
- **五拼混输引擎**：
  - 设置页可切换「五拼混输 / 纯五笔 / 纯拼音」
  - 默认开启「一级简码保护」「防冲突四码自动上屏」「五码顶字上屏」「五笔编码反查提示」
  - 点击顶部工具条「简 / 繁」即时切换 OpenCC 词组级简繁（底层词频统一按简体累计）
  - 长按候选词可「置顶此词」「删除自造词 / 重置词频」；点击右侧 `▾` 展开多行滚动候选网格
- **MIUI 14 / HyperOS 适配**：底部手势区动态避让 + 额外抬高 `0~48dp`、总高度缩放 `80%~130%`、线性马达震感 `5~30ms`、横屏禁用全屏白框、单手贴边模式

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
