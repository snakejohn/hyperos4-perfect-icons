package com.hyperos4.perfecticons.domain.assembler

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.hyperos4.perfecticons.data.model.BuildConfigState
import com.hyperos4.perfecticons.data.model.OutputFormat
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 通过 SAF 或 MediaStore Downloads 导出最终产物，不触碰系统分区。
 */
class SafExporter(private val context: Context) {

    fun buildArtifactFileName(config: BuildConfigState, format: OutputFormat): String {
        val ts = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        val tag = config.stylePreset.displayName.replace(" ", "").replace("·", "")
        return when (format) {
            OutputFormat.MTZ -> "${tag}完美图标-$ts.mtz"
            OutputFormat.ROOT_MODULE -> "${tag}模块-$ts.zip"
        }
    }

    fun exportFile(
        sourceFile: File,
        fileName: String,
        treeUriString: String?,
        mimeType: String = "application/octet-stream",
    ): Uri {
        if (!treeUriString.isNullOrBlank()) {
            val treeUri = Uri.parse(treeUriString)
            val dir = DocumentFile.fromTreeUri(context, treeUri)
                ?: throw IOException("无法访问所选输出目录，请重新授权 SAF 目录")
            dir.findFile(fileName)?.delete()
            val outDoc = dir.createFile(mimeType, fileName)
                ?: throw IOException("在输出目录中创建文件失败：$fileName")
            context.contentResolver.openOutputStream(outDoc.uri)?.use { out ->
                sourceFile.inputStream().buffered().use { it.copyTo(out) }
            } ?: throw IOException("无法写入输出文件：$fileName")
            return outDoc.uri
        }

        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/HyperOS4PerfectIcons")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        }

        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("无法在 Download 目录创建产物文件")

        resolver.openOutputStream(uri)?.use { out ->
            sourceFile.inputStream().buffered().use { it.copyTo(out) }
        } ?: throw IOException("写入 Download 目录失败")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        return uri
    }
}
