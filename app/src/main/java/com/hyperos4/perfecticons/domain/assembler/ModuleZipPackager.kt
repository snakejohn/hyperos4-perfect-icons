package com.hyperos4.perfecticons.domain.assembler

import com.hyperos4.perfecticons.data.model.BuildConfigState
import com.hyperos4.perfecticons.data.model.HighlightLayerPolicy
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 小米澎湃OS 4 KernelSU / Magisk / APatch 模块打包器（基于 Xiaomi 14 Ultra OS4.0.2.0.XNACNXM 实机挂载架构）：
 * 1. 模块模式下将 `res/drawable-xxhdpi/<pkg>.png` 单张扁平图标抽离至 `miui_mod_icons/`，
 *    分层与动态图标打包为 `icons` 归档放入 `$MEDIAPATH/theme/default/icons`，并写入空 ZIP `dynamicicons`；
 * 2. 针对澎湃OS 4 `/system/media -> /product/media` 与 MiuiHome `libapp.so` 硬编码 `/product/media/theme/miui_mod_icons/`，
 *    自动解析真实路径并通过 Magisk `REPLACE` + `.replace` + KernelSU OverlayFS `trusted.overlay.opaque` 三重白名单屏蔽原厂 `miui_mod_icons/dynamic`；
 * 3. 修复上游 `post-fs-data.sh` 漏掉澎湃OS 4 新增的 `/data/user/0/com.xiaomi.market/files/miui_mod_icons` 云端牛皮癣覆盖路径；
 * 4. 修复 `update-binary` 在 Magisk / KernelSU / APatch 下的完整 `install_module` 安装闭环。
 */
class ModuleZipPackager {

    fun packageModuleZip(
        workspace: AssembledWorkspace,
        stagingDir: File,
        outputZipFile: File,
        config: BuildConfigState,
        versionTag: String,
        versionCode: Int,
    ) {
        if (stagingDir.exists()) stagingDir.deleteRecursively()
        stagingDir.mkdirs()

        // 复制 icon_content 副本，在模块副本上抽离单张 PNG 至 miui_mod_icons（避免污染同工作区的 MTZ 结构）
        val moduleIconContent = File(stagingDir, "icon_content_mod").apply { mkdirs() }
        workspace.iconContentDir.copyRecursively(moduleIconContent, overwrite = true)

        val flatModIconsDir = File(stagingDir, "miui_mod_icons").apply { mkdirs() }
        val drawableDir = File(moduleIconContent, "res/drawable-xxhdpi")
        drawableDir.listFiles()
            ?.filter { it.isFile && it.extension.equals("png", ignoreCase = true) && !it.name.startsWith("icon_") }
            ?.sortedBy { it.name }
            ?.forEach { flatPng ->
                val target = File(flatModIconsDir, flatPng.name)
                if (!flatPng.renameTo(target)) {
                    flatPng.copyTo(target, overwrite = true)
                    flatPng.delete()
                }
            }

        val innerIconsZip = File(stagingDir, "icons")
        MtzPackager().zipDirectoryContents(moduleIconContent, innerIconsZip)

        outputZipFile.parentFile?.mkdirs()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZipFile))).use { zos ->
            writeTextEntry(zos, "module.prop", buildModuleProp(config, versionTag, versionCode))
            writeTextEntry(zos, "customize.sh", buildCustomizeSh(config))
            writeTextEntry(zos, "post-fs-data.sh", buildPostFsDataSh(config))
            writeTextEntry(zos, "service.sh", buildServiceSh())
            buildSystemProp(config)?.let { sysProp ->
                writeTextEntry(zos, "system.prop", sysProp)
            }
            writeTextEntry(zos, "META-INF/com/google/android/update-binary", UPDATE_BINARY_SCRIPT)
            writeTextEntry(zos, "META-INF/com/google/android/updater-script", "#MAGISK\n")

            // 写入内层 icons 归档
            zos.putNextEntry(ZipEntry("icons"))
            innerIconsZip.inputStream().buffered().use { it.copyTo(zos) }
            zos.closeEntry()

            // 写入抽离后的单张 miui_mod_icons/*.png
            val modPngs = flatModIconsDir.listFiles()?.filter { it.isFile }?.sortedBy { it.name }.orEmpty()
            if (modPngs.isNotEmpty()) {
                zos.putNextEntry(ZipEntry("miui_mod_icons/"))
                zos.closeEntry()
                modPngs.forEach { png ->
                    zos.putNextEntry(ZipEntry("miui_mod_icons/${png.name}"))
                    png.inputStream().buffered().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }

            // 写入用户高级附加 addons/*
            if (workspace.addonsStagingDir.isDirectory) {
                val addonFiles = workspace.addonsStagingDir.walkTopDown()
                    .filter { it.isFile }
                    .sortedBy { it.path }
                    .toList()
                if (addonFiles.isNotEmpty()) {
                    zos.putNextEntry(ZipEntry("addons/"))
                    zos.closeEntry()
                    addonFiles.forEach { addon ->
                        val rel = addon.relativeTo(workspace.addonsStagingDir).invariantSeparatorsPath
                        zos.putNextEntry(ZipEntry("addons/$rel"))
                        addon.inputStream().buffered().use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }
        }
    }

    private fun buildModuleProp(
        config: BuildConfigState,
        versionTag: String,
        versionCode: Int,
    ): String {
        val styleName = config.stylePreset.displayName
        val styleId = config.stylePreset.repoThemeId ?: config.stylePreset.id
        return buildString {
            appendLine("id=MIUIiconsplus")
            appendLine("name=澎湃OS 4 完美图标补全（$styleName）")
            appendLine("version=$versionTag")
            appendLine("versionCode=$versionCode")
            appendLine("author=@PedroZ & HyperOS 4 Perfect Icons")
            appendLine("description=专为小米澎湃OS 4 装配（风格：$styleName / 高光：${config.highlightPolicy.displayName}），原生支持 KernelSU / Magisk / APatch")
            appendLine("theme=${styleName}主题")
            appendLine("themeid=$styleId")
        }
    }

    private fun buildSystemProp(config: BuildConfigState): String? {
        if (!config.highlightParams.overrideLauncherHighlightAlpha) return null
        val alpha = when (config.highlightPolicy) {
            HighlightLayerPolicy.DARK_LOW_GLARE_HIGHLIGHT ->
                (config.highlightParams.intensity * config.highlightParams.darkModeDimming).coerceIn(0.10f, 0.65f)
            else -> config.highlightParams.intensity.coerceIn(0.0f, 1.0f)
        }
        return buildString {
            appendLine("# 澎湃OS 4 MiuiHome (Flutter hyper_theme) 桌面图标边缘高光强度")
            appendLine("hyperos.highlight.alpha=${"%.2f".format(java.util.Locale.US, alpha)}")
        }
    }

    private fun buildCustomizeSh(config: BuildConfigState): String = buildString {
        appendLine("#!/sbin/sh")
        appendLine("SKIPUNZIP=1")
        appendLine()
        appendLine("ui_print \"=============================================\"")
        appendLine("ui_print \"  小米澎湃OS 4 完美图标补全模块\"")
        appendLine("ui_print \"  风格：${config.stylePreset.displayName}\"")
        appendLine("ui_print \"  遮罩：${config.maskProfile.displayName}\"")
        appendLine("ui_print \"  高光：${config.highlightPolicy.displayName}\"")
        appendLine("ui_print \"=============================================\"")
        appendLine()
        appendLine("ANDROID_REL=\"\$(getprop ro.build.version.release)\"")
        appendLine("MI_OS_CODE=\"\$(getprop ro.mi.os.version.code)\"")
        appendLine("MI_OS_INC=\"\$(getprop ro.mi.os.version.incremental)\"")
        appendLine("MIUI_CODE=\"\$(getprop ro.miui.ui.version.code)\"")
        appendLine("ui_print \"- 检测到系统：Android \${ANDROID_REL:-unknown} (\${MI_OS_INC:-MIUI-\${MIUI_CODE}})\"")
        appendLine()
        appendLine("if [ -n \"\$ANDROID_REL\" ] && [ \"\${ANDROID_REL%%.*}\" -lt 10 ] 2>/dev/null; then")
        appendLine("  abort \"! Android 版本过低（需 Android 10+），已中止安装\"")
        appendLine("fi")
        appendLine("if [ -z \"\$MI_OS_CODE\" ] && [ \"\${MIUI_CODE:-0}\" -lt 10 ] 2>/dev/null; then")
        appendLine("  abort \"! 未检测到澎湃OS / MIUI 环境，已中止安装\"")
        appendLine("fi")
        appendLine()
        appendLine("if [ -L \"/system/media\" ]; then")
        appendLine("  REAL_MEDIA=\"\$(realpath /system/media)\"")
        appendLine("  MEDIAPATH=\"system\${REAL_MEDIA}\"")
        appendLine("elif [ -d \"/product/media/theme\" ] && [ \"${config.mountProductPartitionPath}\" = \"true\" ]; then")
        appendLine("  MEDIAPATH=\"system/product/media\"")
        appendLine("elif [ -d \"/system/media\" ]; then")
        appendLine("  MEDIAPATH=\"system/media\"")
        appendLine("else")
        appendLine("  abort \"! 未找到 /system/media 或 /product/media 主题分区\"")
        appendLine("fi")
        appendLine("ui_print \"- 目标挂载路径：/\$MEDIAPATH/theme/\"")
        appendLine()
        appendLine("REPLACE=\"/\$MEDIAPATH/theme/miui_mod_icons/dynamic\"")
        appendLine()
        appendLine("mkdir -p \"\$MODPATH/\$MEDIAPATH/theme/default\"")
        appendLine("mkdir -p \"\$MODPATH/\$MEDIAPATH/theme/miui_mod_icons/dynamic\"")
        appendLine("unzip -oj \"\$ZIPFILE\" icons -d \"\$MODPATH/\$MEDIAPATH/theme/default/\" >&2")
        appendLine("unzip -oj \"\$ZIPFILE\" \"miui_mod_icons/*\" -d \"\$MODPATH/\$MEDIAPATH/theme/miui_mod_icons/\" 2>/dev/null || true")
        appendLine("unzip -oj \"\$ZIPFILE\" \"addons/*\" -d \"\$MODPATH/\$MEDIAPATH/theme/default/\" 2>/dev/null || true")
        appendLine("unzip -oj \"\$ZIPFILE\" module.prop -d \"\$MODPATH/\" >&2")
        appendLine("unzip -oj \"\$ZIPFILE\" post-fs-data.sh -d \"\$MODPATH/\" >&2")
        appendLine("unzip -oj \"\$ZIPFILE\" service.sh -d \"\$MODPATH/\" 2>/dev/null || true")
        appendLine("unzip -oj \"\$ZIPFILE\" system.prop -d \"\$MODPATH/\" 2>/dev/null || true")
        appendLine()
        appendLine("# 写入最小合法空 ZIP 覆盖原厂 dynamicicons，避免与完美图标动态层冲突")
        appendLine("printf '\\120\\113\\005\\006\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000' > \"\$MODPATH/\$MEDIAPATH/theme/default/dynamicicons\"")
        appendLine()
        appendLine("# 兼容 Magisk (.replace) 与 KernelSU / APatch OverlayFS (trusted.overlay.opaque) 屏蔽原厂 dynamic 目录")
        appendLine("touch \"\$MODPATH/\$MEDIAPATH/theme/miui_mod_icons/dynamic/.replace\"")
        appendLine("setfattr -n trusted.overlay.opaque -v y \"\$MODPATH/\$MEDIAPATH/theme/miui_mod_icons/dynamic\" 2>/dev/null || true")
        appendLine()
        appendLine("if command -v set_perm_recursive >/dev/null 2>&1; then")
        appendLine("  set_perm_recursive \"\$MODPATH\" 0 0 0755 0644")
        appendLine("else")
        appendLine("  chmod -R 0644 \"\$MODPATH\" 2>/dev/null || true")
        appendLine("  find \"\$MODPATH\" -type d -exec chmod 0755 {} + 2>/dev/null || true")
        appendLine("fi")
        appendLine()
        appendLine("ui_print \"- 正在清理澎湃OS 4 图标与桌面包缓存…\"")
        appendLine("settings put system key_miui_mod_icon_enable 1 2>/dev/null || true")
        appendLine("rm -rf /data/system/package_cache/* 2>/dev/null || true")
        appendLine("rm -rf /data/system/theme_magic/customized_icons/* 2>/dev/null || true")
        appendLine("ui_print \"√ 安装完成！重启设备后即可生效（若未刷新请在主题壁纸重选一次默认图标）\"")
    }

    private fun buildServiceSh(): String = buildString {
        appendLine("#!/system/bin/sh")
        appendLine("# 确保官改/移植包开机后自动启用系统完美图标修饰开关")
        appendLine("until [ \"\$(getprop sys.boot_completed)\" = \"1\" ]; do")
        appendLine("  sleep 3")
        appendLine("done")
        appendLine("settings put system key_miui_mod_icon_enable 1 2>/dev/null || true")
    }

    private fun buildPostFsDataSh(config: BuildConfigState): String = buildString {
        appendLine("#!/system/bin/sh")
        appendLine("MODDIR=\"\${0%/*}\"")
        if (config.blockMarketIconOverride) {
            appendLine("# 拦截小米应用商店云端下发营销图标（含澎湃OS 4 新增的 files/miui_mod_icons 路径）")
            appendLine("for DIR in \\")
            appendLine("  /data/user/0/com.xiaomi.market/files/download_icon \\")
            appendLine("  /data/user/0/com.xiaomi.market/cache/icons \\")
            appendLine("  /data/user/0/com.xiaomi.market/files/miui_mod_icons; do")
            appendLine("  if [ -d \"\$DIR\" ]; then")
            appendLine("    chattr -i \"\$DIR\" 2>/dev/null || true")
            appendLine("    rm -rf \"\$DIR\"/* 2>/dev/null || true")
            appendLine("    chattr +i \"\$DIR\" 2>/dev/null || true")
            appendLine("  fi")
            appendLine("done")
        }
    }

    private fun writeTextEntry(zos: ZipOutputStream, entryName: String, content: String) {
        val unixContent = content.replace("\r\n", "\n")
        zos.putNextEntry(ZipEntry(entryName))
        zos.write(unixContent.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    companion object {
        private val UPDATE_BINARY_SCRIPT = """
            #!/sbin/sh
            umask 022
            ui_print() { echo "${'$'}1"; }
            OUTFD=${'$'}2
            ZIPFILE=${'$'}3

            mount /data 2>/dev/null

            if [ -f /data/adb/magisk/util_functions.sh ]; then
              . /data/adb/magisk/util_functions.sh
              if [ "${'$'}{MAGISK_VER_CODE:-20400}" -lt 20400 ]; then
                ui_print "! Please install Magisk v20.4+"
                exit 1
              fi
              install_module
              exit 0
            fi

            # KernelSU / APatch CLI or Recovery fallback
            if [ -x /data/adb/ksud ]; then
              /data/adb/ksud module install "${'$'}ZIPFILE"
              exit ${'$'}?
            elif [ -x /data/adb/apd ]; then
              /data/adb/apd module install "${'$'}ZIPFILE"
              exit ${'$'}?
            fi

            ui_print "! 未找到 Magisk / KernelSU / APatch 安装环境"
            exit 1
        """.trimIndent() + "\n"
    }
}
