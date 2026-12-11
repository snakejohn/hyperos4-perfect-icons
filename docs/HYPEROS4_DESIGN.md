# 小米澎湃OS 4 完美图标计划：实机逆向与架构设计文档

## 1. 澎湃OS 4 实机样本逆向基准

本设计基于 **Xiaomi 14 Ultra (`aurora` / `24031PN0DC`，澎湃OS `OS4.0.2.0.XNACNXM`，Android 17 SDK 37，KernelSU)** 实机提取的以下系统组件核实：

- **系统版本属性**：`ro.mi.os.version.code=4`、`ro.mi.os.version.name=OS4.0`、`ro.mi.os.version.incremental=OS4.0.2.0.XNACNXM`、`ro.miui.ui.version.code=816`。
- **分区拓扑**：`/system/media -> /product/media`，且 `MiuiHome.apk` 内 `lib/arm64-v8a/libapp.so` 直接读取 `/product/media/theme/miui_mod_icons/`、`/product/media/theme/miui_mod_icons/dynamic` 与 `/product/media/theme/default/`。
- **澎湃OS 4 官方 `transform_config.xml`**（提取自 `/product/media/theme/default/icons`）：
  ```xml
  <?xml version="1.0" encoding="UTF-8"?>
  <IconTransform>
      <Config name="SupportLayerIcon" value="true" />
      <Config name="UseDynamicIcon" value="true" />
      <Config name="ConfigIconMask" value="M 0 42.7 C 0 27.7 0 20.3 2.9 14.6 C 5.5 9.5 9.5 5.5 14.6 2.9 C 20.3 0 27.7 0 42.7 0 L 57.3 0 C 72.3 0 79.7 0 85.4 2.9 C 90.5 5.5 94.5 9.5 97.1 14.6 C 100 20.3 100 27.7 100 42.7 V 57.3 C 100 72.3 100 79.7 97.1 85.4 C 94.5 90.5 90.5 94.5 85.4 97.1 C 79.7 100 72.3 100 57.3 100 H 42.7 C 27.7 100 20.3 100 14.6 97.1 C 9.5 94.5 5.5 90.5 2.9 85.4 C 0 79.7 0 72.3 0 57.3 L 0 42.7 Z" />
  </IconTransform>
  ```
- **桌面与系统框架高光层机制**：
  - `MiuiHome.apk` 采用 Flutter `hyper_theme` 引擎，内置 `268×268` `assets/flutter_assets/packages/hyper_theme/assets/default/icon_mask.png`、`shaders/edges_filter.frag` 与属性 `hyperos.highlight.alpha`；
  - `/system_ext/framework/miui-framework.jar` (`IconCustomizer`) 解析的顶层高光边框资源为 `res/drawable-xxhdpi/icon_border.png`；
  - `miui-framework.jar` 新增读取 `/data/user/0/com.xiaomi.market/files/miui_mod_icons/` 作为应用商店动态下发图标目录。

## 2. 四种高光与柔光玻璃策略（`HighlightLayerPolicy`）

| 策略 | 适用场景 | 装配与渲染行为 |
| :--- | :--- | :--- |
| **原生高光透传（默认）** | 追求与澎湃OS 4 原厂图标 100% 一致且极速生成 | **零重编码无损直通**；清理任何残留 `icon_border.png`，使用澎湃OS 4 实机超椭圆 `ConfigIconMask`，完全交由 `MiuiHome` 着色器渲染原生边缘高光。 |
| **柔光玻璃基底 + 原生高光** | 澎湃OS 4 浅色柔光玻璃桌面 | 多协程并发对 `res/drawable-xxhdpi/<pkg>/0.png` 合成环境色浅色玻璃基底、对 `1.png` 增加轻微 2.5D 景深，顶层仍由系统原生高光驱动。 |
| **自定义高光边框（`icon_border`）** | 需要增强或微调高光入射角与描边亮度 | 独立生成符合 `IconCustomizer` 规范的 `268×268` `res/drawable-xxhdpi/icon_border.png`，可选在 Root 模块 `system.prop` 同步写入 `hyperos.highlight.alpha`。 |
| **暗色防眩光** | 深色模式与暗色壁纸用户 | 压暗高饱和背景 `0.png` 并生成冷调低眩光 `icon_border.png`，消除暗色桌面刺眼白边。 |

## 3. 双格式确定性打包规范

- **MTZ 主题包（`MtzPackager`）**：
  - 单张扁平 `<pkg>.png` 与分层 `<pkg>/0.png, 1.png` 均保留在 `icons` 内层归档的 `res/drawable-xxhdpi/`；
  - 采用合法 `<theme>` 根节点 `description.xml`，高级附加组件展平至根目录，`com.miui.home` 写入合法 22 字节 EOCD 空 ZIP（或对自定义组件执行逐条目 CRC32 校验）。
- **KernelSU / Magisk / APatch 模块（`ModuleZipPackager`）**：
  - 模块副本将单张 `<pkg>.png` 抽离至 `miui_mod_icons/`，内层 `icons` 与 22 字节空 ZIP `dynamicicons` 安装至 `$MEDIAPATH/theme/default/`；
  - 同时写入 `REPLACE`、`.replace` 与 `setfattr -n trusted.overlay.opaque -v y` 屏蔽原厂 `miui_mod_icons/dynamic`；
  - `post-fs-data.sh` 同时锁定 `download_icon`、`cache/icons` 与澎湃OS 4 新增的 `files/miui_mod_icons`；
  - `customize.sh` 与 `service.sh` 自动写入 `settings put system key_miui_mod_icon_enable 1`，修复部分第三方官改 ROM 默认关闭桌面完美/动态图标渲染的问题。
- **经典系统应用退出动画可选回迁（`restoreClassicSystemDynamicIcons`）**：
  - 开启后仅增量同步 `themes/Hyper/layer_animating_icons/`（不拉取澎湃OS 1 静态图标），在装配阶段先注入经典系统 MAML 动画，再以 `themes/HyperOS4/layer_animating_icons/` 覆盖顶层，既补回设置、相机、相册、手机管家等 12 款系统退出回弹动画，又完整保留澎湃OS 4 原生时钟、天气、日历与音乐动态图标。
