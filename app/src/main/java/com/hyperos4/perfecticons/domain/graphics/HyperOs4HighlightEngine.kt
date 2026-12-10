package com.hyperos4.perfecticons.domain.graphics

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import com.hyperos4.perfecticons.data.model.HighlightLayerPolicy
import com.hyperos4.perfecticons.data.model.HighlightParams
import com.hyperos4.perfecticons.data.model.HyperOs4StylePreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * 澎湃OS 4 图标高光边框（icon_border.png）与柔光玻璃基底并发渲染引擎。
 *
 * 实机逆向对齐（Xiaomi 14 Ultra · OS4.0.2.0.XNACNXM）：
 * 1. MiuiHome (Flutter + hyper_theme) 内置遮罩分辨率为 268x268，桌面自带 edges_filter.frag 实时高光着色器；
 * 2. miui-framework.jar IconCustomizer 识别的顶层边框高光资源文件名为 `res/drawable-xxhdpi/icon_border.png`；
 * 3. 在 `NATIVE_PASSTHROUGH`（且非柔光玻璃风格）下采用**零重编码无损直通**，不改写原始 PNG，秒速完成且杜绝双重高光发白；
 * 4. 在柔光玻璃 / 暗色防眩光模式下，真正针对 `res/drawable-xxhdpi/<pkg>/0.png` 静态分层图标背景层进行多协程并发合成。
 */
class HyperOs4HighlightEngine {

    companion object {
        const val STANDARD_ICON_ASSET_SIZE = 268
    }

    suspend fun applyPolicy(
        iconContentDir: File,
        preset: HyperOs4StylePreset,
        policy: HighlightLayerPolicy,
        params: HighlightParams,
        onItemProcessed: (done: Int, total: Int) -> Unit = { _, _ -> },
    ) = coroutineScope {
        val drawableDir = File(iconContentDir, "res/drawable-xxhdpi").apply { mkdirs() }
        val borderFile = File(drawableDir, "icon_border.png")
        val legacyHighlightFile = File(drawableDir, "icon_highlight.png")
        if (legacyHighlightFile.exists()) legacyHighlightFile.delete()

        // 1. 生成或清理系统 IconCustomizer 顶层高光边框 icon_border.png (268x268)
        if (policy.generatesIconBorderAsset) {
            val isDarkDimmed = policy == HighlightLayerPolicy.DARK_LOW_GLARE_HIGHLIGHT
            val borderBitmap = generateIconBorderLayer(
                size = STANDARD_ICON_ASSET_SIZE,
                params = params,
                darkLowGlare = isDarkDimmed,
            )
            savePng(borderBitmap, borderFile)
            borderBitmap.recycle()
        } else if (borderFile.exists()) {
            borderFile.delete()
        }

        // 2. 判断是否需要对静态分层图标 (res/drawable-xxhdpi/<pkg>/0.png) 执行柔光玻璃或暗色压暗合成
        val isDarkGlass = preset == HyperOs4StylePreset.HYPEROS4_SOFT_GLASS_DARK ||
            policy == HighlightLayerPolicy.DARK_LOW_GLARE_HIGHLIGHT
        val enableSoftGlassBase =
            policy == HighlightLayerPolicy.SOFT_GLASS_WITH_NATIVE_HIGHLIGHT ||
                policy == HighlightLayerPolicy.DARK_LOW_GLARE_HIGHLIGHT ||
                preset == HyperOs4StylePreset.HYPEROS4_SOFT_GLASS_LIGHT ||
                preset == HyperOs4StylePreset.HYPEROS4_SOFT_GLASS_DARK

        // 原生高光透传模式：零重编码直通，完整保留原图画质并交由系统 ConfigIconMask + 原生高光着色器硬件合成
        if (!enableSoftGlassBase) {
            onItemProcessed(1, 1)
            return@coroutineScope
        }

        val layeredPkgDirs = drawableDir.listFiles()
            ?.filter { it.isDirectory && File(it, "0.png").isFile }
            .orEmpty()

        if (layeredPkgDirs.isEmpty()) {
            onItemProcessed(1, 1)
            return@coroutineScope
        }

        val total = layeredPkgDirs.size
        val doneCounter = AtomicInteger(0)
        val workers = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
        val semaphore = Semaphore(workers)

        layeredPkgDirs.map { pkgDir ->
            async(Dispatchers.Default) {
                ensureActive()
                semaphore.withPermit {
                    ensureActive()
                    processLayeredIconForHyperOs4(
                        pkgDir = pkgDir,
                        isDarkGlass = isDarkGlass,
                        curvature = params.squircleCurvature,
                    )
                    val done = doneCounter.incrementAndGet()
                    if (done == total || done % 25 == 0) {
                        onItemProcessed(done, total)
                    }
                }
            }
        }.awaitAll()
    }

    /**
     * 生成符合 miui-framework IconCustomizer 规范的 268x268 顶层高光边框贴图（icon_border.png）
     */
    fun generateIconBorderLayer(
        size: Int,
        params: HighlightParams,
        darkLowGlare: Boolean,
    ): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val squircle = buildSquirclePath(size.toFloat(), size.toFloat(), params.squircleCurvature, inset = 1.5f)

        val effectiveIntensity = if (darkLowGlare) {
            (params.intensity * params.darkModeDimming).coerceIn(0.12f, 0.55f)
        } else {
            params.intensity.coerceIn(0.10f, 1.0f)
        }

        val rad = Math.toRadians(params.lightAngleDegrees.toDouble())
        val cx = size / 2f
        val cy = size / 2f
        val dx = (cos(rad) * size * 0.5).toFloat()
        val dy = (-sin(rad) * size * 0.5).toFloat()
        val x0 = cx - dx
        val y0 = cy - dy
        val x1 = cx + dx
        val y1 = cy + dy

        canvas.save()
        canvas.clipPath(squircle)

        val topSheenAlpha = (effectiveIntensity * if (darkLowGlare) 36 else 64).toInt().coerceIn(0, 255)
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                x0, y0, cx, cy,
                Color.argb(topSheenAlpha, 255, 255, 255),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), sheenPaint)

        val primaryRimAlpha = (effectiveIntensity * if (darkLowGlare) 128 else 220).toInt().coerceIn(0, 255)
        val secondaryRimAlpha = (effectiveIntensity * if (darkLowGlare) 22 else 46).toInt().coerceIn(0, 255)
        val rimTintR = if (darkLowGlare) 216 else 255
        val rimTintG = if (darkLowGlare) 230 else 255
        val rimTintB = 255

        val strokePx = (size * params.rimWidthRatio).coerceIn(2f, 9f)
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokePx
            shader = LinearGradient(
                x0, y0, x1, y1,
                Color.argb(primaryRimAlpha, rimTintR, rimTintG, rimTintB),
                Color.argb(secondaryRimAlpha, rimTintR, rimTintG, rimTintB),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawPath(squircle, rimPaint)
        canvas.restore()
        return out
    }

    private fun processLayeredIconForHyperOs4(
        pkgDir: File,
        isDarkGlass: Boolean,
        curvature: Float,
    ) {
        val bgFile = File(pkgDir, "0.png")
        val fgFile = File(pkgDir, "1.png")
        if (!bgFile.isFile) return

        val bgBitmap = BitmapFactory.decodeFile(bgFile.absolutePath) ?: return
        val fgBitmap = if (fgFile.isFile) BitmapFactory.decodeFile(fgFile.absolutePath) else null

        try {
            val ambientColor = fgBitmap?.let { extractDominantColor(it) } ?: extractDominantColor(bgBitmap)
            val glassBg = renderSoftGlassBaseWithoutBakedHighlight(
                source = bgBitmap,
                ambientColor = ambientColor,
                isDarkGlass = isDarkGlass,
                curvature = curvature,
            )
            savePng(glassBg, bgFile)
            glassBg.recycle()

            if (fgBitmap != null) {
                val depthFg = renderSubtleForegroundDepth(fgBitmap)
                savePng(depthFg, fgFile)
                depthFg.recycle()
            }
        } finally {
            bgBitmap.recycle()
            fgBitmap?.recycle()
        }
    }

    private fun renderSoftGlassBaseWithoutBakedHighlight(
        source: Bitmap,
        ambientColor: Int,
        isDarkGlass: Boolean,
        curvature: Float,
    ): Bitmap {
        val w = source.width
        val h = source.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val squircle = buildSquirclePath(w.toFloat(), h.toFloat(), curvature, inset = 0f)

        canvas.save()
        canvas.clipPath(squircle)
        canvas.drawBitmap(source, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))

        val baseOverlay = Paint(Paint.ANTI_ALIAS_FLAG)
        if (isDarkGlass) {
            baseOverlay.shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                Color.argb(165, 22, 28, 42),
                Color.argb(192, 12, 16, 26),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), baseOverlay)

            val ambientGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    w * 0.5f, h * 0.82f, w * 0.65f,
                    Color.argb(105, Color.red(ambientColor), Color.green(ambientColor), Color.blue(ambientColor)),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), ambientGlow)
        } else {
            baseOverlay.shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                Color.argb(92, 250, 252, 255),
                Color.argb(
                    82,
                    Color.red(ambientColor).coerceAtLeast(185),
                    Color.green(ambientColor).coerceAtLeast(185),
                    Color.blue(ambientColor).coerceAtLeast(185),
                ),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), baseOverlay)
        }
        canvas.restore()
        return out
    }

    private fun renderSubtleForegroundDepth(foreground: Bitmap): Bitmap {
        val w = foreground.width
        val h = foreground.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(44, 10, 16, 28)
            maskFilter = BlurMaskFilter((w * 0.028f).coerceAtLeast(2.5f), BlurMaskFilter.Blur.NORMAL)
        }
        val alphaBmp = foreground.extractAlpha()
        canvas.drawBitmap(alphaBmp, 0f, h * 0.02f, shadowPaint)
        alphaBmp.recycle()

        canvas.drawBitmap(foreground, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun extractDominantColor(bitmap: Bitmap): Int {
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0L
        val step = (bitmap.width / 16).coerceAtLeast(1)
        for (y in 0 until bitmap.height step step) {
            for (x in 0 until bitmap.width step step) {
                val pixel = bitmap.getPixel(x, y)
                if (Color.alpha(pixel) > 120) {
                    rSum += Color.red(pixel)
                    gSum += Color.green(pixel)
                    bSum += Color.blue(pixel)
                    count++
                }
            }
        }
        if (count == 0L) return Color.rgb(59, 130, 246)
        return Color.rgb((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
    }

    private fun buildSquirclePath(width: Float, height: Float, n: Float, inset: Float): Path {
        val path = Path()
        val cx = width / 2f
        val cy = height / 2f
        val a = (width / 2f - inset).coerceAtLeast(1f)
        val b = (height / 2f - inset).coerceAtLeast(1f)
        val exp = 2.0 / n.toDouble()
        val steps = 96
        for (i in 0..steps) {
            val theta = (2.0 * Math.PI * i) / steps
            val cosT = cos(theta)
            val sinT = sin(theta)
            val x = cx + (a * sign(cosT) * abs(cosT).pow(exp)).toFloat()
            val y = cy + (b * sign(sinT) * abs(sinT).pow(exp)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return path
    }

    private fun savePng(bitmap: Bitmap, target: File) {
        FileOutputStream(target).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }
}
