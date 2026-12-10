package com.hyperos4.perfecticons.domain.assembler

import com.hyperos4.perfecticons.data.model.BuildConfigState
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * 小米澎湃OS 4 MTZ 主题包打包器（对齐小米主题真实 `<theme>` 规范并修复原版 MTZ 三处格式缺陷）：
 * 1. 单张扁平 `<pkg>.png` 保留在 `icons` 内层归档的 `res/drawable-xxhdpi/` 下，确保主题管理器正常加载；
 * 2. 合并仓库 `addition/mtz/` 外壳并使用合法 `<theme>` 结构生成 `description.xml`；
 * 3. 高级附加按文件名展平为 MTZ 根级主题组件；`com.miui.home` 写入合法 22 字节空 ZIP 桩（若用户附加提供自定义 `com.miui.home` 则做逐条目 CRC32 完整性校验）。
 */
class MtzPackager {

    companion object {
        private val MTZ_RESERVED_ROOT_NAMES = setOf(
            "icons", "description.xml", "miui_mod_icons", "preview", "wallpaper",
            "addons", "module.prop", "meta-inf", "system", "dynamicicons",
        )

        internal val EMPTY_ZIP_EOCD = byteArrayOf(
            0x50, 0x4B, 0x05, 0x06,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00,
        )
    }

    fun packageMtz(
        workspace: AssembledWorkspace,
        repoCacheDir: File?,
        stagingDir: File,
        outputMtzFile: File,
        config: BuildConfigState,
        versionTag: String,
    ) {
        if (stagingDir.exists()) stagingDir.deleteRecursively()
        stagingDir.mkdirs()

        // 1. 打包内层 icons 组件（保留 res/drawable-xxhdpi/*.png 单张与分层目录）
        val innerIconsFile = File(stagingDir, "icons")
        zipDirectoryContents(workspace.iconContentDir, innerIconsFile)

        // 2. 合并仓库 addition/mtz 外壳（如 preview/、wallpaper/、description.xml），缺失时使用标准 <theme> 模板
        val mtzShellDir = repoCacheDir?.let { File(it, "addition/mtz") }
        if (mtzShellDir != null && mtzShellDir.isDirectory) {
            copyShellExcludingIcons(mtzShellDir, stagingDir)
        }

        // 清除原版 4 字节非法的 com.miui.home 文本桩
        File(stagingDir, "com.miui.home").delete()

        // 3. 写入合法的 <theme> description.xml
        val descFile = File(stagingDir, "description.xml")
        val assemblyTitle = "${config.stylePreset.displayName}主题"
        if (descFile.isFile) {
            val replaced = descFile.readText(Charsets.UTF_8)
                .replace("themename", assemblyTitle)
            descFile.writeText(replaced, Charsets.UTF_8)
        } else {
            descFile.writeText(buildCanonicalThemeDescriptionXml(config, versionTag), Charsets.UTF_8)
        }

        // 4. 展平高级附加组件到 MTZ 根目录
        if (workspace.addonsStagingDir.isDirectory) {
            flattenAddonsToMtzRoot(workspace.addonsStagingDir, stagingDir)
        }

        // 5. 校验或补写合法的空 ZIP com.miui.home 组件桩
        val homeComponent = File(stagingDir, "com.miui.home")
        if (homeComponent.isFile) {
            verifyValidZipCrc(homeComponent)
        } else {
            homeComponent.writeBytes(EMPTY_ZIP_EOCD)
        }

        // 6. 打包最终 .mtz
        outputMtzFile.parentFile?.mkdirs()
        zipDirectoryContents(stagingDir, outputMtzFile)
    }

    private fun copyShellExcludingIcons(shellDir: File, stagingDir: File) {
        shellDir.walkTopDown().sortedBy { it.path }.forEach { file ->
            val rel = file.relativeTo(shellDir).path
            if (rel.isEmpty() || rel.equals("icons", ignoreCase = true)) return@forEach
            val dest = File(stagingDir, rel)
            if (file.isDirectory) {
                dest.mkdirs()
            } else if (file.isFile) {
                dest.parentFile?.mkdirs()
                file.copyTo(dest, overwrite = true)
            }
        }
    }

    private fun flattenAddonsToMtzRoot(addonsDir: File, mtzRootDir: File) {
        val seen = linkedMapOf<String, File>()
        addonsDir.walkTopDown().sortedBy { it.path }.forEach { file ->
            if (!file.isFile) return@forEach
            if (file.name.lowercase() in MTZ_RESERVED_ROOT_NAMES) {
                throw IOException("高级附加文件名占用了 MTZ 保留组件名：${file.name}")
            }
            if (seen.put(file.name, file) != null) {
                throw IOException("高级附加不同子目录中存在重名组件文件：${file.name}")
            }
        }
        seen.forEach { (name, src) ->
            src.copyTo(File(mtzRootDir, name), overwrite = true)
        }
    }

    private fun verifyValidZipCrc(file: File) {
        try {
            ZipFile(file).use { zip ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val crc = CRC32()
                    zip.getInputStream(entry).use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            crc.update(buffer, 0, read)
                        }
                    }
                    if (entry.crc >= 0 && crc.value != entry.crc) {
                        throw ZipException("CRC mismatch on entry ${entry.name}")
                    }
                }
            }
        } catch (e: ZipException) {
            throw IOException("高级附加提供的 com.miui.home 不是有效的 ZIP 组件归档", e)
        }
    }

    private fun buildCanonicalThemeDescriptionXml(config: BuildConfigState, versionTag: String): String {
        val title = "${config.stylePreset.displayName}&澎湃OS 4完美图标补全"
        val desc = "专为小米澎湃OS 4 本地装配生成（遮罩：${config.maskProfile.displayName}；高光策略：${config.highlightPolicy.displayName}）。补全第三方分层图标并去除营销角标。"
        return """
            <?xml version="1.0" encoding="UTF-8" standalone="no"?>
            <theme>
                <version><![CDATA[$versionTag]]></version>
                <uiVersion>140</uiVersion>
                <author><![CDATA[PedroZ & HyperOS 4 Perfect Icons]]></author>
                <designer><![CDATA[Perfect Icons Project]]></designer>
                <title><![CDATA[$title]]></title>
                <description><![CDATA[$desc]]></description>
                <authors>
                    <author locale="zh_CN"><![CDATA[PedroZ & HyperOS 4 Perfect Icons]]></author>
                </authors>
                <designers>
                    <designer locale="zh_CN"><![CDATA[Perfect Icons Project]]></designer>
                </designers>
                <titles>
                    <title locale="zh_CN"><![CDATA[$title]]></title>
                </titles>
                <descriptions>
                    <description locale="zh_CN"><![CDATA[$desc]]></description>
                </descriptions>
            </theme>
        """.trimIndent() + "\n"
    }

    internal fun zipDirectoryContents(rootDir: File, targetZip: File) {
        targetZip.parentFile?.mkdirs()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(targetZip))).use { zos ->
            fun addNode(node: File, entryPath: String) {
                if (node.isDirectory) {
                    zos.putNextEntry(ZipEntry("$entryPath/"))
                    zos.closeEntry()
                    node.listFiles()?.sortedBy { it.name }?.forEach { child ->
                        addNode(child, "$entryPath/${child.name}")
                    }
                } else if (node.isFile) {
                    zos.putNextEntry(ZipEntry(entryPath))
                    node.inputStream().buffered().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
            rootDir.listFiles()?.sortedBy { it.name }?.forEach { child ->
                addNode(child, child.name)
            }
        }
    }
}
