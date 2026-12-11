package com.hyperos4.perfecticons.domain.assembler

import com.hyperos4.perfecticons.data.model.BuildConfigState
import com.hyperos4.perfecticons.data.model.HyperOs4MaskProfile
import com.hyperos4.perfecticons.domain.graphics.HyperOs4HighlightEngine
import java.io.File
import java.io.IOException

data class AssembledWorkspace(
    val iconContentDir: File,
    val addonsStagingDir: File,
)

/**
 * 小米澎湃OS 4 本地图标装配流水线（基于实机 OS4.0.2.0.XNACNXM 与上游真实仓库结构）：
 * 1. 基础第三方分层图标库 icons/<pkg>/0.png,1.png 展开至 res/drawable-xxhdpi/<pkg>/
 * 2. 所选澎湃主题层覆盖：themes/<id>/icons -> res/drawable-xxhdpi/，themes/<id>/layer_animating_icons -> layer_animating_icons/
 * 3. 共用动态图标合并：themes/common/layer_animating_icons -> layer_animating_icons/
 * 4. 禁用动态图标过滤（严格先于自定义图标导入，保留原版语义，使自定义动态图标不受禁用列表误删）
 * 5. 写入澎湃OS 4 官方标准 transform_config.xml（SupportLayerIcon + UseDynamicIcon + ConfigIconMask）
 * 6. 澎湃OS 4 高光边框与柔光玻璃引擎（原生透传零重编码；柔光玻璃/暗色防眩光并发渲染 + icon_border.png）
 * 7. 导入用户自定义图标与高级附加（同时兼容中文目录名“静态图标/动态图标/高级附加”与英文别名）
 *
 * 注：扁平单张 PNG 是否抽离至 miui_mod_icons 由下游打包器按格式决定（MTZ 必须保留在 res/drawable-xxhdpi，Root 模块抽离至 miui_mod_icons）
 */
class IconAssembler(
    private val highlightEngine: HyperOs4HighlightEngine? = null,
) {

    companion object {
        private val VALID_PACKAGE_REGEX = Regex("[A-Za-z0-9_][A-Za-z0-9._-]*")

        private const val LEGACY_FULL_MASK_SVG =
            "M100 63.2218C100 73.8128 100 79.1083 98.1974 84.809C95.9321 91.0327 91.0295 95.9353 84.8058 98.2006C79.7827 99.7891 75.0686 99.9776 66.7731 100H50H33.2269C24.9314 99.9776 20.2173 99.7891 15.1942 98.2006C8.97051 95.9353 4.06795 91.0327 1.80256 84.809C0 79.1083 0 73.8128 0 63.2218V50V36.7782C0 26.1872 0 20.8917 1.80256 15.191C4.06795 8.96731 8.97051 4.06474 15.1942 1.79936C20.2173 0.210897 24.9314 0.0224359 33.2269 0H50H66.7731C75.0686 0.0224359 79.7827 0.210897 84.8058 1.79936C91.0295 4.06474 95.9321 8.96731 98.1974 15.191C100 20.8917 100 26.1872 100 36.7782V50V63.2218Z"

        private const val CLASSIC_INSET_MASK_SVG =
            "M96.4286 62.2772C96.4286 72.1118 96.4286 77.029 94.7547 82.3225C92.6512 88.1016 88.0988 92.654 82.3196 94.7576C77.6553 96.2326 73.278 96.4076 65.575 96.4284H50H34.425C26.722 96.4076 22.3446 96.2326 17.6803 94.7576C11.9012 92.654 7.34879 88.1016 5.24522 82.3225C3.57141 77.029 3.57141 72.1118 3.57141 62.2772V49.9999V37.7225C3.57141 27.888 3.57141 22.9707 5.24522 17.6772C7.34879 11.8981 11.9012 7.34569 17.6803 5.24212C22.3446 3.76712 26.722 3.59212 34.425 3.57129H50H65.575C73.278 3.59212 77.6553 3.76712 82.3196 5.24212C88.0988 7.34569 92.6512 11.8981 94.7547 17.6772C96.4286 22.9707 96.4286 27.888 96.4286 37.7225V49.9999V62.2772Z"
    }

    suspend fun assemble(
        repoCacheDir: File,
        workRootDir: File,
        config: BuildConfigState,
        customIconsStagingDir: File? = null,
        onStageMessage: (String) -> Unit = {},
        onHighlightProgress: (Int, Int) -> Unit = { _, _ -> },
    ): AssembledWorkspace {
        if (workRootDir.exists()) workRootDir.deleteRecursively()
        val iconContentDir = File(workRootDir, "icon_content")
        val drawableDir = File(iconContentDir, "res/drawable-xxhdpi").apply { mkdirs() }
        val dynamicDir = File(iconContentDir, "layer_animating_icons")
        val addonsStagingDir = File(workRootDir, "addons_staging")

        // Step 1: 展开基础第三方分层图标库 -> res/drawable-xxhdpi/
        onStageMessage("展开基础第三方分层图标库…")
        val baseIconsDir = File(repoCacheDir, "icons")
        if (!baseIconsDir.isDirectory) {
            throw IOException("本地缓存缺少主图标库 icons/ 目录，请先联网同步")
        }
        copyDirectoryMerge(baseIconsDir, drawableDir)

        // Step 1.5: 可选补回澎湃经典 17 款系统应用退出动态图标（先铺底，后续由 HyperOS4 原生 5 款动态图标覆盖，兼顾原生新视觉与设置/相机/相册退出动画）
        if (config.restoreClassicSystemDynamicIcons && !config.disableAllDynamicIcons) {
            val classicSysDynamic = File(repoCacheDir, "themes/Hyper/layer_animating_icons")
            if (classicSysDynamic.isDirectory) {
                onStageMessage("补回澎湃经典系统应用退出动态图标…")
                copyDirectoryMerge(classicSysDynamic, dynamicDir.apply { mkdirs() })
            }
        }

        // Step 2: 应用所选澎湃OS 4/3/Classic 主题覆盖
        config.stylePreset.repoThemeId?.let { themeId ->
            require(themeId.matches(Regex("[A-Za-z0-9_-]+"))) { "非法的主题标识: $themeId" }
            val themeRoot = File(repoCacheDir, "themes/$themeId")
            if (themeRoot.isDirectory) {
                onStageMessage("合并主题图标层：${config.stylePreset.displayName}")
                val themeIcons = File(themeRoot, "icons")
                if (themeIcons.isDirectory) {
                    copyDirectoryMerge(themeIcons, drawableDir)
                }
                val themeDynamic = File(themeRoot, "layer_animating_icons")
                if (themeDynamic.isDirectory) {
                    copyDirectoryMerge(themeDynamic, dynamicDir.apply { mkdirs() })
                }
            }
        }

        // Step 3: 合并共用动态图标 themes/common/layer_animating_icons
        val sharedDynamic = File(repoCacheDir, "themes/common/layer_animating_icons")
        if (sharedDynamic.isDirectory) {
            onStageMessage("合并共用动态图标 (layer_animating_icons)…")
            copyDirectoryMerge(sharedDynamic, dynamicDir.apply { mkdirs() })
        }

        // Step 4: 禁用动态图标过滤（严格先于自定义图标导入）
        if (dynamicDir.exists()) {
            if (config.disableAllDynamicIcons) {
                onStageMessage("已禁用全部动态图标")
                dynamicDir.deleteRecursively()
            } else if (config.disabledDynamicPackages.isNotEmpty()) {
                val validPkgs = config.disabledDynamicPackages.filter { isSafePackageName(it) }.sorted()
                if (validPkgs.isNotEmpty()) {
                    onStageMessage("正在移除已禁用的 ${validPkgs.size} 个动态图标…")
                    validPkgs.forEach { pkg ->
                        File(dynamicDir, pkg).deleteRecursively()
                    }
                }
            }
        }

        // Step 5: 写入澎湃OS 4 真实规范 transform_config.xml
        onStageMessage("写入遮罩配置：${config.maskProfile.displayName}")
        writeTransformConfig(
            repoCacheDir = repoCacheDir,
            iconContentDir = iconContentDir,
            config = config,
        )

        // Step 6: 澎湃OS 4 高光边框与柔光玻璃引擎处理
        if (highlightEngine != null) {
            onStageMessage("应用高光策略：${config.highlightPolicy.displayName}")
            highlightEngine.applyPolicy(
                iconContentDir = iconContentDir,
                preset = config.stylePreset,
                policy = config.highlightPolicy,
                params = config.highlightParams,
                onItemProcessed = onHighlightProgress,
            )
        }

        // Step 7: 导入用户自定义图标与高级附加（兼容原版中文目录名与英文目录名）
        if (customIconsStagingDir != null && customIconsStagingDir.isDirectory) {
            onStageMessage("导入用户自定义图标与高级附加…")
            mergeCustomIcons(
                customDir = customIconsStagingDir,
                drawableDir = drawableDir,
                dynamicDir = dynamicDir,
                addonsStagingDir = addonsStagingDir,
            )
        }

        return AssembledWorkspace(
            iconContentDir = iconContentDir,
            addonsStagingDir = addonsStagingDir,
        )
    }

    private fun writeTransformConfig(
        repoCacheDir: File,
        iconContentDir: File,
        config: BuildConfigState,
    ) {
        val targetFile = File(iconContentDir, "transform_config.xml")
        val useDynamic = !config.disableAllDynamicIcons
        val profile = config.maskProfile

        if (profile.svgMaskPath != null) {
            targetFile.writeText(
                buildTransformConfigXml(maskSvg = profile.svgMaskPath, useDynamicIcon = useDynamic),
                Charsets.UTF_8,
            )
            return
        }

        val repoMaskFile = File(repoCacheDir, "addition/${profile.repoFallbackFile}")
        if (repoMaskFile.isFile) {
            repoMaskFile.copyTo(targetFile, overwrite = true)
        } else {
            val fallbackSvg = when (profile) {
                HyperOs4MaskProfile.MIUI_CLASSIC_INSET -> CLASSIC_INSET_MASK_SVG
                else -> LEGACY_FULL_MASK_SVG
            }
            targetFile.writeText(
                buildTransformConfigXml(
                    maskSvg = fallbackSvg,
                    useDynamicIcon = profile != HyperOs4MaskProfile.MIUI_CLASSIC_INSET && useDynamic,
                ),
                Charsets.UTF_8,
            )
        }
    }

    private fun buildTransformConfigXml(maskSvg: String, useDynamicIcon: Boolean): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("<IconTransform>")
        appendLine("""    <Config name="SupportLayerIcon" value="true" />""")
        appendLine("""    <Config name="UseDynamicIcon" value="$useDynamicIcon" />""")
        appendLine("""    <Config name="ConfigIconMask" value="$maskSvg" />""")
        appendLine("</IconTransform>")
    }

    private fun mergeCustomIcons(
        customDir: File,
        drawableDir: File,
        dynamicDir: File,
        addonsStagingDir: File,
    ) {
        // 静态图标（支持扁平 <pkg>.png 与分层 <pkg>/0.png,1.png 以及自定义 icon_border.png）
        listOf("静态图标", "static").forEach { dirName ->
            val sub = File(customDir, dirName)
            if (sub.isDirectory) copyDirectoryMerge(sub, drawableDir)
        }

        // 动态图标（layer_animating_icons）
        listOf("动态图标", "layer_animating_icons", "fancy_icons").forEach { dirName ->
            val sub = File(customDir, dirName)
            if (sub.isDirectory) copyDirectoryMerge(sub, dynamicDir.apply { mkdirs() })
        }

        // 高级附加（addons，如自定义 com.miui.home、status_bar 等主题组件）
        listOf("高级附加", "addons").forEach { dirName ->
            val sub = File(customDir, dirName)
            if (sub.isDirectory) copyDirectoryMerge(sub, addonsStagingDir.apply { mkdirs() })
        }

        // 自定义根目录直放的单张 PNG 归入 res/drawable-xxhdpi/
        customDir.listFiles()
            ?.filter { it.isFile && it.extension.equals("png", ignoreCase = true) }
            ?.sortedBy { it.name }
            ?.forEach { png ->
                png.copyTo(File(drawableDir, png.name), overwrite = true)
            }
    }

    private fun isSafePackageName(pkg: String): Boolean {
        return pkg != "." && pkg != ".." && VALID_PACKAGE_REGEX.matches(pkg)
    }

    private fun copyDirectoryMerge(source: File, destination: File) {
        if (!source.isDirectory) return
        source.walkTopDown().sortedBy { it.path }.forEach { file ->
            val rel = file.relativeTo(source).path
            if (rel.isEmpty()) return@forEach
            val destFile = File(destination, rel)
            if (file.isDirectory) {
                if (destFile.isFile) destFile.delete()
                destFile.mkdirs()
            } else if (file.isFile) {
                if (destFile.isDirectory) destFile.deleteRecursively()
                destFile.parentFile?.mkdirs()
                file.copyTo(destFile, overwrite = true)
            }
        }
    }
}
