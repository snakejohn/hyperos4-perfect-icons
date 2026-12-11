package com.hyperos4.perfecticons

import com.hyperos4.perfecticons.data.model.BuildConfigState
import com.hyperos4.perfecticons.data.model.HighlightLayerPolicy
import com.hyperos4.perfecticons.data.model.HighlightParams
import com.hyperos4.perfecticons.data.model.HyperOs4MaskProfile
import com.hyperos4.perfecticons.data.model.HyperOs4StylePreset
import com.hyperos4.perfecticons.domain.assembler.IconAssembler
import com.hyperos4.perfecticons.domain.assembler.ModuleZipPackager
import com.hyperos4.perfecticons.domain.assembler.MtzPackager
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class IconAssemblerAndPackagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `assembler places layered and flat icons accurately and packages valid MTZ and KernelSU module`() = runTest {
        val repoCache = tempFolder.newFolder("repo_cache")
        val workRoot = File(tempFolder.root, "work_root")
        val customIcons = tempFolder.newFolder("custom_icons")

        // 1. 模拟真实上游主图标库：icons/<pkg>/0.png + 1.png（第三方分层图标）
        File(repoCache, "icons/com.demo.thirdparty/0.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(10, 20, 30))
        }
        File(repoCache, "icons/com.demo.thirdparty/1.png").apply {
            writeBytes(byteArrayOf(40, 50, 60))
        }

        // 2. 模拟真实上游 themes/HyperOS4：含单张 <sys>.png、分层 <sys>/0.png 及动态图标
        File(repoCache, "themes/HyperOS4/icons/com.android.camera.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        File(repoCache, "themes/HyperOS4/icons/com.android.camera/0.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(5, 6, 7))
        }
        File(repoCache, "themes/HyperOS4/layer_animating_icons/com.android.calendar/config.xml").apply {
            parentFile?.mkdirs()
            writeText("<Config/>")
        }

        // 3. 模拟共用动态图标 themes/common/layer_animating_icons
        File(repoCache, "themes/common/layer_animating_icons/com.android.deskclock/config.xml").apply {
            parentFile?.mkdirs()
            writeText("<RepoClock/>")
        }

        // 4. 模拟 addition/mtz 外壳（含原版 4 字节非法的 com.miui.home 文本桩）
        File(repoCache, "addition/mtz/description.xml").apply {
            parentFile?.mkdirs()
            writeText("<theme><title><![CDATA[themename&完美图标]]></title><uiVersion>10</uiVersion></theme>")
        }
        File(repoCache, "addition/mtz/com.miui.home").writeText("null")

        // 5. 模拟用户自定义图标（中文目录名“动态图标”重新提供被禁用的时钟，验证禁用过滤在自定义导入之前执行）
        File(customIcons, "动态图标/com.android.deskclock/config.xml").apply {
            parentFile?.mkdirs()
            writeText("<CustomClock/>")
        }
        File(customIcons, "高级附加/sub/com.android.systemui").apply {
            parentFile?.mkdirs()
            writeBytes(MtzPackager.EMPTY_ZIP_EOCD)
        }

        val config = BuildConfigState(
            stylePreset = HyperOs4StylePreset.HYPEROS4_STANDARD,
            maskProfile = HyperOs4MaskProfile.HYPEROS4_OFFICIAL,
            highlightPolicy = HighlightLayerPolicy.DARK_LOW_GLARE_HIGHLIGHT,
            highlightParams = HighlightParams(overrideLauncherHighlightAlpha = true),
            disabledDynamicPackages = setOf("com.android.deskclock", "com.android.calendar"),
        )

        val assembled = IconAssembler(highlightEngine = null).assemble(
            repoCacheDir = repoCache,
            workRootDir = workRoot,
            config = config,
            customIconsStagingDir = customIcons,
        )

        // 验证分层图标进入了 res/drawable-xxhdpi/<pkg>/0.png
        assertTrue(File(assembled.iconContentDir, "res/drawable-xxhdpi/com.demo.thirdparty/0.png").isFile)
        assertTrue(File(assembled.iconContentDir, "res/drawable-xxhdpi/com.android.camera.png").isFile)

        // 验证仓库日历动态图标已被禁用过滤，而用户自定义时钟动态图标被保留
        assertFalse(File(assembled.iconContentDir, "layer_animating_icons/com.android.calendar").exists())
        val clockXml = File(assembled.iconContentDir, "layer_animating_icons/com.android.deskclock/config.xml")
        assertTrue(clockXml.isFile)
        assertEquals("<CustomClock/>", clockXml.readText())

        // 验证 transform_config.xml 采用澎湃OS 4 实机提取的官方连续曲率 ConfigIconMask，无虚构非法标签
        val transformXml = File(assembled.iconContentDir, "transform_config.xml").readText()
        assertTrue(transformXml.contains("""<Config name="SupportLayerIcon" value="true" />"""))
        assertTrue(transformXml.contains("""<Config name="UseDynamicIcon" value="true" />"""))
        assertTrue(transformXml.contains("M 0 42.7 C 0 27.7 0 20.3 2.9 14.6"))
        assertFalse(transformXml.contains("PointsMapping"))

        // 验证 MTZ 打包：单张 PNG 必须保留在 icons 内部，com.miui.home 为合法 22 字节空 ZIP，高级附加展平到根
        val mtzFile = File(tempFolder.root, "out.mtz")
        MtzPackager().packageMtz(
            workspace = assembled,
            repoCacheDir = repoCache,
            stagingDir = File(tempFolder.root, "mtz_stage"),
            outputMtzFile = mtzFile,
            config = config,
            versionTag = "202612102100",
        )
        ZipFile(mtzFile).use { mtz ->
            val desc = mtz.getInputStream(mtz.getEntry("description.xml")).bufferedReader().readText()
            assertTrue(desc.contains("<theme>"))
            assertTrue(desc.contains("澎湃OS 4 · 官方原生主题"))
            assertNotNull(mtz.getEntry("com.android.systemui"))
            val homeBytes = mtz.getInputStream(mtz.getEntry("com.miui.home")).readBytes()
            assertEquals(22, homeBytes.size)

            val innerIconsTemp = File(tempFolder.root, "mtz_inner_icons.zip")
            mtz.getInputStream(mtz.getEntry("icons")).use { input ->
                innerIconsTemp.outputStream().use { input.copyTo(it) }
            }
            ZipFile(innerIconsTemp).use { inner ->
                assertNotNull("MTZ must keep flat PNG inside icons archive", inner.getEntry("res/drawable-xxhdpi/com.android.camera.png"))
                assertNotNull(inner.getEntry("res/drawable-xxhdpi/com.demo.thirdparty/0.png"))
            }
        }

        // 验证 KernelSU / Magisk 模块打包：单张 PNG 抽离至 miui_mod_icons/，包含真实安装脚本与澎湃OS 4 防覆盖
        val modFile = File(tempFolder.root, "mod.zip")
        ModuleZipPackager().packageModuleZip(
            workspace = assembled,
            stagingDir = File(tempFolder.root, "mod_stage"),
            outputZipFile = modFile,
            config = config,
            versionTag = "202612102100",
            versionCode = 20261210,
        )
        ZipFile(modFile).use { zip ->
            assertNotNull(zip.getEntry("module.prop"))
            assertNotNull(zip.getEntry("icons"))
            assertNotNull("Module must separate flat PNG to miui_mod_icons/", zip.getEntry("miui_mod_icons/com.android.camera.png"))
            assertNotNull(zip.getEntry("addons/sub/com.android.systemui"))

            val updateBinary = zip.getInputStream(zip.getEntry("META-INF/com/google/android/update-binary")).bufferedReader().readText()
            assertTrue(updateBinary.contains("install_module"))
            assertTrue(updateBinary.contains("ksud"))

            val customizeSh = zip.getInputStream(zip.getEntry("customize.sh")).bufferedReader().readText()
            assertTrue(customizeSh.contains("trusted.overlay.opaque"))
            assertTrue(customizeSh.contains("dynamic/.replace"))
            assertTrue(customizeSh.contains("dynamicicons"))
            assertTrue(customizeSh.contains("key_miui_mod_icon_enable 1"))

            val serviceSh = zip.getInputStream(zip.getEntry("service.sh")).bufferedReader().readText()
            assertTrue(serviceSh.contains("key_miui_mod_icon_enable 1"))

            val postFs = zip.getInputStream(zip.getEntry("post-fs-data.sh")).bufferedReader().readText()
            assertTrue(postFs.contains("/data/user/0/com.xiaomi.market/files/miui_mod_icons"))

            val sysProp = zip.getInputStream(zip.getEntry("system.prop")).bufferedReader().readText()
            assertTrue(sysProp.contains("hyperos.highlight.alpha="))

            val modInnerIconsTemp = File(tempFolder.root, "mod_inner_icons.zip")
            zip.getInputStream(zip.getEntry("icons")).use { input ->
                modInnerIconsTemp.outputStream().use { input.copyTo(it) }
            }
            ZipFile(modInnerIconsTemp).use { inner ->
                assertEquals(null, inner.getEntry("res/drawable-xxhdpi/com.android.camera.png"))
                assertNotNull(inner.getEntry("res/drawable-xxhdpi/com.demo.thirdparty/0.png"))
            }
        }
    }

    @Test
    fun `restoreClassicSystemDynamicIcons backports missing system animations while keeping HyperOS4 native ones on top`() = runTest {
        val repoCache = tempFolder.newFolder("repo_cache_backport")
        File(repoCache, "icons").mkdirs()
        File(repoCache, "themes/Hyper/layer_animating_icons/com.android.settings/config.xml").apply {
            parentFile?.mkdirs()
            writeText("<ClassicSettingsAnim/>")
        }
        File(repoCache, "themes/Hyper/layer_animating_icons/com.android.calendar/config.xml").apply {
            parentFile?.mkdirs()
            writeText("<ClassicCalendarAnim/>")
        }
        File(repoCache, "themes/HyperOS4/layer_animating_icons/com.android.calendar/config.xml").apply {
            parentFile?.mkdirs()
            writeText("<HyperOs4NativeCalendarAnim/>")
        }

        val disabledCfg = BuildConfigState(
            stylePreset = HyperOs4StylePreset.HYPEROS4_STANDARD,
            restoreClassicSystemDynamicIcons = false,
        )
        val defaultAssembled = IconAssembler(highlightEngine = null).assemble(
            repoCacheDir = repoCache,
            workRootDir = File(tempFolder.root, "work_default"),
            config = disabledCfg,
        )
        assertFalse(File(defaultAssembled.iconContentDir, "layer_animating_icons/com.android.settings").exists())
        assertEquals(
            "<HyperOs4NativeCalendarAnim/>",
            File(defaultAssembled.iconContentDir, "layer_animating_icons/com.android.calendar/config.xml").readText(),
        )

        val enabledCfg = disabledCfg.copy(restoreClassicSystemDynamicIcons = true)
        val backportAssembled = IconAssembler(highlightEngine = null).assemble(
            repoCacheDir = repoCache,
            workRootDir = File(tempFolder.root, "work_backport"),
            config = enabledCfg,
        )
        assertEquals(
            "<ClassicSettingsAnim/>",
            File(backportAssembled.iconContentDir, "layer_animating_icons/com.android.settings/config.xml").readText(),
        )
        assertEquals(
            "HyperOS 4 native dynamic icon must override classic backport when both exist",
            "<HyperOs4NativeCalendarAnim/>",
            File(backportAssembled.iconContentDir, "layer_animating_icons/com.android.calendar/config.xml").readText(),
        )
    }
}
