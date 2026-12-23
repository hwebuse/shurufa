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
- [x] **阶段 3（`v0.3.0`）**：对齐百度手机输入法 26 键布局（第二排 `! @ # $ % & * ( )`、第三排 `' 、 - _ ： ； ？`、底部白色 `，/。` 合一键、工具条 `混/五/拼` 胶囊）、Android 12 防刷屏独立离线剪贴板（`clipboard_local.db`）、快捷编辑面板、本地 Unicode Emoji 与分类符号面板
- [x] **阶段 4（`v0.4.0`）**：
  - **UI 图标化美化**：顶部工具条（表情笑脸、剪贴板、编辑光标、设置齿轮、收起箭头）与键盘 `Shift` / `Backspace` 全面升级为统一描边的纯 Canvas 矢量几何图标
  - **网络透明与审计层**：声明 `INTERNET` 权限，引入 OkHttp 4.12.1 + Coil 2.7.0（含 `coil-gif` 动图预览）；**Coil 强制共用同一套带域名白名单（应用层预检 + 网络层重定向校验）与审计拦截器的 `OkHttpClient`**；请求日志自动脱敏 `id`/`key`/`token` 并落盘 `network_audit.db`，设置页随时自查；面板关闭或失焦立即取消全部在途请求
  - **国内中文表情包源（零 Tenor）**：
    - `ChineseBQB` 开源索引（`zhaoolee/ChineseBQB`，手机端 100% 本地匹配关键词，搜索词不上传第三方，可选加速代理前缀）
    - 接口盒子 `cn.apihz.cn`（官方库 / 百度通道 / 搜狗通道，Android Keystore AES-256-GCM 加密存储凭据，内置 10 次/分钟滑动窗口节流与 500ms 防抖）
    - 自定义 REST / 静态 JSON 索引源 + 额外图片 CDN 域名授权
  - **适配微信 / QQ 的三级上屏兜底策略**：`FileProvider` + `InputConnectionCompat.commitContent()` 直发 → 自动写入剪贴板提示粘贴 → 长按菜单「系统分享 / 保存到相册 / 收藏到本地」；磁盘缓存上限 50MB，支持一键清除
  - **键盘直输搜图词**：在「搜图」面板点搜索框后可直接用 Shurufa 自己的五笔/拼音打出中文关键词并提交搜索
- [ ] **阶段 5**：`hwebuse/shurufa_data` 双向端到端加密同步、应用内手动检查 GitHub Releases 更新与覆盖安装、MIUI 14 引导页

> **当前版本隐私状态**：`v0.4.0` 仅在用户主动打开「搜图」面板并搜索/刷新索引时联网，打字、词库、简繁、剪贴板、编辑与本地 Emoji/符号仍 **100% 离线**；每次联网请求均可到设置页「网络审计日志」逐条自查。

---

## 内置离线词库与自定义重建

内置精简开箱词库（MIT / Apache-2.0 开源词源，详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)）：
- 86 五笔：`65,000` 条（`KyleBing/rime-wubi86-jidian`）
- 全拼：`79,820` 条（`mozillazg/pinyin-data` + `phrase-pinyin-data` + `jieba` 词频）
- 五笔反查：`60,081` 条（含简码提示与 4 码全码用于自造词合成）
- OpenCC 简繁词典：`STPhrases.txt` + `STCharacters.txt`（`BYVoid/OpenCC`）

```bash
python scripts/build_dict.py              # 默认 Apache-2.0 兼容精简构建
python scripts/build_dict.py --full       # 完整无上限词库
python scripts/build_dict.py --wubi-yaml /path/to/wubi.dict.yaml --pinyin-yaml /path/to/pinyin.dict.yaml
```

---

## 许可证

- 项目源码：[Apache-2.0](LICENSE)
- 内置开源词库与转换表许可说明：[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)
