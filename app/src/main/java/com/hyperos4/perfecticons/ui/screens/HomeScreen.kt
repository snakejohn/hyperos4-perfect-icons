package com.hyperos4.perfecticons.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hyperos4.perfecticons.data.model.BuildConfigState
import com.hyperos4.perfecticons.data.model.BuildPhase
import com.hyperos4.perfecticons.data.model.DynamicAppItem
import com.hyperos4.perfecticons.data.model.HighlightLayerPolicy
import com.hyperos4.perfecticons.data.model.HyperOs4MaskProfile
import com.hyperos4.perfecticons.data.model.HyperOs4StylePreset
import com.hyperos4.perfecticons.data.model.OutputFormat
import com.hyperos4.perfecticons.ui.theme.SoftGlassCard
import com.hyperos4.perfecticons.ui.viewmodel.MainViewModel
import kotlin.math.cos
import kotlin.math.sin

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    onPickCustomIconsDir: () -> Unit,
    onClearCustomIconsDir: () -> Unit,
    onOpenOutputArtifact: (String) -> Unit,
) {
    val config by viewModel.config.collectAsState()
    val progress by viewModel.progress.collectAsState()
    val dynamicApps by viewModel.dynamicApps.collectAsState()
    val env = viewModel.environment
    var showDynamicPickerDialog by remember { mutableStateOf(false) }

    val isRunning = progress.phase in setOf(
        BuildPhase.CHECKING_UPDATE,
        BuildPhase.DOWNLOADING,
        BuildPhase.ASSEMBLING,
        BuildPhase.PROCESSING_HIGHLIGHT,
        BuildPhase.PACKAGING,
        BuildPhase.EXPORTING,
    )

    if (showDynamicPickerDialog) {
        DynamicAppsSelectionDialog(
            apps = dynamicApps,
            disabledPackages = config.disabledDynamicPackages,
            onToggle = { viewModel.toggleDisabledDynamicPackage(it) },
            onClearAll = { viewModel.clearDisabledDynamicPackages() },
            onDismiss = { showDynamicPickerDialog = false },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. 澎湃OS 4 环境与三层实时预览卡
        SoftGlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HyperOs4HighlightPreviewIcon(config = config, modifier = Modifier.size(72.dp))
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = env.osDisplayLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Android ${env.androidRelease} (SDK ${env.androidSdk}) · ${env.incrementalVersion}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "遮罩：${config.maskProfile.displayName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // 2. 澎湃OS 风格基底预设（含 HyperOS4 / 柔光浅深色 / HyperOS3 / Classic / 纯净补全）
        SoftGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("图标风格基底", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HyperOs4StylePreset.entries.forEach { preset ->
                        FilterChip(
                            selected = config.stylePreset == preset,
                            onClick = { viewModel.selectStylePreset(preset) },
                            label = {
                                Text(
                                    preset.displayName
                                        .removePrefix("澎湃OS 4 · ")
                                        .removePrefix("澎湃OS · ")
                                )
                            },
                        )
                    }
                }
                Text(
                    text = config.stylePreset.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 3. 澎湃OS 4 超椭圆遮罩曲率选择（实机提取 ConfigIconMask）
        SoftGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("超椭圆遮罩曲率（ConfigIconMask）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                HyperOs4MaskProfile.entries.forEach { profile ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.selectMaskProfile(profile) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = config.maskProfile == profile,
                            onClick = { viewModel.selectMaskProfile(profile) },
                        )
                        Column(modifier = Modifier.padding(start = 6.dp)) {
                            Text(profile.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(profile.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // 4. 澎湃OS 4 图标高光边框（icon_border）与柔光玻璃引擎
        SoftGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("图标高光与柔光玻璃引擎", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "澎湃OS 4 桌面 (Flutter hyper_theme) 自带实时边缘高光着色器，默认推荐无损透传以杜绝双重高光发白。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                HighlightLayerPolicy.entries.forEach { policy ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.selectHighlightPolicy(policy) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = config.highlightPolicy == policy,
                            onClick = { viewModel.selectHighlightPolicy(policy) },
                        )
                        Column(modifier = Modifier.padding(start = 6.dp)) {
                            Text(policy.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(policy.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                if (config.highlightPolicy.generatesIconBorderAsset) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        text = "高光边框强度：${(config.highlightParams.intensity * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Slider(
                        value = config.highlightParams.intensity,
                        onValueChange = { v -> viewModel.updateHighlightParams { it.copy(intensity = v) } },
                        valueRange = 0.2f..1.0f,
                    )
                    Text(
                        text = "光源入射角度：${config.highlightParams.lightAngleDegrees.toInt()}°",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Slider(
                        value = config.highlightParams.lightAngleDegrees,
                        onValueChange = { v -> viewModel.updateHighlightParams { it.copy(lightAngleDegrees = v) } },
                        valueRange = 0f..360f,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("联动写入 Root 模块桌面高光属性", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "在 system.prop 写入 hyperos.highlight.alpha 调整桌面着色器高光",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = config.highlightParams.overrideLauncherHighlightAlpha,
                            onCheckedChange = { enabled ->
                                viewModel.updateHighlightParams { it.copy(overrideLauncherHighlightAlpha = enabled) }
                            },
                        )
                    }
                }
            }
        }

        // 5. 个性化装配选项（动态图标按应用禁用 & 自定义目录）
        SoftGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("动态图标与自定义资源", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("一键禁用全部动态图标", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "移除全部 layer_animating_icons，仅保留静态分层图标",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = config.disableAllDynamicIcons,
                        onCheckedChange = { viewModel.setDisableAllDynamicIcons(it) },
                    )
                }

                if (!config.disableAllDynamicIcons) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("补回澎湃经典系统应用退出动画", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "回迁澎湃OS 3/4 移除的设置、相机、相册、手机管家等 12 款系统退出动画，并保留澎湃OS 4 原生时钟/日历/天气",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = config.restoreClassicSystemDynamicIcons,
                            onCheckedChange = { viewModel.setRestoreClassicSystemDynamicIcons(it) },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("按应用禁用动态图标", style = MaterialTheme.typography.bodyMedium)
                            val count = config.disabledDynamicPackages.size
                            Text(
                                text = if (count == 0) "当前保留全部动态图标" else "已单独禁用 $count 个应用的动态图标",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(onClick = {
                            viewModel.refreshDynamicAppsList()
                            showDynamicPickerDialog = true
                        }) {
                            Text("选择应用")
                        }
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("自定义图标 / 高级附加目录", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = if (config.customIconsTreeUri.isNullOrBlank()) {
                                "未选择（兼容“静态图标/动态图标/高级附加”及英文目录）"
                            } else {
                                "已挂载 SAF 自定义目录"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (!config.customIconsTreeUri.isNullOrBlank()) {
                            TextButton(onClick = onClearCustomIconsDir) {
                                Text("清除")
                            }
                        }
                        OutlinedButton(onClick = onPickCustomIconsDir) {
                            Text("选择")
                        }
                    }
                }
            }
        }

        // 6. 构建任务实时状态与日志面板
        if (progress.phase != BuildPhase.IDLE) {
            SoftGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(progress.phase.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (progress.detail.isNotBlank()) {
                        Text(progress.detail, style = MaterialTheme.typography.bodySmall)
                    }
                    if (isRunning) {
                        LinearProgressIndicator(
                            progress = { progress.fraction },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedButton(onClick = { viewModel.cancelBuild() }) {
                            Text("取消任务")
                        }
                    }
                    if (progress.logs.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            progress.logs.takeLast(6).forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    if (progress.phase == BuildPhase.RATE_LIMITED && progress.canFallbackToCache) {
                        Button(onClick = { viewModel.retryWithCacheFallback() }) {
                            Text("使用本地已校验缓存继续生成")
                        }
                    }
                    if (progress.phase == BuildPhase.COMPLETED && !progress.outputUriString.isNullOrBlank()) {
                        Button(onClick = { onOpenOutputArtifact(progress.outputUriString!!) }) {
                            Text("打开产物：${progress.outputFileName.orEmpty()}")
                        }
                    }
                }
            }
        }

        // 7. 底部双产物触发按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = { viewModel.startBuild(OutputFormat.MTZ) },
                enabled = !isRunning,
                modifier = Modifier.weight(1f),
            ) {
                Text("生成 MTZ 主题包")
            }
            FilledTonalButton(
                onClick = { viewModel.startBuild(OutputFormat.ROOT_MODULE) },
                enabled = !isRunning,
                modifier = Modifier.weight(1f),
            ) {
                Text("生成 Root 模块")
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun DynamicAppsSelectionDialog(
    apps: List<DynamicAppItem>,
    disabledPackages: Set<String>,
    onToggle: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(apps, query) {
        if (query.isBlank()) apps
        else apps.filter {
            it.label.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("按应用禁用动态图标") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "勾选的应用将禁用 MAML 动态图标，回退至静态分层图标。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("搜索应用名或包名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                ) {
                    items(filtered, key = { it.packageName }) { item ->
                        val isDisabled = item.packageName in disabledPackages
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggle(item.packageName) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = isDisabled,
                                onCheckedChange = { onToggle(item.packageName) },
                            )
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                    }
                }
            }
        },
        dismissButton = {
            if (disabledPackages.isNotEmpty()) {
                TextButton(onClick = onClearAll) {
                    Text("全部恢复")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成")
            }
        },
    )
}

/**
 * 澎湃OS 4 图标三层结构实时预览（背景基底 + 前景图形 + 澎湃OS 4 边缘高光层）
 */
@Composable
private fun HyperOs4HighlightPreviewIcon(
    config: BuildConfigState,
    modifier: Modifier = Modifier,
) {
    val isDarkGlass = config.stylePreset == HyperOs4StylePreset.HYPEROS4_SOFT_GLASS_DARK ||
        config.highlightPolicy == HighlightLayerPolicy.DARK_LOW_GLARE_HIGHLIGHT
    val isLightGlass = config.stylePreset == HyperOs4StylePreset.HYPEROS4_SOFT_GLASS_LIGHT ||
        config.highlightPolicy == HighlightLayerPolicy.SOFT_GLASS_WITH_NATIVE_HIGHLIGHT
    val intensity = when (config.highlightPolicy) {
        HighlightLayerPolicy.DARK_LOW_GLARE_HIGHLIGHT ->
            config.highlightParams.intensity * config.highlightParams.darkModeDimming
        HighlightLayerPolicy.CUSTOM_HIGHLIGHT_OVERRIDE ->
            config.highlightParams.intensity
        else -> 0.80f
    }.coerceIn(0.15f, 1.0f)

    val cornerFraction = when (config.maskProfile) {
        HyperOs4MaskProfile.HYPEROS4_OFFICIAL -> 0.27f
        HyperOs4MaskProfile.HYPEROS_LEGACY_FULL -> 0.23f
        HyperOs4MaskProfile.MIUI_CLASSIC_INSET -> 0.22f
    }

    Canvas(modifier = modifier) {
        val corner = CornerRadius(size.width * cornerFraction, size.height * cornerFraction)

        val bgBrush = when {
            isDarkGlass -> Brush.linearGradient(listOf(Color(0xFF1F2B46), Color(0xFF101626)))
            isLightGlass -> Brush.linearGradient(listOf(Color(0xFFD9EAFF), Color(0xFF8AB8FF)))
            else -> Brush.linearGradient(listOf(Color(0xFF2B7BFF), Color(0xFF1652D6)))
        }
        drawRoundRect(brush = bgBrush, cornerRadius = corner)

        val fgSize = size.width * 0.44f
        val fgOffset = Offset((size.width - fgSize) / 2f, (size.height - fgSize) / 2f)
        drawRoundRect(
            color = if (isLightGlass) Color(0xFF1A56DB) else Color.White,
            topLeft = fgOffset,
            size = Size(fgSize, fgSize),
            cornerRadius = CornerRadius(fgSize * 0.28f, fgSize * 0.28f),
        )

        val rad = Math.toRadians(config.highlightParams.lightAngleDegrees.toDouble())
        val cx = size.width / 2f
        val cy = size.height / 2f
        val dx = (cos(rad) * cx).toFloat()
        val dy = (-sin(rad) * cy).toFloat()
        val rimBrush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = (intensity * 0.92f).coerceIn(0f, 1f)),
                Color.White.copy(alpha = (intensity * 0.16f).coerceIn(0f, 1f)),
            ),
            start = Offset(cx - dx, cy - dy),
            end = Offset(cx + dx, cy + dy),
        )
        drawRoundRect(
            brush = rimBrush,
            cornerRadius = corner,
            style = Stroke(width = size.width * 0.032f),
        )
    }
}
