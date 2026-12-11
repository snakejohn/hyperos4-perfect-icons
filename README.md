# 小米澎湃OS 4 完美图标计划（hyperos4-perfect-icons）

> [!WARNING]
> **项目已归档（Archived）**：目前已有更成熟的替代项目，本仓库现已归档并设为只读（Read-only）停止维护，仅保留现有代码与文档供参考。原有开源致谢与上游项目链接保留在下方。

基于 [purainity/miui-perfect-icons](https://github.com/purainity/miui-perfect-icons) 的无服务端单机装配理念，并结合 **Xiaomi 14 Ultra（澎湃OS 4 `OS4.0.2.0.XNACNXM` · Android 17 · KernelSU）实机提取样本逆向校准** 的澎湃OS 4 专属完美图标客户端。

## 澎湃OS 4 实机校准与相对上游的核心修复

1. **澎湃OS 4 官方全新超椭圆 `ConfigIconMask` 1:1 还原**：
   - 提取自澎湃OS 4.0.2.0 实机 `/product/media/theme/default/icons`，采用更圆润的连续曲率超椭圆（直线段 `[42.7 .. 57.3]`），修复上游 `transform_config2.xml` 沿用澎湃OS 1/2 旧曲率（`[36.78 .. 63.22]`）导致在澎湃OS 4 桌面上四角与原生高光错位露白的问题。
2. **对齐澎湃OS 4 `MiuiHome` (Flutter + `hyper_theme`) 与 `IconCustomizer` 真实高光架构**：
   - 澎湃OS 4 桌面采用 `edges_filter.frag` 着色器与系统属性 `hyperos.highlight.alpha` 实时绘制边缘高光，系统框架识别的真实顶层边框贴图为 `268×268` `res/drawable-xxhdpi/icon_border.png`。
   - **原生高光透传（默认推荐）**：采用**零重编码无损直通**，秒速装配且杜绝双重高光过曝发白。
   - **柔光玻璃基底 / 暗色防眩光**：多协程并发处理 `res/drawable-xxhdpi/<pkg>/0.png` 静态分层背景，可选生成 `268×268` `icon_border.png` 及联动 Root 模块 `system.prop` 调节 `hyperos.highlight.alpha`。
3. **直连上游真实 `themes/HyperOS4` / `HyperOS3` / `HyperOSClassic` 多主题共存缓存**：
   - 准确同步 `icons/`、`themes/HyperOS4/`、`themes/common/layer_animating_icons/` 与 `addition/mtz/`，切换不同澎湃风格基底时保留已下载缓存免重复拉取。
4. **修复澎湃OS 4 + KernelSU / Magisk / APatch 模块与小米应用商店云端覆盖漏洞**：
   - 对齐澎湃OS 4 `MiuiHome` (`libapp.so`) 硬编码读取的 `/product/media/theme/miui_mod_icons/` 与 `/product/media/theme/default/`；
   - 同时通过 `.replace`、`REPLACE` 与 KernelSU OverlayFS `trusted.overlay.opaque` 屏蔽原厂 `miui_mod_icons/dynamic`；
   - 在 `post-fs-data.sh` 中新增封堵澎湃OS 4 `miui-framework.jar` 新引入的 `/data/user/0/com.xiaomi.market/files/miui_mod_icons/` 应用商店云端“牛皮癣”图标覆盖路径。
5. **补回澎湃经典系统应用退出动画 & 自动修复官改 ROM 动态图标开关**：
   - 针对澎湃OS 3/4 官方将系统 MAML 动态图标从 17 款缩减至 5 款（移除设置、相机、相册、文件管理、手机管家、笔记、浏览器、短信、录音机、拨号等退出动画）以及部分第三方官改 ROM 默认置零 `key_miui_mod_icon_enable` 的问题，提供一键开关按需回迁经典系统应用退出动画，并在保留澎湃OS 4 原生 5 款动态图标优先级的同时，在 Root 模块 `customize.sh` / `service.sh` 中自动开启 `key_miui_mod_icon_enable=1`。
6. **安全镜像加速与零配额更新检查**：
   - 内置官方直连、代理镜像与 jsDelivr CDN 引用形态切换；**严格保证 GitHub Token 仅发送至官方域名，绝不泄露给第三方镜像**；无令牌时优先走零 API 配额的 Atom Feed 检查更新与拉取提交记录。

## 构建与测试

```bash
./gradlew testDebugUnitTest   # 运行单元测试
./gradlew assembleDebug       # 构建 Debug APK
./gradlew assembleRelease     # 构建 Release APK
```

## 开源致谢

- 许可证：[GPL-3.0](./LICENSE)
- 单机架构参考：[purainity/miui-perfect-icons](https://github.com/purainity/miui-perfect-icons)
- 图标资源仓库：[pzcn/Perfect-Icons-Completion-Project](https://github.com/pzcn/Perfect-Icons-Completion-Project)
