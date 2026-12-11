package com.hyperos4.perfecticons.data.model

import kotlinx.serialization.Serializable

/**
 * 澎湃OS 4 图标高光边框与柔光玻璃策略
 *
 * 基于 Xiaomi 14 Ultra (OS4.0.2.0.XNACNXM / Android 17) 实机逆向对齐：
 * - MiuiHome (Flutter + hyper_theme) 通过 edges_filter.frag 与 hyperos.highlight.alpha 渲染桌面边缘高光
 * - miui-framework IconCustomizer 读取的真实顶层边框高光贴图名为 icon_border.png（268x268）
 */
@Serializable
enum class HighlightLayerPolicy(
    val displayName: String,
    val subtitle: String,
    val generatesIconBorderAsset: Boolean,
) {
    NATIVE_PASSTHROUGH(
        displayName = "原生高光透传（推荐）",
        subtitle = "零重编码无损直通，使用澎湃OS 4 实机超椭圆遮罩，完全交由系统原生高光着色器渲染，杜绝双重高光",
        generatesIconBorderAsset = false,
    ),
    SOFT_GLASS_WITH_NATIVE_HIGHLIGHT(
        displayName = "柔光玻璃基底 + 原生高光",
        subtitle = "对静态分层图标背景 0.png 注入环境色柔光玻璃基底，前景 1.png 增加轻微景深，顶层保持系统原生高光",
        generatesIconBorderAsset = false,
    ),
    CUSTOM_HIGHLIGHT_OVERRIDE(
        displayName = "自定义高光边框（icon_border）",
        subtitle = "生成真实系统规范的 268x268 icon_border.png 顶层高光贴图，支持自定义亮度、光源角度与描边宽度",
        generatesIconBorderAsset = true,
    ),
    DARK_LOW_GLARE_HIGHLIGHT(
        displayName = "暗色防眩光（压暗基底 + 冷调微光）",
        subtitle = "压暗分层图标高饱和亮底并生成低眩光冷调 icon_border.png，可选联动模块降低桌面高光透明度",
        generatesIconBorderAsset = true,
    ),
}

/**
 * 澎湃OS 4 图标遮罩曲率配置（transform_config.xml -> ConfigIconMask）
 */
@Serializable
enum class HyperOs4MaskProfile(
    val displayName: String,
    val description: String,
    val svgMaskPath: String?,
    val repoFallbackFile: String,
) {
    HYPEROS4_OFFICIAL(
        displayName = "澎湃OS 4 实机超椭圆（OS4.0 提取）",
        description = "提取自澎湃OS 4.0.2.0 官方 /product/media/theme/default/icons，连续曲率更圆润，消除四角露白",
        svgMaskPath = "M 0 42.7 C 0 27.7 0 20.3 2.9 14.6 C 5.5 9.5 9.5 5.5 14.6 2.9 C 20.3 0 27.7 0 42.7 0 L 57.3 0 C 72.3 0 79.7 0 85.4 2.9 C 90.5 5.5 94.5 9.5 97.1 14.6 C 100 20.3 100 27.7 100 42.7 V 57.3 C 100 72.3 100 79.7 97.1 85.4 C 94.5 90.5 90.5 94.5 85.4 97.1 C 79.7 100 72.3 100 57.3 100 H 42.7 C 27.7 100 20.3 100 14.6 97.1 C 9.5 94.5 5.5 90.5 2.9 85.4 C 0 79.7 0 72.3 0 57.3 L 0 42.7 Z",
        repoFallbackFile = "transform_config2.xml",
    ),
    HYPEROS_LEGACY_FULL(
        displayName = "澎湃OS 1–3 满幅遮罩",
        description = "使用图标仓库 addition/transform_config2.xml 旧版满幅超椭圆曲率",
        svgMaskPath = null,
        repoFallbackFile = "transform_config2.xml",
    ),
    MIUI_CLASSIC_INSET(
        displayName = "内缩安全边距遮罩",
        description = "使用图标仓库 addition/transform_config.xml 内缩遮罩（图标显示偏大时可选）",
        svgMaskPath = null,
        repoFallbackFile = "transform_config.xml",
    ),
}

/**
 * 图标风格预设：对齐上游 pzcn/Perfect-Icons-Completion-Project 真实 themes/<id> 目录
 */
@Serializable
enum class HyperOs4StylePreset(
    val id: String,
    val displayName: String,
    val description: String,
    val repoThemeId: String?,
    val defaultHighlightPolicy: HighlightLayerPolicy,
) {
    HYPEROS4_STANDARD(
        id = "hyperos4_standard",
        displayName = "澎湃OS 4 · 官方原生",
        description = "同步上游 themes/HyperOS4 官方系统图标与动态图标，无损透传澎湃OS 4 原生高光层",
        repoThemeId = "HyperOS4",
        defaultHighlightPolicy = HighlightLayerPolicy.NATIVE_PASSTHROUGH,
    ),
    HYPEROS4_SOFT_GLASS_LIGHT(
        id = "hyperos4_soft_glass_light",
        displayName = "澎湃OS 4 · 柔光玻璃浅色",
        description = "基于 themes/HyperOS4 为第三方分层图标合成浅色柔光玻璃基底 + 系统原生高光层",
        repoThemeId = "HyperOS4",
        defaultHighlightPolicy = HighlightLayerPolicy.SOFT_GLASS_WITH_NATIVE_HIGHLIGHT,
    ),
    HYPEROS4_SOFT_GLASS_DARK(
        id = "hyperos4_soft_glass_dark",
        displayName = "澎湃OS 4 · 柔光玻璃深色",
        description = "基于 themes/HyperOS4 合成深空半透明玻璃基底 + 防眩光冷调微光边框，专攻暗色桌面",
        repoThemeId = "HyperOS4",
        defaultHighlightPolicy = HighlightLayerPolicy.DARK_LOW_GLARE_HIGHLIGHT,
    ),
    HYPEROS3_ADAPTED(
        id = "hyperos3_adapted",
        displayName = "澎湃OS 3 · 风格基底",
        description = "采用 themes/HyperOS3 系统图标风格并适配澎湃OS 4 新版超椭圆曲率与高光层",
        repoThemeId = "HyperOS3",
        defaultHighlightPolicy = HighlightLayerPolicy.NATIVE_PASSTHROUGH,
    ),
    HYPEROS_CLASSIC(
        id = "hyperos_classic",
        displayName = "澎湃OS · 经典基底",
        description = "采用 themes/HyperOSClassic 经典澎湃图标风格并适配澎湃OS 4 桌面",
        repoThemeId = "HyperOSClassic",
        defaultHighlightPolicy = HighlightLayerPolicy.NATIVE_PASSTHROUGH,
    ),
    HYPEROS4_BASE_CLEAN(
        id = "hyperos4_base_clean",
        displayName = "澎湃OS 4 · 纯净第三方补全",
        description = "不替换小米系统自带应用静态图标，仅补全第三方去牛皮癣分层图标与共用动态图标",
        repoThemeId = null,
        defaultHighlightPolicy = HighlightLayerPolicy.NATIVE_PASSTHROUGH,
    ),
}

/**
 * GitHub 镜像加速预设（默认官方直连；使用第三方镜像时绝不转发 GitHub Token）
 */
@Serializable
enum class MirrorPreset(
    val displayName: String,
    val description: String,
    val apiBase: String?,
    val rawBase: String?,
    val siteBase: String?,
) {
    DIRECT(
        displayName = "GitHub 官方直连（默认）",
        description = "API 与 Raw 文件均直接请求官方域名",
        apiBase = null,
        rawBase = null,
        siteBase = null,
    ),
    GH_PROXY_COM(
        displayName = "gh-proxy.com（双源加速）",
        description = "API、Atom 更新检查与文件下载均走镜像前缀",
        apiBase = "https://gh-proxy.com/https://api.github.com/repos/pzcn/Perfect-Icons-Completion-Project",
        rawBase = "https://gh-proxy.com/https://raw.githubusercontent.com/pzcn/Perfect-Icons-Completion-Project",
        siteBase = "https://gh-proxy.com/https://github.com/pzcn/Perfect-Icons-Completion-Project",
    ),
    GHFAST_TOP(
        displayName = "ghfast.top（Raw 文件加速）",
        description = "仅文件下载走镜像，清单与更新检查走官方通道",
        apiBase = null,
        rawBase = "https://ghfast.top/https://raw.githubusercontent.com/pzcn/Perfect-Icons-Completion-Project",
        siteBase = null,
    ),
    JSDELIVR_FASTLY(
        displayName = "jsDelivr Fastly CDN",
        description = "按 @commit/path 引用形态加速下载图标文件",
        apiBase = null,
        rawBase = "https://fastly.jsdelivr.net/gh/pzcn/Perfect-Icons-Completion-Project@",
        siteBase = null,
    ),
    JSDMIRROR_COM(
        displayName = "cdn.jsdmirror.com（国内 CDN）",
        description = "jsDelivr 国内镜像引用形态加速文件下载",
        apiBase = null,
        rawBase = "https://cdn.jsdmirror.com/gh/pzcn/Perfect-Icons-Completion-Project@",
        siteBase = null,
    ),
    CUSTOM(
        displayName = "自定义镜像前缀",
        description = "使用下方自定义的 Raw 或 API 镜像地址",
        apiBase = null,
        rawBase = null,
        siteBase = null,
    ),
}

/**
 * 澎湃OS 4 高光层精细参数
 */
@Serializable
data class HighlightParams(
    val intensity: Float = 0.72f,
    val lightAngleDegrees: Float = 135f,
    val rimWidthRatio: Float = 0.022f,
    val squircleCurvature: Float = 4.6f,
    val darkModeDimming: Float = 0.55f,
    val overrideLauncherHighlightAlpha: Boolean = false,
)

/**
 * 输出产物类型
 */
@Serializable
enum class OutputFormat(val displayName: String, val extension: String) {
    MTZ("澎湃OS 4 MTZ 主题包", "mtz"),
    ROOT_MODULE("KernelSU / Magisk / APatch 模块", "zip"),
}

/**
 * 用户持久化构建配置
 */
@Serializable
data class BuildConfigState(
    val stylePreset: HyperOs4StylePreset = HyperOs4StylePreset.HYPEROS4_STANDARD,
    val maskProfile: HyperOs4MaskProfile = HyperOs4MaskProfile.HYPEROS4_OFFICIAL,
    val highlightPolicy: HighlightLayerPolicy = HighlightLayerPolicy.NATIVE_PASSTHROUGH,
    val highlightParams: HighlightParams = HighlightParams(),
    val restoreClassicSystemDynamicIcons: Boolean = false,
    val disableAllDynamicIcons: Boolean = false,
    val disabledDynamicPackages: Set<String> = emptySet(),
    val customIconsTreeUri: String? = null,
    val outputDirTreeUri: String? = null,
    val downloadConcurrency: Int = 6,
    val githubToken: String = "",
    val mirrorPreset: MirrorPreset = MirrorPreset.DIRECT,
    val rawMirrorPrefix: String = "",
    val apiMirrorPrefix: String = "",
    val mountProductPartitionPath: Boolean = true,
    val blockMarketIconOverride: Boolean = true,
)

@Serializable
data class GitHubTreeEntry(
    val path: String,
    val type: String,
    val sha: String,
    val size: Long = 0L,
)

@Serializable
data class CachedBlobMeta(
    val sha: String,
    val size: Long = -1L,
)

@Serializable
data class LocalCacheIndex(
    val commitSha: String = "",
    val commitDateIso: String = "",
    val etag: String = "",
    val adaptedIconCount: Int = 0,
    val syncedThemes: Set<String> = emptySet(),
    val dynamicPackages: List<String> = emptyList(),
    val files: Map<String, String> = emptyMap(),
)

data class DynamicAppItem(
    val packageName: String,
    val label: String,
)

data class ChangelogEntry(
    val date: String,
    val shaShort: String,
    val title: String,
    val author: String,
)

enum class BuildPhase(val label: String) {
    IDLE("就绪"),
    CHECKING_UPDATE("正在检查图标仓库更新…"),
    DOWNLOADING("正在增量下载图标资源…"),
    ASSEMBLING("正在本地装配澎湃OS 4 图标…"),
    PROCESSING_HIGHLIGHT("正在处理柔光玻璃与高光边框…"),
    PACKAGING("正在打包澎湃OS 4 产物…"),
    EXPORTING("正在写入输出目录…"),
    COMPLETED("装配完成"),
    FAILED("执行失败"),
    RATE_LIMITED("GitHub API 触发限流"),
    CANCELLED("任务已取消"),
}

data class BuildProgress(
    val phase: BuildPhase = BuildPhase.IDLE,
    val detail: String = "",
    val completedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val completedItems: Int = 0,
    val totalItems: Int = 0,
    val logs: List<String> = emptyList(),
    val outputFileName: String? = null,
    val outputUriString: String? = null,
    val errorMessage: String? = null,
    val canFallbackToCache: Boolean = false,
) {
    val fraction: Float
        get() = when {
            totalBytes > 0L -> (completedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            totalItems > 0 -> (completedItems.toFloat() / totalItems.toFloat()).coerceIn(0f, 1f)
            phase == BuildPhase.COMPLETED -> 1f
            else -> 0f
        }
}
