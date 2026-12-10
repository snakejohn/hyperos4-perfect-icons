package com.hyperos4.perfecticons.domain.system

import android.annotation.SuppressLint
import android.os.Build

data class HyperOs4Environment(
    val isHyperOs4: Boolean,
    val osDisplayLabel: String,
    val incrementalVersion: String,
    val androidRelease: String,
    val androidSdk: Int,
    val nativeHighlightSupported: Boolean,
)

/**
 * 专为小米澎湃OS 4 设计的运行环境探测（基于 Xiaomi 14 Ultra OS4.0.2.0.XNACNXM / SDK 37 实机属性校准）：
 * - ro.mi.os.version.code = 4
 * - ro.mi.os.version.name = OS4.0
 * - ro.mi.os.version.incremental = OS4.0.2.0.XNACNXM
 */
object HyperOs4Detector {

    fun detect(): HyperOs4Environment {
        val miOsName = getSystemProperty("ro.mi.os.version.name")
        val miOsCode = getSystemProperty("ro.mi.os.version.code")
        val incremental = getSystemProperty("ro.mi.os.version.incremental")
            .ifBlank { getSystemProperty("ro.build.version.incremental") }

        val majorFromCode = miOsCode.trim().toIntOrNull()
        val majorFromName = Regex("OS(\\d+)", RegexOption.IGNORE_CASE)
            .find(miOsName)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val major = majorFromCode ?: majorFromName

        val isOs4 = (major != null && major >= 4) ||
            incremental.startsWith("OS4.", ignoreCase = true)

        val label = when {
            isOs4 -> "小米澎湃OS ${miOsName.removePrefix("OS").ifBlank { "${major ?: 4}.0" }}（原生高光着色器已就绪）"
            major != null -> "小米澎湃OS $major（跨版本构建澎湃OS 4 产物）"
            else -> "非澎湃OS 4 设备（离线装配澎湃OS 4 产物）"
        }

        return HyperOs4Environment(
            isHyperOs4 = isOs4,
            osDisplayLabel = label,
            incrementalVersion = incremental.ifBlank { Build.DISPLAY },
            androidRelease = Build.VERSION.RELEASE,
            androidSdk = Build.VERSION.SDK_INT,
            nativeHighlightSupported = isOs4,
        )
    }

    @SuppressLint("PrivateApi")
    private fun getSystemProperty(key: String): String {
        return runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getMethod("get", String::class.java, String::class.java)
            method.invoke(null, key, "") as? String ?: ""
        }.getOrDefault("")
    }
}
