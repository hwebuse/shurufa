# Shurufa（自建透明隐私安卓输入法）

纯 Kotlin 原生开发的开源安卓输入法（`InputMethodService` + 本地 SQLite），**零 C++/NDK 黑盒引擎，零第三方统计 / 埋点 / 广告 / 推送 SDK**。

- **公有源码仓**：https://github.com/hwebuse/shurufa
- **安装包下载**：前往 [Releases](https://github.com/hwebuse/shurufa/releases) 直接下载正式签名 `.apk`（无需登录 GitHub、无需解压，同私钥签名可覆盖升级保留本地词频与设置）
- **个人私有同步仓**：`hwebuse/shurufa_data`（Private；阶段 5 启用同步功能并手动点击上传后才会写入加密同步数据）

---

## 开发进度

- [x] **阶段 0**：规格定稿（[SPEC.md](SPEC.md)）、密钥隔离与初始化脚本、私有同步仓创建
- [x] **阶段 1（`v0.1.0`）**：Gradle 工程骨架、GitHub Actions 云端签名编译、纯 Canvas 26 键/数字键盘、上滑直出数字标点、空格滑移光标、退格左滑快删撤销、密码框隐私熔断、MIUI 14 底部安全区与高度实时预览
- [x] **阶段 2（`v0.2.0` / `v0.2.1`）**：86 五笔 + 全拼混输引擎、动静分离 SQLite 双库（`base_dict.db` + `user_dict.db`）、防冲突四码自动上屏、五码顶字上屏、混输 `z` 键第 2~4 位通配（纯五笔全位置通配）、拼音候选反查五笔编码、动态调频、长按候选置顶/删词、自造词自动记忆、纯 Kotlin OpenCC 词组级简繁切换；修复 MIUI 14 下透明浮层撑满整屏导致键盘位于顶部的问题
- [x] **阶段 3（`v0.3.0`）**：
  - 对齐百度手机输入法 26 键实机布局：第二排 `! @ # $ % & * ( )`、第三排 `' 、 - _ ： ； ？`（保留高频 `-` 与 `_`，英文自动转半角 `' / - _ : ; ?`），底部右手高频区新增白色 **`，/。` 合一键**（轻触 `，`/`,`，上滑 `。`/`.`），工具条新增 **`混`/`五`/`拼`** 一键切换胶囊
  - Android 12 防刷屏离线剪贴板（独立数据库 `clipboard_local.db` 与 `user_dict.db` 物理隔离；仅前台活跃监听、严禁轮询；兼容 API 31/32 与 API 33+ 敏感标记过滤；最近 20 条普通记录 + 不限量置顶收藏 + 清空普通 + 手动「读当前」兜底）
  - 快捷编辑面板（全选、复制、剪切、粘贴、清空、行首/行尾、长按连发十字方向键、退格）
  - 纯本地 Unicode Emoji 与分类符号面板（最近使用 + 6 类 Emoji + 中文/英文/序号/数学/图形 5 类符号，Canvas 拖拽滚动）
- [ ] **阶段 4**：OkHttp 域名白名单 + 网络审计日志页、国内中文图源搜图/动图/表情包及微信/QQ 三级上屏兜底
- [ ] **阶段 5**：`hwebuse/shurufa_data` 双向端到端加密同步、应用内手动检查 GitHub Releases 更新与覆盖安装、MIUI 14 引导页

> **当前版本隐私状态**：`v0.1.0` ~ `v0.3.0` 均**未声明 `INTERNET` 权限**，打字、词库查询、动态调频、简繁转换、剪贴板、编辑与 Emoji/符号 100% 离线可验证。

---

## 内置离线词库与自定义重建

内置精简开箱词库（MIT / Apache-2.0 开源词源，详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)）：
- 86 五笔：`65,000` 条（`KyleBing/rime-wubi86-jidian`，完整保留 25 个一级简码首选与原始同码排序）
- 全拼：`79,820` 条（`mozillazg/pinyin-data` + `phrase-pinyin-data` + `jieba` 词频，支持多音字词组消歧与声母简拼）
- 五笔反查：`60,081` 条（含简码提示与 4 码全码用于自造词合成）
- OpenCC 简繁词典：`STPhrases.txt` + `STCharacters.txt`（`BYVoid/OpenCC`）

```bash
python scripts/build_dict.py              # 默认 Apache-2.0 兼容精简构建
python scripts/build_dict.py --full       # 完整无上限词库
python scripts/build_dict.py --wubi-yaml /path/to/wubi.dict.yaml --pinyin-yaml /path/to/pinyin.dict.yaml
```

---

## 键盘手势与布局速查（`v0.3.0`）

| 区域 | 交互 / 映射 |
| --- | --- |
| 第一排 `Q–P` | 上滑出 `1 2 3 4 5 6 7 8 9 0` |
| 第二排 `A–L` | 上滑出 `! @ # $ % & * ( )`（可自定义） |
| 第三排 `Z–M` | 中文上滑 `' 、 - _ ： ； ？`；英文 `' / - _ : ; ?`；长按 `C`/`V` 出 `“ ”`（可自定义） |
| 底部功能行 | `123` · `中/En` · `空格（左右滑移光标）` · `，/。合一键（上滑。）` · `符` · `回车/发送/搜索` |
| 退格键 | 轻触单删 / 长按连删 / 左滑批量快删并浮现 3 秒「撤销删除」（密码框禁缓存） |
| 工具条空态 | `表情` · `剪贴` · `编辑` · `混/五/拼` · `简/繁` · `设置` · `▾ 收起` |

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
